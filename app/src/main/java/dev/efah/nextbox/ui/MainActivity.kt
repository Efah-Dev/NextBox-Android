package dev.efah.nextbox.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.Manifest
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import dev.efah.nextbox.ui.theme.softFill
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.repeatOnLifecycle
import dev.efah.nextbox.App
import dev.efah.nextbox.bg.Box as Core
import dev.efah.nextbox.BuildConfig
import dev.efah.nextbox.data.Prefs
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.ui.screens.ActivityScreen
import dev.efah.nextbox.ui.screens.ChainEditorScreen
import dev.efah.nextbox.ui.screens.HomeScreen
import dev.efah.nextbox.ui.screens.NodeEditorScreen
import dev.efah.nextbox.ui.screens.NodesScreen
import dev.efah.nextbox.ui.screens.SettingsPages
import dev.efah.nextbox.ui.screens.PerAppScreen
import dev.efah.nextbox.ui.screens.PolicyEditorScreen
import dev.efah.nextbox.ui.screens.RouteTestScreen
import dev.efah.nextbox.ui.screens.RuleSetScreen
import dev.efah.nextbox.ui.screens.RulesScreen
import dev.efah.nextbox.ui.screens.ScanScreen
import dev.efah.nextbox.ui.screens.SettingsPageScreen
import dev.efah.nextbox.ui.screens.SettingsScreen
import dev.efah.nextbox.ui.screens.UsageScreen
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NextBoxTheme
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Whether swiping between the pages is paused: while the nodes page is
 * sorted by dragging or in multi-select mode, a sideways move belongs to it.
 */
internal object PageSwipe {
    var blocked by mutableStateOf(false)
}

private enum class Tab(val label: String, val icon: ImageVector) {
    Home("首页", NbIcons.Home), // i18n:skip (translated where shown)
    Nodes("节点", NbIcons.Globe), // i18n:skip (translated where shown)
    Rules("分流", NbIcons.Route), // i18n:skip (translated where shown)
    Activity("活动", NbIcons.Activity), // i18n:skip (translated where shown)
    Settings("设置", NbIcons.Settings), // i18n:skip (translated where shown)
}

private sealed interface Overlay {
    data class Editor(val id: Long, val type: String = "vless") : Overlay
    data object PerApp : Overlay
    data object Rules : Overlay
    /** The QR scanner; opened from the backup page ([share]) it only takes a NextBox share. */
    data class Scan(val share: Boolean = false) : Overlay
    data class RuleSet(val index: Int) : Overlay
    data class RouteTest(val host: String, val pkg: String) : Overlay
    data class Policy(val id: Long) : Overlay
    data class Subscription(val id: Long) : Overlay
    data class Chain(val id: Long, val exit: Long = 0) : Overlay
    data class Page(val key: String) : Overlay
    /** 分流方案 (3.1). */
    data object Schemes : Overlay
}

/** Set once "connect when the app opens" has run in this process. */
private var autoConnectDone = false

class MainActivity : ComponentActivity() {
    /** Intents that arrive while the UI is running (share links, notification buttons). */
    private val pendingIntent = MutableStateFlow<Intent?>(null)

