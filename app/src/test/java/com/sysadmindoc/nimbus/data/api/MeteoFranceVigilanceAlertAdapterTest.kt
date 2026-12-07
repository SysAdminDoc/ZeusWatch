package com.sysadmindoc.nimbus.data.api

import com.sysadmindoc.nimbus.data.model.AlertSeverity
import com.sysadmindoc.nimbus.data.model.AlertUrgency
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant
import java.util.Locale

class MeteoFranceVigilanceAlertAdapterTest {

    private val api = mockk<MeteoFranceVigilanceApi>()
    private var now: Instant = Instant.parse("2026-12-07T15:10:00Z")
    private var locale: Locale = Locale.US
    private val adapter = MeteoFranceVigilanceAlertAdapter(
        api = api,
        departments = FranceDepartmentIndex { Files.newInputStream(packagedOutlines()) },
        ioDispatcher = Dispatchers.Unconfined,
        clock = { now },
        locale = { locale },
    )

    // ── The bulletin Meteo-France issued on 2026-12-07 at 15:00 UTC ──

    @Test
    fun `the live bulletin gives Poitiers its yellow extreme cold`() = runTest {
        serveLiveBulletin()

        val alert = adapter.getAlerts(POITIERS.first, POITIERS.second).getOrThrow().single()

        val ends = Instant.parse("2026-12-08T11:00:00Z")
        assertEquals("vigilance_86_7_2_${ends.epochSecond}", alert.id)
        assertEquals("Extreme cold", alert.event)
        assertEquals("Yellow vigilance for extreme cold", alert.headline)
        assertEquals(
            "Météo-France has placed Vienne (86) on yellow vigilance for extreme cold. " +
                "Weather that is usual for the region can still be dangerous in places.",
            alert.description,
        )
        assertEquals(
            "Take care if you are outdoors or travelling, and keep up with the forecast.",
            alert.instruction,
        )
        assertEquals(AlertSeverity.MODERATE, alert.severity)
        // It starts at 23:00 UTC, almost eight hours after the clock in this test.
        assertEquals(AlertUrgency.EXPECTED, alert.urgency)
        assertEquals("Météo-France", alert.senderName)
        assertEquals("Vienne (86)", alert.areaDescription)
        assertEquals("2026-12-07T23:00:00Z", alert.effective)
        assertEquals("2026-12-08T11:00:00Z", alert.expires)
        assertEquals(true, alert.coversRequestedLocation)
        // The afternoon bulletin, not the morning one listed above it.
        coVerify(exactly = 1) { api.getMap("2026/12/07/150004") }
        coVerify(exactly = 0) { api.getMap("2026/12/07/050016") }
    }

    @Test
    fun `the live bulletin has nothing for a department left green`() = runTest {
        serveLiveBulletin()

        val alerts = adapter.getAlerts(PARIS.first, PARIS.second).getOrThrow()

        assertTrue("Paris was green: $alerts", alerts.isEmpty())
    }

    @Test
    fun `a French device reads it in French`() = runTest {
        serveLiveBulletin()
        locale = Locale.FRANCE

        val alert = adapter.getAlerts(POITIERS.first, POITIERS.second).getOrThrow().single()

        assertEquals("Grand froid", alert.event)
        assertEquals("Vigilance jaune grand froid", alert.headline)
        assertEquals(
            "Département Vienne (86) placé en vigilance jaune grand froid par Météo-France. " +
                "Des phénomènes habituels dans la région peuvent être localement dangereux.",
            alert.description,
        )
    }

    @Test
    fun `an episode under way is immediate, and one that has ended is gone`() = runTest {
        // Past midnight UTC the day's folder is still empty, so the newest
        // bulletin is the one from the day before.
        coEvery { api.getDayListing("2026/12/08") } answers { EMPTY_DAY.htmlBody() }
        serveLiveBulletin()

        now = Instant.parse("2026-12-08T03:00:00Z")
        val during = adapter.getAlerts(POITIERS.first, POITIERS.second).getOrThrow().single()
        assertEquals(AlertUrgency.IMMEDIATE, during.urgency)
        coVerify(exactly = 1) { api.getDayListing("2026/12/08") }
        coVerify(exactly = 1) { api.getDayListing("2026/12/07") }

        now = Instant.parse("2026-12-08T11:00:00Z")
        val after = adapter.getAlerts(POITIERS.first, POITIERS.second).getOrThrow()
        assertTrue("the cold spell ended at 11:00: $after", after.isEmpty())
    }

    // ── Bulletins made for the test ──

