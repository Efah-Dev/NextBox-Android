package dev.efah.nextbox.data

import android.content.Context
import dev.efah.nextbox.bg.Box
import dev.efah.nextbox.nbcore.LatencyHandler
import dev.efah.nextbox.nbcore.Nbcore
import dev.efah.nextbox.nbtest.LatencyHandler as NbtestHandler
import dev.efah.nextbox.nbcore.SpeedHandler
import dev.efah.nextbox.nbtest.Nbtest
import dev.efah.nextbox.ui.T
import java.io.File
import java.util.TimeZone
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.put

/**
 * The app's single source of data: a thin, coroutine friendly wrapper around
 * nbcore. Every write refreshes the exposed flows; changes that affect the
 * running core reload it.
 */
object Repo {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state.asStateFlow()

    private val _profiles = MutableStateFlow<List<Profile>>(emptyList())
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    /**
     * The nodes of every group, in each group's order: the group card shows
     * its figures from them, and switching groups shows the new group's
     * nodes at once (selectGroupNow) instead of waiting for the store.
     */
    private val _allNodes = MutableStateFlow<List<Profile>>(emptyList())
    val allNodes: StateFlow<List<Profile>> = _allNodes.asStateFlow()

    /** Changes one node in both lists (a test result arriving). */
    /** Nodes whose server name the core could not look up: shown as 解析失败 (saved by nbcore). */
    fun markLookupFailed(ids: List<Long>) {
        val msg = T("解析失败")
        updateNodes(ids.toSet()) { it.copy(latency = -1, latencyError = msg) }
    }

    private fun updateNode(id: Long, change: (Profile) -> Profile) = updateNodes(setOf(id), change)

    /**
     * Changes the nodes [ids] in both lists, each list built once for all of them: the results
     * of a test come in by the dozen, and a list built anew for every one of them (two lists of
     * 2000 nodes, 2000 times) kept the page busy. A list that holds none of them stays the one
     * it is, so a page that shows another group is not drawn again.
     */
    private fun updateNodes(ids: Set<Long>, change: (Profile) -> Profile) {
        if (ids.isEmpty()) return
        val apply = { list: List<Profile> -> if (list.none { it.id in ids }) list else list.map { if (it.id in ids) change(it) else it } }
        _profiles.update(apply)
        _allNodes.update(apply)
    }

    /**
     * Shows another group at once from the nodes in memory (the group card's
     * swipe), then saves the choice in the background.
     */
    fun selectGroupNow(id: Long) {
        if (_state.value.currentGroupId == id) return
        _state.update { it.copy(currentGroupId = id) }
        _profiles.value = _allNodes.value.filter { it.groupId == id }
        scope.launch { selectGroup(id) }
    }

    /** Nodes whose latency test is in progress. */
    private val _testing = MutableStateFlow<Set<Long>>(emptySet())
    val testing: StateFlow<Set<Long>> = _testing.asStateFlow()
    /** How many nodes the latency test that runs was started with (0 when none runs): with [testing], how far it is. */
    private val _testTotal = MutableStateFlow(0)
    val testTotal: StateFlow<Int> = _testTotal.asStateFlow()

    /**
     * The download speed test in progress (null when none): the nodes still
     * waiting, the one being measured with its live speed, and the progress.
     */
    data class SpeedRun(val total: Int = 0, val done: Int = 0, val current: Long = 0, val live: Long = 0, val waiting: Set<Long> = emptySet())
    private val _speedRun = MutableStateFlow<SpeedRun?>(null)
    val speedRun: StateFlow<SpeedRun?> = _speedRun.asStateFlow()

    /** Latencies measured since the app started, of nodes in any group (the node lists only hold the current group). */
    private val _latencies = MutableStateFlow<Map<Long, Int>>(emptyMap())
    val latencies: StateFlow<Map<Long, Int>> = _latencies.asStateFlow()

    lateinit var ruleSetDir: String
        private set

    fun init(context: Context) {
        val dir = File(context.filesDir, "data")
        ruleSetDir = File(dir, "rule-set").path
        Nbcore.open(dir.path)
        val tz = TimeZone.getDefault()
        Nbcore.setTimeZone(tz.id, tz.getOffset(System.currentTimeMillis()) / 1000)
        refreshNow()
        // 2.0 routes like NextBox for Windows: the rules are checked in the
        // order the user gives them. Data of a 1.x version (which marked
        // route_v2) gets its rules in the order the old route path checked
        // them, once, so that traffic goes where it went before; "all direct"
        // is a routing mode now, no longer a scope.
        if (!Prefs.shown("route_v3")) {
            if (Prefs.shown("route_v2")) {
                runCatching { Nbcore.migrateRoute(Prefs.routeScope.value == Prefs.SCOPE_DIRECT) }
            }
            if (Prefs.routeScope.value == Prefs.SCOPE_DIRECT) Prefs.setRouteScope(Prefs.SCOPE_GLOBAL)
            Prefs.markShown("route_v2")
            Prefs.markShown("route_v3")
            refreshNow()
        }
        // 2.2.1: the test method is a shared setting (backups carry it both ways)
        Prefs.takeLegacyTestMode()?.let { mode ->
            runCatching { Nbcore.saveSettings(buildJsonObject { put("testMode", mode) }.toString()) }
            refreshNow()
        }
    }

    /** Android-only switches passed to nbcore.BuildConfig. */
    fun coreOptions(): String = buildJsonObject {
        put("fakeIP", Prefs.fakeIp.value)
        put("findProcess", Prefs.showApps.value)
        if (dev.efah.nextbox.BuildConfig.DEBUG) {
            // debug builds keep a full core log (see bg.DebugLog)
            put("logLevel", "debug")
            put("logFile", dev.efah.nextbox.bg.DebugLog.file.path)
        } else {
            put("logLevel", "warn")
        }
    }.toString()

    fun buildConfig(): String = Nbcore.buildConfig(ruleSetDir, coreOptions())

    /**
     * The configuration as it would be built now, only to compare with an earlier one (see
     * reloadIfConfigChanges). Two of [buildConfig] always differ: each has a new port and
     * password for the exit check.
     */
    private fun configPrint(): String = Nbcore.configPrint(ruleSetDir, coreOptions())

    /** The selected node as lists show it: its name with the flag of its region ("" when none). */
    fun selectedNodeLabel(): String = runCatching {
        val id = _state.value.selectedId
        if (id == 0L) "" else NbJson.decodeFromString<Profile>(Nbcore.profile(id)).let { dev.efah.nextbox.ui.flagged(it.name, it.region) }
    }.getOrDefault("")

    private fun refreshNow() {
        val st = NbJson.decodeFromString<AppState>(Nbcore.state())
        _state.value = st
        // the switch can also change on the rules page or by importing a backup
        if (st.settings.bypassCn != Prefs.bypassCn.value) Prefs.setBypassCn(st.settings.bypassCn)
        // all groups at once (the group card, instant switching); the current group's are among them, in its order
        val all = NbJson.decodeFromString<List<Profile>>(Nbcore.profiles(0))
        _allNodes.value = all
        _profiles.value = all.filter { it.groupId == st.currentGroupId }
        _schemes.value = runCatching { NbJson.decodeFromString<SchemesInfo>(Nbcore.schemes()) }.getOrDefault(SchemesInfo())
    }

    // ---------------------------------------------------------------- routing schemes (3.1)

    private val _schemes = MutableStateFlow(SchemesInfo())
    val schemes: StateFlow<SchemesInfo> = _schemes.asStateFlow()

    /** Makes a scheme the one in use; a running core follows. */
    suspend fun useScheme(id: Long): Result<Unit> = schemeCall { Nbcore.useScheme(id) }

    /** A new scheme, a copy of [copyOf] or an empty one (below 0); it is used at once. */
    suspend fun addScheme(name: String, copyOf: Long): Result<Long> = schemeCall { Nbcore.addScheme(name, copyOf) }

    suspend fun renameScheme(id: Long, name: String): Result<Unit> = call { Nbcore.renameScheme(id, name) }

    suspend fun deleteScheme(id: Long): Result<Unit> = schemeCall { Nbcore.deleteScheme(id) }

