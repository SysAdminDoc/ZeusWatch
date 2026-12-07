package com.sysadmindoc.nimbus.data.api

import com.sysadmindoc.nimbus.data.model.AlertSeverity
import com.sysadmindoc.nimbus.data.model.AlertUrgency
import com.sysadmindoc.nimbus.data.model.WeatherAlert
import com.sysadmindoc.nimbus.data.util.SourceLocaleText
import com.sysadmindoc.nimbus.di.IoDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import okhttp3.ResponseBody
import retrofit2.HttpException
import retrofit2.http.GET
import retrofit2.http.Path
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Meteo-France's Vigilance bulletins for mainland France and Corsica, read
 * from the keyless archive on data.gouv.fr (Licence Ouverte 2.0).
 *
 * Dataset: https://www.data.gouv.fr/datasets/vigilance-meteorologique
 *
 * Each UTC day is a folder holding one sub-folder per bulletin, named by its
 * issue time. There are normally two a day, about 05:00 and 15:00 UTC, with
 * extra ones when the situation changes.
 */
interface MeteoFranceVigilanceApi {

    /** The day's HTML index. [day] is `yyyy/MM/dd` in UTC. */
    @GET("{day}/")
    suspend fun getDayListing(@Path(value = "day", encoded = true) day: String): ResponseBody

    /** The map bulletin of one folder. [bulletin] is `yyyy/MM/dd/HHmmss`. */
    @GET("{bulletin}/CDP_CARTE_EXTERNE.json")
    suspend fun getMap(@Path(value = "bulletin", encoded = true) bulletin: String): VigilanceMap

    companion object {
        const val BASE_URL = "https://files.data.gouv.fr/meteofrance/data/vigilance/metropole/"
    }
}

@Serializable
data class VigilanceMap(
    val product: VigilanceProduct? = null,
)

@Serializable
data class VigilanceProduct(
    /** Today from the issue time, then tomorrow. Both end at 23:00 UTC. */
    val periods: List<VigilancePeriod> = emptyList(),
)

@Serializable
data class VigilancePeriod(
    val timelaps: VigilanceTimelaps? = null,
)

@Serializable
data class VigilanceTimelaps(
    @SerialName("domain_ids") val domains: List<VigilanceDomain> = emptyList(),
)

/**
 * A department by its code ("86", "2A"), or its shoreline as the code plus
 * "10" ("2910"). The national summary is the domain "FRA".
 */
@Serializable
data class VigilanceDomain(
    @SerialName("domain_id") val id: String = "",
    @SerialName("phenomenon_items") val phenomena: List<VigilancePhenomenon> = emptyList(),
)

@Serializable
data class VigilancePhenomenon(
    @SerialName("phenomenon_id") val id: String = "",
    @SerialName("timelaps_items") val steps: List<VigilanceStep> = emptyList(),
)

/** One stretch of time at one colour: 1 green, 2 yellow, 3 orange, 4 red. */
@Serializable
data class VigilanceStep(
    @SerialName("begin_time") val begin: String? = null,
    @SerialName("end_time") val end: String? = null,
    @SerialName("color_id") val color: Int = VIGILANCE_GREEN,
)

