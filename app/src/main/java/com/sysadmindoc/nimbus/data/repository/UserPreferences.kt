package com.sysadmindoc.nimbus.data.repository

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.compose.runtime.Stable
import com.sysadmindoc.nimbus.data.api.GeocodingResult
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

private val disabledCardsPreferenceKey = stringSetPreferencesKey("disabled_cards")
private val legacyShowSnowfallKey = booleanPreferencesKey("show_snowfall")
private val legacyShowCapeKey = booleanPreferencesKey("show_cape")
private val legacyShowSunshineDurationKey = booleanPreferencesKey("show_sunshine_duration")
private val legacyShowGoldenHourKey = booleanPreferencesKey("show_golden_hour")
private val legacyShowOutdoorScoreKey = booleanPreferencesKey("show_outdoor_score")

private val legacyCardToggleKeys = mapOf(
    CardType.SNOWFALL to legacyShowSnowfallKey,
    CardType.SEVERE_WEATHER to legacyShowCapeKey,
    CardType.SUNSHINE to legacyShowSunshineDurationKey,
    CardType.GOLDEN_HOUR to legacyShowGoldenHourKey,
    CardType.OUTDOOR_SCORE to legacyShowOutdoorScoreKey,
)

internal fun applyLegacyCardVisibility(
    disabledCards: Set<String>,
    legacyVisibility: Map<CardType, Boolean?>,
): Set<String> = disabledCards.toMutableSet().apply {
    legacyVisibility.forEach { (card, enabled) ->
        when (enabled) {
            true -> remove(card.name)
            false -> add(card.name)
            null -> Unit
        }
    }
}

private class LegacyCardToggleMigration : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        legacyCardToggleKeys.values.any { it in currentData }

    override suspend fun migrate(currentData: Preferences): Preferences {
        val migrated = mutablePreferencesOf().apply { this += currentData }
        migrated[disabledCardsPreferenceKey] = applyLegacyCardVisibility(
            disabledCards = currentData[disabledCardsPreferenceKey] ?: DEFAULT_DISABLED_CARDS,
            legacyVisibility = legacyCardToggleKeys.mapValues { (_, key) -> currentData[key] },
        )
        legacyCardToggleKeys.values.forEach(migrated::remove)
        return migrated
    }

    override suspend fun cleanUp() = Unit
}

// Corruption handler: without it a corrupted file makes every edit{} throw
// CorruptionException forever (reads mask it via the IOException catch), so
// each settings interaction would crash until the user clears app data.
private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "nimbus_prefs",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
    produceMigrations = { listOf(LegacyCardToggleMigration()) },
)

private val customAlertRulesKey = stringPreferencesKey("custom_alert_rules")
private val activityThresholdsKey = stringPreferencesKey("activity_thresholds")
private val owmApiKeyPreferenceKey = stringPreferencesKey("owm_api_key")
private val pirateWeatherApiKeyPreferenceKey = stringPreferencesKey("pirate_weather_api_key")
private val tempestAccessTokenPreferenceKey = stringPreferencesKey("tempest_access_token")

