package dev.efah.nextbox.data

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import dev.efah.nextbox.bg.Box
import dev.efah.nextbox.bg.Status
import dev.efah.nextbox.BuildConfig
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Looks for a newer release by comparing this build with the latest GitHub release. */
object Updater {
    const val WEBSITE = "https://nextbox.efah.dev"
    const val REPO = "Efah-Dev/NextBox-Android"
    const val GITHUB = "https://github.com/$REPO"
    const val TELEGRAM = "https://t.me/nextboxofficial"

    /** [version] is the tag ("v1.0.1"), [apk] the download for this device (the release page if none fits). */
    data class Release(val version: String, val notes: String, val page: String, val apk: String)

    private val _latest = MutableStateFlow<Release?>(null)
    private val _prompt = MutableStateFlow<Release?>(null)

    /** A release newer than this build, once a check has found one. */
    val latest: StateFlow<Release?> = _latest.asStateFlow()

    /** The release the UI should offer right now. */
    val prompt: StateFlow<Release?> = _prompt.asStateFlow()

    /**
     * The download of an update (A6): [done] of [total] bytes while running,
     * [file] once saved in Download/NextBox, [error] when it failed.
     */
    data class Fetch(val release: Release, val done: Long = 0, val total: Long = 0, val file: Uri? = null, val error: String? = null)

    private val _fetch = MutableStateFlow<Fetch?>(null)
    val fetch: StateFlow<Fetch?> = _fetch.asStateFlow()
    private var fetchJob: Job? = null

    /** The release has an APK for this device (else only its page can be opened). */
    fun hasApk(r: Release) = r.apk.endsWith(".apk")