    @Test
    fun `steps that follow one another across today and tomorrow are one alert at its highest colour`() = runTest {
        serve(
            "2026/12/07/150004",
            map(
                today = listOf(
                    domain(
                        "75", "5",
                        step("2026-12-07T15:00:00Z", "2026-12-07T20:00:00Z", GREEN),
                        step("2026-12-07T20:00:00Z", "2026-12-07T23:00:00Z", YELLOW),
                    ),
                ),
                tomorrow = listOf(
                    domain(
                        "75", "5",
                        step("2026-12-07T23:00:00Z", "2026-12-08T06:00:00Z", ORANGE),
                        step("2026-12-08T06:00:00Z", "2026-12-08T23:00:00Z", GREEN),
                    ),
                ),
            ),
        )

        val alert = adapter.getAlerts(PARIS.first, PARIS.second).getOrThrow().single()

        assertEquals("Orange vigilance for snow and ice", alert.headline)
        assertEquals(AlertSeverity.SEVERE, alert.severity)
        assertEquals("2026-12-07T20:00:00Z", alert.effective)
        assertEquals("2026-12-08T06:00:00Z", alert.expires)
        assertEquals(
            "Be very careful. Keep up with the forecast and follow the advice of the authorities.",
            alert.instruction,
        )
    }

    @Test
    fun `a green stretch in between makes two alerts, the worse one first`() = runTest {
        serve(
            "2026/12/07/150004",
            map(
                today = listOf(
                    domain(
                        "75", "1",
                        step("2026-12-07T15:00:00Z", "2026-12-07T18:00:00Z", YELLOW),
                        step("2026-12-07T18:00:00Z", "2026-12-07T23:00:00Z", GREEN),
                    ),
                ),
                tomorrow = listOf(
                    domain("75", "1", step("2026-12-07T23:00:00Z", "2026-12-08T23:00:00Z", ORANGE)),
                ),
            ),
        )

        val alerts = adapter.getAlerts(PARIS.first, PARIS.second).getOrThrow()

        assertEquals(
            listOf("Orange vigilance for violent wind", "Yellow vigilance for violent wind"),
            alerts.map { it.headline },
        )
        assertEquals(listOf(AlertUrgency.EXPECTED, AlertUrgency.IMMEDIATE), alerts.map { it.urgency })
        assertEquals(2, alerts.map { it.id }.distinct().size)
    }

    @Test
    fun `a bulletin that only moves the start keeps the id, one that extends the end changes it`() = runTest {
        serve(
            "2026/12/07/050016",
            map(
                today = listOf(domain("75", "6", step("2026-12-07T05:00:00Z", "2026-12-07T23:00:00Z", ORANGE))),
                tomorrow = listOf(domain("75", "6", step("2026-12-07T23:00:00Z", "2026-12-08T23:00:00Z", GREEN))),
            ),
        )
        now = Instant.parse("2026-12-07T05:30:00Z")
        val morning = adapter.getAlerts(PARIS.first, PARIS.second).getOrThrow().single()

        // The afternoon bulletin starts at its own issue time and ends the same.
        serve(
            "2026/12/07/150004",
            map(
                today = listOf(domain("75", "6", step("2026-12-07T15:00:00Z", "2026-12-07T23:00:00Z", ORANGE))),
                tomorrow = listOf(domain("75", "6", step("2026-12-07T23:00:00Z", "2026-12-08T23:00:00Z", GREEN))),
            ),
            earlier = listOf("050016"),
        )
        now = Instant.parse("2026-12-07T15:10:00Z")
        val afternoon = adapter.getAlerts(PARIS.first, PARIS.second).getOrThrow().single()
        assertEquals(morning.id, afternoon.id)

        serve(
            "2026/12/07/180000",
            map(
                today = listOf(domain("75", "6", step("2026-12-07T18:00:00Z", "2026-12-07T23:00:00Z", ORANGE))),
                tomorrow = listOf(domain("75", "6", step("2026-12-07T23:00:00Z", "2026-12-08T23:00:00Z", ORANGE))),
            ),
            earlier = listOf("050016", "150004"),
        )
        now = Instant.parse("2026-12-07T18:10:00Z")
        val evening = adapter.getAlerts(PARIS.first, PARIS.second).getOrThrow().single()
        assertTrue("a longer heat wave is news", evening.id != morning.id)
        assertEquals("2026-12-08T23:00:00Z", evening.expires)
    }

