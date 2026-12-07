package com.sysadmindoc.nimbus.data.repository

import androidx.compose.runtime.Stable
import com.sysadmindoc.nimbus.data.model.SavedLocationEntity

/**
 * Defines the available weather data types and source providers
 * for the multi-source fallback system.
 */

enum class WeatherDataType {
    FORECAST,     // Current + hourly + daily
    ALERTS,       // Severe weather alerts
    AIR_QUALITY,  // AQI + pollen
    MINUTELY,     // Precipitation nowcasting
}

enum class WeatherSourceProvider(
    val displayName: String,
    val supportedTypes: Set<WeatherDataType>,
    val requiresApiKey: Boolean = false,
    /**
     * True when the provider answers for anywhere on Earth.
     *
     * Comparison and provider agreement need a second opinion that is valid at
     * the user's location, and most of these providers are national services
     * or regional models. Declaring it here keeps the fact next to the
     * provider instead of in hand-written lists elsewhere, which is how ECMWF
     * AIFS came to be missing from both surfaces.
     */
    val hasGlobalCoverage: Boolean = false,
    private val implementedTypes: Set<WeatherDataType> = supportedTypes,
) {
    OPEN_METEO(
        displayName = "Open-Meteo",
        supportedTypes = setOf(WeatherDataType.FORECAST, WeatherDataType.AIR_QUALITY, WeatherDataType.MINUTELY),
        hasGlobalCoverage = true,
    ),
    OPEN_METEO_BOM(
        displayName = "Open-Meteo + BOM ACCESS-G",
        supportedTypes = setOf(WeatherDataType.FORECAST),
    ),
    OPEN_METEO_KMA(
        displayName = "Open-Meteo + KMA",
        supportedTypes = setOf(WeatherDataType.FORECAST),
        // Open-Meteo has suspended KMA updates during its KIM model-source migration.
        implementedTypes = emptySet(),
    ),
    OPEN_METEO_UKMO(
        displayName = "Open-Meteo + UK Met Office",
        supportedTypes = setOf(WeatherDataType.FORECAST),
    ),
    OPEN_METEO_DMI(
        displayName = "Open-Meteo + DMI HARMONIE",
        supportedTypes = setOf(WeatherDataType.FORECAST),
    ),
    OPEN_METEO_AIFS(
        displayName = "Open-Meteo + ECMWF AIFS (AI)",
        supportedTypes = setOf(WeatherDataType.FORECAST),
        hasGlobalCoverage = true,
    ),
    OPEN_METEO_METEO_FRANCE(
        displayName = "Open-Meteo + Meteo-France",
        supportedTypes = setOf(WeatherDataType.FORECAST, WeatherDataType.MINUTELY),
    ),
    FMI(
        displayName = "Finnish Meteorological Institute",
        supportedTypes = setOf(WeatherDataType.FORECAST),
    ),
    NWS(
        displayName = "National Weather Service",
        supportedTypes = setOf(WeatherDataType.ALERTS),
    ),
    OPEN_WEATHER_MAP(
        displayName = "OpenWeatherMap",
        supportedTypes = setOf(WeatherDataType.FORECAST, WeatherDataType.ALERTS, WeatherDataType.AIR_QUALITY),
        requiresApiKey = true,
        hasGlobalCoverage = true,
    ),
    PIRATE_WEATHER(
        displayName = "Pirate Weather",
        supportedTypes = setOf(WeatherDataType.FORECAST, WeatherDataType.AIR_QUALITY),
        requiresApiKey = true,
        hasGlobalCoverage = true,
    ),
    BRIGHT_SKY(
        displayName = "Bright Sky (DWD)",
        supportedTypes = setOf(WeatherDataType.FORECAST, WeatherDataType.ALERTS),
    ),
    MET_NORWAY(
        displayName = "MET Norway",
        supportedTypes = setOf(WeatherDataType.FORECAST),
        hasGlobalCoverage = true,
    ),
    ENVIRONMENT_CANADA(
        displayName = "Environment Canada",
        supportedTypes = setOf(WeatherDataType.FORECAST, WeatherDataType.ALERTS),
    ),
    HKO(
        displayName = "Hong Kong Observatory",
        supportedTypes = setOf(WeatherDataType.FORECAST, WeatherDataType.ALERTS),
    ),
    BMKG(
        displayName = "BMKG",
        supportedTypes = setOf(WeatherDataType.ALERTS),
    ),
    GEOSPHERE_AUSTRIA(
        displayName = "GeoSphere Austria",
        supportedTypes = setOf(WeatherDataType.ALERTS, WeatherDataType.MINUTELY),
    ),
    METEO_FRANCE_VIGILANCE(
        displayName = "Meteo-France Vigilance",
        supportedTypes = setOf(WeatherDataType.ALERTS),
    ),
    METEOALARM(
        displayName = "MeteoAlarm (EUMETNET)",
        supportedTypes = setOf(WeatherDataType.ALERTS),
    ),
    JMA(
        displayName = "Japan Meteorological Agency",
        supportedTypes = setOf(WeatherDataType.ALERTS),
    );

    /** Returns true if this provider supports the given data type. */
    fun supports(type: WeatherDataType): Boolean = type in supportedTypes

    /** Returns true if the app currently implements this provider for the given type. */
    fun isImplementedFor(type: WeatherDataType): Boolean = type in implementedTypes

    /** Returns true when the provider is both valid and implemented for the requested type. */
    fun isSelectableFor(type: WeatherDataType): Boolean = supports(type) && isImplementedFor(type)

    companion object {
        /** Returns all implemented providers that support a given data type. */
        fun forType(type: WeatherDataType): List<WeatherSourceProvider> =
            entries.filter { it.isSelectableFor(type) }

        /**
         * Forecast sources to compare [primary] against, derived from the registry.
         *
         * Both the Compare overlay and provider agreement used to hold their
         * own hand-written list of Open-Meteo and MET Norway, so a provider
         * added to this enum never reached either surface. Regional services
         * are excluded because a second opinion from a national forecaster is
         * worthless outside its own country, and key-gated ones because the
         * comparison has to work without the user having signed up anywhere.
         */
        fun forecastComparisonCandidates(
            primary: WeatherSourceProvider,
            limit: Int = 3,
        ): List<WeatherSourceProvider> =
            (listOf(primary) + entries.filter { it.hasGlobalCoverage && !it.requiresApiKey })
                .filter { it.isSelectableFor(WeatherDataType.FORECAST) }
                .distinct()
                .take(limit)

        /** Returns the safe built-in default source for a given data type. */
        fun defaultFor(type: WeatherDataType): WeatherSourceProvider = when (type) {
            WeatherDataType.FORECAST,
            WeatherDataType.AIR_QUALITY,
            WeatherDataType.MINUTELY -> OPEN_METEO
            WeatherDataType.ALERTS -> NWS
        }

        fun fromStoredName(
            value: String?,
            type: WeatherDataType,
        ): WeatherSourceProvider? = value
            ?.let { stored -> entries.firstOrNull { it.name == stored } }
            ?.takeIf { it.isSelectableFor(type) }
    }
}

