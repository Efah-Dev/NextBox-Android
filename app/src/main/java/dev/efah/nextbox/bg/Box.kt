package dev.efah.nextbox.bg

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dev.efah.nextbox.App
import dev.efah.nextbox.data.Repo
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Status { Stopped, Starting, Started, Stopping }

/** Live traffic numbers, bytes and bytes per second. */
data class Speed(val up: Long = 0, val down: Long = 0)

/**
 * Process-wide state of the proxy core, shared by the services, the
 * notification, the quick settings tile and the UI (everything runs in one
 * process, which keeps memory use low).
 */
object Box {
    internal val _status = MutableStateFlow(Status.Stopped)
    val status: StateFlow<Status> = _status.asStateFlow()

    internal val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    /**
     * When the running core instance was created (a reload makes a new one).
     * Its log lines count seconds from then ("ERROR[0025]"), which the log
     * page turns back into clock times.
     */
    @Volatile
    var coreStartedAt = 0L
        internal set

    internal val _startedAt = MutableStateFlow(0L)
    val startedAt: StateFlow<Long> = _startedAt.asStateFlow()

    internal val _speed = MutableStateFlow(Speed())
    val speed: StateFlow<Speed> = _speed.asStateFlow()

    /** What the core reports about itself (its status stream): Go memory, goroutines, open connections. */
    data class CoreStats(val memory: Long = 0, val goroutines: Int = 0, val connections: Int = 0)

    internal val _core = MutableStateFlow(CoreStats())
    val core: StateFlow<CoreStats> = _core.asStateFlow()

    /** Traffic of the current session. */
    internal val _session = MutableStateFlow(Speed())
    val session: StateFlow<Speed> = _session.asStateFlow()

    /** The last 60 speed samples, oldest first, for the home sparkline. */
    internal val _history = MutableStateFlow<List<Speed>>(List(60) { Speed() })
    val history: StateFlow<List<Speed>> = _history.asStateFlow()

    /** A message for the UI, e.g. that another node was picked automatically. */
    /** A node's address could not be looked up with the direct DNS: its subscription (group ID) and the name. */
    internal val _lookupHint = MutableStateFlow<Pair<Long, String>?>(null)
    val lookupHint: StateFlow<Pair<Long, String>?> = _lookupHint.asStateFlow()
    fun clearLookupHint() {
        _lookupHint.value = null
    }

    internal val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> = _notice.asStateFlow()

    /** Set when automatic node selection found no working node (why). */
    internal val _noNode = MutableStateFlow<String?>(null)
    val noNode: StateFlow<String?> = _noNode.asStateFlow()

    fun clearNotice() {
        _notice.value = null
    }

    fun clearNoNode() {
        _noNode.value = null
    }

    /** Name of the node the running core uses (of the policy group when one is used). */
    internal val _nodeName = MutableStateFlow("")
    val nodeName: StateFlow<String> = _nodeName.asStateFlow()

    /** The member a policy group in use has picked ("" without a policy group). */
    internal val _via = MutableStateFlow("")
    val via: StateFlow<String> = _via.asStateFlow()

    /** The node the traffic goes through: the selected one, or the policy group's member. */
    internal val _runningNode = MutableStateFlow(0L)
    val runningNode: StateFlow<Long> = _runningNode.asStateFlow()

    @Volatile
    internal var runner: BoxRunner? = null

    /** Whether connection owners (apps) must be looked up; see Platform.findConnectionOwner. */
    @Volatile
    internal var ownerLookup = false

    val isRunning: Boolean get() = _status.value == Status.Started

    /**
     * Starts the core in the configured mode. VPN mode needs the VpnService
     * permission, which the caller must have obtained (VpnService.prepare).
     */
    fun start(context: Context = App.app) {
        if (_status.value != Status.Stopped) return
        _error.value = null
        val vpn = Repo.state.value.settings.tunEnabled
        val cls = if (vpn) VpnBoxService::class.java else ProxyBoxService::class.java
        ContextCompat.startForegroundService(context, Intent(context, cls))
    }

    fun stop() {
        runner?.stop()
    }

    /** Applies changed settings or another node to the running core. */
    fun reloadIfRunning() {
        val r = runner ?: return
        if (_status.value != Status.Started) return
        val wantVpn = Repo.state.value.settings.tunEnabled
        if (wantVpn != r.isVpn || r.scopeChanged()) {
            // switching between VPN and proxy-only needs the other service;
            // other apps in the VPN need it set up again
            r.stop {
                start()
            }
        } else {
            r.reload()
        }
    }

    /**
     * [reloadIfRunning] for a member the user picked in a policy group: the
     * tests every automatic group has right after connecting are skipped
     * (the last results stand), the group's own clock goes on.
     */
    fun reloadQuietly() {
        if (runner == null || _status.value != Status.Started) return
        runCatching { dev.efah.nextbox.nbcore.Nbcore.quietNextStart() }
        reloadIfRunning()
    }

    /**
     * Moves a selector of the running core to one of its outbounds in place
     * (no reload, connections kept), as NextBox for Windows does; false when
     * it could not. Blocks: call it off the main thread.
     */
    fun selectOutbound(group: String, outbound: String): Boolean {
        val r = runner ?: return false
        if (_status.value != Status.Started) return false
        val c = dev.efah.nextbox.libbox.Libbox.newCommandClient(BoxRunner.QuietHandler(), dev.efah.nextbox.libbox.CommandClientOptions())
        val moved = runCatching {
            c.connect()
            c.selectOutbound(group, outbound)
        }.isSuccess
        runCatching { c.disconnect() }
        if (moved) r.onSelected(group, outbound)
        return moved
    }

    /**
     * Proxy for downloading subscriptions and rule-sets in proxy-only mode.
     * In VPN mode the download goes through the VPN like any other app.
     */
    fun subscriptionProxy(): String =
        if (isRunning && runner?.isVpn == false) "http://127.0.0.1:${Repo.state.value.settings.mixedPort}" else ""
}
