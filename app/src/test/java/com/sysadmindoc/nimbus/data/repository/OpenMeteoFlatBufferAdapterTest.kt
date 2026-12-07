package com.sysadmindoc.nimbus.data.repository

import com.google.flatbuffers.FlatBufferBuilder
import com.openmeteo.sdk.Aggregation
import com.openmeteo.sdk.Unit as OpenMeteoUnit
import com.openmeteo.sdk.Variable
import com.openmeteo.sdk.VariableWithValues
import com.openmeteo.sdk.VariablesWithTime
import com.openmeteo.sdk.WeatherApiResponse
import com.sysadmindoc.nimbus.data.model.CurrentWeather
import com.sysadmindoc.nimbus.data.model.DailyWeather
import com.sysadmindoc.nimbus.data.model.HourlyWeather
import com.sysadmindoc.nimbus.data.model.OpenMeteoResponse
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.abs

class OpenMeteoFlatBufferAdapterTest {

    private val adapter = OpenMeteoFlatBufferAdapter()

    @Test
    fun decodeForecastMapsCurrentHourlyAndDailyBlocks() {
        val payload = forecastPayload()

        val response = adapter.decodeForecast(payload)
        val current = requireNotNull(response.current)
        val hourly = requireNotNull(response.hourly)
        val daily = requireNotNull(response.daily)

        assertEquals(39.75, response.latitude, 0.01)
        assertEquals(-104.98, response.longitude, 0.01)
        assertEquals("Etc/UTC", response.timezone)
        assertEquals("2026-01-02T12:00", current.time)
        assertEquals(21.5, current.temperature!!, 0.01)
        assertEquals(45, current.humidity)
        assertEquals(2, current.weatherCode)
        assertEquals(18.0, hourly.temperature!![1]!!, 0.01)
        assertEquals(61, hourly.weatherCode!![1])
        assertEquals("2026-01-02", daily.time.first())
        assertEquals(24.0, daily.temperatureMax!!.first()!!, 0.01)
        assertEquals(5.0, daily.temperatureMin!!.first()!!, 0.01)
        assertEquals("2026-01-02T07:30", daily.sunrise!!.first())
    }

    @Test
    fun decodeForecastMatchesTheJsonAnswerToTheSameLiveQuery() {
        // One api.open-meteo.com answer to the app's own forecast query (Denver,
        // 2026-12-07), fetched as FlatBuffers and as JSON seconds apart. The JSON
        // path is the one the app trusts, so every field it carries has to come
        // out of the FlatBuffers decoder too.
        val decoded = adapter.decodeForecast(resource("/open_meteo_forecast_live.bin"))
        val expected = Json { ignoreUnknownKeys = true }.decodeFromString(
            OpenMeteoResponse.serializer(),
            String(resource("/open_meteo_forecast_live.json"), Charsets.UTF_8),
        )

        val mismatches = mutableListOf<String>()
        mismatches.compare("response", expected, decoded, RESPONSE_FIELDS)
        mismatches.compare("current", expected.current, decoded.current, CURRENT_FIELDS)
        mismatches.compare("hourly", expected.hourly, decoded.hourly, HOURLY_FIELDS)
        mismatches.compare("daily", expected.daily, decoded.daily, DAILY_FIELDS)

        assertEquals(48, decoded.hourly?.time?.size)
        assertEquals(16, decoded.daily?.time?.size)
        assertTrue(
            "FlatBuffers decoded differently from JSON:\n" + mismatches.joinToString("\n"),
            mismatches.isEmpty(),
        )
    }

    @Test
    fun decodeForecastReadsDailyTotalsUnderEitherAggregation() {
        // The live API tags precipitation_hours and the daily sunshine_duration
        // with aggregation none; a payload that tags them as sums reads the same.
        listOf(Aggregation.none, Aggregation.sum).forEach { aggregation ->
            val daily = requireNotNull(adapter.decodeForecast(dailyTotalsPayload(aggregation)).daily)

            assertEquals("aggregation $aggregation", listOf<Double?>(3.0, 0.0), daily.precipitationHours)
            assertEquals("aggregation $aggregation", listOf<Double?>(32838.0, 120.0), daily.sunshineDuration)
            assertEquals("aggregation $aggregation", listOf<Double?>(1.5, 0.0), daily.precipitationSum)
        }
    }