@Singleton
class UserPreferences @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val store = context.dataStore
    private val encryptedApiKeyStore = EncryptedApiKeyStore(context)

    // Keys
    private object Keys {
        val TEMP_UNIT = stringPreferencesKey("temp_unit")
        val WIND_UNIT = stringPreferencesKey("wind_unit")
        val PRESSURE_UNIT = stringPreferencesKey("pressure_unit")
        val PRECIP_UNIT = stringPreferencesKey("precip_unit")
        val VISIBILITY_UNIT = stringPreferencesKey("visibility_unit")
        val TIME_FORMAT = stringPreferencesKey("time_format")
        val PARTICLES_ENABLED = booleanPreferencesKey("particles_enabled")
        val ALERT_NOTIFICATIONS_ENABLED = booleanPreferencesKey("alert_notifications_enabled")
        val ALERT_MIN_SEVERITY = stringPreferencesKey("alert_min_severity")
        val ALERT_CHECK_ALL_LOCATIONS = booleanPreferencesKey("alert_check_all_locations")
        // Display
        val RADAR_PROVIDER = stringPreferencesKey("radar_provider")
        val ICON_STYLE = stringPreferencesKey("icon_style")
        val CUSTOM_ICON_PACK_ID = stringPreferencesKey("custom_icon_pack_id")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val SUMMARY_STYLE = stringPreferencesKey("summary_style")
        val CUSTOM_SUMMARY_TEMPLATE = stringPreferencesKey("custom_summary_template")

        // Card config (stored as JSON strings)
        val CARD_ORDER = stringPreferencesKey("card_order")
        val DISABLED_CARDS = disabledCardsPreferenceKey

        // Notifications
        val PERSISTENT_WEATHER_NOTIF = booleanPreferencesKey("persistent_weather_notif")
        val STATUS_BAR_TEMPERATURE = booleanPreferencesKey("status_bar_temperature")
        val NOWCASTING_ALERTS = booleanPreferencesKey("nowcasting_alerts")
        val DAILY_BRIEFING_ENABLED = booleanPreferencesKey("daily_briefing_enabled")
        val DAILY_BRIEFING_MINUTES = stringPreferencesKey("daily_briefing_minutes")
        val DRIVING_ALERTS = booleanPreferencesKey("driving_alerts")
        val HEALTH_ALERTS_ENABLED = booleanPreferencesKey("health_alerts_enabled")
        val MIGRAINE_ALERTS = booleanPreferencesKey("migraine_alerts")

        // Data display toggles
        val SHOW_BEAUFORT_COLORS = booleanPreferencesKey("show_beaufort_colors")
        val SHOW_YESTERDAY_COMPARISON = booleanPreferencesKey("show_yesterday_comparison")
        val SHOW_FORECAST_ACCURACY = booleanPreferencesKey("show_forecast_accuracy")
        val SHOW_CONFIDENCE_BANDS = booleanPreferencesKey("show_confidence_bands")
        val ENSEMBLE_MODEL = stringPreferencesKey("ensemble_model")
        val SKIN_TYPE = stringPreferencesKey("skin_type")
        val SHOW_COMPARE_CHART_OVERLAY = booleanPreferencesKey("show_compare_chart_overlay")

        // Health thresholds
        val MIGRAINE_PRESSURE_THRESHOLD = stringPreferencesKey("migraine_pressure_threshold")

        // Haptics
        val HAPTIC_FEEDBACK_FOR_ALERTS = booleanPreferencesKey("haptic_alerts")
        val ACCESSIBILITY_LAYOUT = booleanPreferencesKey("accessibility_layout")

        // Forecast range
        val HOURLY_FORECAST_HOURS = stringPreferencesKey("hourly_forecast_hours")

        // Cache
        val CACHE_TTL_MINUTES = stringPreferencesKey("cache_ttl_minutes")

        // Alert source selection (international)
        val ALERT_SOURCE_PREF = stringPreferencesKey("alert_source_pref")

        // Data sources
        val SOURCE_FORECAST = stringPreferencesKey("source_forecast")
        val SOURCE_FORECAST_FALLBACK = stringPreferencesKey("source_forecast_fallback")
        val SOURCE_ALERTS = stringPreferencesKey("source_alerts")
        val SOURCE_ALERTS_FALLBACK = stringPreferencesKey("source_alerts_fallback")
        val SOURCE_AIR_QUALITY = stringPreferencesKey("source_air_quality")
        val SOURCE_MINUTELY = stringPreferencesKey("source_minutely")
        val OPEN_METEO_FLATBUFFERS_ENABLED = booleanPreferencesKey("open_meteo_flatbuffers_enabled")
        val GADGETBRIDGE_BROADCAST_ENABLED = booleanPreferencesKey("gadgetbridge_broadcast_enabled")
        val BACKGROUND_UNMETERED_ONLY = booleanPreferencesKey("background_unmetered_only")
        val WEATHER_CONTENT_PROVIDER_ENABLED = booleanPreferencesKey("weather_content_provider_enabled")
        // When enabled, the ecosystem ContentProvider rounds served coordinates
        // to ~1 km so consumers get city-level (not exact) location (NX-32 sibling).
        val WEATHER_CONTENT_PROVIDER_COARSE = booleanPreferencesKey("weather_content_provider_coarse")

        // API keys for third-party providers
        val OWM_API_KEY = owmApiKeyPreferenceKey
        val PIRATE_WEATHER_API_KEY = pirateWeatherApiKeyPreferenceKey
        val TEMPEST_ACCESS_TOKEN = tempestAccessTokenPreferenceKey
        val TEMPEST_DEVICE_ID = stringPreferencesKey("tempest_device_id")

        val SEEN_ALERT_IDS_ORDERED = stringPreferencesKey("seen_alert_ids_ordered")
        @Deprecated("Migrated to ordered string in SEEN_ALERT_IDS_ORDERED")
        val SEEN_ALERT_IDS_LEGACY = stringSetPreferencesKey("seen_alert_ids")
        val LAST_LAT = stringPreferencesKey("last_lat")
        val LAST_LON = stringPreferencesKey("last_lon")
        val LAST_LOCATION_NAME = stringPreferencesKey("last_location_name")
        val RECENT_LOCATION_SEARCHES = stringPreferencesKey("recent_location_searches")
        val BACKGROUND_ALERT_LAT = stringPreferencesKey("background_alert_lat")
        val BACKGROUND_ALERT_LON = stringPreferencesKey("background_alert_lon")
        val BACKGROUND_ALERT_LOCATION_NAME = stringPreferencesKey("background_alert_location_name")
        val ONBOARDING_COMPLETE = booleanPreferencesKey("onboarding_complete")
        val LAST_SEEN_VERSION_CODE = stringPreferencesKey("last_seen_version_code")
        // Whether the app has ever launched the runtime location-permission
        // request. Persisted so a permanent denial can be told apart from a
        // never-asked state after process death (NX-26).
        val LOCATION_PERMISSION_REQUESTED = booleanPreferencesKey("location_permission_requested")
    }

    private fun hasExistingUserFootprint(prefs: Preferences): Boolean {
        return prefs[Keys.LAST_LOCATION_NAME] != null ||
            prefs[Keys.CARD_ORDER] != null ||
            prefs[Keys.TEMP_UNIT] != null ||
            prefs[Keys.SOURCE_FORECAST] != null ||
            prefs[Keys.OWM_API_KEY] != null ||
            prefs[Keys.PIRATE_WEATHER_API_KEY] != null ||
            prefs[Keys.TEMPEST_ACCESS_TOKEN] != null ||
            prefs[Keys.TEMPEST_DEVICE_ID] != null
    }

    private val preferencesJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
    private val recentLocationListSerializer = ListSerializer(GeocodingResult.serializer())

    // A corrupted preferences file makes DataStore throw an IOException
    // (CorruptionException) on read — without .catch that propagates into
    // every collector and crashes the app at startup. Recover with empty
    // preferences (defaults) instead.
    val settings: Flow<NimbusSettings> = combine(
        store.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it },
        encryptedApiKeyStore.apiKeys,
    ) { prefs, apiKeys ->
        NimbusSettings(
            tempUnit = safeValueOf<TempUnit>(prefs[Keys.TEMP_UNIT] ?: TempUnit.FAHRENHEIT.name) ?: TempUnit.FAHRENHEIT,
            windUnit = safeValueOf<WindUnit>(prefs[Keys.WIND_UNIT] ?: WindUnit.MPH.name) ?: WindUnit.MPH,
            pressureUnit = safeValueOf<PressureUnit>(prefs[Keys.PRESSURE_UNIT] ?: PressureUnit.INHG.name) ?: PressureUnit.INHG,
            precipUnit = safeValueOf<PrecipUnit>(prefs[Keys.PRECIP_UNIT] ?: PrecipUnit.INCHES.name) ?: PrecipUnit.INCHES,
            visibilityUnit = safeValueOf<VisibilityUnit>(prefs[Keys.VISIBILITY_UNIT] ?: VisibilityUnit.MILES.name) ?: VisibilityUnit.MILES,
            timeFormat = safeValueOf<TimeFormat>(prefs[Keys.TIME_FORMAT] ?: TimeFormat.TWELVE_HOUR.name) ?: TimeFormat.TWELVE_HOUR,
            particlesEnabled = prefs[Keys.PARTICLES_ENABLED] ?: true,
            alertNotificationsEnabled = prefs[Keys.ALERT_NOTIFICATIONS_ENABLED] ?: true,
            alertMinSeverity = safeValueOf<AlertMinSeverity>(
                prefs[Keys.ALERT_MIN_SEVERITY] ?: AlertMinSeverity.SEVERE.name
            ) ?: AlertMinSeverity.SEVERE,
            alertCheckAllLocations = prefs[Keys.ALERT_CHECK_ALL_LOCATIONS] ?: true,
            alertSourcePref = safeValueOf<AlertSourcePreference>(
                prefs[Keys.ALERT_SOURCE_PREF] ?: AlertSourcePreference.AUTO.name
            ) ?: AlertSourcePreference.AUTO,
            // Display
            radarProvider = safeValueOf<RadarProvider>(prefs[Keys.RADAR_PROVIDER] ?: RadarProvider.WINDY_WEBVIEW.name)
                ?: RadarProvider.WINDY_WEBVIEW,
            iconStyle = safeValueOf<IconStyle>(prefs[Keys.ICON_STYLE] ?: IconStyle.METEOCONS.name) ?: IconStyle.METEOCONS,
            customIconPackId = prefs[Keys.CUSTOM_ICON_PACK_ID] ?: "",
            themeMode = safeValueOf<ThemeMode>(prefs[Keys.THEME_MODE] ?: ThemeMode.STATIC_DARK.name) ?: ThemeMode.STATIC_DARK,
            summaryStyle = safeValueOf<SummaryStyle>(prefs[Keys.SUMMARY_STYLE] ?: SummaryStyle.AI_GENERATED.name) ?: SummaryStyle.AI_GENERATED,
            customSummaryTemplate = prefs[Keys.CUSTOM_SUMMARY_TEMPLATE] ?: "",
            // Card config
            cardOrder = parseCardOrder(prefs[Keys.CARD_ORDER]),
            disabledCards = prefs[Keys.DISABLED_CARDS] ?: DEFAULT_DISABLED_CARDS,
            // Notifications
            persistentWeatherNotif = prefs[Keys.PERSISTENT_WEATHER_NOTIF] ?: true,
            statusBarTemperature = prefs[Keys.STATUS_BAR_TEMPERATURE] ?: false,
            nowcastingAlerts = prefs[Keys.NOWCASTING_ALERTS] ?: true,
            dailyBriefingEnabled = prefs[Keys.DAILY_BRIEFING_ENABLED] ?: false,
            dailyBriefingMinutes = normalizeDailyBriefingMinutes(
                prefs[Keys.DAILY_BRIEFING_MINUTES]?.toIntOrNull()
                    ?: DEFAULT_DAILY_BRIEFING_MINUTES,
            ),
            drivingAlerts = prefs[Keys.DRIVING_ALERTS] ?: false,
            healthAlertsEnabled = prefs[Keys.HEALTH_ALERTS_ENABLED] ?: false,
            migraineAlerts = prefs[Keys.MIGRAINE_ALERTS] ?: false,
            // Data display
            showBeaufortColors = prefs[Keys.SHOW_BEAUFORT_COLORS] ?: true,
            showYesterdayComparison = prefs[Keys.SHOW_YESTERDAY_COMPARISON] ?: true,
            showForecastAccuracy = prefs[Keys.SHOW_FORECAST_ACCURACY] ?: false,
            showConfidenceBands = prefs[Keys.SHOW_CONFIDENCE_BANDS] ?: false,
            ensembleModel = safeValueOf<EnsembleModel>(
                prefs[Keys.ENSEMBLE_MODEL] ?: EnsembleModel.ICON.name,
            ) ?: EnsembleModel.ICON,
            skinType = safeValueOf<SkinType>(
                prefs[Keys.SKIN_TYPE] ?: SkinType.NOT_SET.name,
            ) ?: SkinType.NOT_SET,
            showCompareChartOverlay = prefs[Keys.SHOW_COMPARE_CHART_OVERLAY] ?: true,
            // Forecast range
            hourlyForecastHours = prefs[Keys.HOURLY_FORECAST_HOURS]?.toIntOrNull() ?: 72,
            // Cache
            cacheTtlMinutes = prefs[Keys.CACHE_TTL_MINUTES]?.toIntOrNull() ?: 30,
            // Health
            migrainePressureThreshold = prefs[Keys.MIGRAINE_PRESSURE_THRESHOLD]?.toDoubleOrNull() ?: 5.0,
            // Haptics
            hapticFeedbackForAlerts = prefs[Keys.HAPTIC_FEEDBACK_FOR_ALERTS] ?: true,
            accessibilityLayout = prefs[Keys.ACCESSIBILITY_LAYOUT] ?: false,
            // Data sources
            sourceConfig = SourceConfig(
                forecast = prefs[Keys.SOURCE_FORECAST]?.let { safeValueOf<WeatherSourceProvider>(it) }
                    ?: WeatherSourceProvider.defaultFor(WeatherDataType.FORECAST),
                forecastFallback = prefs[Keys.SOURCE_FORECAST_FALLBACK]?.let { safeValueOf<WeatherSourceProvider>(it) },
                alerts = prefs[Keys.SOURCE_ALERTS]?.let { safeValueOf<WeatherSourceProvider>(it) }
                    ?: WeatherSourceProvider.defaultFor(WeatherDataType.ALERTS),
                alertsFallback = prefs[Keys.SOURCE_ALERTS_FALLBACK]?.let { safeValueOf<WeatherSourceProvider>(it) },
                airQuality = prefs[Keys.SOURCE_AIR_QUALITY]?.let { safeValueOf<WeatherSourceProvider>(it) }
                    ?: WeatherSourceProvider.defaultFor(WeatherDataType.AIR_QUALITY),
                minutely = prefs[Keys.SOURCE_MINUTELY]?.let { safeValueOf<WeatherSourceProvider>(it) }
                    ?: WeatherSourceProvider.defaultFor(WeatherDataType.MINUTELY),
            ).normalized(),
            openMeteoFlatBuffersEnabled = prefs[Keys.OPEN_METEO_FLATBUFFERS_ENABLED] ?: false,
            gadgetbridgeBroadcastEnabled = prefs[Keys.GADGETBRIDGE_BROADCAST_ENABLED] ?: false,
            backgroundUnmeteredOnly = prefs[Keys.BACKGROUND_UNMETERED_ONLY] ?: false,
            weatherContentProviderEnabled = prefs[Keys.WEATHER_CONTENT_PROVIDER_ENABLED] ?: false,
            weatherContentProviderCoarseLocation = prefs[Keys.WEATHER_CONTENT_PROVIDER_COARSE] ?: false,
            owmApiKey = apiKeys.owmApiKey.ifBlank { prefs[Keys.OWM_API_KEY] ?: "" },
            pirateWeatherApiKey = apiKeys.pirateWeatherApiKey.ifBlank { prefs[Keys.PIRATE_WEATHER_API_KEY] ?: "" },
            tempestAccessToken = apiKeys.tempestAccessToken.ifBlank { prefs[Keys.TEMPEST_ACCESS_TOKEN] ?: "" },
            tempestDeviceId = prefs[Keys.TEMPEST_DEVICE_ID] ?: "",
            onboardingComplete = prefs[Keys.ONBOARDING_COMPLETE] ?: hasExistingUserFootprint(prefs),
            locationPermissionRequested = prefs[Keys.LOCATION_PERMISSION_REQUESTED] ?: false,
        )
    }

    val lastLocation: Flow<SavedLocation?> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val lat = prefs[Keys.LAST_LAT]?.toDoubleOrNull() ?: return@map null
            val lon = prefs[Keys.LAST_LON]?.toDoubleOrNull() ?: return@map null
            val name = prefs[Keys.LAST_LOCATION_NAME] ?: return@map null
            SavedLocation(lat, lon, name)
        }

    val backgroundAlertLocation: Flow<SavedLocation?> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs ->
            val lat = prefs[Keys.BACKGROUND_ALERT_LAT]?.toDoubleOrNull() ?: return@map null
            val lon = prefs[Keys.BACKGROUND_ALERT_LON]?.toDoubleOrNull() ?: return@map null
            val name = prefs[Keys.BACKGROUND_ALERT_LOCATION_NAME] ?: return@map null
            SavedLocation(lat, lon, name)
        }

    val recentLocationSearches: Flow<List<GeocodingResult>> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> decodeRecentLocationSearches(prefs[Keys.RECENT_LOCATION_SEARCHES]) }

    private fun decodeRecentLocationSearches(raw: String?): List<GeocodingResult> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            preferencesJson.decodeFromString(recentLocationListSerializer, raw)
        }.getOrDefault(emptyList())
    }

    suspend fun addRecentLocationSearch(result: GeocodingResult) {
        store.edit { prefs ->
            val updated = mergeRecentLocationSearches(
                current = decodeRecentLocationSearches(prefs[Keys.RECENT_LOCATION_SEARCHES]),
                result = result,
            )
            prefs[Keys.RECENT_LOCATION_SEARCHES] = preferencesJson.encodeToString(recentLocationListSerializer, updated)
        }
    }

    /** Removes a single stored recent search. Saved locations are unaffected (NX-32). */
    suspend fun removeRecentLocationSearch(result: GeocodingResult) {
        store.edit { prefs ->
            val updated = decodeRecentLocationSearches(prefs[Keys.RECENT_LOCATION_SEARCHES])
                .filterNot { it.matchesRecentSearch(result) }
            if (updated.isEmpty()) {
                prefs.remove(Keys.RECENT_LOCATION_SEARCHES)
            } else {
                prefs[Keys.RECENT_LOCATION_SEARCHES] = preferencesJson.encodeToString(recentLocationListSerializer, updated)
            }
        }
    }

    /** Clears the entire recent-search history. Saved locations are unaffected (NX-32). */
    suspend fun clearRecentLocationSearches() {
        store.edit { prefs -> prefs.remove(Keys.RECENT_LOCATION_SEARCHES) }
    }

    val lastSeenVersionCode: Flow<Int> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { prefs -> prefs[Keys.LAST_SEEN_VERSION_CODE]?.toIntOrNull() ?: 0 }

    suspend fun setLastSeenVersionCode(versionCode: Int) = store.edit {
        it[Keys.LAST_SEEN_VERSION_CODE] = versionCode.coerceAtLeast(0).toString()
    }

    suspend fun setTempUnit(unit: TempUnit) = store.edit { it[Keys.TEMP_UNIT] = unit.name }
    suspend fun setWindUnit(unit: WindUnit) = store.edit { it[Keys.WIND_UNIT] = unit.name }
    suspend fun setPressureUnit(unit: PressureUnit) = store.edit { it[Keys.PRESSURE_UNIT] = unit.name }
    suspend fun setPrecipUnit(unit: PrecipUnit) = store.edit { it[Keys.PRECIP_UNIT] = unit.name }
    suspend fun setVisibilityUnit(unit: VisibilityUnit) = store.edit { it[Keys.VISIBILITY_UNIT] = unit.name }
    suspend fun setTimeFormat(format: TimeFormat) = store.edit { it[Keys.TIME_FORMAT] = format.name }
    suspend fun setParticlesEnabled(enabled: Boolean) = store.edit { it[Keys.PARTICLES_ENABLED] = enabled }
    suspend fun setAlertNotificationsEnabled(enabled: Boolean) = store.edit { it[Keys.ALERT_NOTIFICATIONS_ENABLED] = enabled }
    suspend fun setAlertMinSeverity(severity: AlertMinSeverity) = store.edit { it[Keys.ALERT_MIN_SEVERITY] = severity.name }
    suspend fun setAlertCheckAllLocations(enabled: Boolean) = store.edit { it[Keys.ALERT_CHECK_ALL_LOCATIONS] = enabled }
    suspend fun setAlertSourcePref(pref: AlertSourcePreference) = store.edit { it[Keys.ALERT_SOURCE_PREF] = pref.name }

    // Display
    suspend fun setRadarProvider(provider: RadarProvider) = store.edit { it[Keys.RADAR_PROVIDER] = provider.name }
    suspend fun setIconStyle(style: IconStyle) = store.edit { it[Keys.ICON_STYLE] = style.name }
    suspend fun setCustomIconPackId(id: String) = store.edit { it[Keys.CUSTOM_ICON_PACK_ID] = id }
    suspend fun setThemeMode(mode: ThemeMode) = store.edit { it[Keys.THEME_MODE] = mode.name }
    suspend fun setSummaryStyle(style: SummaryStyle) = store.edit { it[Keys.SUMMARY_STYLE] = style.name }
    suspend fun setCustomSummaryTemplate(template: String) = store.edit { it[Keys.CUSTOM_SUMMARY_TEMPLATE] = template }

    // Card config
    suspend fun setCardOrder(order: List<CardType>) = store.edit { it[Keys.CARD_ORDER] = order.joinToString(",") { c -> c.name } }

    /**
     * Atomically move [card] by [delta] positions within the persisted card
     * order. Reads and rewrites the order inside one [DataStore.edit] so two
     * rapid move taps can't replay the same move from a stale UI snapshot
     * (lost-update race with whole-list [setCardOrder]).
     */
    suspend fun moveCardInOrder(card: CardType, delta: Int) = store.edit { prefs ->
        val current = parseCardOrder(prefs[Keys.CARD_ORDER])
        val moved = moveCardInList(current, card, delta)
        if (moved != current) {
            prefs[Keys.CARD_ORDER] = moved.joinToString(",") { c -> c.name }
        }
    }
    suspend fun setCardEnabled(card: CardType, enabled: Boolean) = store.edit { prefs ->
        val current = prefs[Keys.DISABLED_CARDS] ?: emptySet()
        prefs[Keys.DISABLED_CARDS] = if (enabled) current - card.name else current + card.name
    }
    suspend fun resetCardPreferences() = store.edit {
        it[Keys.CARD_ORDER] = DEFAULT_CARD_ORDER.joinToString(",") { card -> card.name }
        it[Keys.DISABLED_CARDS] = DEFAULT_DISABLED_CARDS
    }

    suspend fun setOnboardingComplete(complete: Boolean) = store.edit {
        it[Keys.ONBOARDING_COMPLETE] = complete
    }

    /** Records that the runtime location-permission request has been launched at least once. */
    suspend fun setLocationPermissionRequested() = store.edit {
        it[Keys.LOCATION_PERMISSION_REQUESTED] = true
    }

    /**
     * Also marks the installed version's What's New as seen: a brand-new user
     * has nothing to compare against, so the sheet waits for their first upgrade.
     */
    suspend fun completeOnboarding(
        tempUnit: TempUnit,
        starterCardSet: StarterCardSet,
        installedVersionCode: Int = com.sysadmindoc.nimbus.BuildConfig.VERSION_CODE,
    ) = store.edit { prefs ->
        prefs[Keys.TEMP_UNIT] = tempUnit.name
        prefs[Keys.WIND_UNIT] = preferredWindUnitFor(tempUnit).name
        prefs[Keys.PRESSURE_UNIT] = preferredPressureUnitFor(tempUnit).name
        prefs[Keys.PRECIP_UNIT] = preferredPrecipUnitFor(tempUnit).name
        prefs[Keys.VISIBILITY_UNIT] = preferredVisibilityUnitFor(tempUnit).name
        prefs[Keys.CARD_ORDER] = DEFAULT_CARD_ORDER.joinToString(",") { card -> card.name }
        prefs[Keys.DISABLED_CARDS] = disabledCardsForStarterSet(starterCardSet)
        prefs[Keys.ONBOARDING_COMPLETE] = true
        prefs[Keys.LAST_SEEN_VERSION_CODE] = installedVersionCode.coerceAtLeast(0).toString()
    }

    // Notifications
    suspend fun setPersistentWeatherNotif(enabled: Boolean) = store.edit { it[Keys.PERSISTENT_WEATHER_NOTIF] = enabled }
    suspend fun setStatusBarTemperature(enabled: Boolean) = store.edit { it[Keys.STATUS_BAR_TEMPERATURE] = enabled }
    suspend fun setNowcastingAlerts(enabled: Boolean) = store.edit { it[Keys.NOWCASTING_ALERTS] = enabled }
    suspend fun setDailyBriefingEnabled(enabled: Boolean) = store.edit { it[Keys.DAILY_BRIEFING_ENABLED] = enabled }
    suspend fun setDailyBriefingMinutes(minutes: Int) = store.edit {
        it[Keys.DAILY_BRIEFING_MINUTES] = normalizeDailyBriefingMinutes(minutes).toString()
    }

    // ── Custom alert rules ──────────────────────────────────────────────
    // Stored as a JSON-serialized list under a single preferences key to
    // avoid a DataStore-per-rule model. The rule set is small (user-authored)
    // so an O(n) read is fine.
    private val customAlertListSerializer =
        ListSerializer(
            com.sysadmindoc.nimbus.data.model.CustomAlertRule.serializer()
        )

    private fun decodeCustomAlertRules(raw: String?): List<com.sysadmindoc.nimbus.data.model.CustomAlertRule> {
        if (raw == null) return emptyList()
        return runCatching {
            preferencesJson.decodeFromString(customAlertListSerializer, raw)
        }.getOrDefault(emptyList())
    }

    /**
     * What the person using the app finds comfortable, for the activity
     * windows. Sanitized on the way out as well as in: a hand-edited or
     * older settings file can hold a band nothing ever satisfies, and the
     * card would then report no good window all week with no explanation.
     */
    val activityThresholds: Flow<com.sysadmindoc.nimbus.util.ActivityThresholds> =
        store.data
            .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
            .map { prefs -> decodeActivityThresholds(prefs[activityThresholdsKey]) }

    suspend fun setActivityThresholds(thresholds: com.sysadmindoc.nimbus.util.ActivityThresholds) {
        val sanitized = com.sysadmindoc.nimbus.util.ActivityThresholds.sanitize(thresholds)
        val serialized = preferencesJson.encodeToString(
            com.sysadmindoc.nimbus.util.ActivityThresholds.serializer(),
            sanitized,
        )
        store.edit { it[activityThresholdsKey] = serialized }
    }

    private fun decodeActivityThresholds(
        raw: String?,
    ): com.sysadmindoc.nimbus.util.ActivityThresholds {
        val decoded = raw
            ?.let {
                runCatching {
                    preferencesJson.decodeFromString(
                        com.sysadmindoc.nimbus.util.ActivityThresholds.serializer(),
                        it,
                    )
                }.getOrNull()
            }
            ?: com.sysadmindoc.nimbus.util.ActivityThresholds()
        return com.sysadmindoc.nimbus.util.ActivityThresholds.sanitize(decoded)
    }

    val customAlertRules: Flow<List<com.sysadmindoc.nimbus.data.model.CustomAlertRule>> =
        store.data
            .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
            .map { prefs -> decodeCustomAlertRules(prefs[customAlertRulesKey]) }

    suspend fun setCustomAlertRules(rules: List<com.sysadmindoc.nimbus.data.model.CustomAlertRule>) {
        val serialized = preferencesJson.encodeToString(customAlertListSerializer, rules)
        store.edit { it[customAlertRulesKey] = serialized }
    }

    /**
     * Atomic read-modify-write of the custom alert rule list inside a single
     * [DataStore.edit] transaction. A separate read-then-[setCustomAlertRules]
     * pair loses updates when two mutations race (e.g. two quick toggles each
     * read the same snapshot and the second write erases the first).
     *
     * @return the list that was persisted.
     */
    suspend fun updateCustomAlertRules(
        transform: (List<com.sysadmindoc.nimbus.data.model.CustomAlertRule>) -> List<com.sysadmindoc.nimbus.data.model.CustomAlertRule>,
    ): List<com.sysadmindoc.nimbus.data.model.CustomAlertRule> {
        var updated: List<com.sysadmindoc.nimbus.data.model.CustomAlertRule> = emptyList()
        store.edit { prefs ->
            updated = transform(decodeCustomAlertRules(prefs[customAlertRulesKey]))
            prefs[customAlertRulesKey] = preferencesJson.encodeToString(customAlertListSerializer, updated)
        }
        return updated
    }
    suspend fun setDrivingAlerts(enabled: Boolean) = store.edit { it[Keys.DRIVING_ALERTS] = enabled }
    suspend fun setHealthAlertsEnabled(enabled: Boolean) = store.edit { it[Keys.HEALTH_ALERTS_ENABLED] = enabled }
    suspend fun setMigraineAlerts(enabled: Boolean) = store.edit { it[Keys.MIGRAINE_ALERTS] = enabled }

    // Data display
    suspend fun setShowBeaufortColors(enabled: Boolean) = store.edit { it[Keys.SHOW_BEAUFORT_COLORS] = enabled }
    suspend fun setShowYesterdayComparison(enabled: Boolean) = store.edit { it[Keys.SHOW_YESTERDAY_COMPARISON] = enabled }
    suspend fun setShowForecastAccuracy(enabled: Boolean) = store.edit { it[Keys.SHOW_FORECAST_ACCURACY] = enabled }
    suspend fun setShowConfidenceBands(enabled: Boolean) = store.edit { it[Keys.SHOW_CONFIDENCE_BANDS] = enabled }
    suspend fun setEnsembleModel(model: EnsembleModel) = store.edit { it[Keys.ENSEMBLE_MODEL] = model.name }
    suspend fun setSkinType(skinType: SkinType) = store.edit { it[Keys.SKIN_TYPE] = skinType.name }
    suspend fun setShowCompareChartOverlay(enabled: Boolean) = store.edit { it[Keys.SHOW_COMPARE_CHART_OVERLAY] = enabled }

    // Health
    suspend fun setMigrainePressureThreshold(threshold: Double) = store.edit { it[Keys.MIGRAINE_PRESSURE_THRESHOLD] = threshold.toString() }

    // Forecast range
    suspend fun setHourlyForecastHours(hours: Int) = store.edit { it[Keys.HOURLY_FORECAST_HOURS] = hours.toString() }

    // Haptics
    suspend fun setHapticFeedbackForAlerts(enabled: Boolean) = store.edit { it[Keys.HAPTIC_FEEDBACK_FOR_ALERTS] = enabled }
    suspend fun setAccessibilityLayout(enabled: Boolean) = store.edit { it[Keys.ACCESSIBILITY_LAYOUT] = enabled }
    suspend fun setCacheTtlMinutes(minutes: Int) = store.edit { it[Keys.CACHE_TTL_MINUTES] = minutes.toString() }

    // Data sources
    suspend fun setSourceForecast(provider: WeatherSourceProvider) = store.edit {
        val safeProvider = provider.takeIf { it.isSelectableFor(WeatherDataType.FORECAST) }
            ?: WeatherSourceProvider.defaultFor(WeatherDataType.FORECAST)
        it[Keys.SOURCE_FORECAST] = safeProvider.name
    }
    suspend fun setSourceForecastFallback(provider: WeatherSourceProvider?) = store.edit {
        val safeProvider = provider?.takeIf { it.isSelectableFor(WeatherDataType.FORECAST) }
        if (safeProvider != null) it[Keys.SOURCE_FORECAST_FALLBACK] = safeProvider.name
        else it.remove(Keys.SOURCE_FORECAST_FALLBACK)
    }
    suspend fun setSourceAlerts(provider: WeatherSourceProvider) = store.edit {
        val safeProvider = provider.takeIf { it.isSelectableFor(WeatherDataType.ALERTS) }
            ?: WeatherSourceProvider.defaultFor(WeatherDataType.ALERTS)
        it[Keys.SOURCE_ALERTS] = safeProvider.name
    }
    suspend fun setSourceAlertsFallback(provider: WeatherSourceProvider?) = store.edit {
        val safeProvider = provider?.takeIf { it.isSelectableFor(WeatherDataType.ALERTS) }
        if (safeProvider != null) it[Keys.SOURCE_ALERTS_FALLBACK] = safeProvider.name
        else it.remove(Keys.SOURCE_ALERTS_FALLBACK)
    }
    suspend fun setSourceAirQuality(provider: WeatherSourceProvider) = store.edit {
        val safeProvider = provider.takeIf { it.isSelectableFor(WeatherDataType.AIR_QUALITY) }
            ?: WeatherSourceProvider.defaultFor(WeatherDataType.AIR_QUALITY)
        it[Keys.SOURCE_AIR_QUALITY] = safeProvider.name
    }
    suspend fun setSourceMinutely(provider: WeatherSourceProvider) = store.edit {
        val safeProvider = provider.takeIf { it.isSelectableFor(WeatherDataType.MINUTELY) }
            ?: WeatherSourceProvider.defaultFor(WeatherDataType.MINUTELY)
        it[Keys.SOURCE_MINUTELY] = safeProvider.name
    }
    suspend fun setOpenMeteoFlatBuffersEnabled(enabled: Boolean) = store.edit {
        it[Keys.OPEN_METEO_FLATBUFFERS_ENABLED] = enabled
    }
    suspend fun setGadgetbridgeBroadcastEnabled(enabled: Boolean) = store.edit {
        it[Keys.GADGETBRIDGE_BROADCAST_ENABLED] = enabled
    }
    suspend fun setBackgroundUnmeteredOnly(enabled: Boolean) = store.edit {
        it[Keys.BACKGROUND_UNMETERED_ONLY] = enabled
    }
    suspend fun setWeatherContentProviderEnabled(enabled: Boolean) = store.edit {
        it[Keys.WEATHER_CONTENT_PROVIDER_ENABLED] = enabled
    }

    suspend fun setWeatherContentProviderCoarseLocation(enabled: Boolean) = store.edit {
        it[Keys.WEATHER_CONTENT_PROVIDER_COARSE] = enabled
    }

    suspend fun weatherContentProviderEnabled(): Boolean =
        store.data
            .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
            .map { prefs -> prefs[Keys.WEATHER_CONTENT_PROVIDER_ENABLED] ?: false }
            .first()

    suspend fun weatherContentProviderCoarseLocation(): Boolean =
        store.data
            .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
            .map { prefs -> prefs[Keys.WEATHER_CONTENT_PROVIDER_COARSE] ?: false }
            .first()

    // API keys
    suspend fun setOwmApiKey(key: String) {
        encryptedApiKeyStore.setOwmApiKey(key)
        scrubLegacyApiKeys()
    }

    suspend fun setPirateWeatherApiKey(key: String) {
        encryptedApiKeyStore.setPirateWeatherApiKey(key)
        scrubLegacyApiKeys()
    }

    suspend fun setTempestAccessToken(token: String) {
        encryptedApiKeyStore.setTempestAccessToken(token)
        scrubLegacyApiKeys()
    }

    suspend fun setTempestDeviceId(deviceId: String) = store.edit {
        it[Keys.TEMPEST_DEVICE_ID] = deviceId.filter(Char::isDigit).take(24)
    }

    private suspend fun scrubLegacyApiKeys() = store.edit { prefs ->
        prefs.remove(Keys.OWM_API_KEY)
        prefs.remove(Keys.PIRATE_WEATHER_API_KEY)
        prefs.remove(Keys.TEMPEST_ACCESS_TOKEN)
    }

    /**
     * Saved keys a device keystore reset destroyed; Settings asks for them
     * again. Status the store keeps, not a choice, so it's apart from [settings].
     */
    val apiKeysNeedingReentry: Flow<Set<ApiKeyName>> = encryptedApiKeyStore.lostKeys

    fun dismissApiKeysReset() = encryptedApiKeyStore.clearLostKeys()

    suspend fun migrateEncryptedApiKeys() {
        encryptedApiKeyStore.migrateFromLegacyEncryptedDataStore()
    }

    suspend fun getSeenAlertIds(): Set<String> = store.data.map { prefs ->
        decodeSeenAlertIds(prefs).toSet()
    }.first()

    suspend fun addSeenAlertIds(ids: Set<String>) = store.edit { prefs ->
        val existing = decodeSeenAlertIds(prefs).toMutableList()
        val newIds = ids.filter { it !in existing }
        existing.addAll(newIds)
        val trimmed = if (existing.size > 200) existing.takeLast(200) else existing
        prefs[Keys.SEEN_ALERT_IDS_ORDERED] = trimmed.joinToString("\n")
        @Suppress("DEPRECATION")
        prefs.remove(Keys.SEEN_ALERT_IDS_LEGACY)
    }

    private fun decodeSeenAlertIds(prefs: Preferences): List<String> {
        val ordered = prefs[Keys.SEEN_ALERT_IDS_ORDERED]
        if (!ordered.isNullOrBlank()) {
            return ordered.split("\n").filter { it.isNotBlank() }
        }
        @Suppress("DEPRECATION")
        val legacy = prefs[Keys.SEEN_ALERT_IDS_LEGACY]
        return legacy?.toList() ?: emptyList()
    }

    suspend fun saveLastLocation(lat: Double, lon: Double, name: String) = store.edit {
        it[Keys.LAST_LAT] = lat.toString()
        it[Keys.LAST_LON] = lon.toString()
        it[Keys.LAST_LOCATION_NAME] = name
    }

    suspend fun clearLastLocation() = store.edit {
        it.remove(Keys.LAST_LAT)
        it.remove(Keys.LAST_LON)
        it.remove(Keys.LAST_LOCATION_NAME)
    }

    suspend fun saveBackgroundAlertLocation(lat: Double, lon: Double, name: String) = store.edit {
        it[Keys.BACKGROUND_ALERT_LAT] = lat.toString()
        it[Keys.BACKGROUND_ALERT_LON] = lon.toString()
        it[Keys.BACKGROUND_ALERT_LOCATION_NAME] = name
    }
}

