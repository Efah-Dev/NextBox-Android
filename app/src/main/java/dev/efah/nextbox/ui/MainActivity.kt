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
    data class Chain(val id: Long, val exit: Long = 0) : Overlay
    data class Page(val key: String) : Overlay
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
                NextBoxApp(pendingIntent)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        pendingIntent.value = intent
    }

    companion object {
        const val EXTRA_TAB = "tab"
        const val EXTRA_CONNECT = "connect"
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
     * right away (named by its link or its server, else a name is asked);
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
                Repo.addAuto(what.url, what.name)
                closeAll()
                tab = Tab.Nodes
            }
            "nodes" -> importNodes(text)
            else -> toast(T("没有找到可以导入的节点或订阅"))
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

    // a crash last time: offer the details (helps with reports from phones we cannot test on)
    var crash by remember { mutableStateOf(dev.efah.nextbox.CrashLog.pending()) }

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
            if (intent.getBooleanExtra(MainActivity.EXTRA_CONNECT, false)) connect()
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
                true -> n.skipped?.let { s -> toast.ok(n.text, T("查看")) { Repo.showSkipped(s) } } ?: toast.ok(n.text)
                false -> toast.error(n.text)
                null -> toast(n.text)
            }
        }
    }
    val clashAsk by Repo.clashAsk.collectAsState()
    // which nodes an import left out and why (the 查看 of its message, the mark on a group's card)
    val skippedShown by Repo.skippedShown.collectAsState()
    skippedShown?.let { dev.efah.nextbox.ui.screens.SkippedSheet(it) { Repo.showSkipped(null) } }

    BackHandler(enabled = overlay != null || tab != Tab.Home) {
        if (overlay != null) close() else tab = Tab.Home
    }

    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val barSpace = navInset + 64.dp + 22.dp

    val bgImage by Prefs.bgImage.collectAsState()
    val bgOpacity by Prefs.bgOpacity.collectAsState()
    val cardAlpha = if (bgImage.isNotEmpty()) bgOpacity.coerceIn(30, 100) / 100f else 1f
    CompositionLocalProvider(LocalToast provides toast, LocalGlass provides glassOn, LocalCardAlpha provides cardAlpha) {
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
                                    )
                                    is Overlay.RuleSet -> RuleSetScreen(ov.index) { close() }
                                    is Overlay.RouteTest -> RouteTestScreen(ov.host, ov.pkg) { close() }
                                    is Overlay.Policy -> PolicyEditorScreen(ov.id) { close() }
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
                                            )
                                            Tab.Rules -> RulesScreen(
                                                onClose = null,
                                                onTest = { host -> open(Overlay.RouteTest(host, "")) },
                                                onPerApp = { open(Overlay.PerApp) },
                                                onEditSet = { open(Overlay.RuleSet(it)) },
                                                onEditPolicy = { open(Overlay.Policy(it)) },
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

        dev.efah.nextbox.ui.screens.UpdateDialogs()

        subDialog?.let { sub -> SubscriptionDialog(sub, onDismiss = { subDialog = null }, onAsNode = { subDialog = null; importNodes(sub.url) }) { name ->
            subDialog = null
            // no name typed: the subscription's own, else asked after downloading
            if (name.isEmpty()) Repo.addAuto(sub.url, "") else Repo.addInBackground(name, sub.url)
            closeAll()
            tab = Tab.Nodes
        } }
        val nameAsk by Repo.nameAsk.collectAsState()
        nameAsk?.let { ask -> SubscriptionNameDialog(ask, onDismiss = { Repo.clearNameAsk() }) { name ->
            Repo.clearNameAsk()
            Repo.addInBackground(name, ask.url)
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

        // a serious error last time (the app, or its core): shown once, over everything
        crash?.let { report ->
            dev.efah.nextbox.ui.screens.CrashScreen(report) { dev.efah.nextbox.CrashLog.clear(); crash = null }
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

/** A subscription downloaded without a name of its own: what to call it. */
@Composable
private fun SubscriptionNameDialog(ask: Repo.NameAsk, onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var name by remember { mutableStateOf(ask.suggest) }
    NbAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(T("给这个订阅起个名字")) },
        text = {
            Column {
                Text(T("订阅已经读取好了，但它没有提供名称。"), style = dev.efah.nextbox.ui.theme.NbType.small, color = Nb.c.muted)
                dev.efah.nextbox.ui.NbField(
                    name, { name = it }, singleLine = true, label = { Text(T("订阅名称")) },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
            }
        },
        confirmButton = { NbButton(T("添加"), { close { onAdd(name.trim().ifEmpty { ask.suggest }) } }) },
        dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
    )
}

/** A subscription address that may be an HTTP proxy, or a link shared by another app. */
@Composable
private fun SubscriptionDialog(sub: dev.efah.nextbox.data.Classified, onDismiss: () -> Unit, onAsNode: () -> Unit, onAdd: (String) -> Unit) {
    val c = Nb.c
    var name by remember { mutableStateOf(sub.name) }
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
        dev.efah.nextbox.ui.NbField(name, { name = it }, singleLine = true, label = { Text(T("订阅名称")) }, modifier = Modifier.fillMaxWidth())
        Text(
            T("名称可以留空：添加后用订阅自带的名称，没有再问你。"), style = dev.efah.nextbox.ui.theme.NbType.small, color = c.muted,
            modifier = Modifier.padding(top = 8.dp, start = 4.dp),
        )
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NbButton(T("取消"), { sheet.dismiss() }, Modifier.weight(1f), kind = BtnKind.Secondary)
            NbButton(T("添加订阅"), { sheet.close { onAdd(name.trim()) } }, Modifier.weight(1f))
        }
        if (sub.likelyProxy) {
            NbButton(T("这是一个 HTTP 代理，作为单个节点导入"), { sheet.close(onAsNode) }, Modifier.fillMaxWidth().padding(top = 8.dp), kind = BtnKind.Text)
        }
    }
}
