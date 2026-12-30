package com.example.miplayerv13.data

import android.content.Context
import android.os.Build
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * 100% local in-memory diagnostic ring buffer + uncaught crash catcher.
 * Never uploads anything; exists solely so the user can copy an exact bug report in 1 tap.
 */
object IzemDiagnostics {

    const val MAX_ENTRIES = 200
    private const val CRASH_PREFS = "izem_crash_prefs"
    private const val KEY_PENDING_CRASH = "pending_crash_report"

    private val lock = Any()
    private val entries = ArrayDeque<String>(MAX_ENTRIES)
    private var crashHandlerInstalled = false

    private fun timestampNow(): String =
        SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())

    /** Records a local diagnostic line (pure JVM safe, zero android.util.Log calls). */
    fun record(tag: String, message: String) {
        val line = "${timestampNow()} [$tag] ${message.replace('\n', ' ').trim()}"
        synchronized(lock) {
            if (entries.size >= MAX_ENTRIES) {
                entries.removeFirst()
            }
            entries.addLast(line)
        }
    }

    /** Returns an immutable snapshot of buffered diagnostic entries (oldest -> newest). */
    fun snapshot(): List<String> = synchronized(lock) { entries.toList() }

    /** Clears the in-memory ring buffer. */
    fun clear() {
        synchronized(lock) { entries.clear() }
    }

    /** Builds a clean, copy-ready diagnostic report combining device/app header, crash, and logs. */
    fun buildDiagnosticReport(
        headerInfo: String = defaultHeader(),
        crashTrace: String? = null
    ): String {
        val logs = snapshot()
        return buildString {
            appendLine("=== IZEM Diagnostic Report ===")
            appendLine(headerInfo)
            appendLine("Time: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
            if (!crashTrace.isNullOrBlank()) {
                appendLine()
                appendLine("--- Crash Trace ---")
                appendLine(crashTrace.trim())
            }
            appendLine()
            appendLine("--- Recent Events (${logs.size}/$MAX_ENTRIES) ---")
            if (logs.isEmpty()) {
                appendLine("(empty)")
            } else {
                logs.forEach { appendLine(it) }
            }
        }
    }

    private fun defaultHeader(): String = runCatching {
        "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}"
    }.getOrDefault("JVM / Unknown device")

    /**
     * Installs an uncaught exception hook that synchronously persists the crash report + last 60
     * events before delegating to the previous handler so the system remains healthy.
     */
    fun installCrashHandler(context: Context) {
        val appContext = context.applicationContext
        synchronized(lock) {
            if (crashHandlerInstalled) return
            crashHandlerInstalled = true
        }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                PrintWriter(sw).use { throwable.printStackTrace(it) }
                val trace = "Thread: ${thread.name}\n${sw}"
                val report = buildDiagnosticReport(crashTrace = trace)
                appContext.getSharedPreferences(CRASH_PREFS, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_PENDING_CRASH, report)
                    .commit()
            }
            previous?.uncaughtException(thread, throwable)
        }
        record("Diagnostics", "Local crash handler installed")
    }

    fun peekPendingCrashReport(context: Context): String? = runCatching {
        context.applicationContext
            .getSharedPreferences(CRASH_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PENDING_CRASH, null)
            ?.takeIf { it.isNotBlank() }
    }.getOrNull()

    fun dismissPendingCrashReport(context: Context) {
        runCatching {
            context.applicationContext
                .getSharedPreferences(CRASH_PREFS, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_PENDING_CRASH)
                .apply()
        }
    }
}