@Stable
data class NimbusSettings(
    val tempUnit: TempUnit = TempUnit.FAHRENHEIT,
    val windUnit: WindUnit = WindUnit.MPH,
    val pressureUnit: PressureUnit = PressureUnit.INHG,
    val precipUnit: PrecipUnit = PrecipUnit.INCHES,
    val visibilityUnit: VisibilityUnit = VisibilityUnit.MILES,
    val timeFormat: TimeFormat = TimeFormat.TWELVE_HOUR,
    val particlesEnabled: Boolean = true,
    val alertNotificationsEnabled: Boolean = true,
    val alertMinSeverity: AlertMinSeverity = AlertMinSeverity.SEVERE,
    val alertCheckAllLocations: Boolean = true,
    val alertSourcePref: AlertSourcePreference = AlertSourcePreference.AUTO,
    // Display
    val radarProvider: RadarProvider = RadarProvider.WINDY_WEBVIEW,
    val iconStyle: IconStyle = IconStyle.METEOCONS,
    val customIconPackId: String = "",
    val themeMode: ThemeMode = ThemeMode.STATIC_DARK,
    val summaryStyle: SummaryStyle = SummaryStyle.AI_GENERATED,
    val customSummaryTemplate: String = "",
    // Card config
    val disabledCards: Set<String> = DEFAULT_DISABLED_CARDS,
    val cardOrder: List<CardType> = DEFAULT_CARD_ORDER,
    // Notifications
    val persistentWeatherNotif: Boolean = true,
    val statusBarTemperature: Boolean = false,
    val nowcastingAlerts: Boolean = true,
    val dailyBriefingEnabled: Boolean = false,
    val dailyBriefingMinutes: Int = DEFAULT_DAILY_BRIEFING_MINUTES,
    val drivingAlerts: Boolean = false,
    val healthAlertsEnabled: Boolean = false,
    val migraineAlerts: Boolean = false,
    // Data display
    val showBeaufortColors: Boolean = true,
    val showYesterdayComparison: Boolean = true,
    val showForecastAccuracy: Boolean = false,
    val showConfidenceBands: Boolean = false,
    val ensembleModel: EnsembleModel = EnsembleModel.ICON,
    val skinType: SkinType = SkinType.NOT_SET,
    val showCompareChartOverlay: Boolean = true,
    // Forecast range
    val hourlyForecastHours: Int = 72,
    // Health
    val migrainePressureThreshold: Double = 5.0,
    // Haptics
    val hapticFeedbackForAlerts: Boolean = true,
    // Accessibility
    val accessibilityLayout: Boolean = false,
    // Cache
    val cacheTtlMinutes: Int = 30,
    // Data sources
    val sourceConfig: SourceConfig = SourceConfig(),
    val openMeteoFlatBuffersEnabled: Boolean = false,
    val gadgetbridgeBroadcastEnabled: Boolean = false,
    /** Scheduled fetches wait for an unmetered network; severe weather alerts and runs the user starts don't. */
    val backgroundUnmeteredOnly: Boolean = false,
    val weatherContentProviderEnabled: Boolean = false,
    val weatherContentProviderCoarseLocation: Boolean = false,
    val owmApiKey: String = "",
    val pirateWeatherApiKey: String = "",
    val tempestAccessToken: String = "",
    val tempestDeviceId: String = "",
    val onboardingComplete: Boolean = false,
    val locationPermissionRequested: Boolean = false,
) {
    /** Cache TTL in milliseconds. */
    val cacheTtlMs: Long get() = cacheTtlMinutes * 60 * 1000L
}