    /** Moves the rules of subscriptions out of the schemes they were mixed into; says what it did. */
    suspend fun splitSchemes(): Result<String> = schemeCall { Nbcore.splitSchemes() }

    private suspend fun <T> schemeCall(block: () -> T): Result<T> {
        val r = call(block)
        if (r.isSuccess) Box.reloadIfRunning()
        return r
    }

    /** The front and landing proxy of a group (前置代理, 落地代理); 0 = none. */
    suspend fun setGroupThrough(id: Long, front: Long, landing: Long): Result<Unit> = reloadIfConfigChanges { call { Nbcore.setGroupThrough(id, front, landing) } }

    /** Runs a nbcore call on the IO dispatcher, then refreshes the flows. */
    suspend fun <T> call(block: () -> T): Result<T> = withContext(Dispatchers.IO) {
        val r = runCatching(block)
        runCatching { refreshNow() }
        r
    }

    // ---------------------------------------------------------------- settings

    /** Merges the given keys into settings.json; reloads the core when it runs. */
    suspend fun updateSettings(patch: JsonObject, reload: Boolean = true): Result<Unit> {
        val r = call { Nbcore.saveSettings(patch.toString()) }
        if (r.isSuccess && reload) Box.reloadIfRunning()
        return r
    }

    /** The routing mode, as on NextBox for Windows: "global", "rule" or "direct". */
    suspend fun setRouteMode(mode: String): Result<Unit> {
        val r = call { Nbcore.setRouteMode(mode) }
        if (r.isSuccess) Box.reloadIfRunning()
        return r
    }

    /**
     * Switches the "bypass mainland China" step (the "cn" scene). It is a step
     * of rule mode, so switching it on in global mode switches to rule mode
     * (with no rules of your own that routes like global mode plus the bypass).
     */
    suspend fun setBypass(on: Boolean): Result<Unit> {
        Prefs.setBypassCn(on)
        val s = _state.value.settings
        if (on && s.routeMode == "global") call { Nbcore.setRouteMode("rule") }
        return saveRules(s.rules, s.scenes.map { if (it.id == "cn") it.copy(enabled = on) else it })
    }

    // ---------------------------------------------------------------- groups & nodes

    suspend fun selectGroup(id: Long) = call { Nbcore.setCurrentGroup(id) }

    /** Saves the order the group chips were dragged into. */
    suspend fun reorderGroups(ids: List<Long>) = call { Nbcore.reorderGroups(ids.joinToString(",")) }

    suspend fun select(id: Long): Result<Unit> {
        val r = call { Nbcore.setSelected(id) }
        if (r.isSuccess) Box.reloadIfRunning()
        return r
    }

    suspend fun importText(text: String): Result<String> =
        call { Nbcore.importText(text, _state.value.currentGroupId) }

    suspend fun addGroup(name: String) = call { Nbcore.addGroup(name) }

    suspend fun editGroup(g: Group, name: String, url: String, userAgent: String = g.userAgent) = call { Nbcore.editGroup(g.id, name, url, userAgent) }

    suspend fun deleteGroup(id: Long) = reloadIfConfigChanges { call { Nbcore.deleteGroup(id) } }

    /** A subscription's name, links (one a line), User-Agent and whether updates keep what still works (3.0.6). */
    suspend fun editSubscription(g: Group, name: String, links: String, userAgent: String, keepWorking: Boolean) =
        call { Nbcore.editSubscription(g.id, name, links, userAgent, keepWorking) }

    /** The address a dated link is read from today ("" for a link without dates). */
    fun linkToday(link: String): String = runCatching { Nbcore.linkToday(link) }.getOrDefault("")

    /** Gives the nodes their star or takes it away. */
    suspend fun setFavorite(ids: Collection<Long>, on: Boolean): Result<Unit> =
        call { Nbcore.setFavorite(ids.joinToString(",", "[", "]"), on) }

    /** [userAgent]: the one this subscription is downloaded with ("" follows the settings). */
    suspend fun addSubscription(name: String, url: String, userAgent: String = ""): Result<String> =
        if (userAgent.isBlank()) call { Nbcore.addSubscription(name, url, Box.subscriptionProxy()) }
        else call { NbJson.decodeFromString<SubscriptionAdd>(Nbcore.addSubscriptionUA(url, name, userAgent.trim(), Box.subscriptionProxy())).message }

    suspend fun updateSubscription(groupId: Long): Result<String> = reloadIfConfigChanges { fetchSubscription(groupId) }

    /** The update itself; whoever calls it sees to the running core (reloadIfConfigChanges). */
    private suspend fun fetchSubscription(groupId: Long): Result<String> = call { Nbcore.updateSubscription(groupId, Box.subscriptionProxy()) }

    /** A message for the user from work that goes on after the page that started it. */
    class Notice(val text: String, val ok: Boolean?, val skipped: Skipped? = null, val deduped: Deduped? = null) // ok null: neither a success nor a failure

    /**
     * The duplicate nodes the update of the group that just ended left out; null when it left
     * none (or duplicates are kept). The core forgets what an earlier update left out when the
     * next one of the group ends, so right after an update this is that update's.
     */
    fun deduped(groupId: Long): Deduped? = runCatching {
        Nbcore.deduped(groupId).takeIf { it.isNotEmpty() }?.let { NbJson.decodeFromString(Deduped.serializer(), it) }
    }.getOrNull()?.takeIf { it.count > 0 && it.groupId == groupId }

    /** The list the page shows (which duplicates an update left out); null: no page. */
    private val _dedupedShown = MutableStateFlow<Deduped?>(null)
    val dedupedShown: StateFlow<Deduped?> = _dedupedShown.asStateFlow()
    fun showDeduped(d: Deduped?) { _dedupedShown.value = d }

    /** What the import that just ended left out (once); null when it took everything. */
    fun takeSkipped(): Skipped? = runCatching {
        Nbcore.takeSkipped().takeIf { it.isNotEmpty() }?.let { NbJson.decodeFromString(Skipped.serializer(), it) }
    }.getOrNull()?.takeIf { it.count > 0 }

    /** The list the sheet shows (which nodes were not imported and why); null: no sheet. */
    private val _skippedShown = MutableStateFlow<Skipped?>(null)
    val skippedShown: StateFlow<Skipped?> = _skippedShown.asStateFlow()
    fun showSkipped(s: Skipped?) { _skippedShown.value = s }

    private val _notices = MutableSharedFlow<Notice>(extraBufferCapacity = 8)
    val notices: SharedFlow<Notice> = _notices

    /** Subscriptions being downloaded: group ids, [ADDING] for a new one. */
    private val _updating = MutableStateFlow<Set<Long>>(emptySet())
    val updating: StateFlow<Set<Long>> = _updating.asStateFlow()
    const val ADDING = -1L

    /** A Clash subscription whose other parts are still to be chosen, after it was added or updated. */
    private val _clashAsk = MutableStateFlow<Pair<Long, ClashInfo>?>(null)
    val clashAsk: StateFlow<Pair<Long, ClashInfo>?> = _clashAsk.asStateFlow()

    fun askClash(groupId: Long, info: ClashInfo) { _clashAsk.value = groupId to info }

    fun clashAnswered() { _clashAsk.value = null }

    /**
     * Updates a subscription without holding up the app: the nodes page shows
     * it on the group's card ([updating]) and the result comes as a [Notice].
     */
    // 更新全部订阅 (the pull on the list of subscriptions): how far it is, null when none runs
    private val _updateAll = MutableStateFlow<Pair<Int, Int>?>(null)
    val updateAll: StateFlow<Pair<Int, Int>?> = _updateAll.asStateFlow()