@Stable
data class SourceOverrides(
    val forecast: WeatherSourceProvider? = null,
    val alerts: WeatherSourceProvider? = null,
) {
    val isEmpty: Boolean get() = forecast == null && alerts == null
}

@Stable
data class SourceConfig(
    val forecast: WeatherSourceProvider = WeatherSourceProvider.OPEN_METEO,
    val forecastFallback: WeatherSourceProvider? = null,
    val alerts: WeatherSourceProvider = WeatherSourceProvider.NWS,
    val alertsFallback: WeatherSourceProvider? = null,
    val airQuality: WeatherSourceProvider = WeatherSourceProvider.OPEN_METEO,
    /**
     * Open-Meteo needs no key and covers the globe, so it is the default
     * safety net when a chosen AQI source has no key or no local reading.
     */
    val airQualityFallback: WeatherSourceProvider? = WeatherSourceProvider.OPEN_METEO,
    val minutely: WeatherSourceProvider = WeatherSourceProvider.OPEN_METEO,
) {
    /**
     * Coerces stale or unsupported stored provider selections back to implemented values.
     * This prevents older installs from getting stuck on sources the current build hides.
     */
    fun normalized(): SourceConfig {
        val normalizedForecast = forecast.normalizedPrimary(WeatherDataType.FORECAST)
        val normalizedAlerts = alerts.normalizedPrimary(WeatherDataType.ALERTS)
        val normalizedAirQuality = airQuality.normalizedPrimary(WeatherDataType.AIR_QUALITY)
        val normalizedMinutely = minutely.normalizedPrimary(WeatherDataType.MINUTELY)

        return copy(
            forecast = normalizedForecast,
            forecastFallback = forecastFallback.normalizedFallback(
                type = WeatherDataType.FORECAST,
                primary = normalizedForecast,
            ),
            alerts = normalizedAlerts,
            alertsFallback = alertsFallback.normalizedFallback(
                type = WeatherDataType.ALERTS,
                primary = normalizedAlerts,
            ),
            airQuality = normalizedAirQuality,
            minutely = normalizedMinutely,
        )
    }

    /**
     * Every provider currently selected across all config slots (nulls dropped).
     * Registry-driven UI (e.g. which API-key fields to show) should filter this
     * by provider metadata such as [WeatherSourceProvider.requiresApiKey] rather
     * than comparing each slot against hardcoded provider constants.
     */
    fun selectedProviders(): Set<WeatherSourceProvider> = setOfNotNull(
        forecast, forecastFallback, alerts, alertsFallback, airQuality, minutely,
    )

    fun withOverrides(overrides: SourceOverrides): SourceConfig {
        if (overrides.isEmpty) return normalized()

        return copy(
            forecast = overrides.forecast ?: forecast,
            alerts = overrides.alerts ?: alerts,
        ).normalized()
    }
}

fun SavedLocationEntity.sourceOverrides(): SourceOverrides = SourceOverrides(
    forecast = WeatherSourceProvider.fromStoredName(forecastSource, WeatherDataType.FORECAST),
    alerts = WeatherSourceProvider.fromStoredName(alertSource, WeatherDataType.ALERTS),
)

private fun WeatherSourceProvider.normalizedPrimary(type: WeatherDataType): WeatherSourceProvider =
    takeIf { it.isSelectableFor(type) } ?: WeatherSourceProvider.defaultFor(type)

private fun WeatherSourceProvider?.normalizedFallback(
    type: WeatherDataType,
    primary: WeatherSourceProvider,
): WeatherSourceProvider? = this
    ?.takeIf { it.isSelectableFor(type) }
    ?.takeUnless { it == primary }