    // A3: the update check also runs when the app comes to the front (the
    // process, kept by the VPN, may have started days ago)
    override fun onStart() {
        super.onStart()
        // opening the app is a moment to see whether the node still works (BoxRunner.checkNow)
        dev.efah.nextbox.bg.Box.runner?.checkNow("app opened")
        dev.efah.nextbox.data.Repo.scope.launch { dev.efah.nextbox.data.Updater.autoCheck() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        pendingIntent.value = intent
        setContent {
            val hideRecents by Prefs.hideRecents.collectAsState()
            LaunchedEffect(hideRecents) {
                val am = getSystemService(android.app.ActivityManager::class.java)
                am?.appTasks?.forEach { runCatching { it.setExcludeFromRecents(hideRecents) } }
            }
            val state by Repo.state.collectAsState()
            NextBoxTheme(state.settings.theme, state.settings.accentColor, state.settings.accentColor2.takeIf { state.settings.themeStyle == "duo" }) {
                AppStart(pendingIntent)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pendingIntent.value = intent
    }

    companion object {
        const val EXTRA_TAB = "tab"
        private const val EXTRA_CONNECT = "connect"

        // This activity is exported (the launcher, share links, the tile's long press), so any
        // app on the phone can start it with whatever extras it likes. Up to 3.0.2 the extra
        // connect=true switched the VPN on or off with nothing asked: another app could cut the
        // connection, or start it. The request to connect is the app's own (the tile sends it
        // when it needs the app: the VPN permission, no node chosen, a service that did not
        // start), so it now carries a random token made anew in every process, which never
        // leaves the app: it is in no file, and an intent of ours is not readable by others.
        // An intent from outside cannot hold it; it just opens the app. The token of an
        // earlier process (an intent the system delivers again with a restored task) is as
        // good as none.
        private val connectToken: String = java.util.UUID.randomUUID().toString()

        /** Opens the app and connects: for the app's own components only (see [connectToken]). */
        fun connectIntent(context: android.content.Context): Intent =
            Intent(context, MainActivity::class.java).putExtra(EXTRA_CONNECT, connectToken)

        /**
         * Whether [intent] is the app's own request to connect. It is taken out of the intent:
         * the activity built again (the screen turned) gets the same intent again, and would
         * act on it a second time.
         */
        internal fun takeConnect(intent: Intent): Boolean {
            // (extras from anyone: a value of another type, or one that cannot be read, is none)
            val token = runCatching { intent.getStringExtra(EXTRA_CONNECT) }.getOrNull() ?: return false
            runCatching { intent.removeExtra(EXTRA_CONNECT) }
            return token == connectToken
        }
    }
}

/** How solid the cards are over a background picture (percent in the settings); 1 without one. */
@Composable
private fun cardAlpha(): Float {
    val bgImage by Prefs.bgImage.collectAsState()
    val bgOpacity by Prefs.bgOpacity.collectAsState()
    return if (bgImage.isNotEmpty()) bgOpacity.coerceIn(30, 100) / 100f else 1f
}

/**
 * What the activity shows: the app, and before it, once, the privacy notice (Privacy.kt): at
 * the first start of a version that has it, for a new install and after an update alike. Until
 * the notice is read nothing of the app is built: no page, no dialog, and what the start was
 * for (a link to import, the tile asking to connect, "connect when the app opens") waits in
 * [intents] and is done right after. Over both, first of all, the report of a crash last time.
 */
@Composable
private fun AppStart(intents: MutableStateFlow<Intent?>) {
    val seen by Prefs.privacySeen.collectAsState()
    // read at an earlier start (every start but one): the app, with nothing around it
    val asked = remember { !seen }
    if (!asked) {
        NextBoxApp(intents)
    } else {
        // read: the notice leaves and the app comes the way a page is opened
        AnimatedContent(seen, transitionSpec = { Motion.slideIn(1) togetherWith Motion.slideOut(1) }, label = "start") { read ->
            if (read) {
                NextBoxApp(intents)
            } else {
                CompositionLocalProvider(LocalCardAlpha provides cardAlpha()) {
                    dev.efah.nextbox.ui.screens.PrivacyNotice { Prefs.setPrivacySeen() }
                }
            }
        }
    }
    // a serious error last time (the app, or its core): shown once, over everything
    // (helps with reports from phones we cannot test on)
    var crash by remember { mutableStateOf(dev.efah.nextbox.CrashLog.pending()) }
    crash?.let { report ->
        CompositionLocalProvider(LocalCardAlpha provides cardAlpha()) {
            dev.efah.nextbox.ui.screens.CrashScreen(report) { dev.efah.nextbox.CrashLog.clear(); crash = null }
        }
    }
}

@Composable
private fun NextBoxApp(intents: MutableStateFlow<Intent?>) {
    val c = Nb.c
    val activity = LocalContext.current as ComponentActivity
    val toasts = remember { ToastState() }
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    val pager = rememberPagerState(initialPage = tab.ordinal) { Tab.entries.size }
    // the bar (and anything else setting tab) moves the pager; a swipe that
    // settles on a page sets tab
    // a far page (首页 → 设置): first next to it at once, then one slide, so the
    // pages between are neither shown flashing by nor drawn
    var jumping by remember { mutableStateOf(false) }
    LaunchedEffect(tab) {
        val to = tab.ordinal
        val from = pager.currentPage
        if (from == to) return@LaunchedEffect
        jumping = true
        try {
            if (kotlin.math.abs(to - from) > 1) pager.scrollToPage(if (to > from) to - 1 else to + 1)
            pager.animateScrollToPage(to, animationSpec = Motion.slow())
        } finally {
            jumping = false
        }
    }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { if (!jumping) tab = Tab.entries[it] } }
    // pages opened on top of the tabs, last one shown; Back closes the top one
    val stack = remember { androidx.compose.runtime.mutableStateListOf<Overlay>() }
    val overlay = stack.lastOrNull()
    // the state of the tabs (where each page was scrolled to) and of the pages
    // under the top one is kept while a page is opened on top of them
    val saved = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var forward by remember { mutableStateOf(true) }
    fun open(o: Overlay) {
        forward = true
        stack.add(o)
    }
    fun close() {
        forward = false
        if (stack.isNotEmpty()) saved.removeState(stack.removeAt(stack.lastIndex).toString())
    }
    /** Back to the tabs from whatever pages are open: they leave the way Back leaves them. */
    fun closeAll() {
        forward = false
        stack.clear()
    }
    var subDialog by remember { mutableStateOf<dev.efah.nextbox.data.Classified?>(null) }
    var notifyGuide by remember { mutableStateOf(false) }
    var externalImport by remember { mutableStateOf<String?>(null) }
    val toast = toasts.toaster

    // Glass effects: the setting, and off while the system saves power.
    val glassPref by Prefs.glass.collectAsState()
    var powerSave by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        powerSave = activity.getSystemService(PowerManager::class.java).isPowerSaveMode
        onPauseOrDispose {}
    }
    val glassOn = glassPref && !powerSave && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val vpnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK) Core.start(activity) else toast(T("需要允许 VPN 连接才能连接"))
    }

    fun connectNow() {
        val st = Repo.state.value
        if (st.selectedId == 0L && st.settings.routeMode != "direct") {
            toast(T("请先选择一个节点"))
            tab = Tab.Nodes
            return
        }
        val prepare = VpnService.prepare(activity)
        if (prepare != null) {
            vpnLauncher.launch(prepare)
            return
        }
        Core.start(activity)
    }

    val notifyLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> connectNow() }

    fun connect() {
        if (Core.status.value != dev.efah.nextbox.bg.Status.Stopped) {
            Core.stop()
            return
        }
        // first connection on Android 13+: explain why the notification matters
        val needsNotify = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsNotify && !Prefs.shown("notify_guide")) {
            notifyGuide = true
            return
        }
        connectNow()
    }

    fun importNodes(text: String) {
        scope.launch {
            Repo.importText(text).onSuccess { msg ->
                Repo.takeSkipped()?.let { s -> toast.ok(msg, T("查看")) { Repo.showSkipped(s) } } ?: toast.ok(msg)
                closeAll(); tab = Tab.Nodes
            }.onFailure { toast.error(it.message ?: T("导入失败")) }
        }
    }

    /**
     * Scanned codes, the clipboard and shared text: a subscription is added
     * right away (named by its link, else by its server, else by its host);
     * an address that may be an HTTP proxy asks first.
     */
    fun import(text: String) {
        // a NextBox share (局域网分享): taken on the backup page
        if (dev.efah.nextbox.data.Keep.isShare(text)) {
            dev.efah.nextbox.data.Keep.pendingShare.value = text
            if (stack.lastOrNull() != Overlay.Page(SettingsPages.BACKUP)) open(Overlay.Page(SettingsPages.BACKUP))
            return
        }
        val what = Repo.classify(text)
        when (what.kind) {
            "subscription" -> if (what.likelyProxy) subDialog = what else {
                // (a name only when the link carries one: the host is not a name, the server's title comes first)
                Repo.addAuto(what.url, if (what.named) what.name else "")
                closeAll()
                tab = Tab.Nodes
            }
            "nodes" -> importNodes(text)
            // (a node that was read and cannot be used: why, as nbcore says it)
            else -> if (what.why.isNotEmpty()) toast.error(what.why) else toast(T("没有找到可以导入的节点或订阅"))
        }
    }

    fun importClipboard() {
        val text = App.clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(activity)?.toString().orEmpty()
        if (text.isBlank()) toast(T("剪贴板是空的")) else import(text)
    }

    // "Connect when the app opens": only for a launch by the user, once per process
    LaunchedEffect(Unit) {
        val launched = activity.intent?.action == Intent.ACTION_MAIN
        if (launched && Prefs.autoConnect.value && !autoConnectDone && Core.status.value == dev.efah.nextbox.bg.Status.Stopped) {
            autoConnectDone = true
            if (Repo.state.value.selectedId != 0L || Repo.state.value.settings.routeMode == "direct") connect()
        }
    }

    LaunchedEffect(Unit) {
        intents.collect { intent ->
            if (intent == null) return@collect
            intents.value = null
            // links from other apps or web pages are only imported after the user confirms
            when {
                intent.action == Intent.ACTION_VIEW && intent.data != null -> externalImport = intent.data.toString()
                intent.action == Intent.ACTION_SEND -> externalImport = intent.getStringExtra(Intent.EXTRA_TEXT)
            }
            // a subscription address gets its own confirmation (with a name)
            externalImport?.let { text ->
                val what = Repo.classify(text)
                if (what.kind == "subscription") {
                    externalImport = null
                    subDialog = what
                }
            }
            when (intent.getStringExtra(MainActivity.EXTRA_TAB)) {
                "nodes" -> { closeAll(); tab = Tab.Nodes }
            }
            // the tile asking to connect (only the app itself can ask: MainActivity.takeConnect);
            // it never asks to disconnect, so a connection that is up or coming up is left alone
            if (MainActivity.takeConnect(intent) && Core.status.value == dev.efah.nextbox.bg.Status.Stopped) connect()
        }
    }

    // Policy groups of the same name, left by a backup restored several times (a restore now
    // finds them by name): asked about once per install, here, where the app is on screen
    // (after the privacy notice). How many names: 0 = nothing to ask.
    var dupPolicies by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        if (!Repo.state.value.settings.dupPoliciesAsked) dupPolicies = Repo.duplicatePolicies()
    }

    // Rule-sets the connection went without (Repo.ruleSetsUnused): said once per connection,
    // here in the app and only while it is in front (no notification; a connection made from
    // the tile says it when the app is opened). 去看看: the rules page has the line with 重新下载.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            Repo.unusedNotice.collect { list ->
                if (list.isNullOrEmpty()) return@collect
                Repo.unusedNoticeShown()
                toast(if (list.size == 1) T("规则集「%s」这次没有用上", list[0].name) else T("有 %d 个规则集这次没有用上", list.size), T("去看看")) {
                    closeAll()
                    tab = Tab.Rules
                }
            }
        }
    }

    val error by Core.error.collectAsState()
    LaunchedEffect(error) { error?.let { toast.error(T("连接失败：") + it) } }
    val notice by Core.notice.collectAsState()
    LaunchedEffect(notice) {
        notice?.let {
            toast(it)
            Core.clearNotice()
        }
    }
    val lookupHint by Core.lookupHint.collectAsState()
    LaunchedEffect(lookupHint) {
        val (gid, host) = lookupHint ?: return@LaunchedEffect
        Core.clearLookupHint()
        val g = Repo.state.value.groups.firstOrNull { it.id == gid } ?: return@LaunchedEffect
        toast.error(T("无法解析节点地址 %s。有的机场要求用它自己的 DNS 解析节点，可以给“%s”单独设置节点域名 DNS。", host, g.displayName), T("设置")) {
            closeAll()
            tab = Tab.Nodes
            Repo.requestEditGroup(gid)
        }
    }
    val noNode by Core.noNode.collectAsState()
    // results of work that goes on in the background (subscription updates)
    LaunchedEffect(Unit) {
        Repo.notices.collect { n ->
            when (n.ok) {
                // 查看: the duplicates the update left out (said nowhere else), else what it could
                // not import (that stays on the group's card as well)
                true -> when {
                    n.deduped != null -> toast.ok(n.text, T("查看")) { Repo.showDeduped(n.deduped) }
                    n.skipped != null -> toast.ok(n.text, T("查看")) { Repo.showSkipped(n.skipped) }
                    else -> toast.ok(n.text)
                }
                false -> toast.error(n.text)
                null -> toast(n.text)
            }
        }
    }
    val clashAsk by Repo.clashAsk.collectAsState()
    // which nodes an import left out and why (the 查看 of its message, the mark on a group's card)
    val skippedShown by Repo.skippedShown.collectAsState()
    skippedShown?.let { dev.efah.nextbox.ui.screens.SkippedSheet(it) { Repo.showSkipped(null) } }
    // which duplicate nodes an update left out (the 查看 of its message)
    val dedupedShown by Repo.dedupedShown.collectAsState()
    dedupedShown?.let { dev.efah.nextbox.ui.screens.DedupedPage(it) { Repo.showDeduped(null) } }

    BackHandler(enabled = overlay != null || tab != Tab.Home) {
        if (overlay != null) close() else tab = Tab.Home
    }

    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val barSpace = navInset + 64.dp + 22.dp

    CompositionLocalProvider(LocalToast provides toast, LocalGlass provides glassOn, LocalCardAlpha provides cardAlpha()) {
        Box(Modifier.fillMaxSize().background(c.bg)) {
            AnimatedContent(
                targetState = overlay,
                transitionSpec = {
                    // a page opened on top comes in from the right while the one below
                    // eases out; going back, the reverse (Motion: the same as Windows)
                    if (forward) {
                        Motion.slideIn(1) togetherWith Motion.slideOut(1)
                    } else {
                        Motion.slideIn(-1) togetherWith Motion.slideOut(-1)
                    }
                },
                label = "overlay",
            ) { ov ->
                saved.SaveableStateProvider(ov?.toString() ?: "main") {
                    if (ov != null) {
                        Box(Modifier.fillMaxSize()) {
                            GlowBackground(strength = 0.6f)
                            CompositionLocalProvider(LocalBottomInset provides navInset) {
                                when (ov) {
                                    is Overlay.Editor -> NodeEditorScreen(ov.id, ov.type) { close() }
                                    Overlay.PerApp -> PerAppScreen { close() }
                                    Overlay.Rules -> RulesScreen(
                                        onClose = { close() },
                                        onTest = { host -> open(Overlay.RouteTest(host, "")) },
                                        onPerApp = { open(Overlay.PerApp) },
                                        onEditSet = { open(Overlay.RuleSet(it)) },
                                        onEditPolicy = { open(Overlay.Policy(it)) },
                                        onSchemes = { open(Overlay.Schemes) },
                                    )
                                    Overlay.Schemes -> dev.efah.nextbox.ui.screens.SchemesScreen { close() }
                                    is Overlay.RuleSet -> RuleSetScreen(ov.index) { close() }
                                    is Overlay.RouteTest -> RouteTestScreen(ov.host, ov.pkg) { close() }
                                    is Overlay.Policy -> PolicyEditorScreen(ov.id) { close() }
                                    is Overlay.Subscription -> dev.efah.nextbox.ui.screens.SubscriptionEditScreen(ov.id) { close() }
                                    is Overlay.Chain -> ChainEditorScreen(ov.id, ov.exit) { close() }
                                    is Overlay.Page -> SettingsPageScreen(ov.key, onScan = { open(Overlay.Scan(share = true)) }, onOpen = { open(Overlay.Page(it)) }) { close() }
                                    is Overlay.Scan -> ScanScreen(
                                        onResult = { text ->
                                            close()
                                            when {
                                                !ov.share -> import(text)
                                                // back on the backup page, which receives it
                                                dev.efah.nextbox.data.Keep.isShare(text) -> dev.efah.nextbox.data.Keep.pendingShare.value = text
                                                else -> toast.error(T("这不是 NextBox 的分享二维码"))
                                            }
                                        },
                                        onClose = { close() },
                                    )
                                }
                            }
                        }
                    } else {
                        // How many pages on each side of the one shown are kept built. With one, a
                        // tap on a tab further away built two or three pages in the first frame of
                        // the slide (35 ms on a phone that has 8 ms a frame): the hitch of switching
                        // quickly. So all five are kept, built one after the other a moment after
                        // the tabs come on screen (at the start, and back from a page opened over
                        // them), when nothing moves. What a page does while it is not shown is up
                        // to LocalPageActive.
                        var kept by remember { mutableIntStateOf(1) }
                        LaunchedEffect(Unit) {
                            kotlinx.coroutines.delay(900)
                            while (kept < Tab.entries.size - 1) {
                                kept++
                                kotlinx.coroutines.delay(300)
                            }
                        }
                        val backdrop = rememberBackdrop()
                        Box(Modifier.fillMaxSize()) {
                            Box(Modifier.fillMaxSize().backdropSource(backdrop)) {
                                GlowBackground()
                                CompositionLocalProvider(LocalBottomInset provides barSpace) {
                                    // the five pages side by side: swipe between them, or
                                    // tap the bar (the pages between flash by)
                                    HorizontalPager(
                                        state = pager,
                                        userScrollEnabled = !PageSwipe.blocked,
                                        // 3.0: a page was built in the first frame of the slide to it, and thrown
                                        // away when it left: every switch began with a long frame. The neighbours
                                        // are now built ahead and kept (what they do while unseen: LocalPageActive)
                                        beyondViewportPageCount = kept,
                                        key = { it },
                                    ) { page ->
                                        // A pager lays the roots of one page out side by side, like the items of a row:
                                        // a page a tab shows over itself (the list of subscriptions, the WARP page)
                                        // was put beside the tab, off the screen, and a tap seemed to do nothing.
                                        // In a Box they lie over the tab.
                                        CompositionLocalProvider(LocalPageActive provides (pager.currentPage == page || pager.targetPage == page)) { Box(Modifier.fillMaxSize()) { when (Tab.entries[page]) {
                                            Tab.Home -> HomeScreen(
                                                onConnect = ::connect, onOpenNodes = { tab = Tab.Nodes },
                                                onImport = ::importClipboard, onPickApps = { open(Overlay.PerApp) },
                                                onTestSettings = { open(Overlay.Page(SettingsPages.TEST)) },
                                                onOpenPage = { open(Overlay.Page(it)) },
                                            )
                                            Tab.Nodes -> NodesScreen(
                                                onEdit = { id ->
                                                    val chain = Repo.profiles.value.firstOrNull { it.id == id }?.isChain == true
                                                    open(if (chain) Overlay.Chain(id) else Overlay.Editor(id))
                                                },
                                                onNew = { type -> open(Overlay.Editor(0, type)) },
                                                onImportClipboard = ::importClipboard,
                                                onImportText = ::import,
                                                onScan = { open(Overlay.Scan()) },
                                                onNewChain = { exit -> open(Overlay.Chain(0, exit)) },
                                                onEditPolicy = { open(Overlay.Policy(it)) },
                                                onEditSubscription = { open(Overlay.Subscription(it)) },
                                            )
                                            Tab.Rules -> RulesScreen(
                                                onClose = null,
                                                onTest = { host -> open(Overlay.RouteTest(host, "")) },
                                                onPerApp = { open(Overlay.PerApp) },
                                                onEditSet = { open(Overlay.RuleSet(it)) },
                                                onEditPolicy = { open(Overlay.Policy(it)) },
                                                onSchemes = { open(Overlay.Schemes) },
                                            )
                                            Tab.Activity -> ActivityScreen(onShowPath = { host, pkg -> open(Overlay.RouteTest(host, pkg)) })
                                            Tab.Settings -> SettingsScreen(
                                                onPerApp = { open(Overlay.PerApp) },
                                                onOpen = { open(Overlay.Page(it)) },
                                            )
                                        } } }
                                    }
                                }
                            }
                            GlassNavBar(
                                Tab.entries[pager.currentPage], backdrop, onSelect = { tab = it },
                                // the highlight goes with the pages while a finger moves them; a tap
                                // sends it straight to the tab tapped
                                place = {
                                    if (pager.isScrollInProgress && !jumping) NavPlace(true, pager.currentPage + pager.currentPageOffsetFraction)
                                    else NavPlace(false, (if (jumping) tab.ordinal else pager.currentPage).toFloat())
                                },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(start = 16.dp, end = 16.dp, bottom = navInset + 10.dp),
                            )
                        }
                    }
                }
            }
            ToastHost(
                toasts,
                Modifier.align(Alignment.BottomCenter).padding(bottom = (if (overlay == null) barSpace else navInset) + 12.dp),
            )
        }

        externalImport?.takeIf { it.isNotBlank() }?.let { text ->
            val state by Repo.state.collectAsState()
            val group = state.groups.firstOrNull { it.id == state.currentGroupId }?.displayName.orEmpty()
            NbAlertDialog(
                onDismissRequest = { externalImport = null },
                title = { Text(T("导入分享链接")) },
                text = {
                    Text(T("要把收到的内容导入到分组「%s」吗？", group) + "\n\n" + text.take(120) + if (text.length > 120) "…" else "")
                },
                confirmButton = {
                    NbButton(T("导入"), {
                        close {
                            externalImport = null
                            import(text)
                        }
                    })
                },
                dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
            )
        }

        // 3.0.5: Android's Private DNS set to a provider, said once when the VPN is up
        PrivateDnsNotice(Core.status.collectAsState().value)

        if (dupPolicies > 0) {
            // answered either way, it is not asked again (the setting travels with the data)
            fun answered() {
                dupPolicies = 0
                scope.launch { Repo.updateSettings(kotlinx.serialization.json.buildJsonObject { put("dupPoliciesAsked", kotlinx.serialization.json.JsonPrimitive(true)) }, reload = false) }
            }
            // (left by one of its two buttons only: a tap beside it is no answer)
            NbAlertDialog(
                onDismissRequest = { answered() }, locked = true,
                title = { Text(T("发现 %d 组同名的分组代理", dupPolicies)) },
                text = { Text(T("多次恢复备份留下的。合并后每组只保留规则正在使用的那一个，其余删除。")) },
                confirmButton = {
                    NbButton(T("合并"), {
                        close {
                            answered()
                            scope.launch {
                                Repo.mergeDuplicatePolicies()
                                    .onSuccess { toast.ok(T("已合并，删除了 %d 个分组代理", it)) }
                                    .onFailure { toast.error(it.message ?: T("保存失败")) }
                            }
                        }
                    })
                },
                dismissButton = { NbButton(T("暂不处理"), { dismiss() }, kind = BtnKind.Secondary) },
            )
        }

        dev.efah.nextbox.ui.screens.UpdateDialogs()

        subDialog?.let { sub -> SubscriptionDialog(sub, onDismiss = { subDialog = null }, onAsNode = { subDialog = null; importNodes(sub.url) }) { name, ua ->
            subDialog = null
            // no name typed: the subscription's own (what its server calls it), else its host
            Repo.addAuto(sub.url, name, ua)
            closeAll()
            tab = Tab.Nodes
        } }
        clashAsk?.let { (id, info) -> dev.efah.nextbox.ui.screens.ClashImportDialog(id, info) { Repo.clashAnswered() } }

        noNode?.let { msg ->
            NbAlertDialog(
                onDismissRequest = { Core.clearNoNode() },
                title = { Text(T("没有可用的节点")) },
                text = { Text(msg) },
                confirmButton = { NbButton(T("知道了"), { dismiss() }) },
                dismissButton = {
                    NbButton(T("去节点页"), {
                        close {
                            Core.clearNoNode()
                            closeAll()
                            tab = Tab.Nodes
                        }
                    }, kind = BtnKind.Secondary)
                },
            )
        }

        if (notifyGuide) {
            NbAlertDialog(
                onDismissRequest = {}, locked = true,
                title = { Text(T("在通知栏查看网速")) },
                text = { Text(T("允许 NextBox 发送通知后，连接时通知栏会常驻显示实时网速和今日、本月的流量，还可以在通知里直接断开或切换节点。")) },
                confirmButton = {
                    NbButton(T("允许通知"), {
                        close {
                            notifyGuide = false
                            Prefs.markShown("notify_guide")
                            notifyLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    })
                },
                dismissButton = {
                    NbButton(T("以后再说"), {
                        close {
                            notifyGuide = false
                            Prefs.markShown("notify_guide")
                            connectNow()
                        }
                    }, kind = BtnKind.Secondary)
                },
            )
        }
    }
}