    /**
     * Updates every subscription, several at a time (3.1), the way one is updated by hand; says
     * at the end how many came through. (A subscription never asked about its Clash parts is
     * not asked here: several dialogs in a row would come up.)
     */
    fun updateAllInBackground() {
        if (_updateAll.value != null) return
        val subs = _state.value.groups.filter { it.isSubscription }.map { it.id }
        if (subs.isEmpty()) {
            _notices.tryEmit(Notice(T("还没有订阅"), null))
            return
        }
        _updateAll.value = 0 to subs.size
        scope.launch {
            var ok = 0
            val failed = mutableListOf<Long>()
            try {
                // the running core is reloaded once, after the last of them (3.0.6): reloaded
                // after each, it cut off the download of the next
                reloadIfConfigChanges {
                    // (3.1) downloaded several at a time and applied in their order: one that
                    // did not answer used to hold up all the others for its whole timeout
                    val now = subs.filter { it !in _updating.value } // the others are being updated by hand
                    _updating.update { it + now }
                    try {
                        // each is shown done the moment it ends: one that does not answer keeps only itself waiting
                        val ended = java.util.concurrent.atomic.AtomicInteger(subs.size - now.size)
                        val each = object : dev.efah.nextbox.nbcore.SubProgress {
                            override fun done(id: Long, failed: Boolean) {
                                _updating.update { it - id }
                                _updateAll.value = ended.incrementAndGet() to subs.size
                                runCatching { refreshNow() }
                            }
                        }
                        val went = call { NbJson.decodeFromString<List<SubUpdate>>(Nbcore.updateSubscriptionsEach(now.joinToString(",", "[", "]"), Box.subscriptionProxy(), each)) }
                        went.getOrNull()?.forEach { if (it.error.isEmpty()) ok++ else failed += it.id } ?: run { failed += now }
                    } finally {
                        _updating.update { it - now.toSet() }
                    }
                    _updateAll.value = subs.size to subs.size
                }
            } finally {
                _updateAll.value = null
            }
            // which one failed is said by name; why is on its row
            val first = _state.value.groups.firstOrNull { it.id == failed.firstOrNull() }?.displayName.orEmpty()
            _notices.tryEmit(
                when {
                    failed.isEmpty() -> Notice(T("%d 个订阅已更新", ok), true)
                    failed.size == 1 -> Notice(T("%d 个已更新，「%s」失败", ok, first), ok > 0)
                    else -> Notice(T("%d 个已更新，「%s」等 %d 个失败", ok, first, failed.size), ok > 0)
                },
            )
        }
    }

    fun updateInBackground(groupId: Long) {
        if (groupId in _updating.value) return
        _updating.update { it + groupId }
        scope.launch {
            try {
                updateSubscription(groupId)
                    .onSuccess { _notices.tryEmit(Notice(it, true, takeSkipped(), deduped(groupId))); askClashOnce(groupId) }
                    .onFailure { _notices.tryEmit(Notice(T("更新失败：") + (it.message ?: T("未知错误")), false)) }
            } finally {
                _updating.update { it - groupId }
            }
        }
    }

    /** Adds a subscription in the background, as [updateInBackground]; the new group becomes the current one. */
    fun addInBackground(name: String, url: String, userAgent: String = "") {
        _updating.update { it + ADDING }
        scope.launch {
            try {
                addSubscription(name, url, userAgent)
                    // (the new group is the current one now)
                    .onSuccess { _notices.tryEmit(Notice(it, true, takeSkipped(), deduped(_state.value.currentGroupId))); askClashOnce(_state.value.currentGroupId) }
                    .onFailure { _notices.tryEmit(Notice(T("获取订阅失败：") + (it.message ?: T("未知错误")), false)) }
            } finally {
                _updating.update { it - ADDING }
            }
        }
    }

    /**
     * Adds a subscription from the clipboard, a scan or a link. [name]: the one the user typed
     * or the link itself carries (Classified.named), else "": the subscription is then called
     * what its server calls it, else by the host of its address, and nobody is asked.
     */
    fun addAuto(url: String, name: String, userAgent: String = "") {
        _updating.update { it + ADDING }
        scope.launch {
            try {
                call { NbJson.decodeFromString<SubscriptionAdd>(Nbcore.addSubscriptionUA(url, name, userAgent, Box.subscriptionProxy())) }
                    .onSuccess { r ->
                        _notices.tryEmit(Notice(r.message, true, deduped = deduped(_state.value.currentGroupId)))
                        askClashOnce(_state.value.currentGroupId)
                    }
                    .onFailure { _notices.tryEmit(Notice(T("获取订阅失败：") + (it.message ?: T("未知错误")), false)) }
            } finally {
                _updating.update { it - ADDING }
            }
        }
    }

    @kotlinx.serialization.Serializable
    private data class SubscriptionAdd(val message: String = "")

    @kotlinx.serialization.Serializable
    private data class SubUpdate(val id: Long = 0, val message: String = "", val error: String = "")

    /** Asks about a Clash subscription's other parts the first time only. */
    private suspend fun askClashOnce(groupId: Long) {
        clashPreview(groupId).getOrNull()?.takeIf { it.current == null }?.let { askClash(groupId, it) }
    }

    /** Reads a subscription again for the choice of its other parts; null result: it has none. */
    fun reviewClash(groupId: Long) {
        if (groupId in _updating.value) return
        _updating.update { it + groupId }
        scope.launch {
            try {
                clashPreview(groupId, fetch = true)
                    .onSuccess { info -> if (info == null) _notices.tryEmit(Notice(T("这个订阅不是 Clash 格式，没有分组和规则可以导入"), null)) else askClash(groupId, info) }
                    .onFailure { _notices.tryEmit(Notice(it.message ?: T("读取失败"), false)) }
            } finally {
                _updating.update { it - groupId }
            }
        }
    }

    /**
     * What the Clash parts of a subscription would make; null when it has none.
     * Without [fetch] only its last update is looked at.
     */
    suspend fun clashPreview(groupId: Long, fetch: Boolean = false): Result<ClashInfo?> = withContext(Dispatchers.IO) {
        runCatching { Nbcore.clashPreview(groupId, fetch, Box.subscriptionProxy()).takeIf { it.isNotEmpty() }?.let { NbJson.decodeFromString<ClashInfo>(it) } }
    }

    /** The subscription's own DNS (empty values: the global DNS). */
    /** For each override in [list], the nodes it looks up the server name of ("含 N 个节点"). */
    suspend fun overrideHits(list: List<DnsOverride>): List<OverrideHits> = withContext(Dispatchers.IO) {
        runCatching {
            val js = NbJson.encodeToString(kotlinx.serialization.builtins.ListSerializer(DnsOverride.serializer()), list)
            NbJson.decodeFromString(kotlinx.serialization.builtins.ListSerializer(OverrideHits.serializer()), Nbcore.dnsOverrideHits(js))
        }.getOrDefault(emptyList())
    }

    // a group whose edit dialog should open (the hint when a node's address could not be looked up)
    private val _editGroup = MutableStateFlow<Long?>(null)
    val editGroup: StateFlow<Long?> = _editGroup.asStateFlow()
    fun requestEditGroup(id: Long?) {
        _editGroup.value = id
    }

    suspend fun setGroupDns(groupId: Long, remote: String, resolver: String): Result<Unit> {
        val r = call { Nbcore.setGroupDNS(groupId, remote, resolver) }
        if (r.isSuccess) Box.reloadIfRunning()
        return r
    }

    /** Switches a subscription between the DNS it names and the global one. */
    suspend fun useSubscriptionDns(groupId: Long, on: Boolean): Result<Unit> {
        val r = call { Nbcore.useSubscriptionDNS(groupId, on) }
        if (r.isSuccess) Box.reloadIfRunning()
        return r
    }

    /** Takes over the chosen parts of a Clash subscription, now and on every update. */
    suspend fun applyClash(groupId: Long, opt: ClashImport): Result<String> = reloadIfConfigChanges {
        call { Nbcore.applyClash(groupId, NbJson.encodeToString(ClashImport.serializer(), opt), Box.subscriptionProxy()) }
    }

    /** Where the connected node's traffic leaves; takes a few seconds. */
    suspend fun checkExit(): Result<ExitInfo> = withContext(Dispatchers.IO) {
        runCatching { NbJson.decodeFromString<ExitInfo>(Nbcore.checkExit()) }
    }