    @Test
    fun decodeForecastResolvesLabelsWithNamedZoneAcrossDstTransition() {
        val response = adapter.decodeForecast(
            zonedPayload(timezone = "America/Denver", utcOffsetSeconds = -25200),
        )
        val hourly = requireNotNull(response.hourly)
        val daily = requireNotNull(response.daily)

        // 08:00Z is 01:00 MST; DST starts an hour later, so 09:00Z is 03:00 MDT.
        // A single fixed offset cannot label both hours correctly.
        assertEquals("2026-03-08T01:00", hourly.time[0])
        assertEquals("2026-03-08T03:00", hourly.time[1])
        // Summer midnight (06:00Z) must not be shifted to the previous calendar
        // day by the stale winter offset carried in utc_offset_seconds.
        assertEquals("2026-07-01", daily.time.first())
    }

    @Test
    fun decodeForecastFallsBackToFixedOffsetWhenTimezoneUnusable() {
        val response = adapter.decodeForecast(
            zonedPayload(timezone = "", utcOffsetSeconds = -25200),
        )
        val hourly = requireNotNull(response.hourly)

        // Blank zone: labels use the fixed -07:00 offset for the whole range.
        assertEquals("2026-03-08T01:00", hourly.time[0])
        assertEquals("2026-03-08T02:00", hourly.time[1])
    }

    private fun zonedPayload(timezone: String, utcOffsetSeconds: Int): ByteArray {
        val builder = FlatBufferBuilder(1024)
        val timezoneOffset = builder.createString(timezone)
        val timezoneAbbreviationOffset = builder.createString("")
        val hourly = block(
            builder = builder,
            // 2026-03-08T01:00 in Denver, one hour before the spring-forward jump.
            startEpoch = epoch("2026-03-08T08:00:00Z"),
            intervalSeconds = 3600,
            variables = listOf(
                series(builder, Variable.temperature, OpenMeteoUnit.celsius, 1f, 2f, altitude = 2),
            ),
        )
        val daily = block(
            builder = builder,
            // Midnight MDT on 2026-07-01 while the reported offset is still MST.
            startEpoch = epoch("2026-07-01T06:00:00Z"),
            intervalSeconds = 86400,
            variables = listOf(
                series(builder, Variable.weather_code, OpenMeteoUnit.wmo_code, 3f),
            ),
        )
        return response(
            builder = builder,
            utcOffsetSeconds = utcOffsetSeconds,
            timezone = timezoneOffset,
            timezoneAbbreviation = timezoneAbbreviationOffset,
            daily = daily,
            hourly = hourly,
        )
    }

    private fun dailyTotalsPayload(aggregation: Int): ByteArray {
        val builder = FlatBufferBuilder(1024)
        val timezoneOffset = builder.createString("Etc/UTC")
        val timezoneAbbreviationOffset = builder.createString("UTC")
        val daily = block(
            builder = builder,
            startEpoch = epoch("2026-01-02T00:00:00Z"),
            intervalSeconds = 86400,
            variables = listOf(
                series(
                    builder,
                    Variable.precipitation,
                    OpenMeteoUnit.millimetre,
                    1.5f,
                    0f,
                    aggregation = Aggregation.sum,
                ),
                series(
                    builder,
                    Variable.precipitation_hours,
                    OpenMeteoUnit.hours,
                    3f,
                    0f,
                    aggregation = aggregation,
                ),
                series(
                    builder,
                    Variable.sunshine_duration,
                    OpenMeteoUnit.seconds,
                    32838f,
                    120f,
                    aggregation = aggregation,
                ),
            ),
        )
        return response(
            builder = builder,
            utcOffsetSeconds = 0,
            timezone = timezoneOffset,
            timezoneAbbreviation = timezoneAbbreviationOffset,
            daily = daily,
        )
    }