/** Where the bar's highlight is: with the pages ([follow], at a place between two tabs) or on its way to a tab. */
private data class NavPlace(val follow: Boolean, val at: Float)

/**
 * The floating glass navigation bar with a highlight that slides to the selected tab. [place]
 * is read outside composition: the highlight moves with a swipe without the bar being built again.
 */
@Composable
private fun GlassNavBar(tab: Tab, backdrop: Backdrop, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier, place: () -> NavPlace) {
    val c = Nb.c
    val shape = RoundedCornerShape(32.dp)
    val at = remember { androidx.compose.animation.core.Animatable(tab.ordinal.toFloat()) }
    LaunchedEffect(Unit) {
        snapshotFlow(place).collectLatest { p ->
            if (p.follow) at.snapTo(p.at) else at.animateTo(p.at, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow))
        }
    }
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(64.dp)
            .shadow(14.dp, shape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
            .glass(backdrop, radius = 32.dp),
    ) {
        val w = maxWidth / Tab.entries.size
        Box(
            Modifier
                .offset { androidx.compose.ui.unit.IntOffset((w.toPx() * at.value).toInt(), 0) }
                .width(w)
                .fillMaxHeight()
                .padding(5.dp)
                .clip(RoundedCornerShape(27.dp))
                .background(c.softFill, alpha = if (c.dark) 0.7f else 0.8f),
        )
        Row(Modifier.fillMaxSize()) {
            Tab.entries.forEach { t ->
                val sel = t == tab
                val color by animateColorAsState(if (sel) c.accentInk else c.muted, Motion.base(), label = "navc")
                val ink = selColor(sel, c.text, c.muted)
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(27.dp))
                        .selectable(
                            selected = sel, role = Role.Tab,
                            interactionSource = remember { MutableInteractionSource() }, indication = null,
                        ) { onSelect(t) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(t.icon, null, tint = color, modifier = Modifier.size(22.dp))
                    Text(
                        T(t.label), color = ink, fontSize = 11.sp, maxLines = 1,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

/** A subscription address that may be an HTTP proxy, or a link shared by another app. */
@Composable
private fun SubscriptionDialog(sub: dev.efah.nextbox.data.Classified, onDismiss: () -> Unit, onAsNode: () -> Unit, onAdd: (String, String) -> Unit) {
    val c = Nb.c
    // the link's own name to begin with; the host is no name (it shows as what an empty field stands for)
    var name by remember { mutableStateOf(if (sub.named) sub.name else "") }
    // (3.1) the User-Agent it is downloaded with: the settings' one, or one of the common ones
    var ua by remember { mutableStateOf("") }
    val host = remember(sub.url) { runCatching { android.net.Uri.parse(sub.url).host }.getOrNull().orEmpty() }
    val sheet = rememberCloser()
    dev.efah.nextbox.ui.screens.NbSheet(onDismiss = onDismiss, closer = sheet) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(c.accentSoft), contentAlignment = Alignment.Center) {
                Icon(NbIcons.Rss, null, tint = c.accentInk, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.padding(start = 12.dp)) {
                Text(if (sub.likelyProxy) T("这是订阅还是 HTTP 代理？") else T("识别到订阅链接"), style = dev.efah.nextbox.ui.theme.NbType.big, color = c.text)
                Text(
                    sub.url, style = dev.efah.nextbox.ui.theme.NbType.small, color = c.muted, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.MiddleEllipsis,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        dev.efah.nextbox.ui.NbLabeledField(T("订阅名称"), name, { name = it }, placeholder = host, hint = T("留空则使用订阅自带的名称"))
        Text("User-Agent", style = dev.efah.nextbox.ui.theme.NbType.small, color = c.muted, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
        dev.efah.nextbox.ui.screens.UaChoices(ua) { ua = it }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NbButton(T("取消"), { sheet.dismiss() }, Modifier.weight(1f), kind = BtnKind.Secondary)
            NbButton(T("添加订阅"), { sheet.close { onAdd(name.trim(), ua) } }, Modifier.weight(1f))
        }
        if (sub.likelyProxy) {
            NbButton(T("这是一个 HTTP 代理，作为单个节点导入"), { sheet.close(onAsNode) }, Modifier.fillMaxWidth().padding(top = 8.dp), kind = BtnKind.Text)
        }
    }
}