    /**
     * The last exit check, kept here rather than on the home page, so that
     * coming back to the page (from settings, or into the app) shows it
     * instead of checking again. [session] is the connection it belongs to
     * (Box.startedAt): a new connection checks anew.
     */
    data class ExitState(val nodeId: Long, val session: Long, val info: ExitInfo?, val checking: Boolean, val at: Long) {
        val ok: Boolean get() = info != null && info.error.isEmpty()
        /** How long a result stands: 5 minutes, 30 seconds after a failure. */
        val validFor: Long get() = if (ok) 5 * 60_000L else 30_000L
    }

    private val _exit = MutableStateFlow<ExitState?>(null)
    val exit: StateFlow<ExitState?> = _exit.asStateFlow()
    // the node and connection pairs being checked: one check each, while a
    // check of a node switched away from never holds up the new node's
    private val exitRunning = java.util.concurrent.ConcurrentHashMap.newKeySet<Pair<Long, Long>>()

    /** Milliseconds until the result for this node and connection is due again; 0 = now. */
    fun exitDueIn(nodeId: Long, session: Long): Long {
        val e = _exit.value ?: return 0
        if (e.nodeId != nodeId || e.session != session || e.info == null) return 0
        return (e.at + e.validFor - System.currentTimeMillis()).coerceAtLeast(0)
    }

    /**
     * Checks again when the result is due (or [force]). When the node does
     * not answer, once more 3 seconds later before that is shown: right after
     * connecting or switching, the first request (no DNS cache, new
     * handshakes) is the slowest.
     */
    suspend fun refreshExit(nodeId: Long, session: Long, force: Boolean = false) {
        val key = nodeId to session
        if (!exitRunning.add(key)) return
        fun mine() = _exit.value.let { it == null || (it.nodeId == nodeId && it.session == session) }
        try {
            if (!force && exitDueIn(nodeId, session) > 0) return
            val prev = _exit.value?.takeIf { it.nodeId == nodeId && it.session == session }
            _exit.value = ExitState(nodeId, session, prev?.info, checking = true, at = prev?.at ?: 0)
            val check = suspend { checkExit().getOrElse { ExitInfo(latency = -1, error = it.message ?: T("检测失败")) } }
            var info = check()
            if (!info.nodeWorks && mine()) {
                kotlinx.coroutines.delay(3000)
                if (mine()) info = check()
            }
            if (info.error.isNotEmpty() || info.testError.isNotEmpty()) {
                dev.efah.nextbox.bg.DebugLog.note("exit check: " + info.log.ifEmpty { info.error })
            }
            // a node or connection that took over meanwhile shows its own
            if (mine()) _exit.value = ExitState(nodeId, session, info, checking = false, at = System.currentTimeMillis())
        } finally {
            exitRunning.remove(key)
        }
    }

    /**
     * Runs a change of the node list (a subscription's update, a node edited
     * or deleted) and, while connected, reloads the core when the
     * configuration it would now build differs: a node's address, port or
     * password changed, or the node servers the route sends direct. Without
     * it the core keeps using the old node until the user reconnects: not only
     * the selected node is in the configuration, the members of policy groups,
     * front and landing proxies and the hops of chains are too.
     */
    private suspend fun <T> reloadIfConfigChanges(block: suspend () -> T): T {
        val before = if (Box.isRunning) withContext(Dispatchers.IO) { runCatching { configPrint() }.getOrNull() } else null
        val result = block()
        if (before != null && Box.isRunning) {
            val after = withContext(Dispatchers.IO) { runCatching { configPrint() }.getOrNull() }
            if (after != null && after != before) Box.reloadIfRunning()
        }
        return result
    }

    private val autoUpdating = java.util.concurrent.atomic.AtomicBoolean(false)
    private val lastAttempt = HashMap<Long, Long>()

    /**
     * Updates subscriptions older than the configured interval. Runs when the
     * app starts and every few minutes while connected; a failed update is
     * retried at most once an hour.
     */
    suspend fun autoUpdateSubscriptions() = withContext(Dispatchers.IO) {
        val hours = Prefs.subAutoHours.value
        if (hours <= 0 || !autoUpdating.compareAndSet(false, true)) return@withContext
        try {
            val now = System.currentTimeMillis() / 1000
            val due = _state.value.groups.filter {
                it.isSubscription && now - it.updatedAt >= hours * 3600L && now - (lastAttempt[it.id] ?: 0) >= 3600
            }
            if (due.isEmpty()) return@withContext
            reloadIfConfigChanges {
                due.forEach { lastAttempt[it.id] = now }
                runCatching { Nbcore.updateSubscriptions(due.joinToString(",", "[", "]") { it.id.toString() }, Box.subscriptionProxy()) }
                // nobody is watching these updates: what they left out shows on the groups' cards only
                runCatching { Nbcore.takeSkipped() }
            }
            runCatching { refreshNow() }
        } finally {
            autoUpdating.set(false)
        }
    }

    suspend fun saveProfile(p: Profile): Result<Profile> = reloadIfConfigChanges {
        call { NbJson.decodeFromString<Profile>(Nbcore.saveProfile(NbJson.encodeToString(Profile.serializer(), p))) }
    }

    suspend fun deleteProfiles(ids: Collection<Long>) = reloadIfConfigChanges { call { Nbcore.deleteProfiles(ids.joinToString(",")) } }

    /** The nodes of all groups that connect the same way as another one, each set with the one kept. */
    suspend fun findDuplicates(): List<DupSet> = withContext(Dispatchers.IO) {
        runCatching { NbJson.decodeFromString<List<DupSet>>(Nbcore.findDuplicates()) }.getOrDefault(emptyList())
    }

    /** Removes the copies and returns how many went; chains and policy groups move to the kept nodes. */
    suspend fun deleteDuplicates(): Result<Long> = reloadIfConfigChanges {
        call { Nbcore.deleteDuplicates() }
    }

    @kotlinx.serialization.Serializable
    data class DeadInfo(val count: Int = 0, val names: List<String> = emptyList(), val untested: Int = 0)

    /** What deleting a group's dead nodes (last test failed) would remove. */
    suspend fun deadNodes(groupId: Long): DeadInfo = withContext(Dispatchers.IO) {
        runCatching { NbJson.decodeFromString<DeadInfo>(Nbcore.deadNodes(groupId)) }.getOrDefault(DeadInfo())
    }

    /** Deletes them; exclude keeps them out of later updates of the subscription. */
    suspend fun deleteDeadNodes(groupId: Long, exclude: Boolean): Result<Int> = reloadIfConfigChanges {
        call { Nbcore.deleteDeadNodes(groupId, exclude) }
    }

    /** 隐藏失效节点 of a group: the nodes whose last test failed stay out of its list. */
    suspend fun setHideDead(groupId: Long, on: Boolean): Result<Unit> = call { Nbcore.setHideDead(groupId, on) }

    /** Lets the next update bring back the nodes deleted for good, and runs that update. */
    suspend fun restoreExcluded(groupId: Long): Result<Unit> = call { Nbcore.restoreExcluded(groupId) }.onSuccess { updateInBackground(groupId) }

    /** Sorts the current group by "latency", "name" or "region". */
    /** Sorts the current group by a key in a direction ("" = the normal order), remembered on the group. */
    suspend fun sortGroup(by: String, dir: String) = call { Nbcore.sortGroup(_state.value.currentGroupId, by, dir) }

    /** Puts the current group's nodes in the order the user dragged them into. */
    suspend fun reorderProfiles(ids: List<Long>) = call { Nbcore.reorderProfiles(_state.value.currentGroupId, ids.joinToString(",")) }

    suspend fun exportLinks(ids: Collection<Long>): Result<String> = call { Nbcore.exportLinks(ids.joinToString(",")) }

    /** An OpenVPN node as the text of a .ovpn profile. */
    suspend fun exportOvpn(id: Long): Result<String> = call { Nbcore.exportOVPN(id) }

    suspend fun profile(id: Long): Profile? = withContext(Dispatchers.IO) {
        if (id == 0L) null else runCatching { NbJson.decodeFromString<Profile>(Nbcore.profile(id)) }.getOrNull()
    }

    // ---------------------------------------------------------------- one test at a time