    private fun forecastPayload(): ByteArray {
        val builder = FlatBufferBuilder(1024)
        val timezoneOffset = builder.createString("Etc/UTC")
        val timezoneAbbreviationOffset = builder.createString("UTC")
        val current = block(
            builder = builder,
            startEpoch = epoch("2026-01-02T12:00:00Z"),
            intervalSeconds = 900,
            variables = listOf(
                value(builder, Variable.temperature, OpenMeteoUnit.celsius, 21.5f, altitude = 2),
                value(builder, Variable.relative_humidity, OpenMeteoUnit.percentage, 45f, altitude = 2),
                value(builder, Variable.apparent_temperature, OpenMeteoUnit.celsius, 20.0f, altitude = 2),
                value(builder, Variable.is_day, OpenMeteoUnit.dimensionless_integer, 1f),
                value(builder, Variable.precipitation, OpenMeteoUnit.millimetre, 0.0f),
                value(builder, Variable.weather_code, OpenMeteoUnit.wmo_code, 2f),
                value(builder, Variable.cloud_cover, OpenMeteoUnit.percentage, 30f),
                value(builder, Variable.pressure_msl, OpenMeteoUnit.hectopascal, 1012.5f),
                value(builder, Variable.wind_speed, OpenMeteoUnit.kilometres_per_hour, 12.0f, altitude = 10),
                value(builder, Variable.wind_direction, OpenMeteoUnit.degree_direction, 220f, altitude = 10),
                value(builder, Variable.uv_index, OpenMeteoUnit.dimensionless, 4.0f),
                value(builder, Variable.visibility, OpenMeteoUnit.metre, 14000f),
            ),
        )
        val hourly = block(
            builder = builder,
            startEpoch = epoch("2026-01-02T12:00:00Z"),
            intervalSeconds = 3600,
            variables = listOf(
                series(builder, Variable.temperature, OpenMeteoUnit.celsius, 17f, 18f, altitude = 2),
                series(builder, Variable.weather_code, OpenMeteoUnit.wmo_code, 3f, 61f),
                series(builder, Variable.wind_speed, OpenMeteoUnit.kilometres_per_hour, 20f, 25f, altitude = 10),
                series(builder, Variable.relative_humidity, OpenMeteoUnit.percentage, 50f, 52f, altitude = 2),
                series(builder, Variable.is_day, OpenMeteoUnit.dimensionless_integer, 1f, 1f),
            ),
        )
        val daily = block(
            builder = builder,
            startEpoch = epoch("2026-01-02T00:00:00Z"),
            intervalSeconds = 86400,
            variables = listOf(
                series(builder, Variable.weather_code, OpenMeteoUnit.wmo_code, 3f),
                series(
                    builder,
                    Variable.temperature,
                    OpenMeteoUnit.celsius,
                    24f,
                    altitude = 2,
                    aggregation = Aggregation.maximum,
                ),
                series(
                    builder,
                    Variable.temperature,
                    OpenMeteoUnit.celsius,
                    5f,
                    altitude = 2,
                    aggregation = Aggregation.minimum,
                ),
                int64Series(
                    builder,
                    Variable.sunrise,
                    OpenMeteoUnit.unix_time,
                    epoch("2026-01-02T07:30:00Z"),
                ),
            ),
        )
        return response(
            builder = builder,
            utcOffsetSeconds = 0,
            timezone = timezoneOffset,
            timezoneAbbreviation = timezoneAbbreviationOffset,
            current = current,
            daily = daily,
            hourly = hourly,
        )
    }

    // Tables are built field by field. The SDK's positional create* helpers gain
    // a parameter whenever Open-Meteo adds a field to the schema, which broke
    // these fixtures on every SDK bump.
    private fun response(
        builder: FlatBufferBuilder,
        utcOffsetSeconds: Int,
        timezone: Int,
        timezoneAbbreviation: Int,
        current: Int = 0,
        daily: Int = 0,
        hourly: Int = 0,
    ): ByteArray {
        WeatherApiResponse.startWeatherApiResponse(builder)
        WeatherApiResponse.addLatitude(builder, 39.75f)
        WeatherApiResponse.addLongitude(builder, -104.98f)
        WeatherApiResponse.addElevation(builder, 1600f)
        WeatherApiResponse.addGenerationTimeMilliseconds(builder, 1.25f)
        WeatherApiResponse.addUtcOffsetSeconds(builder, utcOffsetSeconds)
        WeatherApiResponse.addTimezone(builder, timezone)
        WeatherApiResponse.addTimezoneAbbreviation(builder, timezoneAbbreviation)
        WeatherApiResponse.addCurrent(builder, current)
        WeatherApiResponse.addDaily(builder, daily)
        WeatherApiResponse.addHourly(builder, hourly)
        val root = WeatherApiResponse.endWeatherApiResponse(builder)
        WeatherApiResponse.finishSizePrefixedWeatherApiResponseBuffer(builder, root)
        return builder.sizedByteArray()
    }

