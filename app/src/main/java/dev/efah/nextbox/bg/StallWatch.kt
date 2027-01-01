package dev.efah.nextbox.bg

import android.content.Context
import android.net.NetworkCapabilities
import android.os.Build
import dev.efah.nextbox.App
import dev.efah.nextbox.BuildConfig
import dev.efah.nextbox.data.NbJson
import dev.efah.nextbox.data.StallBrief
import dev.efah.nextbox.data.StallRecord
import dev.efah.nextbox.data.StallState
import dev.efah.nextbox.nbcore.Nbcore
import dev.efah.nextbox.nbcore.StallHost
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import java.net.HttpURLConnection
import java.net.URL

/**
 * The stall monitor on the phone (nbcore's stall.go, shared with NextBox for Windows): it notices a
 * connection that is up but passes nothing, tells whose fault it is and keeps a record. The watching
 * and the judging happen in the core's process; this object is what only Android can answer (which
 * network, a request outside the VPN) and what the screens read.
 */
object StallWatch : StallHost {
    private val _state = MutableStateFlow(StallState())
    /** A stall going on (now), and the last one whose card is still up (last). */
    val state: StateFlow<StallState> = _state.asStateFlow()

    /** Counts up whenever the records may have changed. */
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes.asStateFlow()

    @Volatile
    private var started = false

    /** Starts the monitor, once; the data files must be open. */
    fun start(ctx: Context = App.app) {
        if (started) return
        started = true
        runCatching {
            Nbcore.stallStart(
                ctx.filesDir.absolutePath, BuildConfig.VERSION_NAME, "NextBox-core " + BuildConfig.CORE_VERSION,
                "Android " + Build.VERSION.RELEASE, this,
            )
            changed(Nbcore.stallState())
        }.onFailure { started = false }
        // a debug build says in logcat what the monitor sees ("adb logcat -s NbStall")
        if (BuildConfig.DEBUG && started) {
            Thread {
                var last = ""
                while (true) {
                    Thread.sleep(5000)
                    val now = runCatching { Nbcore.stallDebug() }.getOrDefault("")
                    if (now != last && Box.status.value == Status.Started) android.util.Log.d("NbStall", now)
                    last = now
                }
            }.apply { isDaemon = true; name = "stall-debug" }.start()
        }
    }

    fun dismiss() {
        runCatching { Nbcore.stallDismiss() }
        _state.value = _state.value.copy(last = null)
    }

    fun records(): List<StallBrief> {
        start()
        return runCatching { NbJson.decodeFromString<List<StallBrief>>(Nbcore.stallRecords()) }.getOrDefault(emptyList())
    }

    fun record(id: String, keepHosts: Boolean): StallRecord? {
        start()
        return runCatching { NbJson.decodeFromString<StallRecord>(Nbcore.stallRecord(id, keepHosts)) }.getOrNull()
    }

    @Serializable
    data class Report(val title: String = "", val body: String = "", val url: String = "")

    /** The record worded for an issue. */
    fun report(id: String, keepHosts: Boolean): Report? {
        start()
        return runCatching { NbJson.decodeFromString<Report>(Nbcore.stallReport(id, keepHosts)) }.getOrNull()
    }

    /** Removes the records; the one of a stall that is going on stays (the list keeps that row). */
    fun clear() {
        runCatching { Nbcore.stallClear() }
        _state.value = _state.value.copy(last = null)
        _changes.value++
    }

    /** Off and on again: what gets a stuck core going. */
    suspend fun reconnect() {
        if (Box.status.value != Status.Started) return
        Box.stop()
        repeat(40) {
            if (Box.status.value == Status.Stopped) {
                Box.start()
                return
            }
            delay(250)
        }
    }

    // ---------------------------------------------------------------- what the monitor asks

    /** The network under the VPN: the one the monitor of the service follows, else any that is not a VPN. */
    private fun underlying(): android.net.Network? = DefaultNetworkMonitor.defaultNetwork ?: runCatching {
        App.connectivity.allNetworks.firstOrNull { n ->
            val caps = App.connectivity.getNetworkCapabilities(n)
            caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        }
    }.getOrNull()

    override fun network(): String {
        val caps = runCatching { App.connectivity.getNetworkCapabilities(underlying()) }.getOrNull() ?: return ""
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> dev.efah.nextbox.ui.T("移动网络")
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> dev.efah.nextbox.ui.T("以太网")
            else -> dev.efah.nextbox.ui.T("其他网络")
        }
    }

    override fun node(): Long = Box.runningNode.value

    /**
     * A request on the network under the VPN: the core has no part in it. Its time in ms; -1 when
     * it was asked and did not answer; -2 when there is no network to ask on, which is "not
     * measured" to the monitor and not a network that is down.
     */
    override fun direct(url: String?, timeoutMs: Int): Int {
        val net = underlying() ?: return -2
        val t0 = System.currentTimeMillis()
        return runCatching {
            val c = net.openConnection(URL(url)) as HttpURLConnection
            try {
                c.connectTimeout = timeoutMs
                c.readTimeout = timeoutMs
                c.instanceFollowRedirects = false
                c.useCaches = false
                if (c.responseCode in 200..399) (System.currentTimeMillis() - t0).toInt().coerceAtLeast(1) else -1
            } finally {
                c.disconnect()
            }
        }.getOrDefault(-1)
    }

    override fun changed(state: String?) {
        _state.value = runCatching { NbJson.decodeFromString<StallState>(state.orEmpty()) }.getOrDefault(StallState())
        _changes.value++
    }
}