    private const val LATENCY = 0
    private const val SPEED = 1
    private const val UNLOCK = 2
    private const val QUIET = 3 // a latency test that shows no progress (auto select)

    /**
     * A test that was asked for: a latency test, a download speed test, an unlock check. One
     * runs at a time. [token] is its place in the order they were asked for, which the core goes
     * by (nbcore BeginTest): the calls of one test share it, and a test that was overtaken
     * before it got to the core does not start there.
     */
    private class TestTask(val token: Long, val kind: Int, val background: Boolean) {
        /** The user stopped it, or a test of the user's took its place. */
        @Volatile var stopped = false

        /** Set when it ends: it ran to its end, so its results say something about every node it was given. */
        @Volatile var complete = false
        lateinit var job: kotlinx.coroutines.Job
    }

    private val testTokens = java.util.concurrent.atomic.AtomicLong()
    private val testLock = Any()
    private var testTask: TestTask? = null // the test whose progress shows; read and written under testLock

    /** Whether a test runs: of any kind, one that shows no progress (auto select) included. */
    val testBusy: Boolean get() = synchronized(testLock) { testTask != null }

    /**
     * Takes the turn for a test and shows its progress ([show]); null when it has to stay out:
     *  - a test nobody asked for ([background]: auto select, a policy group's own test) never
     *    takes the place of a test that runs: it waits, or gives up this round;
     *  - a test of the user's takes the place of a background one; a latency test that of the
     *    user's own latency test (as before); and a latency or download test that of an unlock
     *    check, which has no stop button and can take minutes. The user's other tests wait for
     *    each other (one that was stopped and is only winding up holds nobody up), and the one
     *    that has to wait says so ([refused]).
     */
    private fun claimTest(kind: Int, background: Boolean, show: () -> Unit = {}): TestTask? {
        synchronized(testLock) {
            val cur = testTask
            if (cur != null) {
                val gives = cur.background || cur.stopped || (kind == LATENCY && cur.kind == LATENCY) ||
                    (cur.kind == UNLOCK && kind != UNLOCK)
                if (background || !gives) return null
                // (the core stops it when the new test gets there; it records nothing for the nodes it leaves)
                cur.stopped = true
                clearProgress(cur.kind)
            }
            show()
            return TestTask(testTokens.incrementAndGet(), kind, background).also { testTask = it }
        }
    }

    /** A test of the user's that did not get its turn is not dropped without a word. */
    private fun refused(background: Boolean) {
        if (!background) _notices.tryEmit(Notice(T("另一项测试还没结束，等它结束再试"), null))
    }

    /**
     * While connected, a node is not tested by a core of its own when that core would log in
     * to a server that takes one session a login (an OpenVPN node, nbcore store.OneSession):
     * the second session throws the running connection off. That is the node itself, a hop of
     * its chain, or the front or landing proxy its group gives it ([byId]: the nodes of every
     * group). Such a node counts as not tested, never as failed. The latency tests (the user's,
     * a policy group's own) and auto select all go by this.
     */
    fun untestable(p: Profile, byId: Map<Long, Profile>): Boolean {
        if (!Box.isRunning) return false
        fun oneSession(id: Long) = byId[id]?.type == "openvpn-client"
        return p.type == "openvpn-client" || oneSession(p.front) || oneSession(p.landing) || p.chain.any(::oneSession)
    }

    /**
     * The end of a test. Its progress goes only when it is still the one shown: a test that
     * another one took the place of used to clear the progress of the new one as it ended.
     */
    private fun endTest(t: TestTask) = synchronized(testLock) {
        if (testTask === t) {
            testTask = null
            clearProgress(t.kind)
        }
    }

    /** Changes the progress shown, when it is still this test's. */
    private inline fun TestTask.shown(change: () -> Unit) = synchronized(testLock) { if (testTask === this) change() }

    private fun clearProgress(kind: Int) {
        when (kind) {
            LATENCY -> {
                _testing.value = emptySet()
                _testTotal.value = 0
            }
            SPEED -> _speedRun.value = null
            UNLOCK -> _unlockRun.value = emptySet()
        }
    }

    /** Stops the test that runs. The nodes it had not measured keep what they showed before. */
    fun cancelTest() {
        synchronized(testLock) { testTask?.stopped = true }
        Nbcore.cancelTest()
    }

    // ---------------------------------------------------------------- latency

    /**
     * Tests the given nodes with the configured method (Settings.testMode, or
     * [mode]); UDP based protocols, chain proxies and nodes behind a front or landing proxy
     * always use the URL test (the core says which: nbcore URLOnly). Results show up in [profiles] as they arrive.
     * [sortBy] sorts the group the test was started in once the test is done: "latency", or
     * "default" for the order of the subscription (null keeps the order).
     * [onEach] also gets each result; the job (null when there is nothing to
     * test, or another test of the user's runs) ends with the test.
     */
    fun testLatency(
        all: List<Long>, sortBy: String? = null, mode: String? = null, among: List<Profile> = emptyList(),
        onEach: ((Long, Int) -> Unit)? = null,
    ): kotlinx.coroutines.Job? = latencyTest(all, sortBy, mode, among, background = false, onEach)?.job

    /**
     * The latency test (by URL) of a policy group that picks its own member (SpeedPick): shown
     * on the nodes page like the user's, but it gives way to theirs. id -> ms (-1 failed) of the
     * nodes it measured; null when the round is nothing to go by: it did not start (another
     * test runs, nothing to test) or did not run to its end (stopped, or the user's test took
     * its place).
     */
    suspend fun latencyRound(ids: List<Long>): Map<Long, Int>? {
        val out = java.util.concurrent.ConcurrentHashMap<Long, Int>()
        val task = latencyTest(ids, null, "url", emptyList(), background = true) { id, ms -> out[id] = ms } ?: return null
        task.job.join()
        return out.takeIf { task.complete }
    }

    private fun latencyTest(
        all: List<Long>, sortBy: String?, mode: String?, among: List<Profile>, background: Boolean,
        onEach: ((Long, Int) -> Unit)?,
    ): TestTask? {
        // the nodes by id, looked up once (among: nodes of other groups being tested, the node picker's)
        val known = HashMap<Long, Profile>()
        _allNodes.value.associateByTo(known) { it.id }
        among.associateByTo(known) { it.id }
        // information entries of a subscription ("剩余流量…") are not nodes; and while connected an
        // OpenVPN node is not tested by a core of its own: its server takes one session a login,
        // and the second one would throw the running connection off (3.0.6). Nor is a node that
        // is reached through one (front or landing proxy, a hop of a chain): the test core dials
        // the whole path. Since a front proxy sends its group to the URL test whatever the
        // method, that path is taken more often than it was.
        val ids = all.filter { id ->
            val p = known[id]
            p == null || (!p.info && !untestable(p, known))
        }
        if (ids.isEmpty()) {
            if (!background && all.isNotEmpty() && all.all { id -> known[id]?.let { untestable(it, known) } == true }) {
                _notices.tryEmit(Notice(T("连接着的时候不能单独测试 OpenVPN 节点，断开后再测"), null))
            }
            return null
        }
        val s = _state.value.settings
        val (urlIds, tcpIds) = if ((mode ?: s.testMode) == "url") {
            ids to emptyList()
        } else {
            // which nodes a TCP handshake cannot measure is decided in one place, the core
            // (nbcore URLOnly), for nodes of any group: reached over UDP or through another node
            // (a chain, a front or landing proxy of the group), or looked up by another DNS
            // than the direct one. When it cannot be asked, all are tested by URL.
            val only = runCatching { Nbcore.urlOnly(ids.joinToString(",")).split(",").mapNotNull { it.toLongOrNull() }.toSet() }.getOrNull()
            if (only == null) ids to emptyList() else ids.partition { it in only }
        }
        // the group the test is for: it is the one sorted afterwards, whichever the page shows by then
        val groupId = _state.value.currentGroupId
        val task = claimTest(LATENCY, background) {
            _testing.value = ids.toSet()
            _testTotal.value = ids.size
        }
        if (task == null) {
            refused(background)
            return null
        }
        // Results are shown ten times a second, all that came in meanwhile at once: shown one by
        // one (from sixteen threads), each built both node lists anew.
        val pending = java.util.concurrent.ConcurrentHashMap<Long, Pair<Int, String>>()
        fun show() {
            val batch = HashMap<Long, Pair<Int, String>>()
            for (id in pending.keys) pending.remove(id)?.let { batch[id] = it }
            if (batch.isEmpty()) return
            task.shown { _testing.update { it - batch.keys } }
            _latencies.update { m -> m + batch.mapValues { it.value.first } }
            updateNodes(batch.keys) { p -> batch[p.id]?.let { (ms, msg) -> p.copy(latency = ms, latencyError = msg) } ?: p }
        }
        fun onResult(id: Long, latency: Int, message: String) {
            onEach?.invoke(id, latency)
            pending[id] = latency to message
        }
        // what the core throws here is that the results could not be saved (they came all the same)
        val notSaved = java.util.concurrent.atomic.AtomicReference<Throwable?>()
        task.job = scope.launch {
            val showing = launch {
                while (true) {
                    kotlinx.coroutines.delay(100)
                    show()
                }
            }
            val tcp = async {
                tcpIds.isEmpty() || (!task.stopped && runCatching {
                    Nbcore.tcpPing(tcpIds.joinToString(","), task.token, background, object : LatencyHandler {
                        override fun onStart(id: Long) {}
                        override fun onResult(id: Long, latency: Int, message: String) = onResult(id, latency, message)
                    })
                }.getOrElse { notSaved.set(it); false })
            }
            val url = async {
                urlIds.isEmpty() || (!task.stopped && runCatching {
                    Nbtest.urlTest(urlIds.joinToString(","), s.testUrl, s.testTimeout, s.testConcurrency, task.token, background, object : NbtestHandler {
                        override fun onStart(id: Long) {}
                        override fun onResult(id: Long, latency: Int, message: String) = onResult(id, latency, message)
                    })
                }.getOrElse { notSaved.set(it); false })
            }
            val done = tcp.await() and url.await()
            showing.cancelAndJoin()
            show()
            task.complete = done && !task.stopped
            endTest(task)
            if (!background) notSaved.get()?.let { _notices.tryEmit(Notice(it.message ?: T("保存失败"), false)) }
            if (sortBy != null && !task.stopped) runCatching { Nbcore.sortAfterTest(groupId, sortBy) }
            runCatching { refreshNow() }
        }
        return task
    }

