package dev.efah.nextbox.bg

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import dev.efah.nextbox.data.NbJson
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import dev.efah.nextbox.data.Prefs
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.data.UsageReport
import dev.efah.nextbox.libbox.CommandClient
import dev.efah.nextbox.libbox.CommandClientHandler
import dev.efah.nextbox.libbox.CommandClientOptions
import dev.efah.nextbox.libbox.CommandServer
import dev.efah.nextbox.libbox.CommandServerHandler
import dev.efah.nextbox.libbox.ConnectionEvents
import dev.efah.nextbox.libbox.Libbox
import dev.efah.nextbox.libbox.LogIterator
import dev.efah.nextbox.libbox.OutboundGroupItemIterator
import dev.efah.nextbox.libbox.OutboundGroupIterator
import dev.efah.nextbox.libbox.OverrideOptions
import dev.efah.nextbox.libbox.PlatformInterface
import dev.efah.nextbox.libbox.StatusMessage
import dev.efah.nextbox.libbox.SystemProxyStatus
import dev.efah.nextbox.nbcore.Nbcore
import dev.efah.nextbox.nbtest.Nbtest
import dev.efah.nextbox.ui.T
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Runs sing-box for one service instance (VPN or proxy-only): the libbox
 * command server, the status stream that feeds the notification and usage
 * statistics, and the start / reload / stop life cycle.
 */