    @Test
    fun `red on the shoreline names the coast`() = runTest {
        serve(
            "2026/12/07/150004",
            map(
                today = listOf(
                    domain("29", "1", step("2026-12-07T15:00:00Z", "2026-12-07T23:00:00Z", GREEN)),
                    domain("2910", "9", step("2026-12-07T15:00:00Z", "2026-12-07T23:00:00Z", RED)),
                    domain("5610", "9", step("2026-12-07T15:00:00Z", "2026-12-07T23:00:00Z", RED)),
                ),
                tomorrow = emptyList(),
            ),
        )

        val alert = adapter.getAlerts(BREST.first, BREST.second).getOrThrow().single()

        assertEquals("Waves and coastal flooding", alert.event)
        assertEquals("Red vigilance for waves and coastal flooding", alert.headline)
        assertEquals(AlertSeverity.EXTREME, alert.severity)
        assertEquals("Finistère (29) coast", alert.areaDescription)
        assertTrue(alert.id, alert.id.startsWith("vigilance_2910_9_4_"))
        assertTrue(
            alert.description,
            alert.description.startsWith("Météo-France has placed the coast of Finistère (29) on red vigilance"),
        )
    }

    // ── Reading the archive ──

    @Test
    fun `the index is read again after five minutes and the map only for a new bulletin`() = runTest {
        serveLiveBulletin()

        adapter.getAlerts(POITIERS.first, POITIERS.second).getOrThrow()
        now = now.plus(Duration.ofMinutes(4))
        adapter.getAlerts(PARIS.first, PARIS.second).getOrThrow()
        coVerify(exactly = 1) { api.getDayListing("2026/12/07") }
        coVerify(exactly = 1) { api.getMap(any()) }

        now = now.plus(Duration.ofMinutes(2))
        adapter.getAlerts(POITIERS.first, POITIERS.second).getOrThrow()
        coVerify(exactly = 2) { api.getDayListing("2026/12/07") }
        coVerify(exactly = 1) { api.getMap(any()) }

        serve(
            "2026/12/07/152000",
            map(today = emptyList(), tomorrow = emptyList()),
            earlier = listOf("050016", "150004"),
        )
        now = now.plus(Duration.ofMinutes(6))
        val alerts = adapter.getAlerts(POITIERS.first, POITIERS.second).getOrThrow()
        assertTrue("the new bulletin is all green: $alerts", alerts.isEmpty())
        coVerify(exactly = 1) { api.getMap("2026/12/07/152000") }
    }

    @Test
    fun `a folder listed before its files answers from the bulletin before it, then looks again`() = runTest {
        serveLiveBulletin()
        coEvery { api.getDayListing("2026/12/07") } answers { dayListing("2026/12/07", "050016", "150004", "150930") }
        coEvery { api.getMap("2026/12/07/150930") } throws httpException(404)

        val alerts = adapter.getAlerts(POITIERS.first, POITIERS.second).getOrThrow()
        assertEquals("Yellow vigilance for extreme cold", alerts.single().headline)

        // Half a minute later the files are there.
        coEvery { api.getMap("2026/12/07/150930") } returns map(today = emptyList(), tomorrow = emptyList())
        now = now.plus(Duration.ofSeconds(30))
        val next = adapter.getAlerts(POITIERS.first, POITIERS.second).getOrThrow()

        assertTrue("the newer bulletin is all green: $next", next.isEmpty())
        coVerify(exactly = 2) { api.getDayListing("2026/12/07") }
        coVerify(exactly = 1) { api.getMap("2026/12/07/150004") }
    }

    @Test
    fun `the day's first bulletin listed before its files answers from yesterday's last one`() = runTest {
        now = Instant.parse("2026-12-08T05:00:20Z")
        coEvery { api.getDayListing("2026/12/08") } answers { dayListing("2026/12/08", "050012") }
        coEvery { api.getMap("2026/12/08/050012") } throws httpException(404)
        serveLiveBulletin()

        val alert = adapter.getAlerts(POITIERS.first, POITIERS.second).getOrThrow().single()

        assertEquals("Yellow vigilance for extreme cold", alert.headline)
        assertEquals(AlertUrgency.IMMEDIATE, alert.urgency)
        coVerify(exactly = 1) { api.getMap("2026/12/07/150004") }
    }

    @Test
    fun `nothing is fetched for a place outside France`() = runTest {
        val alerts = adapter.getAlerts(40.7128, -74.0060).getOrThrow()

        assertTrue(alerts.isEmpty())
        coVerify(exactly = 0) { api.getDayListing(any()) }
        coVerify(exactly = 0) { api.getMap(any()) }
    }