    private fun block(
        builder: FlatBufferBuilder,
        startEpoch: Long,
        intervalSeconds: Int,
        variables: List<Int>,
    ): Int {
        val variablesOffset = VariablesWithTime.createVariablesVector(builder, variables.toIntArray())
        VariablesWithTime.startVariablesWithTime(builder)
        VariablesWithTime.addTime(builder, startEpoch)
        VariablesWithTime.addTimeEnd(builder, startEpoch + intervalSeconds.toLong() * variables.size)
        VariablesWithTime.addInterval(builder, intervalSeconds)
        VariablesWithTime.addVariables(builder, variablesOffset)
        return VariablesWithTime.endVariablesWithTime(builder)
    }

    private fun value(
        builder: FlatBufferBuilder,
        variable: Int,
        unit: Int,
        value: Float,
        altitude: Int = 0,
        aggregation: Int = 0,
    ): Int = variable(builder, variable, unit, value = value, altitude = altitude, aggregation = aggregation)

    private fun series(
        builder: FlatBufferBuilder,
        variable: Int,
        unit: Int,
        vararg values: Float,
        altitude: Int = 0,
        aggregation: Int = 0,
    ): Int {
        val valuesOffset = VariableWithValues.createValuesVector(builder, values)
        return variable(builder, variable, unit, values = valuesOffset, altitude = altitude, aggregation = aggregation)
    }

    private fun int64Series(
        builder: FlatBufferBuilder,
        variable: Int,
        unit: Int,
        vararg values: Long,
    ): Int {
        val valuesOffset = VariableWithValues.createValuesInt64Vector(builder, values)
        return variable(builder, variable, unit, valuesInt64 = valuesOffset)
    }

    private fun variable(
        builder: FlatBufferBuilder,
        variable: Int,
        unit: Int,
        value: Float = 0f,
        values: Int = 0,
        valuesInt64: Int = 0,
        altitude: Int = 0,
        aggregation: Int = 0,
    ): Int {
        VariableWithValues.startVariableWithValues(builder)
        VariableWithValues.addVariable(builder, variable)
        VariableWithValues.addUnit(builder, unit)
        VariableWithValues.addValue(builder, value)
        VariableWithValues.addValues(builder, values)
        VariableWithValues.addValuesInt64(builder, valuesInt64)
        VariableWithValues.addAltitude(builder, altitude.toShort())
        VariableWithValues.addAggregation(builder, aggregation)
        return VariableWithValues.endVariableWithValues(builder)
    }

    private fun epoch(value: String): Long = Instant.parse(value).epochSecond

    private fun resource(path: String): ByteArray =
        requireNotNull(javaClass.getResourceAsStream(path)) { "missing test resource $path" }.use { it.readBytes() }

    private fun <T : Any> MutableList<String>.compare(
        block: String,
        expected: T?,
        actual: T?,
        fields: Map<String, (T) -> Any?>,
    ) {
        if (expected == null || actual == null) {
            if (expected != actual) add("$block: JSON has ${describe(expected)}, FlatBuffers decoded ${describe(actual)}")
            return
        }
        fields.forEach { (name, read) -> difference("$block.$name", read(expected), read(actual))?.let(::add) }
    }

    private fun difference(path: String, expected: Any?, actual: Any?): String? = when {
        expected == null && actual == null -> null
        expected == null || actual == null -> mismatch(path, expected, actual)
        expected is List<*> && actual is List<*> ->
            if (expected.size != actual.size) {
                "$path: JSON has ${expected.size} values, FlatBuffers decoded ${actual.size}"
            } else {
                expected.indices.firstNotNullOfOrNull { difference("$path[$it]", expected[it], actual[it]) }
            }
        expected is Number && actual is Number ->
            mismatch(path, expected, actual).takeIf { abs(expected.toDouble() - actual.toDouble()) > JSON_ROUNDING }
        else -> mismatch(path, expected, actual).takeIf { expected != actual }
    }