class BoxRunner(
    private val service: Service,
    private val platform: PlatformInterface,
    val isVpn: Boolean,
) : CommandServerHandler {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var server: CommandServer? = null
    private var client: CommandClient? = null
    private var statsJob: Job? = null
    private val notifier = Notifier(service, isVpn)

    /** The TUN file descriptor handed out by VpnService (VPN mode only). */
    @Volatile
    var tunFd: ParcelFileDescriptor? = null

    // traffic accounting
    private var lastUp = 0L
    private var lastDown = 0L
    private var lastProxyUp = 0L
    private var lastProxyDown = 0L
    private var nodeId = 0L
    private var usage = UsageReport()

    private var receiverRegistered = false
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> {
                    runCatching { Nbcore.stallPause(false) }
                    scope.launch { connectStatus() }
                    checkNow("screen on")
                    // dark for a long while: what was open through the node may be dead by now
                    val off = screenOffAt
                    screenOffAt = 0
                    if (off > 0 && android.os.SystemClock.elapsedRealtime() - off >= WAKE_RESET_AFTER_MS) resetAfterWake("screen on")
                }
                // nobody looks at the speed with the screen off: stop the stream
                // (the totals catch up when it reconnects). The stall monitor rests too:
                // with the screen off Android lets the network sleep, and that is no stall
                Intent.ACTION_SCREEN_OFF -> {
                    screenOffAt = android.os.SystemClock.elapsedRealtime()
                    runCatching { Nbcore.stallPause(true) }
                    disconnectStatus()
                }
                PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED -> {
                    val pm = service.getSystemService(PowerManager::class.java)
                    val idle = pm.isDeviceIdleMode
                    scope.launch { if (idle) server?.pause() else server?.wake() }
                    if (!idle) resetAfterWake("left doze")
                }
            }
        }
    }

    // When the screen went dark (elapsedRealtime), 0 while it is on.
    private var screenOffAt = 0L
    private var lastWakeReset = 0L

    /**
     * The phone slept, or its screen was off for a long while: a connection through the node
     * that nothing was sent on in that time is often dead (the server or a router on the way
     * dropped it, and nobody told this side), and an app waits on it until it times out; the
     * Play Store then loads nothing until the VPN is switched off and on. So the core closes
     * the connections that go through a node, the direct ones stay, and the apps open new
     * ones (3.1). Off with 设置 → 高级 → 唤醒时重置连接.
     */
    private fun resetAfterWake(why: String) {
        if (Repo.state.value.settings.noResetOnWake) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastWakeReset < 30_000) return // leaving doze and the screen coming on are one waking
        lastWakeReset = now
        scope.launch {
            delay(1_500) // the network comes back a moment after the phone does
            val done = runCatching { Nbcore.resetThroughNode() }.getOrDefault(false)
            Log.i(TAG, "woke ($why): connections through the node reset: $done")
        }
    }

    fun onStartCommand(): Int {
        if (Box.runner != null && Box.status.value != Status.Stopped) return Service.START_NOT_STICKY
        Box.runner = this
        Box._status.value = Status.Starting
        Box._error.value = null
        notifier.startForeground(Nbcore.selectedNodeName(), T("正在连接…"))
        scope.launch { start() }
        return Service.START_NOT_STICKY
    }

    private suspend fun start() = lock.withLock {
        try {
            if (Prefs.autoSelect.value) {
                notifier.startForeground(Nbcore.selectedNodeName(), T("正在检查节点…"))
                when (val r = AutoSelect.check()) {
                    is AutoSelect.Outcome.NoNode -> {
                        Box._noNode.value = r.message
                        shutdown(null)
                        return@withLock
                    }
                    is AutoSelect.Outcome.Switched -> Box._notice.value = switchedNotice(r)
                    AutoSelect.Outcome.Kept, AutoSelect.Outcome.Unchecked -> {}
                }
            }
            DebugLog.trim()
            val config = Repo.buildConfig()
            // rule-sets it went without: kept for the rules page; told after they were asked for once more (Repo.refreshRuleSets, below)
            Repo.noteRuleSetsUnused(connected = true)
            Box.ownerLookup = needsOwner(config)
            DefaultNetworkMonitor.onSameInterfaceChange = {
                // (from Wi-Fi to mobile data and back the core resets by itself: connections of
                // the interface that is gone cannot go on. This is the other case, another
                // hotspot or address on the same kind of network, which a switch can leave alone)
                if (Repo.state.value.settings.noResetOnNetwork) {
                    Log.i(TAG, "default network changed on the same interface: left alone (switched off)")
                } else {
                    Log.i(TAG, "default network changed on the same interface: resetting connections")
                    scope.launch { runCatching { server?.resetNetwork() } }
                }
            }
            DefaultNetworkMonitor.onNetworkChange = { onNetworkChange() }
            DefaultNetworkMonitor.start()
            val s = Libbox.newCommandServer(this, platform)
            s.start()
            server = s
            Box.coreStartedAt = System.currentTimeMillis()
            scope0 = scopeKey()
            s.startOrReloadService(config, overrideOptions())
            Nbtest.trackProxy(s)
            onStarted()
        } catch (e: Exception) {
            Log.e(TAG, "start", e)
            shutdown(e.message ?: e.toString())
        }
    }

    // ---------------------------------------------------------------- node or policy group in use

    /** The policy group the connection uses (null: a node). */
    @Volatile
    private var policy: dev.efah.nextbox.data.PolicyRuntime? = null

    /** Takes over what the new config uses: a node, or a policy group whose member comes later (onGroups). */
    private fun applyNodeInfo() {
        val p = Repo.policyRuntime()
        policy = p
        Box._via.value = ""
        if (p != null) {
            nodeId = 0 // until the group status names its member
            Box._nodeName.value = p.name
        } else {
            nodeId = Repo.state.value.selectedId
            Box._nodeName.value = Nbcore.selectedNodeName()
        }
        Box._runningNode.value = nodeId
    }

    /** "group · member" while a policy group is used, else the node. */
    private fun label(): String = Box.via.value.let { if (it.isEmpty()) Box.nodeName.value else Box.nodeName.value + " · " + it }

    /** The group status: which member the policy group in use has picked. */
    private fun onGroups(groups: OutboundGroupIterator?) {
        val p = policy ?: return
        val it = groups ?: return
        while (it.hasNext()) {
            val g = it.next() ?: continue
            if (g.tag != p.tag) continue
            onSelected(g.tag, g.selected)
            return
        }
    }

    /**
     * The member a selector uses, from the status stream or right after the
     * app moved it (Box.selectOutbound): shown on the home page and in the
     * notification when it is the policy group the connection uses.
     */
    @Synchronized
    fun onSelected(tag: String, outbound: String) {
        val p = policy ?: return
        if (tag != p.tag) return
        val id = p.nodes[outbound] ?: return
        if (id == nodeId) return
        // the monitor first, before another member is the node in use: what it was looking at
        // was the other member's (nothing to tell when the status names the member for the
        // first time after a start or a reload, which told it already)
        if (nodeId != 0L) runCatching { Nbcore.stallMoved() }
        nodeId = id
        Box._via.value = runCatching { NbJson.decodeFromString<dev.efah.nextbox.data.Profile>(Nbcore.profile(id)).name }.getOrDefault(outbound)
        Box._runningNode.value = id
        notifier.update(label(), Box.speed.value, Box.session.value, usage)
    }

    private suspend fun onStarted() {
        applyNodeInfo()
        // a DNS override whose address cannot be used was left out of the config: the
        // connection is up without it, and this says so
        runCatching {
            val skipped = dev.efah.nextbox.data.NbJson.decodeFromString<List<String>>(Nbcore.skippedDNS())
            if (skipped.isNotEmpty()) Box._notice.value = T("有 %d 条 DNS 复写没有生效：%s", skipped.size, skipped.first())
        }
        StallWatch.start(service)
        runCatching {
            Nbcore.stallPause(!service.getSystemService(PowerManager::class.java).isInteractive)
            Nbcore.stallConnected(true)
        }
        Box._startedAt.value = System.currentTimeMillis()
        Box._session.value = Speed()
        Box._speed.value = Speed()
        Box._history.value = List(60) { Speed() }
        AppTraffic.start(service)
        lastUp = 0
        lastDown = 0
        lastProxyUp = Nbtest.proxyUplink()
        lastProxyDown = Nbtest.proxyDownlink()
        Box._status.value = Status.Started
        withContext(Dispatchers.Main) { registerReceiver() }
        refreshUsage()
        notifier.update(label(), Speed(), Speed(), usage)
        connectStatus()
        startAutoTest()
        // the chosen ad list is not waited for when connecting (B11)
        Repo.refreshRuleSets()
        statsJob = scope.launch {
            var ticks = 0
            while (isActive) {
                delay(10_000)
                refreshUsage()
                if (++ticks % 6 == 0) runCatching { Nbcore.flush() }
                if (ticks % 60 == 0) Repo.autoUpdateSubscriptions()
                if (ticks % 60 == 0) DebugLog.trim()
                // Beside this loop, not in it: the look may wait a minute for its turn behind a
                // policy group's test, and the loop must go on meanwhile. One at a time: a look
                // still waiting or testing, and this one is skipped.
                if (ticks % 30 == 0 && watchJob?.isActive != true) watchJob = scope.launch { watchNode() }
            }
        }
    }

    fun reload() {
        scope.launch {
            lock.withLock {
                val s = server ?: return@withLock
                try {
                    val config = Repo.buildConfig()
                    Repo.noteRuleSetsUnused(connected = false)
                    Repo.tellRuleSetsUnused()
                    Box.ownerLookup = needsOwner(config)
                    Box.coreStartedAt = System.currentTimeMillis()
                    // the monitor first: what it was looking at ends here, before the core runs
                    // another config and before another node is the one in use (applyNodeInfo)
                    runCatching { Nbcore.stallReloaded() }
                    s.startOrReloadService(config, overrideOptions())
                    Nbtest.trackProxy(s)
                    // B3: connections opened before keep their old way (chat
                    // apps, downloads): closed, they reconnect under the new rules
                    closeConnections()
                    applyNodeInfo()
                    lastUp = 0
                    lastDown = 0
                    notifier.update(label(), Box.speed.value, Box.session.value, usage)
                    // a reload starts a new box instance: reattach the status stream
                    disconnectStatus()
                    connectStatus()
                    startAutoTest()
                } catch (e: Exception) {
                    Log.e(TAG, "reload", e)
                    shutdown(e.message ?: e.toString())
                }
            }
        }
    }

    fun stop(then: (() -> Unit)? = null) {
        if (Box.status.value == Status.Stopping || Box.status.value == Status.Stopped) return
        scope.launch {
            lock.withLock { shutdown(null, then) }
        }
    }

    /**
     * Tears everything down; error != null reports a failed start. then runs
     * on the main thread afterwards (posted, so it survives this service's
     * onDestroy cancelling the scope).
     */
    private suspend fun shutdown(error: String?, then: (() -> Unit)? = null) {
        Box._status.value = Status.Stopping
        runCatching { Nbcore.stallConnected(false) }
        statsJob?.cancel()
        watchJob?.cancel()
        disconnectStatus()
        runCatching { server?.closeService() }
        runCatching { server?.close() }
        server = null
        runCatching { tunFd?.close() }
        tunFd = null
        DefaultNetworkMonitor.stop()
        DefaultNetworkMonitor.onSameInterfaceChange = null
        DefaultNetworkMonitor.onNetworkChange = null
        runCatching { Nbcore.stopAutoTest() }
        networkJob?.cancel()
        runCatching { Nbcore.flush() }
        AppTraffic.stop()
        withContext(Dispatchers.Main) {
            if (receiverRegistered) {
                runCatching { service.unregisterReceiver(receiver) }
                receiverRegistered = false
            }
            notifier.stop()
            Box._error.value = error
            Box._speed.value = Speed()
            Box._core.value = Box.CoreStats()
            Box._status.value = Status.Stopped
            if (Box.runner === this@BoxRunner) Box.runner = null
            if (then != null) android.os.Handler(android.os.Looper.getMainLooper()).post(then)
            service.stopSelf()
        }
    }

    /**
     * Service.onDestroy: normally after [shutdown]; if the system destroys
     * the service on its own, release the core and the TUN interface here.
     */
    fun destroy() {
        if (Box.runner === this && Box.status.value != Status.Stopped) {
            statsJob?.cancel()
            watchJob?.cancel()
            disconnectStatus()
            runCatching { Nbcore.stopAutoTest() }
            runCatching { server?.closeService() }
            runCatching { server?.close() }
            server = null
            runCatching { tunFd?.close() }
            tunFd = null
            DefaultNetworkMonitor.stop()
            DefaultNetworkMonitor.onSameInterfaceChange = null
            runCatching { Nbcore.flush() }
            AppTraffic.stop()
            if (receiverRegistered) {
                runCatching { service.unregisterReceiver(receiver) }
                receiverRegistered = false
            }
            Box._speed.value = Speed()
            Box._core.value = Box.CoreStats()
            Box._status.value = Status.Stopped
            Box.runner = null
        }
        scope.cancel()
    }

    // ---------------------------------------------------------------- automatic tests

    /**
     * The automatic policy groups of the config just loaded are tested on
     * NextBox's clock (nbcore autotest): every interval or at their daily
     * times, and right after a network change, which also starts the
     * interval again. A download-speed group is tested here (SpeedPick).
     */
    private fun startAutoTest() {
        runCatching {
            Nbcore.startAutoTest(object : dev.efah.nextbox.nbcore.GroupTester {
                override fun testGroup(tag: String) {
                    // a client of its own: the status stream is off while the screen is
                    val c = Libbox.newCommandClient(QuietHandler(), CommandClientOptions())
                    runCatching { c.urlTest(tag) }.onFailure { Log.w(TAG, "group test $tag", it) }
                    runCatching { c.disconnect() }
                }

                override fun pickBySpeed(policy: Long, tag: String, members: String, current: Long, top: Int, latencyOnly: Boolean) {
                    // the clock calls from a thread of its own: wait for the tests here
                    kotlinx.coroutines.runBlocking {
                        runCatching { SpeedPick.run(policy, tag, members, current, top, latencyOnly) }
                            .onFailure { Log.w(TAG, "speed pick $tag", it) }
                    }
                }
            })
        }.onFailure { Log.w(TAG, "auto test", it) }
    }

    private var networkJob: Job? = null

    /** Another network: the groups are retested (nbcore), and so is the node when asked for. */
    private fun onNetworkChange() {
        Log.i(TAG, "network changed: retesting")
        runCatching { Nbcore.networkChanged() }
        runCatching { Nbcore.stallNetworkChanged() }
        if (!Prefs.autoSelect.value || !Prefs.autoSelectWatch.value) return
        networkJob?.cancel()
        networkJob = scope.launch {
            delay(2_000) // let the new network settle (more changes restart the wait)
            // like watchNode, outside the lock: switching the node reloads
            // (null: not checked this round, which is neither a miss nor an answer)
            if (Box.status.value != Status.Started || AutoSelect.selectedWorks() != false) return@launch
            when (val r = AutoSelect.check()) {
                is AutoSelect.Outcome.Switched -> Box._notice.value = switchedNotice(r)
                is AutoSelect.Outcome.NoNode -> Box._notice.value = r.message
                AutoSelect.Outcome.Kept, AutoSelect.Outcome.Unchecked -> {}
            }
        }
    }

    /** A command client that listens to nothing (StatusHandler picks what it needs). */
    internal open class QuietHandler : CommandClientHandler {
        override fun connected() {}
        override fun disconnected(message: String?) {}
        override fun setDefaultLogLevel(level: Int) {}
        override fun clearLogs() {}
        override fun writeLogs(messageList: LogIterator?) {}
        override fun writeStatus(message: StatusMessage) {}
        override fun writeGroups(message: OutboundGroupIterator?) {}
        override fun writeOutbounds(message: OutboundGroupItemIterator?) {}
        override fun initializeClashMode(modeList: dev.efah.nextbox.libbox.StringIterator?, currentMode: String?) {}
        override fun updateClashMode(newMode: String?) {}
        override fun writeConnectionEvents(events: ConnectionEvents?) {}
    }

    private var watchFailures = 0
    private var wakeJob: Job? = null
    private var lastWakeCheck = 0L
    private var lastGroupWake = 0L

    /**
     * The screen came on, or the app was opened: the node may have stopped
     * working while nobody looked (nothing is tested with the screen off).
     * It is tested now instead of at the next five-minute look; a miss is
     * tested once more three seconds later, since the network may only just
     * be back, and a second miss picks another node. The automatic policy
     * groups test their members at the same moment, at most every five minutes.
     */
    fun checkNow(why: String) {
        if (Box.status.value != Status.Started) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastGroupWake > 5 * 60_000) {
            lastGroupWake = now
            runCatching { Nbcore.networkChanged() }
        }
        if (!Prefs.autoSelect.value || !Prefs.autoSelectWatch.value) return
        if (now - lastWakeCheck < 30_000) return // unlocking several times is one check
        lastWakeCheck = now
        wakeJob?.cancel()
        wakeJob = scope.launch {
            delay(1_500) // the radio wakes with the screen
            if (Box.status.value != Status.Started) return@launch
            when (AutoSelect.selectedWorks()) {
                true -> {
                    watchFailures = 0
                    return@launch
                }
                null -> return@launch // not checked: the count of misses stays as it is
                false -> {}
            }
            delay(3_000)
            if (Box.status.value != Status.Started || AutoSelect.selectedWorks() != false) return@launch
            Log.i(TAG, "the node does not answer ($why): picking another")
            when (val r = AutoSelect.check()) {
                AutoSelect.Outcome.Kept, AutoSelect.Outcome.Unchecked -> {}
                is AutoSelect.Outcome.Switched -> {
                    watchFailures = 0
                    Box._notice.value = switchedNotice(r)
                }
                is AutoSelect.Outcome.NoNode -> Box._notice.value = r.message
            }
        }
    }

    private var watchJob: Job? = null

    /**
     * "Also switch while connected": every five minutes with the screen on,
     * test the node in use; after two failures in a row pick another one.
     *
     * It runs in a job of its own (watchJob) and can take minutes: waiting
     * for its turn, then the tests, which cancelling the job does not
     * interrupt. So what it found only counts while the core it looked at is
     * still the one that runs: not after the VPN stopped, and not after a
     * reload (another node picked by hand, settings changed), which starts
     * another core instance.
     */
    private suspend fun watchNode() {
        if (!Prefs.autoSelect.value || !Prefs.autoSelectWatch.value) return
        if (!service.getSystemService(PowerManager::class.java).isInteractive) return
        val job = currentCoroutineContext()[Job]
        val core = Box.coreStartedAt
        val same = { job?.isActive != false && Box.runner === this && Box.status.value == Status.Started && Box.coreStartedAt == core }
        if (!same()) return
        val works = AutoSelect.selectedWorks()
        if (!same()) return
        when (works) {
            true -> {
                watchFailures = 0
                return
            }
            null -> return // not checked: neither a miss nor a reason to forget the misses before it
            false -> {}
        }
        if (++watchFailures < 2) return // one miss can be a hiccup
        // (it selects nothing once the core is another one; a switch it makes reloads the core
        // itself, so from here on only the stop is looked at)
        val r = AutoSelect.check(same)
        if (job?.isActive == false || Box.runner !== this || Box.status.value != Status.Started) return
        when (r) {
            AutoSelect.Outcome.Kept -> watchFailures = 0
            // the miss was real, but nothing could be tried in its place: the next look tries again
            AutoSelect.Outcome.Unchecked -> watchFailures--
            is AutoSelect.Outcome.Switched -> {
                watchFailures = 0
                Box._notice.value = switchedNotice(r)
            }
            // (said about the core that was looked at only)
            is AutoSelect.Outcome.NoNode -> if (watchFailures == 2 && same()) Box._notice.value = r.message
        }
    }

    private fun switchedNotice(r: AutoSelect.Outcome.Switched) =
        if (r.from.isEmpty()) T("已自动选择 %s（%d ms）", r.to, r.ms) else T("%s 连不上，已换到 %s（%d ms）", r.from, r.to, r.ms)

    /** The apps the VPN takes, as given to the system when it was set up. */
    private var scope0 = ""

    private fun scopeKey() = Prefs.routeScope.value + "|" + Prefs.perAppMode.value + "|" + Prefs.perAppList.value.sorted().joinToString(",")

    /**
     * B3: the apps of the VPN changed since it was set up. The system keeps
     * the list of the VPN it has, so a reload does not change it: the VPN must
     * be set up again (Box.reloadIfRunning).
     */
    fun scopeChanged() = isVpn && scope0.isNotEmpty() && scope0 != scopeKey()

    private fun closeConnections() {
        val c = Libbox.newCommandClient(QuietHandler(), CommandClientOptions())
        runCatching {
            c.connect()
            c.closeConnections()
        }.onFailure { Log.w(TAG, "close connections", it) }
        runCatching { c.disconnect() }
    }

    private fun needsOwner(config: String) = Prefs.showApps.value || config.contains("\"package_name\"")

    private fun overrideOptions() = OverrideOptions().apply {
        // NextBox itself must stay inside the VPN: the TUN stack's TCP
        // listener lives in this process, and its replies only reach the
        // apps through the TUN interface. Latency tests are not slowed down
        // by this: nbcore routes every node server direct.
        val list = Prefs.perAppList.value - service.packageName
        if (Prefs.routeScope.value == Prefs.SCOPE_APPS) {
            if (Prefs.perAppMode.value == Prefs.APPS_EXCLUDE) {
                if (list.isNotEmpty()) excludePackage = StringArray(list.toList())
            } else {
                // also with nothing selected: a VPN that names no app takes
                // every app, the opposite of "only the selected ones"
                includePackage = StringArray((list + service.packageName).toList())
            }
        }
    }

    private fun registerReceiver() {
        if (receiverRegistered) return
        ContextCompat.registerReceiver(
            service, receiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        receiverRegistered = true
    }

    private fun refreshUsage() {
        usage = runCatching { NbJson.decodeFromString<UsageReport>(Nbcore.usage(Prefs.billingDay.value)) }.getOrDefault(usage)
    }

    // ---------------------------------------------------------------- status stream

    private suspend fun connectStatus() {
        if (client != null || Box.status.value != Status.Started) return
        val c = Libbox.newCommandClient(
            StatusHandler(),
            CommandClientOptions().apply {
                addCommand(Libbox.CommandStatus)
                // the hint when a node's address cannot be looked up (nbcore NodeLookupFailed)
                addCommand(Libbox.CommandLog)
                // which member a policy group in use picks
                if (policy != null) addCommand(Libbox.CommandGroup)
                // the traffic of each app (A10), when connections are looked up by app
                if (Prefs.showApps.value) addCommand(Libbox.CommandConnections)
                statusInterval = 1_000_000_000L
            },
        )
        // the server may need a moment after a (re)start
        repeat(10) {
            if (runCatching { c.connect() }.isSuccess) {
                client = c
                return
            }
            delay(200)
        }
    }

    private fun disconnectStatus() {
        val c = client ?: return
        client = null
        runCatching { c.disconnect() }
    }

    private fun onStatus(m: StatusMessage) {
        val up = m.uplinkTotal
        val down = m.downlinkTotal
        // totals restart from zero after a reload
        val dUp = if (up >= lastUp) up - lastUp else up
        val dDown = if (down >= lastDown) down - lastDown else down
        lastUp = up
        lastDown = down
        // only what went through the proxy counts towards the node
        val pUp = Nbtest.proxyUplink()
        val pDown = Nbtest.proxyDownlink()
        val nUp = (pUp - lastProxyUp).coerceAtLeast(0)
        val nDown = (pDown - lastProxyDown).coerceAtLeast(0)
        lastProxyUp = pUp
        lastProxyDown = pDown
        if (dUp > 0 || dDown > 0 || nUp > 0 || nDown > 0) {
            Nbcore.addTraffic(nodeId, nUp, nDown, dUp, dDown)
            usage = usage.copy(
                today = usage.today.copy(up = usage.today.up + dUp, down = usage.today.down + dDown),
                period = usage.period.copy(up = usage.period.up + dUp, down = usage.period.down + dDown),
            )
        }
        Box._core.value = Box.CoreStats(m.memory, m.goroutines, m.connectionsIn)
        val speed = Speed(m.uplink, m.downlink)
        val session = Speed(Box.session.value.up + dUp, Box.session.value.down + dDown)
        Box._speed.value = speed
        Box._session.value = session
        Box._history.value = (Box.history.value + speed).takeLast(60)
        notifier.update(label(), speed, session, usage)
    }

    private inner class StatusHandler : QuietHandler() {
        override fun writeStatus(message: StatusMessage) = onStatus(message)
        override fun writeLogs(messageList: LogIterator?) {
            val it = messageList ?: return
            while (it.hasNext()) {
                val msg = it.next().message.orEmpty()
                // the lines around a stall go into its record
                runCatching { Nbcore.stallLog(msg) }
                // the node does not get to the remote DNS: said once in a while (nbcore RemoteDNSDown)
                if ("did not answer" in msg) runCatching { Nbcore.remoteDNSDown(msg) }.getOrDefault("").takeIf { it.isNotEmpty() }?.let { Box._notice.value = it }
                if ("lookup " !in msg) continue
                val hit = runCatching { Nbcore.nodeLookupFailed(msg) }.getOrDefault("")
                if (hit.isEmpty()) continue
                runCatching { NbJson.parseToJsonElement(hit).jsonObject }.getOrNull()?.let { o ->
                    // the nodes with that name show 解析失败 instead of a timeout
                    val ids = (o["nodes"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { it.jsonPrimitive.longOrNull }.orEmpty()
                    if (ids.isNotEmpty()) Repo.markLookupFailed(ids)
                    if (o["warn"]?.jsonPrimitive?.content != "true") return@let
                    val gid = o["groupId"]?.jsonPrimitive?.longOrNull ?: return@let
                    Box._lookupHint.value = gid to o["host"]?.jsonPrimitive?.content.orEmpty()
                }
            }
        }
        override fun writeGroups(message: OutboundGroupIterator?) = onGroups(message)
        override fun writeConnectionEvents(events: ConnectionEvents?) {
            events?.let { AppTraffic.onEvents(it) }
        }
    }

    // ---------------------------------------------------------------- CommandServerHandler

    override fun serviceStop() = stop()

    override fun serviceReload() = reload()

    override fun getSystemProxyStatus(): SystemProxyStatus = SystemProxyStatus()

    override fun setSystemProxyEnabled(enabled: Boolean) {}

    override fun triggerNativeCrash() {}

    override fun writeDebugMessage(message: String?) {
        Log.d("sing-box", message.orEmpty())
    }

    override fun connectSSHAgent(): Int = -1

    companion object {
        /** The screen was dark this long: its coming on counts as a waking (resetAfterWake). */
        private const val WAKE_RESET_AFTER_MS = 10 * 60_000L
        private const val TAG = "BoxRunner"
    }
}