enum class TempUnit(val label: String, val symbol: String) {
    FAHRENHEIT("Fahrenheit", "\u00B0F"),
    CELSIUS("Celsius", "\u00B0C"),
}

enum class WindUnit(val label: String, val symbol: String) {
    MPH("mph", "mph"),
    KMH("km/h", "km/h"),
    MS("m/s", "m/s"),
    KNOTS("knots", "kn"),
}

enum class PressureUnit(val label: String, val symbol: String) {
    INHG("inHg", "inHg"),
    HPA("hPa", "hPa"),
    MBAR("mbar", "mbar"),
    MMHG("mmHg", "mmHg")
}

enum class PrecipUnit(val label: String, val symbol: String) {
    INCHES("inches", "in"),
    MM("mm", "mm"),
}

enum class VisibilityUnit(val label: String, val symbol: String) {
    MILES("miles", "mi"),
    KM("km", "km"),
}

enum class TimeFormat(val label: String) {
    TWELVE_HOUR("12-hour"),
    TWENTY_FOUR_HOUR("24-hour"),
}

enum class StarterCardSet(val label: String) {
    MINIMAL("Minimal"),
    STANDARD("Standard"),
    EVERYTHING("Everything"),
}

internal const val DEFAULT_DAILY_BRIEFING_MINUTES = 8 * 60
private const val MINUTES_PER_DAY = 24 * 60