    /**
     * The tests nobody asked for take turns among themselves, in the order they came: the round
     * of a policy group that picks its own member (SpeedPick holds it from its latency test to
     * its choice) and auto select's test. Without it, of several groups due at the same moment
     * one was tested and the others dropped their round, every time; and auto select, which
     * comes a moment after the groups, never got to test the node in use.
     */
    val backgroundTurn = kotlinx.coroutines.sync.Mutex()

    /** How long auto select waits for its turn behind a group's round: about as long as one takes. */
    private const val QUIET_WAIT = 60_000L

    /**
     * A URL test nobody watches (auto select): it shows no progress and gives way to every
     * test of the user's. id -> ms (-1 failed); null when the nodes were not tested this round
     * or not to the end: a test of the user's runs or took its place, it was stopped, or a
     * policy group's round held the turn for longer than [QUIET_WAIT]. That is no answer, not
     * a failure of the nodes. Suspends until done (the test itself blocks the thread).
     */
    suspend fun urlTestQuietly(ids: List<Long>, url: String, timeoutMs: Int, concurrency: Int): Map<Long, Int>? {
        // the user's test goes first, for as long as it takes: no waiting for that
        if (synchronized(testLock) { testTask?.background == false }) return null
        kotlinx.coroutines.withTimeoutOrNull(QUIET_WAIT) { backgroundTurn.lock() } ?: return null
        try {
            val task = claimTest(QUIET, background = true) ?: return null
            try {
                val out = java.util.concurrent.ConcurrentHashMap<Long, Int>()
                val done = runCatching {
                    Nbtest.urlTest(ids.joinToString(","), url, timeoutMs, concurrency, task.token, true, object : NbtestHandler {
                        override fun onStart(id: Long) {}
                        override fun onResult(id: Long, latency: Int, message: String) {
                            out[id] = latency
                        }
                    })
                }.getOrDefault(true) // (thrown when the results could not be saved: they are there)
                return out.takeIf { done && !task.stopped }
            } finally {
                endTest(task)
            }
        } finally {
            backgroundTurn.unlock()
        }
    }

    // ---------------------------------------------------------------- download speed

    /** The time (seconds) and amount (MB) per node of the download speed test. */
    fun speedLimits(): Pair<Int, Int> = runCatching {
        Nbcore.speedLimits().split(",").let { it[0].toInt() to it[1].toInt() }
    }.getOrDefault(10 to 50)

    /**
     * Downloads through each node in turn (as NextBox for Windows); results are
     * saved on the nodes and show up in [profiles] as they arrive, the progress
     * in [speedRun]. Goes on in the background whatever page is shown.
     * [onEach] also gets each result; the job (null when nothing starts) ends with the test.
     */
    fun testSpeed(ids: List<Long>, onEach: ((Long, Long) -> Unit)? = null): kotlinx.coroutines.Job? =
        speedTest(ids, background = false, onEach)?.job

    /**
     * The download test of a policy group that picks its own member (SpeedPick), as
     * [latencyRound]: id -> bytes per second (0 failed); null when the round is nothing to
     * choose a node by: it did not start, did not run to its end, or left one of [ids] out.
     */
    suspend fun speedRound(ids: List<Long>): Map<Long, Long>? {
        val out = java.util.concurrent.ConcurrentHashMap<Long, Long>()
        val task = speedTest(ids, background = true) { id, v -> out[id] = v } ?: return null
        task.job.join()
        return out.takeIf { task.complete && it.keys.containsAll(ids) }
    }

    private fun speedTest(ids: List<Long>, background: Boolean, onEach: ((Long, Long) -> Unit)?): TestTask? {
        if (ids.isEmpty()) return null
        val task = claimTest(SPEED, background) { _speedRun.value = SpeedRun(total = ids.size, waiting = ids.toSet()) }
        if (task == null) {
            refused(background)
            return null
        }
        updateNodes(ids.toSet()) { it.copy(speed = 0, speedError = "", speedReason = "", speedAt = 0) }
        task.job = scope.launch {
            val done = !task.stopped && runCatching {
                Nbtest.speedTest(ids.joinToString(","), task.token, background, object : SpeedHandler {
                    override fun onStart(id: Long) {
                        task.shown { _speedRun.update { it?.copy(current = id, live = 0, waiting = it.waiting - id) } }
                    }
                    override fun onTick(id: Long, speed: Long) {
                        task.shown { _speedRun.update { it?.copy(live = speed) } }
                    }
                    override fun onResult(id: Long, speed: Long, message: String, reason: String) {
                        onEach?.invoke(id, speed)
                        val now = System.currentTimeMillis() / 1000
                        task.shown { _speedRun.update { it?.copy(done = it.done + 1, current = if (it.current == id) 0 else it.current, live = 0, waiting = it.waiting - id) } }
                        updateNode(id) { it.copy(speed = speed, speedError = message, speedReason = reason, speedAt = now) }
                    }
                })
            }.getOrDefault(false)
            task.complete = done && !task.stopped
            endTest(task)
            runCatching { refreshNow() }
        }
        return task
    }

    /** B7: a Cloudflare WARP device as a WireGuard node in the "WARP" group (through NextBox while connected). */
    suspend fun addWarp(group: Long = 0): Result<Profile> {
        val r = call { NbJson.decodeFromString<Profile>(Nbcore.addWarpTo(Box.subscriptionProxy(), group)) }
        if (r.isSuccess) runCatching { refreshNow() }
        return r
    }

    /** 3.0: a WARP device for MASQUE, as two nodes of the "WARP" group (HTTP/3 and HTTP/2); the first is returned. */
    suspend fun addWarpMasque(group: Long = 0): Result<Profile> {
        val r = call { NbJson.decodeFromString<Profile>(Nbcore.addWarpMASQUETo(Box.subscriptionProxy(), group)) }
        if (r.isSuccess) runCatching { refreshNow() }
        return r
    }