    @Test
    fun `two days without a bulletin is a failure, not an all-clear`() = runTest {
        coEvery { api.getDayListing(any()) } answers { EMPTY_DAY.htmlBody() }

        val result = adapter.getAlerts(POITIERS.first, POITIERS.second)

        assertTrue(result.isFailure)
        coVerify(exactly = 1) { api.getDayListing("2026/12/07") }
        coVerify(exactly = 1) { api.getDayListing("2026/12/06") }
    }

    @Test
    fun `an archive that cannot be reached is a failure`() = runTest {
        coEvery { api.getDayListing(any()) } throws IOException("timeout")

        assertTrue(adapter.getAlerts(POITIERS.first, POITIERS.second).isFailure)
    }

    @Test
    fun `a map that answers with a server error is a failure`() = runTest {
        coEvery { api.getDayListing("2026/12/07") } answers { dayListing("2026/12/07", "150004") }
        coEvery { api.getMap(any()) } throws httpException(503)

        assertTrue(adapter.getAlerts(POITIERS.first, POITIERS.second).isFailure)
    }

    // ── Helpers ──

    private fun serveLiveBulletin() {
        val listing = resource("/vigilance_day_listing_live.html")
        val live = PRODUCTION_JSON.decodeFromString<VigilanceMap>(resource("/vigilance_carte_live.json"))
        coEvery { api.getDayListing("2026/12/07") } answers { listing.htmlBody() }
        coEvery { api.getMap("2026/12/07/150004") } returns live
    }

    /** Lists [folder] as the day's newest bulletin, after any [earlier] ones, and serves [map] from it. */
    private fun serve(folder: String, map: VigilanceMap, earlier: List<String> = emptyList()) {
        val day = folder.substringBeforeLast('/')
        val issued = (earlier + folder.substringAfterLast('/')).toTypedArray()
        coEvery { api.getDayListing(day) } answers { dayListing(day, *issued) }
        coEvery { api.getMap(folder) } returns map
    }

    private fun map(today: List<VigilanceDomain>, tomorrow: List<VigilanceDomain>) = VigilanceMap(
        VigilanceProduct(
            periods = listOf(
                VigilancePeriod(VigilanceTimelaps(today)),
                VigilancePeriod(VigilanceTimelaps(tomorrow)),
            ),
        ),
    )

    private fun domain(id: String, phenomenon: String, vararg steps: VigilanceStep) =
        VigilanceDomain(id, listOf(VigilancePhenomenon(phenomenon, steps.toList())))

    private fun step(begin: String, end: String, color: Int) = VigilanceStep(begin, end, color)

    /** The archive's index page for a day, in the shape of the captured one. */
    private fun dayListing(day: String, vararg issued: String): ResponseBody = buildString {
        append("<html><body><h1>Index of /data/vigilance/metropole/$day/</h1><table>")
        append("<tr><td><a href=\"../\">..</a></td></tr>")
        issued.forEach { time ->
            append("<tr><td><a href=\"/meteofrance/data/vigilance/metropole/$day/$time/\">$time/</a></td></tr>")
        }
        append("</table></body></html>")
    }.htmlBody()

    private fun String.htmlBody(): ResponseBody = toResponseBody("text/html".toMediaType())

    private fun httpException(code: Int): HttpException =
        HttpException(Response.error<Any>(code, "".toResponseBody("text/plain".toMediaType())))

    private fun resource(path: String): String =
        requireNotNull(javaClass.getResourceAsStream(path)) { "missing test resource $path" }
            .use { it.readBytes().toString(Charsets.UTF_8) }

    private fun packagedOutlines(): Path {
        var candidate = Path.of(System.getProperty("user.dir")).toAbsolutePath()
        while (!Files.isDirectory(candidate.resolve("app/src/main"))) {
            candidate = candidate.parent ?: error("Could not locate repository root")
        }
        return candidate.resolve("app/src/main/assets/france_departments.json")
    }

    private companion object {
        val POITIERS = 46.5802 to 0.3404
        val PARIS = 48.8566 to 2.3522
        val BREST = 48.3904 to -4.4861

        const val GREEN = 1
        const val YELLOW = 2
        const val ORANGE = 3
        const val RED = 4

        /** What the archive answers for a day with no bulletin yet. */
        const val EMPTY_DAY = "<html><head><title>No Files Available for Listing</title></head>" +
            "<body><h1>No Files Available for Listing</h1></body></html>"

        /** The settings the app's Retrofit converter decodes with. */
        val PRODUCTION_JSON = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
        }
    }
}