@Singleton
class MeteoFranceVigilanceAlertAdapter internal constructor(
    private val api: MeteoFranceVigilanceApi,
    private val departments: FranceDepartmentIndex,
    private val ioDispatcher: CoroutineDispatcher,
    private val clock: () -> Instant,
    private val locale: () -> Locale,
) {
    @Inject
    constructor(
        api: MeteoFranceVigilanceApi,
        departments: FranceDepartmentIndex,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(api, departments, ioDispatcher, Instant::now, Locale::getDefault)

    private val bulletinLock = Mutex()
    private var latest: LoadedBulletin? = null

    suspend fun getAlerts(
        latitude: Double,
        longitude: Double,
    ): Result<List<WeatherAlert>> {
        return try {
            val department = withContext(ioDispatcher) { departments.departmentAt(latitude, longitude) }
                ?: return Result.success(emptyList())
            val now = clock()
            val french = SourceLocaleText.preferredLanguage(setOf("fr", "en"), locale = locale()) == "fr"
            Result.success(latestBulletin(now).alertsFor(department, now, french))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * The newest bulletin, kept between calls. The day's index is read again
     * once [LISTING_MAX_AGE] has passed, and the map only when a newer folder
     * has appeared.
     */
    private suspend fun latestBulletin(now: Instant): VigilanceMap = bulletinLock.withLock {
        latest?.takeIf { it.isFresh(now) }?.let { return@withLock it.map }

        val today = now.atOffset(ZoneOffset.UTC).toLocalDate()
        var folders = bulletinFolders(today)
        val listedToday = folders.isNotEmpty()
        // Before the morning bulletin the day's folder is still empty.
        if (!listedToday) folders = bulletinFolders(today.minusDays(1))
        val newest = folders.firstOrNull()
            ?: throw IOException("No Vigilance bulletin is listed for $today or the day before")

        try {
            bulletin(newest, checkedAt = now)
        } catch (e: HttpException) {
            if (e.code() != HTTP_NOT_FOUND) throw e
            // A folder is listed a few seconds before its files arrive. Read
            // the bulletin before it and look again on the next call.
            val earlier = folders.getOrNull(1)
                ?: (if (listedToday) bulletinFolders(today.minusDays(1)).firstOrNull() else null)
                ?: throw e
            bulletin(earlier, checkedAt = Instant.EPOCH)
        }
    }

    private suspend fun bulletin(folder: String, checkedAt: Instant): VigilanceMap {
        val map = latest?.takeIf { it.folder == folder }?.map ?: api.getMap(folder)
        latest = LoadedBulletin(folder, map, checkedAt)
        return map
    }

    /** The day's bulletin folders, newest first. Empty when none is out yet. */
    private suspend fun bulletinFolders(day: LocalDate): List<String> {
        val dayPath = DAY_PATH.format(day)
        val index = api.getDayListing(dayPath).use { it.string() }
        return BULLETIN_FOLDER.findAll(index)
            .map { "$dayPath/${it.groupValues[1]}" }
            .distinct()
            .sortedDescending()
            .toList()
    }

    private data class LoadedBulletin(
        val folder: String,
        val map: VigilanceMap,
        val checkedAt: Instant,
    ) {
        fun isFresh(now: Instant): Boolean {
            val age = Duration.between(checkedAt, now)
            return !age.isNegative && age < LISTING_MAX_AGE
        }
    }

    private companion object {
        val LISTING_MAX_AGE: Duration = Duration.ofMinutes(5)
        val DAY_PATH: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.ROOT)

        /** A bulletin folder link in the day's index: six digits of issue time. */
        val BULLETIN_FOLDER = Regex("/(\\d{6})/\"")
        const val HTTP_NOT_FOUND = 404
    }
}

private const val VIGILANCE_GREEN = 1
private const val VIGILANCE_YELLOW = 2
private const val VIGILANCE_ORANGE = 3
private const val VIGILANCE_RED = 4

/** The shoreline of a department is rated under its code followed by this. */
private const val VIGILANCE_COAST_SUFFIX = "10"
private val VIGILANCE_IMMINENT: Duration = Duration.ofMinutes(30)

/** A stretch of one phenomenon above green, joined across steps and periods. */
private data class VigilanceEpisode(
    val begin: Instant,
    val end: Instant,
    val color: Int,
)

private fun VigilanceMap.alertsFor(
    department: FranceDepartment,
    now: Instant,
    french: Boolean,
): List<WeatherAlert> {
    val coast = department.code + VIGILANCE_COAST_SUFFIX
    val periods = product?.periods.orEmpty()
    return listOf(department.code, coast).flatMap { domainId ->
        val onCoast = domainId == coast
        periods
            .flatMap { it.timelaps?.domains.orEmpty() }
            .filter { it.id == domainId }
            .flatMap { it.phenomena }
            .groupBy({ it.id }, { it.steps })
            .flatMap { (phenomenonId, steps) ->
                steps.flatten().toEpisodes()
                    .filter { it.end.isAfter(now) }
                    .map { it.toWeatherAlert(department, domainId, phenomenonId, onCoast, now, french) }
            }
    }.sortedWith(compareByDescending<WeatherAlert> { it.severity.vigilanceRank() }.thenBy { it.effective })
}

/**
 * Joins the steps above green that follow one another, so a cold spell that
 * runs from tonight into tomorrow is one alert instead of one per period.
 */
private fun List<VigilanceStep>.toEpisodes(): List<VigilanceEpisode> {
    val episodes = mutableListOf<VigilanceEpisode>()
    val timed = mapNotNull { step ->
        val begin = step.begin.toVigilanceInstant() ?: return@mapNotNull null
        val end = step.end.toVigilanceInstant() ?: return@mapNotNull null
        VigilanceEpisode(begin, end, step.color)
    }
    for (step in timed.sortedBy { it.begin }) {
        if (step.color < VIGILANCE_YELLOW || !step.end.isAfter(step.begin)) continue
        val last = episodes.lastOrNull()
        if (last != null && !step.begin.isAfter(last.end)) {
            episodes[episodes.lastIndex] = last.copy(
                end = maxOf(last.end, step.end),
                color = maxOf(last.color, step.color),
            )
        } else {
            episodes += step
        }
    }
    return episodes
}

private fun VigilanceEpisode.toWeatherAlert(
    department: FranceDepartment,
    domainId: String,
    phenomenonId: String,
    onCoast: Boolean,
    now: Instant,
    french: Boolean,
): WeatherAlert {
    val place = "${department.name} (${department.code})"
    val phenomenon = vigilancePhenomenon(phenomenonId, french)
    val level = vigilanceColorName(color, french)
    return WeatherAlert(
        // The end of the episode is part of the id: a later bulletin that
        // leaves it alone is the same alert, one that extends it is news.
        id = "vigilance_${domainId}_${phenomenonId}_${color}_${end.epochSecond}",
        event = phenomenon.capitalized(),
        headline = if (french) {
            "Vigilance $level $phenomenon"
        } else {
            "${level.capitalized()} vigilance for $phenomenon"
        },
        description = vigilanceDescription(place, onCoast, level, phenomenon, color, french),
        instruction = vigilanceInstruction(color, french),
        severity = color.toVigilanceSeverity(),
        urgency = if (begin.isAfter(now.plus(VIGILANCE_IMMINENT))) AlertUrgency.EXPECTED else AlertUrgency.IMMEDIATE,
        certainty = "Likely",
        senderName = "Météo-France",
        areaDescription = when {
            !onCoast -> place
            french -> "$place, littoral"
            else -> "$place coast"
        },
        effective = begin.toString(),
        expires = end.toString(),
        response = null,
        coversRequestedLocation = true,
    )
}

private fun String.capitalized(): String = replaceFirstChar { it.titlecase(Locale.ROOT) }

private fun String?.toVigilanceInstant(): Instant? {
    val value = this?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return runCatching { Instant.parse(value) }
        .recoverCatching { OffsetDateTime.parse(value).toInstant() }
        .getOrNull()
}

/** Same scale MeteoAlarm uses for the awareness colours. */
private fun Int.toVigilanceSeverity(): AlertSeverity = when (this) {
    VIGILANCE_YELLOW -> AlertSeverity.MODERATE
    VIGILANCE_ORANGE -> AlertSeverity.SEVERE
    VIGILANCE_RED -> AlertSeverity.EXTREME
    else -> AlertSeverity.UNKNOWN
}

private fun AlertSeverity.vigilanceRank(): Int = when (this) {
    AlertSeverity.EXTREME -> 3
    AlertSeverity.SEVERE -> 2
    AlertSeverity.MODERATE -> 1
    else -> 0
}

private fun vigilanceColorName(color: Int, french: Boolean): String = when (color) {
    VIGILANCE_YELLOW -> if (french) "jaune" else "yellow"
    VIGILANCE_ORANGE -> "orange"
    else -> if (french) "rouge" else "red"
}

/** Meteo-France's nine phenomena, lower case so they read inside a sentence. */
private fun vigilancePhenomenon(id: String, french: Boolean): String = when (id) {
    "1" -> if (french) "vent violent" else "violent wind"
    "2" -> if (french) "pluie-inondation" else "rain and flooding"
    "3" -> if (french) "orages" else "thunderstorms"
    "4" -> if (french) "crues" else "river flooding"
    "5" -> if (french) "neige-verglas" else "snow and ice"
    "6" -> if (french) "canicule" else "heat wave"
    "7" -> if (french) "grand froid" else "extreme cold"
    "8" -> "avalanches"
    "9" -> if (french) "vagues-submersion" else "waves and coastal flooding"
    else -> if (french) "phénomène dangereux" else "hazardous weather"
}

private fun vigilanceDescription(
    place: String,
    onCoast: Boolean,
    level: String,
    phenomenon: String,
    color: Int,
    french: Boolean,
): String {
    val placed = when {
        french && onCoast -> "Littoral du département $place placé en vigilance $level $phenomenon par Météo-France."
        french -> "Département $place placé en vigilance $level $phenomenon par Météo-France."
        onCoast -> "Météo-France has placed the coast of $place on $level vigilance for $phenomenon."
        else -> "Météo-France has placed $place on $level vigilance for $phenomenon."
    }
    val meaning = when (color) {
        VIGILANCE_YELLOW ->
            if (french) {
                "Des phénomènes habituels dans la région peuvent être localement dangereux."
            } else {
                "Weather that is usual for the region can still be dangerous in places."
            }
        VIGILANCE_ORANGE ->
            if (french) "Des phénomènes dangereux sont prévus." else "Dangerous weather is expected."
        else ->
            if (french) {
                "Des phénomènes dangereux d'intensité exceptionnelle sont prévus."
            } else {
                "Dangerous weather of exceptional intensity is expected."
            }
    }
    return "$placed $meaning"
}

private fun vigilanceInstruction(color: Int, french: Boolean): String = when (color) {
    VIGILANCE_YELLOW ->
        if (french) {
            "Soyez attentif si vous pratiquez des activités sensibles au risque météorologique, " +
                "et tenez-vous au courant de l'évolution de la situation."
        } else {
            "Take care if you are outdoors or travelling, and keep up with the forecast."
        }
    VIGILANCE_ORANGE ->
        if (french) {
            "Soyez très vigilant. Tenez-vous au courant de l'évolution de la situation " +
                "et suivez les conseils de sécurité des pouvoirs publics."
        } else {
            "Be very careful. Keep up with the forecast and follow the advice of the authorities."
        }
    else ->
        if (french) {
            "Une vigilance absolue s'impose. Tenez-vous régulièrement au courant de l'évolution " +
                "de la situation et respectez les consignes de sécurité des pouvoirs publics."
        } else {
            "Absolute vigilance is required. Keep up with the forecast and follow the safety " +
                "instructions from the authorities."
        }
}
