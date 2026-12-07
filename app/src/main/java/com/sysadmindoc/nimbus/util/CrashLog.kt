package com.sysadmindoc.nimbus.util

import android.content.Context
import android.os.Build
import android.util.Log
import com.sysadmindoc.nimbus.BuildConfig
import com.sysadmindoc.nimbus.di.redactPirateWeatherPathKey
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Local crash log, kept on the phone and never sent anywhere.
 *
 * When the app crashes, the stack trace is written to a file in app storage
 * and the crash is then handed to the handler that was installed before (the
 * platform's, which shows the usual "app stopped" dialog). Settings, Advanced,
 * About shows how many crashes are saved and lets the user save the log to a
 * file of their choosing, copy it, or delete it, so they can read it and attach
 * it to an issue themselves.
 *
 * Replaced ACRA in 1.31.0: releases ship no crash-reporting SDK, and nothing
 * leaves the phone unless the user moves it themselves.
 */
object CrashLog {
    internal const val DIR_NAME = "crash-logs"
    internal const val MAX_REPORTS = 5

    /** A runaway recursion can print thousands of frames; keep each file small. */
    internal const val MAX_REPORT_CHARS = 64 * 1024

    private const val TAG = "CrashLog"
    private const val FILE_PREFIX = "crash-"
    private const val FILE_SUFFIX = ".txt"
    private const val SEPARATOR = "\n\n----------------------------------------\n\n"

    /** Count and time of the saved crashes, for the Settings row. */
    data class Summary(val count: Int, val latestEpochMs: Long)

    /**
     * Installs the handler. Does no disk I/O until a crash happens, so it is
     * safe to call from `attachBaseContext`. Every process installs its own.
     */
    fun install(context: Context) {
        val dir = File(context.filesDir, DIR_NAME)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler(handler(dir, previous, ::environment))
    }

    fun summary(context: Context): Summary? = summary(dir(context))

    /** Every saved crash, newest first, as one text file's worth. */
    fun readAll(context: Context): String = readAll(dir(context))

    fun clear(context: Context) = clear(dir(context))

    private fun dir(context: Context) = File(context.filesDir, DIR_NAME)

    internal fun handler(
        dir: File,
        previous: Thread.UncaughtExceptionHandler?,
        environment: () -> String,
        clock: () -> Long = System::currentTimeMillis,
    ): Thread.UncaughtExceptionHandler = Thread.UncaughtExceptionHandler { thread, throwable ->
        try {
            val now = clock()
            write(dir, format(now, environment(), thread.name, throwable), now)
        } catch (failure: Throwable) {
            // The crash still has to reach the platform handler below, so a
            // full disk or a read-only directory only costs the saved copy.
            Log.e(TAG, "Couldn't save the crash log", failure)
        } finally {
            previous?.uncaughtException(thread, throwable)
        }
    }

    internal fun format(epochMs: Long, environment: String, threadName: String, throwable: Throwable): String {
        val trace = StringWriter().also { throwable.printStackTrace(PrintWriter(it)) }.toString()
        val instant = Instant.ofEpochMilli(epochMs)
        val local = LOCAL_TIME.withZone(ZoneId.systemDefault()).format(instant)
        val report = buildString {
            appendLine("ZeusWatch crash log")
            appendLine("Time: $local (${DateTimeFormatter.ISO_INSTANT.format(instant)})")
            append(environment.trimEnd()).append('\n')
            appendLine("Thread: $threadName")
            appendLine()
            append(redact(trace).trimEnd())
            append('\n')
        }
        return if (report.length <= MAX_REPORT_CHARS) {
            report
        } else {
            report.take(MAX_REPORT_CHARS) + "\n[cut at ${MAX_REPORT_CHARS / 1024} KB]\n"
        }
    }

    /**
     * Strips API keys and coordinates that an exception message might carry in
     * a request URL. The user reads the file before sharing it, but it should
     * never hold a key in the first place.
     */
    internal fun redact(text: String): String =
        QUERY_SECRET.replace(redactPirateWeatherPathKey(text), "$1***")

    internal fun write(dir: File, report: String, epochMs: Long) {
        if (!dir.isDirectory && !dir.mkdirs()) error("Couldn't create $dir")
        var suffix = 0
        var file: File
        do {
            val name = if (suffix == 0) "$epochMs" else "$epochMs-$suffix"
            file = File(dir, "$FILE_PREFIX$name$FILE_SUFFIX")
            suffix++
        } while (!file.createNewFile())
        file.writeText(report)
        reports(dir).drop(MAX_REPORTS).forEach { old -> old.delete() }
    }

    internal fun summary(dir: File): Summary? {
        val reports = reports(dir)
        if (reports.isEmpty()) return null
        return Summary(count = reports.size, latestEpochMs = epochOf(reports.first()))
    }

    internal fun readAll(dir: File): String =
        reports(dir).joinToString(SEPARATOR) { it.readText().trimEnd() }

    internal fun clear(dir: File) {
        reports(dir).forEach { it.delete() }
    }

    /** Saved reports, newest first. */
    private fun reports(dir: File): List<File> =
        dir.listFiles { file -> file.isFile && file.name.startsWith(FILE_PREFIX) && file.name.endsWith(FILE_SUFFIX) }
            .orEmpty()
            .sortedWith(compareByDescending<File> { epochOf(it) }.thenByDescending { it.name })

    private fun epochOf(file: File): Long =
        file.name.removePrefix(FILE_PREFIX).removeSuffix(FILE_SUFFIX).substringBefore('-').toLongOrNull() ?: 0L

    private fun environment(): String = buildString {
        val variant = "${BuildConfig.FLAVOR} ${BuildConfig.BUILD_TYPE}"
        appendLine("App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), $variant")
        appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
    }

    private val LOCAL_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss zzz")

    private val QUERY_SECRET = Regex(
        "([?&](?:appid|apikey|api_key|key|token|access_token|device_id|lat|lon|latitude|longitude)=)[^&\\s#]+",
        RegexOption.IGNORE_CASE,
    )
}
