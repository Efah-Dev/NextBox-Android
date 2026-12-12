package dev.efah.nextbox.data

import dev.efah.nextbox.App
import dev.efah.nextbox.nbcore.Nbcore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/**
 * Backups kept for the user (2.5.0, as NextBox for Windows 2.7): a daily copy
 * on the phone, backups on a WebDAV server, and 局域网分享 with another
 * NextBox. The work is nbcore's (mobile/keep.go); a restored or received
 * backup goes through the usual import (BackupPage).
 */
object Keep {
    @Serializable
    data class Local(val name: String = "", val time: Long = 0, val size: Long = 0)

    @Serializable
    data class WebDAV(
        val url: String = "",
        val user: String = "",
        val password: String = "",
        val dir: String = "NextBox",
        val auto: String = "", // "" | "change" | "daily"
        val backupPassword: String = "",
    )

    @Serializable
    data class WebDAVState(val last: Long = 0, val hash: String = "", val error: String = "")

    @Serializable
    data class RemoteFile(val name: String = "", val size: Long = 0, val modified: String = "", val device: String = "")

    @Serializable
    data class Share(val code: String = "", val uri: String = "", val addrs: List<String>? = null, val port: Int = 0, val expires: Long = 0)

    @Serializable
    data class ShareStatus(val status: String = "", val peer: String = "")

    /** A scanned share (or a backup from elsewhere) for the backup page to import. */
    val pendingShare = MutableStateFlow<String?>(null)

    /** This phone in file names and shares: its maker and model. */
    val device: String get() = listOf(android.os.Build.MANUFACTURER, android.os.Build.MODEL)
        .filter { it.isNotBlank() }.distinct().joinToString(" ").ifEmpty { "Android" }

    private fun android() = Prefs.exportJson(true, true)

    suspend fun locals(): List<Local> = withContext(Dispatchers.IO) {
        runCatching { NbJson.decodeFromString<List<Local>>(Nbcore.localBackups()) }.getOrDefault(emptyList())
    }

    suspend fun readLocal(name: String): Result<String> = withContext(Dispatchers.IO) { runCatching { Nbcore.readLocalBackup(name) } }

    suspend fun webdav(): WebDAV = withContext(Dispatchers.IO) {
        runCatching { NbJson.decodeFromString<WebDAV>(Nbcore.getWebDAV()) }.getOrDefault(WebDAV())
    }

    /** Checks the server, then keeps the settings. */
    suspend fun saveWebDAV(c: WebDAV): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching { Nbcore.saveWebDAV(NbJson.encodeToString(WebDAV.serializer(), c)) }
    }

    suspend fun testWebDAV(c: WebDAV): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching { Nbcore.testWebDAV(NbJson.encodeToString(WebDAV.serializer(), c)) }
    }

    suspend fun webdavState(): WebDAVState = withContext(Dispatchers.IO) {
        runCatching { NbJson.decodeFromString<WebDAVState>(Nbcore.webDAVState()) }.getOrDefault(WebDAVState())
    }

    suspend fun backupNow(): Result<String> = withContext(Dispatchers.IO) { runCatching { Nbcore.webDAVBackup(android(), device, true) } }

    suspend fun remoteFiles(): Result<List<RemoteFile>> = withContext(Dispatchers.IO) {
        runCatching { NbJson.decodeFromString<List<RemoteFile>>(Nbcore.webDAVList().ifEmpty { "[]" }) }
    }

    suspend fun download(name: String): Result<String> = withContext(Dispatchers.IO) { runCatching { Nbcore.webDAVDownload(name) } }

    /**
     * The phone's IPv4 addresses on Wi-Fi and Ethernet (Go cannot list the
     * interfaces on Android 10 and later), comma separated.
     */
    fun lanAddrs(): String {
        val cm = App.app.getSystemService(android.net.ConnectivityManager::class.java) ?: return ""
        return cm.allNetworks.flatMap { n ->
            val caps = cm.getNetworkCapabilities(n) ?: return@flatMap emptyList()
            val lan = caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET)
            if (!lan || caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)) return@flatMap emptyList()
            cm.getLinkProperties(n)?.linkAddresses.orEmpty().mapNotNull { (it.address as? java.net.Inet4Address)?.hostAddress }
        }.distinct().joinToString(",")
    }

    suspend fun startShare(all: Boolean): Result<Share> = withContext(Dispatchers.IO) {
        runCatching { NbJson.decodeFromString<Share>(Nbcore.startShare(all, android(), device, lanAddrs())) }
    }

    /** Waits for a computer to send its configuration (it connects to the phone). */
    suspend fun startReceive(): Result<Share> = withContext(Dispatchers.IO) {
        runCatching { NbJson.decodeFromString<Share>(Nbcore.startReceive(device, lanAddrs())) }
    }

    /** What a computer sent, once the status is "done". */
    fun takeReceived(): String = runCatching { Nbcore.takeReceived() }.getOrDefault("")

    suspend fun deleteLocal(name: String): Result<Unit> = withContext(Dispatchers.IO) { runCatching { Nbcore.deleteLocalBackup(name) } }

    fun shareStatus(): ShareStatus = runCatching { NbJson.decodeFromString<ShareStatus>(Nbcore.shareStatus()) }.getOrDefault(ShareStatus())

    fun stopShare() = runCatching { Nbcore.stopShare() }

    fun isShare(text: String): Boolean = runCatching { Nbcore.isShareCode(text) }.getOrDefault(false)

    /** Takes a scanned share: the backup document. */
    suspend fun receive(text: String): Result<String> = withContext(Dispatchers.IO) { runCatching { Nbcore.receiveShare(text, "") } }

    /**
     * While the app runs: today's backup on the phone once there is none, and
     * the automatic WebDAV backup when one is due (every 5 minutes a look).
     */
    fun startLoop() {
        Repo.scope.launch(Dispatchers.IO) {
            delay(20_000)
            while (true) {
                runCatching { Nbcore.localBackupDaily(android()) }
                runCatching { Nbcore.webDAVBackup(android(), device, false) }
                delay(5 * 60_000L)
            }
        }
    }
}