    // ---------------------------------------------------------------- unlock check (B9)

    private val _unlockRun = MutableStateFlow<Set<Long>>(emptySet())
    /** The nodes an unlock check is still asking about. */
    val unlockRun: StateFlow<Set<Long>> = _unlockRun.asStateFlow()

    /** A list the "block ads" step can use (B11); id "" is the built-in one. */
    @kotlinx.serialization.Serializable
    data class AdSource(val id: String = "", val name: String = "", val url: String = "", val note: String = "")

    val adSources: List<AdSource> by lazy {
        runCatching { NbJson.decodeFromString<List<AdSource>>(Nbcore.adBlockSources()) }.getOrDefault(emptyList())
    }

    /**
     * Downloads the rule-sets given by address (the chosen ad list among them)
     * that are a day old or missing, and asks again for the ones the running
     * config went without ([ruleSetsUnused]), through the proxy in proxy-only
     * mode; one that was missing needs the core reloaded to be used. When none
     * arrived, what is still left out is told ([tellRuleSetsUnused]); when some
     * did, the reload looks again and tells.
     */
    fun refreshRuleSets() {
        scope.launch(Dispatchers.IO) {
            val added = runCatching { Nbcore.refreshRuleSets(ruleSetDir, Box.subscriptionProxy()) }.getOrDefault(0)
            if (added > 0) withContext(Dispatchers.Main) { Box.reloadIfRunning() } else tellRuleSetsUnused()
        }
    }

    // ---- rule-sets the running config went without (their files are missing, or are no rule-sets)

    private val _ruleSetsUnused = MutableStateFlow<List<RuleSetMissing>>(emptyList())

    /**
     * The rule-sets the config last started or reloaded went without: the rules that use them
     * match less than they say, or nothing. Kept after disconnecting, until the next connect
     * (the rules page says it, quietly, with a way to download again).
     */
    val ruleSetsUnused: StateFlow<List<RuleSetMissing>> = _ruleSetsUnused.asStateFlow()

    private val _unusedNotice = MutableStateFlow<List<RuleSetMissing>?>(null)

    /** Set when there is something to tell about [ruleSetsUnused] (once per connection); the app shows it while it is in front and calls [unusedNoticeShown]. */
    val unusedNotice: StateFlow<List<RuleSetMissing>?> = _unusedNotice.asStateFlow()
    fun unusedNoticeShown() { _unusedNotice.value = null }

    @Volatile private var unusedTold = false

    /** After the core's config was built for a start ([connected]) or a reload: what it went without. */
    fun noteRuleSetsUnused(connected: Boolean) {
        _ruleSetsUnused.value = runCatching { NbJson.decodeFromString<List<RuleSetMissing>>(Nbcore.ruleSetsUnused()) }.getOrDefault(emptyList())
        if (connected) {
            unusedTold = false
            _unusedNotice.value = null
        }
    }

    /**
     * Tells about them, once per connection. Not right when the core starts: the rule-sets are
     * asked for again first ([refreshRuleSets], which reloads when one arrived), and only what
     * is still left out then is worth a message.
     */
    fun tellRuleSetsUnused() {
        val list = _ruleSetsUnused.value
        if (list.isEmpty() || unusedTold) return
        unusedTold = true
        _unusedNotice.value = list
    }

    /**
     * 重新下载 on the rules page: asks for the missing rule-sets again. Returns how many arrived;
     * the running core is reloaded then (and looks again at what it has); without a connection
     * the ones that arrived leave the list.
     */
    suspend fun retryRuleSets(): Int {
        val added = withContext(Dispatchers.IO) { runCatching { Nbcore.refreshRuleSets(ruleSetDir, Box.subscriptionProxy()) }.getOrDefault(0) }
        if (added > 0) {
            if (Box.isRunning) {
                Box.reloadIfRunning()
            } else {
                val still = ruleSetStatus()?.missing.orEmpty().map { it.tag }.toSet()
                _ruleSetsUnused.update { list -> list.filter { it.tag in still } }
            }
        }
        return added
    }

    /** Which of the rule-sets the settings use are there, and which are not and why; null when it cannot be told. */
    suspend fun ruleSetStatus(): RuleSetStatus? = withContext(Dispatchers.IO) {
        runCatching { NbJson.decodeFromString<RuleSetStatus>(Nbcore.ruleSetStatus(ruleSetDir)) }.getOrNull()
    }

    /** The services the unlock check asks, in order: id to name. */
    val unlockServices: List<Pair<String, String>> by lazy {
        runCatching {
            NbJson.decodeFromString<List<Map<String, String>>>(Nbcore.unlockServices()).map { it["id"].orEmpty() to it["name"].orEmpty() }
        }.getOrDefault(emptyList())
    }

    /** Asks the streaming and AI services through the nodes (one test at a time); results land on the nodes. */
    fun checkUnlock(ids: List<Long>) {
        val list = ids.filter { id -> _allNodes.value.firstOrNull { it.id == id }?.info != true }
        if (list.isEmpty()) return
        // (not while another test of the user's runs, as before; see claimTest)
        val task = claimTest(UNLOCK, background = false) { _unlockRun.value = list.toSet() } ?: return refused(false)
        task.job = scope.launch(Dispatchers.IO) {
            if (!task.stopped) runCatching {
                Nbtest.unlockCheck(list.joinToString(","), task.token, object : dev.efah.nextbox.nbcore.UnlockHandler {
                    override fun onStart(id: Long) {}
                    override fun onResult(id: Long, results: String, message: String) {
                        val now = System.currentTimeMillis() / 1000
                        val res = runCatching { NbJson.decodeFromString<List<UnlockResult>>(results) }.getOrNull()
                        if (res != null) updateNode(id) { it.copy(unlock = res, unlockAt = now) }
                        task.shown { _unlockRun.update { it - id } }
                    }
                })
            }
            endTest(task)
        }
    }

    /** Forgets the latency and / or download speed results of nodes; how many had one. */
    suspend fun clearResults(ids: List<Long>, latency: Boolean, speed: Boolean): Result<Int> = withContext(Dispatchers.IO) {
        runCatching { Nbcore.clearResults(ids.joinToString(","), latency, speed) }.also {
            if (latency) _latencies.update { m -> m - ids.toSet() }
            runCatching { refreshNow() }
        }
    }

    // ---------------------------------------------------------------- usage & backup

    suspend fun usage(): UsageReport = withContext(Dispatchers.IO) {
        runCatching { NbJson.decodeFromString<UsageReport>(Nbcore.usage(Prefs.billingDay.value)) }
            .getOrDefault(UsageReport())
    }

    suspend fun resetUsage() = call { Nbcore.resetUsage() }

    /** A backup of the chosen parts, in the format both NextBox apps read, sealed with the password. */
    suspend fun exportBackup(parts: BackupParts): Result<String> = withContext(Dispatchers.IO) {
        runCatching { Nbcore.exportBackup(NbJson.encodeToString(parts), Prefs.exportJson(parts.appearance, parts.settings)) }
    }

    suspend fun inspectBackup(content: String, password: String): Result<BackupInfo> = withContext(Dispatchers.IO) {
        runCatching { NbJson.decodeFromString<BackupInfo>(Nbcore.inspectBackup(content, password)) }
    }

    @kotlinx.serialization.Serializable
    private data class ImportResult(val message: String = "", val android: JsonObject? = null)

    /**
     * Imports the chosen parts of a backup (nodes added or replacing the list;
     * rules replacing the current ones) and returns the message to show.
     */
    suspend fun importBackup(content: String, parts: BackupParts): Result<String> {
        val r = call {
            val res = NbJson.decodeFromString<ImportResult>(Nbcore.importBackup(content, NbJson.encodeToString(parts)))
            res.android?.let { Prefs.importJson(it.toString(), parts.appearance, parts.settings) }
            res.message
        }
        if (r.isSuccess) Box.reloadIfRunning()
        return r
    }

    // ---------------------------------------------------------------- import