internal fun normalizeDailyBriefingMinutes(minutes: Int): Int {
    return minutes.coerceIn(0, MINUTES_PER_DAY - 1)
}

enum class AlertMinSeverity(val label: String, val maxSortOrder: Int) {
    EXTREME("Extreme only", 0),
    SEVERE("Severe and above", 1),
    MODERATE("Moderate and above", 2),
    ALL("All alerts", 4),
}

/**
 * Controls which international alert sources are queried.
 * AUTO detects the user's country from coordinates and selects the best source.
 */
enum class AlertSourcePreference(val label: String) {
    AUTO("Auto-detect by country"),
    NWS_ONLY("NWS only (US)"),
    METEOALARM_ONLY("MeteoAlarm only (Europe)"),
    JMA_ONLY("JMA only (Japan)"),
    ECCC_ONLY("Environment Canada only"),
    ALL_SOURCES("All available sources"),
}

/**
 * Ensemble model behind the forecast confidence bands.
 *
 * Different ensembles disagree most where it matters: the AI models run far
 * more members but are documented to under-cover extremes, so which one drew
 * the band is worth naming in the legend rather than hiding.
 */
/**
 * Fitzpatrick skin type, used only to scale the UV safe-exposure estimate.
 *
 * [exposureMultiplier] is the ratio of each type's minimal erythemal dose to
 * type I's, from the conventional MED table (I 200, II 250, III 300, IV 450,
 * V 600, VI 1000 J/m2). [NOT_SET] keeps the cautious estimate the app has
 * always shown, so nothing changes until a user opts in.
 */
