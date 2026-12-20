package dev.efah.nextbox

import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * What the last crash left, so that the next start can show it (CrashScreen)
 * and the user can copy it into a bug report: problems on phones we cannot
 * test on are otherwise invisible. Two kinds:
 *
 *  - the app itself (Kotlin): the uncaught exception's trace, written here to
 *    filesDir/last-crash.txt;
 *  - the core (Go, in the same process): the library writes a fatal error to
 *    work/CrashReport-NextBox.log and, when it is set up at the next start,
 *    moves it to work/crash_reports/<time>/go.log (with a copy of the running
 *    configuration beside it, which is never shown: it holds the nodes).
 *
 * Nothing is sent anywhere. The text shown is redacted (see [redact]).
 */
object CrashLog {
    /** A crash to show: [core] = it was the proxy core, [at] when (ms), [text] the report. */
    data class Report(val core: Boolean, val at: Long, val text: String) {
        /** The first line of the error itself: what the page says happened. */
        val lines: List<String> get() = text.lines()
    }

    private val file: File get() = File(App.app.filesDir, "last-crash.txt")
    private val coreReports: File get() = File(App.app.filesDir, "work/crash_reports")

    private fun header(): String =
        "NextBox ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · NextBox-core ${BuildConfig.CORE_VERSION}\n" +
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}\n"

    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
                file.writeText(header() + "Thread: ${thread.name}\n\n" + trace.take(16_000))
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** The report of a crash not dealt with yet, or null. Call it after the core library is set up. */
    fun pending(): Report? = runCatching {
        file.takeIf { it.exists() }?.let { return@runCatching Report(false, it.lastModified(), redact(it.readText())) }
        val dir = coreReports.listFiles { f -> f.isDirectory && File(f, "go.log").length() > 0 }?.maxByOrNull { it.lastModified() } ?: return@runCatching null
        val log = File(dir, "go.log")
        Report(true, log.lastModified(), redact(header() + "\n" + log.readText().take(16_000)))
    }.getOrNull()

    /** The crash has been shown: what it left is removed (the core's reports with their copies of the configuration too). */
    fun clear() {
        runCatching { file.delete() }
        runCatching { coreReports.listFiles()?.forEach { it.deleteRecursively() } }
    }

    private val url = Regex("""\b([a-z][a-z0-9+.-]*)://[^\s"'<>)]+""", RegexOption.IGNORE_CASE)
    private val uuid = Regex("""\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b""")
    private val ipv4 = Regex("""\b\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}\b""")
    private val hostPort = Regex("""\b[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+:\d{2,5}\b""")
    private val secret = Regex("""\b(password|passwd|token|secret|private_key|psk|uuid|auth)(["']?\s*[:=]\s*["']?)[^\s"',;}]+""", RegexOption.IGNORE_CASE)
    private val sourceFile = Regex("""\.(kt|java|go|s|c|h|cc|cpp|rs)$""")

    /**
     * Takes out of a report what could name the user's servers or accounts:
     * addresses of any scheme, UUIDs, IPv4 addresses, host:port pairs (but
     * not "File.kt:12" of a stack trace) and values after password-like keys.
     */
    fun redact(text: String): String = text
        .replace(url) { it.groupValues[1] + "://…" }
        .replace(secret) { it.groupValues[1] + it.groupValues[2] + "…" }
        .replace(uuid, "…-uuid-…")
        .replace(hostPort) { m -> if (sourceFile.containsMatchIn(m.value.substringBeforeLast(':'))) m.value else "host:port" }
        .replace(ipv4, "x.x.x.x")
}