    /** What a scanned code, the clipboard or a shared text holds. */
    fun classify(text: String): Classified =
        runCatching { NbJson.decodeFromString<Classified>(Nbcore.classify(text)) }.getOrDefault(Classified())

    // ---------------------------------------------------------------- rules

    /**
     * Saves the rules in the order they are checked (with the places of ad
     * blocking and the scenes), and the scenes when given; reloads the core.
     */
    suspend fun saveRules(rules: List<Rule>, scenes: List<Scene>? = null): Result<Unit> {
        val js = NbJson.encodeToString(kotlinx.serialization.builtins.ListSerializer(Rule.serializer()), rules)
        val sc = scenes?.let { NbJson.encodeToString(kotlinx.serialization.builtins.ListSerializer(Scene.serializer()), it) } ?: ""
        val r = call { Nbcore.saveRules(js, sc) }
        if (r.isSuccess) Box.reloadIfRunning()
        return r
    }

    /**
     * Downloads a rule-set a rule set names by its address and says what it holds; fails, with
     * the reason, when the address answers with a web page, with nothing, or with a file that
     * is no rule-set.
     */
    suspend fun inspectRuleSetUrl(url: String): Result<RuleSetInfo> = withContext(Dispatchers.IO) {
        runCatching { NbJson.decodeFromString<RuleSetInfo>(Nbcore.inspectRuleSetURL(ruleSetDir, url, Box.subscriptionProxy())) }
    }

    /** Which step of the route a website or IP (and optionally an app) leaves at. */
    suspend fun testRoute(input: String, pkg: String = ""): Result<RouteMatch> = withContext(Dispatchers.IO) {
        runCatching { NbJson.decodeFromString<RouteMatch>(Nbcore.testRoute(ruleSetDir, input, pkg)) }
    }

    // ---------------------------------------------------------------- policy groups

    private val _policies = MutableStateFlow<List<PolicyView>>(emptyList())
    val policies: StateFlow<List<PolicyView>> = _policies.asStateFlow()

    suspend fun loadPolicies() = withContext(Dispatchers.IO) {
        runCatching { _policies.value = NbJson.decodeFromString<List<PolicyView>>(Nbcore.policies()) }
    }

    suspend fun previewPolicy(p: Policy): List<PolicyNode> = withContext(Dispatchers.IO) {
        runCatching { NbJson.decodeFromString<List<PolicyNode>>(Nbcore.previewPolicy(NbJson.encodeToString(Policy.serializer(), p))) }
            .getOrDefault(emptyList())
    }

    suspend fun savePolicy(p: Policy): Result<Policy> {
        val r = call { NbJson.decodeFromString<Policy>(Nbcore.savePolicy(NbJson.encodeToString(Policy.serializer(), p))) }
        loadPolicies()
        if (r.isSuccess && Nbcore.policyUsed(r.getOrThrow().id)) Box.reloadIfRunning()
        return r
    }

    /**
     * The policy group that is all the nodes of a subscription or group (match "all"): the one
     * there is, else a new one named after the group that uses the node with the lowest
     * latency. What a rule gets as its target when "整个订阅" is chosen for it.
     */
    suspend fun policyForGroup(groupId: Long): Result<Policy> {
        val r = call { NbJson.decodeFromString<Policy>(Nbcore.policyForGroup(groupId)) }
        loadPolicies()
        return r
    }

    /**
     * How many names several policy groups share (the copies that restoring a backup more
     * than once left, before 3.0.3 told them by their names); 0 when none.
     */
    suspend fun duplicatePolicies(): Int = withContext(Dispatchers.IO) {
        runCatching { (NbJson.parseToJsonElement(Nbcore.duplicatePolicies()) as kotlinx.serialization.json.JsonArray).size }.getOrDefault(0)
    }

    @kotlinx.serialization.Serializable
    private data class PoliciesMerged(val removed: Int = 0, val rerouted: Boolean = false)

    /**
     * Removes those copies: of each name the group in use stays (else the first), and what
     * used another one (rules, the last step, the connection) uses that. Returns how many
     * went. A running core is reloaded when something was pointed at another group.
     */
    suspend fun mergeDuplicatePolicies(): Result<Int> {
        val r = call { NbJson.decodeFromString<PoliciesMerged>(Nbcore.mergeDuplicatePolicies()) }
        loadPolicies()
        if (r.getOrNull()?.rerouted == true) Box.reloadIfRunning()
        return r.map { it.removed }
    }

    suspend fun deletePolicy(id: Long): Result<Unit> {
        val used = Nbcore.policyUsed(id)
        val r = call { Nbcore.deletePolicy(id) }
        loadPolicies()
        if (r.isSuccess && used) Box.reloadIfRunning()
        return r
    }

    /** Connect through a policy group (0: back to the selected node). */
    suspend fun usePolicy(id: Long): Result<Unit> {
        val r = call { Nbcore.setSelectedPolicy(id) }
        if (r.isSuccess) Box.reloadIfRunning()
        return r
    }

    /** The policy group the running connection uses, or null. */
    fun policyRuntime(): PolicyRuntime? =
        runCatching { Nbcore.policyRuntime().takeIf { it.isNotEmpty() }?.let { NbJson.decodeFromString<PolicyRuntime>(it) } }.getOrNull()

    /** Fixes a member of an automatic policy group (0 lets go); see [pickPolicyNode]. */
    suspend fun pinPolicyNode(id: Long, node: Long): Result<Unit> = pickPolicyNode(id, node)

    /** Picks the member of a select group; see [pickPolicyNode]. */
    suspend fun selectPolicyNode(id: Long, node: Long): Result<Unit> = pickPolicyNode(id, node)

    /** How a running core takes a picked member (nbcore PickPolicyNode). */
    @kotlinx.serialization.Serializable
    private data class PolicySwitch(val group: String = "", val node: String = "", val reload: Boolean = false)

    /**
     * A member picked (select group) or fixed (automatic group, 0 lets go):
     * a running core that uses the group moves to it in place, as on
     * Windows (no reload, no test); only a latency group turning into a
     * selector or back reloads, and then without testing again.
     */
    private suspend fun pickPolicyNode(id: Long, node: Long): Result<Unit> {
        val r = call { Nbcore.pickPolicyNode(id, node) }
        loadPolicies()
        val sw = r.getOrElse { return Result.failure(it) }
            .let { runCatching { NbJson.decodeFromString<PolicySwitch>(it) }.getOrDefault(PolicySwitch()) }
        val moved = sw.group.isNotEmpty() && withContext(Dispatchers.IO) { Box.selectOutbound(sw.group, sw.node) }
        if (!moved && (sw.reload || sw.group.isNotEmpty())) Box.reloadQuietly()
        return Result.success(Unit)
    }

    /** The regions a policy group can pick, in the desktop app's order. */
    val places: List<Place> by lazy {
        runCatching { NbJson.decodeFromString<List<Place>>(Nbcore.places()) }.getOrDefault(emptyList())
    }

    // ---------------------------------------------------------------- chains & all nodes

    /** Every node of every group (for pickers). */
    suspend fun allProfiles(): List<Profile> = withContext(Dispatchers.IO) {
        runCatching { NbJson.decodeFromString<List<Profile>>(Nbcore.profiles(0)) }.getOrDefault(emptyList())
    }

    @kotlinx.serialization.Serializable
    private data class ChainInput(val id: Long, val groupId: Long, val name: String, val chain: List<Long>)

    suspend fun saveChain(id: Long, groupId: Long, name: String, chain: List<Long>): Result<Profile> = reloadIfConfigChanges {
        call {
            NbJson.decodeFromString<Profile>(Nbcore.saveChain(NbJson.encodeToString(ChainInput.serializer(), ChainInput(id, groupId, name, chain))))
        }
    }

    /** Names of the chain proxies that would break if these nodes were deleted. */
    fun chainsUsing(ids: Collection<Long>): List<String> =
        runCatching { Nbcore.chainsUsing(ids.joinToString(",")).lines().filter { it.isNotBlank() } }.getOrDefault(emptyList())

    suspend fun updateRuleSets(): Result<String> = call { Nbcore.updateRuleSets(ruleSetDir, Box.subscriptionProxy()) }
}