enum class SkinType(val exposureMultiplier: Double) {
    NOT_SET(1.0),
    TYPE_I(1.0),
    TYPE_II(1.25),
    TYPE_III(1.5),
    TYPE_IV(2.25),
    TYPE_V(3.0),
    TYPE_VI(5.0),
}

enum class EnsembleModel(val apiId: String) {
    ICON("icon_seamless"),
    WEATHERNEXT_2("google_weathernext2_ensemble"),
    AIFS_ENS("ecmwf_aifs025_ensemble"),
}

enum class RadarProvider(
    val label: String,
    val summary: String,
    val supportsNativePlayback: Boolean = false,
) {
    WINDY_WEBVIEW(
        label = "Windy Radar",
        summary = "Global interactive radar from Windy.",
    ),
    NATIVE_MAPLIBRE(
        label = "RainViewer Native",
        summary = "Past-only RainViewer playback with max zoom 7, Universal Blue tiles, lightning, and overlays.",
        supportsNativePlayback = true,
    ),
    LIBREWXR_NATIVE(
        label = "LibreWXR Native",
        summary = "FOSS radar playback with max zoom 12, Viper HD tiles, nowcast, lightning, and overlays.",
        supportsNativePlayback = true,
    ),
    NWS_WEBVIEW(
        label = "NWS Radar (US)",
        summary = "Official NOAA/NWS interactive radar for U.S. regions and stations.",
    ),
    NWS_STANDARD_WEBVIEW(
        label = "NWS Radar Lite (US)",
        summary = "Official NOAA/NWS low-bandwidth radar view.",
    ),
}