    private fun mismatch(path: String, expected: Any?, actual: Any?): String =
        "$path: JSON has ${describe(expected)}, FlatBuffers decoded ${describe(actual)}"

    private fun describe(value: Any?): String =
        if (value is List<*>) "${value.size} values starting ${value.take(3)}" else value.toString()

    private companion object {
        // JSON rounds most readings to one decimal; FlatBuffers carries the raw float.
        const val JSON_ROUNDING = 0.051

        // generationtime_ms is left out: it's the server's timing of each request.
        val RESPONSE_FIELDS: Map<String, (OpenMeteoResponse) -> Any?> = mapOf(
            "latitude" to { it.latitude },
            "longitude" to { it.longitude },
            "elevation" to { it.elevation },
            "utcOffsetSeconds" to { it.utcOffsetSeconds },
            "timezone" to { it.timezone },
            "timezoneAbbreviation" to { it.timezoneAbbreviation },
        )

        val CURRENT_FIELDS: Map<String, (CurrentWeather) -> Any?> = mapOf(
            "time" to { it.time },
            "interval" to { it.interval },
            "temperature" to { it.temperature },
            "humidity" to { it.humidity },
            "apparentTemperature" to { it.apparentTemperature },
            "isDay" to { it.isDay },
            "precipitation" to { it.precipitation },
            "weatherCode" to { it.weatherCode },
            "cloudCover" to { it.cloudCover },
            "pressureMsl" to { it.pressureMsl },
            "surfacePressure" to { it.surfacePressure },
            "windSpeed" to { it.windSpeed },
            "windDirection" to { it.windDirection },
            "windGusts" to { it.windGusts },
            "uvIndex" to { it.uvIndex },
            "visibility" to { it.visibility },
            "dewPoint" to { it.dewPoint },
            "snowfall" to { it.snowfall },
            "snowDepth" to { it.snowDepth },
            "cape" to { it.cape },
        )

        val HOURLY_FIELDS: Map<String, (HourlyWeather) -> Any?> = mapOf(
            "time" to { it.time },
            "temperature" to { it.temperature },
            "humidity" to { it.humidity },
            "apparentTemperature" to { it.apparentTemperature },
            "precipitationProbability" to { it.precipitationProbability },
            "precipitation" to { it.precipitation },
            "weatherCode" to { it.weatherCode },
            "cloudCover" to { it.cloudCover },
            "visibility" to { it.visibility },
            "windSpeed" to { it.windSpeed },
            "windDirection" to { it.windDirection },
            "uvIndex" to { it.uvIndex },
            "isDay" to { it.isDay },
            "snowfall" to { it.snowfall },
            "snowDepth" to { it.snowDepth },
            "windGusts" to { it.windGusts },
            "sunshineDuration" to { it.sunshineDuration },
            "cape" to { it.cape },
            "surfacePressure" to { it.surfacePressure },
            "shortwaveRadiation" to { it.shortwaveRadiation },
            "directNormalIrradiance" to { it.directNormalIrradiance },
        )

        val DAILY_FIELDS: Map<String, (DailyWeather) -> Any?> = mapOf(
            "time" to { it.time },
            "weatherCode" to { it.weatherCode },
            "temperatureMax" to { it.temperatureMax },
            "temperatureMin" to { it.temperatureMin },
            "apparentTemperatureMax" to { it.apparentTemperatureMax },
            "apparentTemperatureMin" to { it.apparentTemperatureMin },
            "sunrise" to { it.sunrise },
            "sunset" to { it.sunset },
            "uvIndexMax" to { it.uvIndexMax },
            "precipitationSum" to { it.precipitationSum },
            "precipitationProbabilityMax" to { it.precipitationProbabilityMax },
            "windSpeedMax" to { it.windSpeedMax },
            "windDirectionDominant" to { it.windDirectionDominant },
            "precipitationHours" to { it.precipitationHours },
            "snowfallSum" to { it.snowfallSum },
            "sunshineDuration" to { it.sunshineDuration },
            "windGustsMax" to { it.windGustsMax },
        )
    }
}