    /**
     * Downloads the APK of r into Download/NextBox (through the local proxy in
     * proxy-only mode, see open). A failed or cancelled download is removed;
     * a copy downloaded earlier is replaced only by a complete one.
     */
    fun download(ctx: Context, r: Release) {
        if (fetchJob?.isActive == true) return
        _prompt.value = null
        _fetch.value = Fetch(r)
        Prefs.updateNotes = r.notes
        fetchJob = Repo.scope.launch(Dispatchers.IO) {
            val resolver = ctx.contentResolver
            val name = r.apk.substringAfterLast('/')
            // under another name until it is complete: the copy downloaded
            // earlier stays until this one can take its place (still ".apk",
            // or the system adds the ending the file type asks for)
            val partName = name.removeSuffix(".apk") + ".part.apk"
            val folder = Environment.DIRECTORY_DOWNLOADS + "/NextBox"
            // only in NextBox's folder (the system keeps the path with a "/" at the end)
            val inFolder = MediaStore.Downloads.DISPLAY_NAME + "=? AND " + MediaStore.Downloads.RELATIVE_PATH + "=?"
            var uri: Uri? = null
            try {
                // what a download that was killed left behind
                runCatching { resolver.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI, inFolder, arrayOf(partName, "$folder/")) }
                uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, partName)
                    put(MediaStore.Downloads.MIME_TYPE, APK)
                    put(MediaStore.Downloads.RELATIVE_PATH, folder)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }) ?: error("cannot create the file")
                val conn = open(r.apk).apply { readTimeout = 30000 }
                try {
                    if (conn.responseCode != 200) error("HTTP ${conn.responseCode}")
                    val total = conn.contentLengthLong
                    var done = 0L
                    var shown = 0L
                    conn.inputStream.use { input ->
                        resolver.openOutputStream(uri)!!.use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (done - shown > 256 * 1024 || done == total) {
                                    shown = done
                                    _fetch.value = Fetch(r, done, total)
                                }
                            }
                        }
                    }
                    if (total > 0 && done != total) error("incomplete")
                } finally {
                    conn.disconnect()
                }
                // now the earlier copy of the same file can go: left in place, this one would be named " (1)"
                // (a copy this installation does not own, from before a reinstall, cannot be deleted:
                // the new file then keeps the name it was downloaded under, and installs all the same)
                val renamed = runCatching {
                    resolver.delete(MediaStore.Downloads.EXTERNAL_CONTENT_URI, inFolder, arrayOf(name, "$folder/"))
                    resolver.update(uri, ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, name)
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }, null, null)
                }.isSuccess
                if (!renamed) resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
                _fetch.value = Fetch(r, 1, 1, file = uri)
            } catch (e: Throwable) {
                uri?.let { u -> runCatching { resolver.delete(u, null, null) } }
                _fetch.value = if (e is CancellationException) null else Fetch(r, error = e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** Stops the download (its file is removed). */
    fun cancelDownload() {
        fetchJob?.cancel()
        _fetch.value = null
    }

    /** Closes a finished or failed download. */
    fun closeFetch() {
        if (fetchJob?.isActive != true) _fetch.value = null
    }

    /** Opens the system installer for the downloaded APK (it asks for "install unknown apps" itself when needed). */
    fun install(ctx: Context, file: Uri): Boolean = runCatching {
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(file, APK)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.isSuccess

    /** After an update was installed: the version and what it changed, once (null otherwise). */
    fun takeUpdated(): Pair<String, String>? {
        val last = Prefs.lastRunVersion
        val now = BuildConfig.VERSION_NAME
        if (last == now) return null
        Prefs.lastRunVersion = now
        val notes = Prefs.updateNotes
        Prefs.updateNotes = ""
        // a new install has nothing to tell
        if (last.isEmpty() && !Prefs.upgraded) return null
        return now to notes
    }

    private const val APK = "application/vnd.android.package-archive"

    /** Closes the offer; with [later] the automatic check will not bring this release up again. */
    fun close(later: Boolean) {
        if (later) _prompt.value?.let { Prefs.skippedVersion = it.version }
        _prompt.value = null
    }

    // The automatic check (A3). The VPN keeps the app's process alive for
    // days, so a check at process start alone hardly ever ran: it also runs
    // when the app comes to the front (at most every six hours), every day
    // while connected, and once more after connecting when the last one
    // failed (GitHub is often unreachable without the proxy). Silent when it fails.
    private const val FRONT_GAP = 6 * 3600_000L
    private const val DAILY = 24 * 3600_000L
    private const val RETRY_GAP = 10 * 60_000L
    @Volatile private var lastTry = 0L
    @Volatile private var failed = false

    /** The automatic check, when the last successful one is older than [gap] ms. */
    suspend fun autoCheck(gap: Long = FRONT_GAP) {
        if (!Prefs.autoUpdate.value) return
        val now = System.currentTimeMillis()
        if (now - Prefs.updateChecked < gap || now - lastTry < RETRY_GAP) return
        lastTry = now
        failed = check(manual = false).isFailure
    }

    /** Runs for the life of the process: the daily check while connected, and the retry after connecting. */
    fun watch() {
        Repo.scope.launch {
            Box.status.collect { st ->
                if (st == Status.Started && failed) {
                    kotlinx.coroutines.delay(5000) // the proxy is up and working
                    lastTry = 0
                    autoCheck(gap = 0)
                }
            }
        }
        Repo.scope.launch {
            while (true) {
                kotlinx.coroutines.delay(30 * 60_000L)
                if (Box.status.value == Status.Started) autoCheck(gap = DAILY)
            }
        }
    }

    /** A newer release the user has not dismissed: the dot on 设置 → 关于. */
    fun pending(latest: Release?): Boolean = latest != null && latest.version != Prefs.skippedVersion

    /** Returns the newer release, or null when this build is up to date. */
    suspend fun check(manual: Boolean): Result<Release?> = withContext(Dispatchers.IO) {
        runCatching {
            val release = fetch()
            Prefs.updateChecked = System.currentTimeMillis()
            val newer = release.takeIf { isNewer(it.version, BuildConfig.VERSION_NAME) }
            _latest.value = newer
            if (newer != null && (manual || newer.version != Prefs.skippedVersion)) _prompt.value = newer
            newer
        }
    }

    /** Compares "v1.2.3" style versions; a pre-release ("1.0.0-beta") is older than its final version. */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = numbers(candidate)
        val b = numbers(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return current.contains('-') && !candidate.contains('-')
    }

    private fun numbers(v: String): List<Int> =
        v.trim().removePrefix("v").removePrefix("V").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }

    private fun fetch(): Release {
        val conn = open("https://api.github.com/repos/$REPO/releases/latest")
        try {
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            val code = conn.responseCode
            // the anonymous API allowance is per IP address and a shared proxy can use it up
            if (code == 403 || code == 429) return fromRedirect()
            // no published release at all: nothing newer than this build
            if (code == 404) return Release(BuildConfig.VERSION_NAME, "", GITHUB, GITHUB)
            if (code != 200) error("HTTP $code")
            val o = Json.parseToJsonElement(conn.inputStream.use { it.readBytes().decodeToString() }).jsonObject
            val tag = o["tag_name"]!!.jsonPrimitive.content
            val page = o["html_url"]?.jsonPrimitive?.content ?: "$GITHUB/releases/tag/$tag"
            val abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
            val apk = o["assets"]?.jsonArray.orEmpty().map { it.jsonObject }.firstOrNull {
                val name = it["name"]?.jsonPrimitive?.content.orEmpty()
                abi.isNotEmpty() && name.endsWith(".apk") && name.contains(abi)
            }?.get("browser_download_url")?.jsonPrimitive?.content
            return Release(tag, o["body"]?.jsonPrimitive?.content.orEmpty().trim(), page, apk ?: page)
        } finally {
            conn.disconnect()
        }
    }

    /** The CPU kinds a release has a file for. */
    private val RELEASED_ABIS = setOf("arm64-v8a", "armeabi-v7a", "x86_64")

    /** Without the API: github.com/…/releases/latest redirects to the page of the latest tag. */
    private fun fromRedirect(): Release {
        val conn = open("$GITHUB/releases/latest")
        try {
            conn.instanceFollowRedirects = false
            val location = conn.getHeaderField("Location") ?: error("HTTP ${conn.responseCode}")
            val tag = location.substringAfterLast("/tag/", "")
            if (tag.isEmpty()) error("no release")
            // 3.0.5: the file is named after the version and the phone's CPU (NextBox-3.0.5-arm64-v8a.apk),
            // so the update can be downloaded here too instead of sending the user to the web page
            val abi = Build.SUPPORTED_ABIS.firstOrNull { it in RELEASED_ABIS }
            val apk = if (abi != null) "$GITHUB/releases/download/$tag/NextBox-${tag.removePrefix("v")}-$abi.apk" else location
            return Release(tag, "", location, apk)
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection {
        // In proxy-only mode nothing routes this app, so use the local port; in VPN mode the app is inside its own VPN.
        val s = Repo.state.value.settings
        val local = Box.status.value == Status.Started && !s.tunEnabled
        val u = URL(url)
        val conn = if (local) u.openConnection(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", s.mixedPort))) else u.openConnection()
        return (conn as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("User-Agent", "NextBox-Android/${BuildConfig.VERSION_NAME}")
        }
    }
}