enum class IconStyle(val label: String) {
    MATERIAL("Material Icons"),
    METEOCONS("Animated (Meteocons)"),
    CUSTOM("Custom Icon Pack"),
}

enum class ThemeMode(val label: String) {
    STATIC_DARK("Dark"),
    WEATHER_ADAPTIVE("Weather Adaptive"),
    STATIC_LIGHT("Light"),
}

enum class SummaryStyle(val label: String) {
    TEMPLATE("Standard"),
    AI_GENERATED("AI-Generated (Gemini)"),
    CUSTOM_TEMPLATE("Custom Template"),
}

data class SavedLocation(
    val latitude: Double,
    val longitude: Double,
    val name: String,
)

/** Safe enum valueOf that returns null instead of throwing. */
private inline fun <reified T : Enum<T>> safeValueOf(name: String): T? =
    try { enumValueOf<T>(name) } catch (ignored: IllegalArgumentException) { null }

/**
 * Parse a persisted comma-separated card order. Unknown names are skipped and
 * any cards missing from the stored value are appended at the end (so newly
 * added card types appear without a migration). Internal + pure so the logic
 * is unit-testable without DataStore.
 */
internal fun parseCardOrder(raw: String?): List<CardType> {
    if (raw.isNullOrBlank()) return DEFAULT_CARD_ORDER
    val parsed = raw.split(",").mapNotNull { name ->
        try { CardType.valueOf(name) } catch (ignored: Exception) { null }
    }
    // Add any missing cards at the end
    val missing = DEFAULT_CARD_ORDER.filter { it !in parsed }
    return parsed + missing
}

