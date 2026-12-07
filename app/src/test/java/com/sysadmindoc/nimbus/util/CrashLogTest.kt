package com.sysadmindoc.nimbus.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CrashLogTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun dir() = File(temp.root, CrashLog.DIR_NAME)

    @Test
    fun `a crash is saved and then handed to the previous handler`() {
        var handedOn: Throwable? = null
        val previous = Thread.UncaughtExceptionHandler { _, throwable -> handedOn = throwable }
        val crash = IllegalStateException("radar tile was null")
        val handler = CrashLog.handler(dir(), previous, { "App: 1.31.0 (116), standard release\n" }, { 1_765_000_000_000L })

        handler.uncaughtException(Thread.currentThread(), crash)

        assertSame(crash, handedOn)
        val summary = CrashLog.summary(dir())
        assertEquals(CrashLog.Summary(count = 1, latestEpochMs = 1_765_000_000_000L), summary)
        val text = CrashLog.readAll(dir())
        assertTrue(text.startsWith("ZeusWatch crash log\n"))
        assertTrue(text.contains("App: 1.31.0 (116), standard release"))
        assertTrue(text.contains("java.lang.IllegalStateException: radar tile was null"))
        assertTrue(text.contains("at com.sysadmindoc.nimbus.util.CrashLogTest"))
    }

    @Test
    fun `the previous handler still runs when the log can't be written`() {
        var handedOn = false
        val blocked = temp.newFile("not-a-directory")
        val handler = CrashLog.handler(blocked, { _, _ -> handedOn = true }, { "" })

        handler.uncaughtException(Thread.currentThread(), RuntimeException("boom"))

        assertTrue(handedOn)
    }

    @Test
    fun `only the newest five crashes are kept, newest first`() {
        (1L..7L).forEach { n -> CrashLog.write(dir(), "crash number $n", n * 1_000L) }

        val summary = CrashLog.summary(dir())
        assertEquals(CrashLog.Summary(count = CrashLog.MAX_REPORTS, latestEpochMs = 7_000L), summary)
        val text = CrashLog.readAll(dir())
        assertTrue(text.indexOf("crash number 7") < text.indexOf("crash number 3"))
        assertFalse(text.contains("crash number 2"))
        assertFalse(text.contains("crash number 1"))
    }

    @Test
    fun `two crashes in the same millisecond both keep their file`() {
        CrashLog.write(dir(), "main thread", 5_000L)
        CrashLog.write(dir(), "worker thread", 5_000L)

        assertEquals(2, CrashLog.summary(dir())?.count)
        val text = CrashLog.readAll(dir())
        assertTrue(text.contains("main thread"))
        assertTrue(text.contains("worker thread"))
    }

    @Test
    fun `clearing removes every saved crash`() {
        CrashLog.write(dir(), "one", 1_000L)
        CrashLog.write(dir(), "two", 2_000L)

        CrashLog.clear(dir())

        assertNull(CrashLog.summary(dir()))
        assertEquals("", CrashLog.readAll(dir()))
    }

    @Test
    fun `nothing saved reads as no summary and no text`() {
        assertNull(CrashLog.summary(dir()))
        assertEquals("", CrashLog.readAll(dir()))
    }

    @Test
    fun `keys and coordinates in a request URL are redacted`() {
        val message = "HTTP 401 for https://api.openweathermap.org/data/3.0/onecall" +
            "?lat=48.58&lon=0.34&appid=abc123def&units=metric and " +
            "https://api.pirateweather.net/forecast/SECRETKEY/48.58,0.34"

        val redacted = CrashLog.redact(message)

        assertFalse(redacted.contains("abc123def"))
        assertFalse(redacted.contains("SECRETKEY"))
        assertFalse(redacted.contains("lat=48.58"))
        assertFalse(redacted.contains("lon=0.34"))
        assertTrue(redacted.contains("appid=***"))
        assertTrue(redacted.contains("units=metric"))
    }

    @Test
    fun `a runaway stack trace is cut to the size limit`() {
        val deep = RuntimeException("x".repeat(CrashLog.MAX_REPORT_CHARS * 2))

        val report = CrashLog.format(0L, "App: test\n", "main", deep)

        assertTrue(report.length < CrashLog.MAX_REPORT_CHARS + 100)
        assertTrue(report.trimEnd().endsWith("[cut at 64 KB]"))
    }
}