/** Move [card] by [delta] positions, clamped to the list bounds. Pure helper for [UserPreferences.moveCardInOrder]. */
internal fun moveCardInList(order: List<CardType>, card: CardType, delta: Int): List<CardType> {
    val from = order.indexOf(card)
    if (from < 0 || order.isEmpty()) return order
    val to = (from + delta).coerceIn(0, order.lastIndex)
    if (to == from) return order
    return order.toMutableList().apply { add(to, removeAt(from)) }
}

internal fun mergeRecentLocationSearches(
    current: List<GeocodingResult>,
    result: GeocodingResult,
    limit: Int = 10,
): List<GeocodingResult> {
    val safeLimit = limit.coerceAtLeast(1)
    val withoutDuplicate = current.filterNot { existing ->
        existing.id == result.id ||
            kotlin.math.abs(existing.latitude - result.latitude) < 0.0001 &&
            kotlin.math.abs(existing.longitude - result.longitude) < 0.0001
    }
    return (listOf(result) + withoutDuplicate).take(safeLimit)
}

/**
 * Whether [other] refers to the same place as this recent search — same id, or
 * effectively identical coordinates. Mirrors the dedup rule in
 * [mergeRecentLocationSearches] so removal targets exactly what was stored.
 */
internal fun GeocodingResult.matchesRecentSearch(other: GeocodingResult): Boolean =
    id == other.id ||
        (kotlin.math.abs(latitude - other.latitude) < 0.0001 &&
            kotlin.math.abs(longitude - other.longitude) < 0.0001)

internal fun disabledCardsForStarterSet(set: StarterCardSet): Set<String> {
    return when (set) {
        StarterCardSet.MINIMAL -> CardType.entries
            .filterNot { it in MINIMAL_STARTER_CARDS }
            .map { it.name }
            .toSet()
        StarterCardSet.STANDARD -> DEFAULT_DISABLED_CARDS
        StarterCardSet.EVERYTHING -> emptySet()
    }
}

private val MINIMAL_STARTER_CARDS = setOf(
    CardType.WEATHER_SUMMARY,
    CardType.NOWCAST,
    CardType.HOURLY_FORECAST,
    CardType.DAILY_FORECAST,
    CardType.RADAR_PREVIEW,
    CardType.DETAILS_GRID,
)

internal fun preferredWindUnitFor(tempUnit: TempUnit): WindUnit {
    return if (tempUnit == TempUnit.CELSIUS) WindUnit.KMH else WindUnit.MPH
}

internal fun preferredPressureUnitFor(tempUnit: TempUnit): PressureUnit {
    return if (tempUnit == TempUnit.CELSIUS) PressureUnit.HPA else PressureUnit.INHG
}

internal fun preferredPrecipUnitFor(tempUnit: TempUnit): PrecipUnit {
    return if (tempUnit == TempUnit.CELSIUS) PrecipUnit.MM else PrecipUnit.INCHES
}

internal fun preferredVisibilityUnitFor(tempUnit: TempUnit): VisibilityUnit {
    return if (tempUnit == TempUnit.CELSIUS) VisibilityUnit.KM else VisibilityUnit.MILES
}
