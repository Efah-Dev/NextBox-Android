package dev.efah.nextbox.ui.screens

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.bg.Box
import dev.efah.nextbox.bg.Speed
import dev.efah.nextbox.bg.Status
import dev.efah.nextbox.data.Prefs
import dev.efah.nextbox.data.Profile
import dev.efah.nextbox.data.protocolName
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.R
import dev.efah.nextbox.ui.backdropSource
import dev.efah.nextbox.ui.BarIcon
import dev.efah.nextbox.ui.fmtBytes
import dev.efah.nextbox.ui.fmtDuration
import dev.efah.nextbox.ui.fmtSpeed
import dev.efah.nextbox.ui.glass
import dev.efah.nextbox.ui.LocalBottomInset
import dev.efah.nextbox.ui.LocalToast
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.NbAlertDialog
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.animColor
import dev.efah.nextbox.ui.Motion
import dev.efah.nextbox.ui.NbPop
import dev.efah.nextbox.ui.NbSwap
import dev.efah.nextbox.ui.selColor
import dev.efah.nextbox.ui.rememberBackdrop
import dev.efah.nextbox.ui.Segmented
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import dev.efah.nextbox.ui.TopBar
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val modes = listOf(
    "global" to "全局代理", // i18n:skip
    "rule" to "规则分流", // i18n:skip
    "direct" to "全部直连", // i18n:skip
)

/**
 * The routing mode (as on NextBox for Windows), the "bypass mainland China"
 * step of rule mode, and which apps use the VPN (代理范围).
 */
@Composable
private fun RouteSection(onPickApps: () -> Unit) {
    val c = Nb.c
    val scope = rememberCoroutineScope()
    val state by Repo.state.collectAsState()
    val mode = state.settings.routeMode
    val bypass = state.settings.bypassCn
    val routeScope by Prefs.routeScope.collectAsState()
    val apps by Prefs.perAppList.collectAsState()
    val appMode by Prefs.perAppMode.collectAsState()
    // "only the selected apps" with nothing selected proxies no app: say so here
    val own = androidx.compose.ui.platform.LocalContext.current.packageName
    val noApps = routeScope == Prefs.SCOPE_APPS && appMode != Prefs.APPS_EXCLUDE && apps.none { it != own }
    // one card, one line per row: the connect button above takes the height left
    NbCard(padding = PaddingValues(0.dp)) {
        Column {
            Segmented(
                modes.map { T(it.second) }, modes.indexOfFirst { it.first == mode }.coerceAtLeast(0),
                onSelect = { i -> scope.launch { Repo.setRouteMode(modes[i].first) } },
                modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp), height = 40.dp,
            )
            val enabled = mode != "direct"
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .clickable(enabled = enabled) { scope.launch { Repo.setBypass(!bypass) } }
                    .padding(start = 16.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(T("绕过中国大陆"), style = NbType.body, color = selColor(enabled, c.text, c.muted), modifier = Modifier.weight(1f))
                // how it resolves names, while it is on
                NbPop(bypass && mode == "rule") { ResolveDnsChip(state.settings.bypassResolve, Modifier.padding(end = 4.dp)) }
                dev.efah.nextbox.ui.NbSwitch(bypass && mode == "rule", { scope.launch { Repo.setBypass(it) } }, enabled = enabled, scale = 0.86f)
            }
            androidx.compose.material3.HorizontalDivider(color = c.line.copy(alpha = 0.5f), modifier = Modifier.padding(horizontal = 16.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onPickApps)
                    .padding(start = 16.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(T("代理范围"), style = NbType.body, color = c.text, modifier = Modifier.weight(1f))
                Text(
                    when {
                        routeScope != Prefs.SCOPE_APPS -> T("所有应用")
                        appMode == Prefs.APPS_EXCLUDE -> T("排除 %d 个应用", apps.size)
                        noApps -> T("还没选应用")
                        else -> T("只代理 %d 个应用", apps.size)
                    },
                    style = NbType.small, color = if (noApps) c.mid else c.muted, maxLines = 1,
                )
                Icon(NbIcons.Chevron, null, tint = c.muted, modifier = Modifier.padding(start = 4.dp).size(16.dp))
            }
        }
    }
}

@Composable
fun HomeScreen(
    onConnect: () -> Unit, onOpenNodes: () -> Unit, onImport: () -> Unit, onPickApps: () -> Unit, onTestSettings: () -> Unit,
    onOpenPage: (String) -> Unit = {},
) {
    val c = Nb.c
    val state by Repo.state.collectAsState()
    val status by Box.status.collectAsState()
    val startedAt by Box.startedAt.collectAsState()
    val speed by Box.speed.collectAsState()
    val session by Box.session.collectAsState()
    val history by Box.history.collectAsState()
    val error by Box.error.collectAsState()
    // re-read after latency tests too (profiles changes)
    val profiles by Repo.profiles.collectAsState()
    // starts from the node list it already has: an empty card for a moment
    // (each time the page is built) made the page jump
    val selected by produceState(profiles.firstOrNull { it.id == state.selectedId }, state.selectedId, profiles) { value = Repo.profile(state.selectedId) }
    // a policy group used instead of the node: its name, and the member it uses
    val runningNode by Box.runningNode.collectAsState()
    val policies by Repo.policies.collectAsState()
    LaunchedEffect(state.selectedPolicy) { if (state.selectedPolicy != 0L) Repo.loadPolicies() }
    val policy = policies.firstOrNull { it.id == state.selectedPolicy }
    val member by produceState<Profile?>(null, policy?.id, policy?.pinned, policy?.selected, runningNode, status) {
        val id = when {
            policy == null -> 0L
            status == Status.Started && runningNode != 0L -> runningNode
            // until the core names it: a member the user fixed, else the last pick
            else -> policy.pinned.takeIf { id -> policy.mode != "select" && id != 0L && policy.nodes.any { it.id == id } }
                ?: policy.selected.takeIf { it != 0L } ?: policy.nodes.firstOrNull()?.id ?: 0L
        }
        value = if (id != 0L) Repo.profile(id) else null
    }
    // the node the core runs (set once a switch has reloaded it), so the check
    // never runs against a core being replaced
    val exitNode = runningNode

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val pageActive = dev.efah.nextbox.ui.LocalPageActive.current
    LaunchedEffect(status, pageActive) {
        while (pageActive && status == Status.Started) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }

    // One fixed screen, never scrolled: everything below the connect button
    // has a fixed height (the status always two lines, whatever it says), and
    // the button takes the height left. In a small window (split screen, a
    // floating window) the top bar goes first (the clipboard import is also
    // under Nodes → 添加), then the traffic chart, the traffic card becomes
    // one line, and only then do the lower cards go: the button stays.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val small = maxHeight < 620.dp
        Column(Modifier.fillMaxSize()) {
            if (small) {
                Spacer(Modifier.statusBarsPadding().height(8.dp))
            } else {
                TopBar(
                    title = "NextBox",
                    leading = {
                        Icon(
                            painterResource(R.drawable.ic_stat_paw), null, tint = c.accent,
                            modifier = Modifier.padding(start = 16.dp, end = 10.dp).size(30.dp),
                        )
                    },
                ) {
                    BarIcon(NbIcons.Clipboard, T("从剪贴板导入"), onImport)
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(bottom = LocalBottomInset.current)) {
                val h = maxHeight
                val compact = h < 560.dp
                val gap = if (compact) 8.dp else 12.dp
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        // the disc takes 78% of the height left at most, so its
                        // lights have room around it and are not cut off at the top
                        val size = minOf(maxHeight * 0.78f, maxWidth * 0.5f, 176.dp)
                        ConnectButton(status, size.coerceAtLeast(56.dp), onConnect)
                    }

                    StatusBlock(status, now - startedAt, startedAt, error, exitNode, policy?.name, compact, onTestSettings)

                    // a tap shows the node in its group (or the policy group) on the nodes page;
                    // another node, or a policy group in its place, fades in over the one before
                    NbSwap(
                        Triple(policy, member, selected), resize = false,
                        contentKey = { (p, m, node) -> if (p != null) "p" + p.id + "/" + m?.id else "n" + node?.id },
                    ) { (p, m, node) ->
                        if (p != null) {
                            PolicyCard(p, m) { NodesReveal.request.value = NodesReveal.Target(policy = p.id); onOpenNodes() }
                        } else {
                            NodeCard(node) { node?.let { NodesReveal.request.value = NodesReveal.Target(node = it.id) }; onOpenNodes() }
                        }
                    }

                    // A stall going on, or the one that just ended (StallUi.kt), stands where the
                    // traffic is: the page is full as it is (one more card pressed the connect
                    // button flat), and the speed says nothing while nothing gets through.
                    val stall by dev.efah.nextbox.bg.StallWatch.state.collectAsState()
                    val stalled = stall.now != null || stall.last != null
                    if (h >= 380.dp && !(stalled && h < 500.dp)) RouteSection(onPickApps)

                    val on = status == Status.Started
                    // the stall card and the traffic fade into each other (the place is the new
                    // one's at once: the connect button above takes the height left)
                    if (stalled || h >= 416.dp) NbSwap(stalled, resize = false) { stall ->
                        when {
                            stall -> StallHomeCard(onOpen = onOpenPage, onNodes = onOpenNodes)
                            h >= 560.dp -> TrafficCard(speed, session, history, on, sparkHeight = 48.dp)
                            h >= 500.dp -> TrafficCard(speed, session, history, on, sparkHeight = 32.dp)
                            h >= 416.dp -> TrafficLine(speed, session)
                        }
                    }
                }
            }
        }
    }
}

/**
 * The connect button: a glass disc over colored lights. The lights drift
 * quickly while the core starts or stops, slowly for a few seconds once
 * connected, and rest otherwise, so the glass always has something to bend.
 */
/** How long the lights of the connect button drift once connected, or once the page is shown again. */
private const val DRIFT_SECONDS = 8f

@Composable
private fun ConnectButton(status: Status, diameter: Dp, onClick: () -> Unit) {
    val c = Nb.c
    val on = status == Status.Started
    val busy = status == Status.Starting || status == Status.Stopping
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) 0.93f else 1f, if (pressed) tween(Motion.PRESS) else Motion.bounce(), label = "press",
    )
    val tint by animateColorAsState(
        if (on) c.accent.copy(alpha = 0.62f) else c.card.copy(alpha = if (c.dark) 0.30f else 0.40f), Motion.slow(), label = "tint",
    )
    val solid by animateColorAsState(if (on) c.accent else c.card, Motion.slow(), label = "solid")
    val paw by animateColorAsState(if (on) Color.White else c.accent, Motion.slow(), label = "paw")
    val energy by animateFloatAsState(
        when (status) {
            Status.Started -> 1f
            Status.Starting, Status.Stopping -> 0.8f
            Status.Stopped -> 0.4f
        },
        Motion.slow(), label = "energy",
    )

    var angle by remember { mutableFloatStateOf(0.6f) }
    val glowActive = dev.efah.nextbox.ui.LocalPageActive.current
    LaunchedEffect(status, glowActive) {
        if (!glowActive) return@LaunchedEffect
        val speed = when (status) {
            Status.Starting, Status.Stopping -> 2.4f
            Status.Started -> 0.3f
            Status.Stopped -> 0f
        }
        if (speed == 0f) return@LaunchedEffect
        if (status == Status.Started) {
            // Connected, the lights drift for a few seconds, slow down and come to rest. Every
            // step of theirs is a redraw of the whole page and of the glass over it (the button's
            // and the tab bar's): drifting for as long as the page was open kept a third to a
            // half of a processor core busy (measured on a phone, 2026-12-20). They drift again
            // each time the page is come back to.
            val began = System.nanoTime()
            var last = began
            while (true) {
                kotlinx.coroutines.delay(33)
                val now = System.nanoTime()
                val since = (now - began) / 1e9f
                if (since >= DRIFT_SECONDS) break
                // full speed, then easing out over the last two seconds
                val ease = ((DRIFT_SECONDS - since) / 2f).coerceIn(0f, 1f)
                angle += (now - last) / 1e9f * speed * ease
                last = now
            }
            return@LaunchedEffect
        }
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            angle += (now - last) / 1e9f * speed
            last = now
        }
    }

    val backdrop = rememberBackdrop()
    val second = c.accent2
    val third = lerp(c.accent, Color(0xFFFFC46B), 0.6f)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().backdropSource(backdrop)) {
            val r = diameter.toPx() / 2
            fun light(color: Color, alpha: Float, a: Float, distance: Float, radius: Float) {
                val p = center + Offset(cos(a) * distance, sin(a) * distance)
                drawCircle(
                    Brush.radialGradient(listOf(color.copy(alpha = alpha * energy), Color.Transparent), p, radius),
                    radius, p,
                )
            }
            light(c.accent, 0.85f, angle, r * 0.72f, r * 1.2f)
            light(second, 0.70f, angle + 2.1f, r * 0.80f, r * 1.05f)
            light(third, 0.55f, angle + 4.2f, r * 0.70f, r * 0.95f)
        }
        if (busy && glowActive) {
            // expanding ring while the core starts or stops
            val pulse = rememberInfiniteTransition(label = "pulse")
            val ring by pulse.animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "ring")
            Box(
                Modifier
                    .size(diameter)
                    .graphicsLayer {
                        val s = 1f + ring * 0.24f
                        scaleX = s
                        scaleY = s
                        alpha = 1f - ring
                    }
                    .border(3.dp, c.accent, CircleShape),
            )
        }
        Box(
            Modifier
                .size(diameter)
                .scale(scale)
                .glass(backdrop, radius = diameter / 2, tint = tint, solid = solid, blur = 12.dp, refraction = 24.dp)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .semantics {
                    role = Role.Button
                    contentDescription = if (on) T("断开连接") else T("连接")
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_stat_paw), null, tint = paw, modifier = Modifier.size(diameter * 0.5f))
        }
    }
}

@Composable
private fun NodeCard(node: Profile?, onClick: () -> Unit) {
    val c = Nb.c
    // a flag in the name moves into the badge, so the row shows one flag only
    val (nameFlag, shownName) = node?.let { dev.efah.nextbox.ui.splitFlag(it.name) } ?: ("" to "")
    NbCard(onClick = onClick, padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                // the flag of the node's region, else two letters from its name
                val flag = nameFlag.ifEmpty { node?.let { dev.efah.nextbox.ui.flagOf(it.region) }.orEmpty() }
                if (flag.isNotEmpty()) {
                    dev.efah.nextbox.ui.FlagText(flag, fontSize = 24.sp)
                } else {
                    Text(
                        node?.let { badge(it.name) } ?: "?",
                        color = c.accentInk, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (node != null) shownName else T("还没有选择节点"), style = NbType.bodyBold.copy(fontSize = 16.sp), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    node?.let { protocolName(it) } ?: T("到「节点」页导入订阅或分享链接"),
                    style = NbType.small.copy(fontSize = 13.sp), color = c.muted, maxLines = 1,
                )
            }
            if (node != null && node.latency != 0) {
                LatencyText(node.latency, Modifier.padding(start = 8.dp))
            }
            Icon(NbIcons.Chevron, null, tint = c.muted, modifier = Modifier.padding(start = 4.dp).size(20.dp))
        }
    }
}

/**
 * The node card while a policy group is used: the node the group uses now,
 * and "protocol · 分组代理" under it (while connected, the group's own name
 * starts the exit line above). Until that node is known, the group's name
 * and size.
 */
@Composable
private fun PolicyCard(policy: dev.efah.nextbox.data.PolicyView, member: Profile?, onClick: () -> Unit) {
    val c = Nb.c
    val (memberFlag, memberName) = member?.let { dev.efah.nextbox.ui.splitFlag(it.name) } ?: ("" to "")
    NbCard(onClick = onClick, padding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                val flag = memberFlag.ifEmpty { member?.let { dev.efah.nextbox.ui.flagOf(it.region) }.orEmpty() }
                if (flag.isNotEmpty()) dev.efah.nextbox.ui.FlagText(flag, fontSize = 24.sp)
                else Icon(NbIcons.Layers, null, tint = c.accentInk, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    if (member != null) memberName else policy.name,
                    style = NbType.bodyBold.copy(fontSize = 16.sp), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (member != null) protocolName(member) + " · " + T("分组代理")
                    else T("分组代理") + " · " + T("%d 个节点", policy.nodes.size),
                    style = NbType.small.copy(fontSize = 13.sp), color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (member != null && member.latency != 0) LatencyText(member.latency, Modifier.padding(start = 8.dp))
            Icon(NbIcons.Chevron, null, tint = c.muted, modifier = Modifier.padding(start = 4.dp).size(20.dp))
        }
    }
}

/** Two letters for the node badge: a region code if the name has one, else its first characters. */
fun badge(name: String): String {
    val regions = linkedMapOf(
        "香港" to "HK", "台湾" to "TW", "日本" to "JP", "东京" to "JP", "大阪" to "JP", "新加坡" to "SG", // i18n:skip
        "美国" to "US", "韩国" to "KR", "首尔" to "KR", "英国" to "UK", "德国" to "DE", "法国" to "FR", // i18n:skip
        "加拿大" to "CA", "澳大利亚" to "AU", "俄罗斯" to "RU", "印度" to "IN", "荷兰" to "NL", "土耳其" to "TR", // i18n:skip
    )
    regions.forEach { (k, v) -> if (name.contains(k)) return v }
    Regex("\\b([A-Z]{2})\\b").find(name)?.let { return it.groupValues[1] }
    return name.trim().take(2).uppercase().ifEmpty { "?" }
}

@Composable
fun LatencyText(latency: Int, modifier: Modifier = Modifier, error: String = "") {
    val c = Nb.c
    val (text, color) = when {
        // a server name that could not be looked up shows as such, not as a timeout
        latency < 0 && error.isNotEmpty() && error == T("解析失败") -> error to c.bad
        latency < 0 -> T("超时") to c.bad
        latency == 0 -> "" to c.muted
        latency < 150 -> "$latency ms" to c.good
        latency < 300 -> "$latency ms" to c.mid
        else -> "$latency ms" to c.slow
    }
    // one line with its unit, in a line of its own height (not the theme's 24 sp)
    if (text.isNotEmpty()) Text(text, color = color, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, modifier = modifier)
}

@Composable
private fun TrafficCard(speed: Speed, session: Speed, history: List<Speed>, on: Boolean, sparkHeight: androidx.compose.ui.unit.Dp) {
    val c = Nb.c
    var today by remember { mutableLongStateOf(0L) }
    var period by remember { mutableLongStateOf(0L) }
    val usageActive = dev.efah.nextbox.ui.LocalPageActive.current
    LaunchedEffect(on, usageActive) {
        while (usageActive) {
            val u = Repo.usage()
            today = u.today.total
            period = u.period.total
            delay(if (on) 5000 else 30000)
        }
    }
    NbCard(padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth()) {
            // A12: a dot in the colour of each one's line in the chart below
            SpeedValue(T("上传"), fmtSpeed(speed.up), Modifier.weight(1f), if (c.duo) c.accent2 else c.muted.copy(alpha = 0.7f))
            SpeedValue(T("下载"), fmtSpeed(speed.down), Modifier.weight(1f), c.accent)
        }
        Spacer(Modifier.height(10.dp))
        if (sparkHeight > 0.dp) Sparkline(history, Modifier.fillMaxWidth().height(sparkHeight))
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            Text(T("本次 %s", fmtBytes(session.up + session.down)), style = NbType.small, color = c.muted, modifier = Modifier.weight(1f))
            Text(T("今日 %s · 本月 %s", fmtBytes(today), fmtBytes(period)), style = NbType.small, color = c.muted)
        }
    }
}

/** The traffic card in one line, for a small window. */
@Composable
private fun TrafficLine(speed: Speed, session: Speed) {
    val c = Nb.c
    NbCard(padding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("↑ " + fmtSpeed(speed.up), style = NbType.bodyBold, color = c.text, modifier = Modifier.weight(1f))
            Text("↓ " + fmtSpeed(speed.down), style = NbType.bodyBold, color = c.text, modifier = Modifier.weight(1f))
            Text(T("本次 %s", fmtBytes(session.up + session.down)), style = NbType.small, color = c.muted)
        }
    }
}

@Composable
private fun SpeedValue(label: String, value: String, modifier: Modifier, dot: Color? = null) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = NbType.small, color = Nb.c.muted)
            if (dot != null) Box(Modifier.padding(start = 6.dp).size(7.dp).clip(CircleShape).background(dot))
        }
        Text(value, style = NbType.big, color = Nb.c.text)
    }
}

/** Download (accent) and upload (grey, or the second colour of a two-colour theme) speed over the last minute. */
@Composable
private fun Sparkline(history: List<Speed>, modifier: Modifier) {
    val c = Nb.c
    Canvas(modifier) {
        if (history.size < 2) return@Canvas
        // A23: a speed can come in below zero (counters that restart with the core): never under the baseline
        val max = (history.maxOf { maxOf(it.up, it.down) }).coerceAtLeast(16 * 1024).toFloat()
        val pad = 3f // half the thickest stroke: the line stays inside
        fun yOf(v: Long) = size.height - pad - (v.coerceIn(0, max.toLong()) / max) * (size.height - 2 * pad)
        fun line(values: List<Long>): Path {
            val p = Path()
            val step = size.width / (values.size - 1)
            values.forEachIndexed { i, v ->
                val x = i * step
                val y = yOf(v)
                if (i == 0) {
                    p.moveTo(x, y)
                } else {
                    val px = (i - 1) * step
                    val py = yOf(values[i - 1])
                    val mid = (px + x) / 2
                    p.cubicTo(mid, py, mid, y, x, y)
                }
            }
            return p
        }
        drawLine(c.line, Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), strokeWidth = 2f)
        clipRect {
            drawPath(line(history.map { it.up }), if (c.duo) c.accent2 else c.muted.copy(alpha = 0.7f), style = Stroke(width = 3f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(line(history.map { it.down }), c.accent, style = Stroke(width = 4.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/**
 * The status under the connect button, always two lines high so that nothing
 * below moves: the state (and how long it has been connected), then where the
 * traffic leaves while connected, otherwise what to do or what went wrong. A
 * long error is cut to one line; tapping it shows all of it.
 */
@Composable
private fun StatusBlock(status: Status, connectedMs: Long, session: Long, error: String?, nodeId: Long, via: String?, compact: Boolean, onTestSettings: () -> Unit) {
    val c = Nb.c
    var showError by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().height(if (compact) 46.dp else 52.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AnimatedContent(
            targetState = status,
            transitionSpec = { dev.efah.nextbox.ui.Motion.fadeIn() togetherWith dev.efah.nextbox.ui.Motion.fadeOut() },
            label = "status",
        ) { st ->
            Text(
                when (st) {
                    Status.Started -> T("已连接") + " · " + fmtDuration(connectedMs.coerceAtLeast(0) / 1000)
                    Status.Starting -> T("正在连接…")
                    Status.Stopping -> T("正在断开…")
                    Status.Stopped -> T("未连接")
                },
                style = if (compact) NbType.title.copy(fontSize = 19.sp) else NbType.title, color = c.text, maxLines = 1,
            )
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            // the second line fades with the first
            NbSwap(status, contentAlignment = Alignment.Center) { st ->
                when (st) {
                    Status.Started -> ExitLine(nodeId, session, via, onTestSettings)
                    Status.Starting -> Text(T("正在启动内核"), style = NbType.small.copy(fontSize = 13.sp), color = c.muted, maxLines = 1)
                    Status.Stopping -> {}
                    Status.Stopped -> Text(
                        error ?: T("点击连接"), style = NbType.small.copy(fontSize = 13.sp), color = if (error != null) c.bad else c.muted,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 24.dp).let { if (error != null) it.clickable { showError = true } else it },
                    )
                }
            }
        }
    }
    if (showError && error != null) {
        NbAlertDialog(
            onDismissRequest = { showError = false },
            title = { Text(T("连接失败")) },
            text = { Text(error) },
            confirmButton = { NbButton(T("知道了"), { dismiss() }) },
        )
    }
}

/**
 * Where the connected node's traffic leaves (落地 IP, its network and the
 * latency), as on the desktop. The result is kept in Repo: coming back to the
 * page shows it; a check runs after connecting or switching nodes and when
 * the last one is 5 minutes old (30 seconds after a failure), only while the
 * page is shown. Tap: show or hide the full IP (or check again after a
 * failure); long press: copy it. While a policy group is used, the line
 * starts with its name (via).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ExitLine(nodeId: Long, session: Long, via: String?, onTestSettings: () -> Unit) {
    val c = Nb.c
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val all by Repo.exit.collectAsState()
    val state = all?.takeIf { it.nodeId == nodeId && it.session == session }
    var reveal by remember { mutableStateOf(false) }
    val exitActive = dev.efah.nextbox.ui.LocalPageActive.current
    LaunchedEffect(nodeId, session, exitActive) {
        if (!exitActive) return@LaunchedEffect
        // a new connection or node: the core has started; give its first
        // connections a moment
        if (Repo.exitDueIn(nodeId, session) == 0L && state?.info == null) delay(1000)
        while (true) {
            Repo.refreshExit(nodeId, session)
            delay(Repo.exitDueIn(nodeId, session).coerceAtLeast(1000))
        }
    }
    val e = state?.info
    val checking = state == null || (state.checking && e == null)
    // green: works; yellow: works, but the test address or the location could
    // not be reached through it; red: the node does not answer
    val down = !checking && e?.nodeWorks != true
    val partly = !checking && !down && (e!!.testError.isNotEmpty() || e.error.isNotEmpty())
    val ok = !checking && !down && !partly
    var details by remember { mutableStateOf(false) }
    val dot = when {
        checking -> c.muted
        down -> c.bad
        partly -> c.mid
        e!!.latency < 300 -> c.good
        else -> c.mid
    }
    val text = (via?.let { "$it · " } ?: "") + when {
        checking -> T("检测落地 IP…")
        down -> T("节点连不上 · 点击查看")
        e!!.testError.isNotEmpty() -> T("节点可用，测试地址打不开 · 点击查看")
        partly -> T("节点可用 · %d ms · 查不到落地 IP", e.latency)
        else -> listOfNotNull(
            (dev.efah.nextbox.ui.flagOf(e.country) + " " + if (reveal) e.ip else maskIp(e.ip)).trim(),
            e.asn.takeIf { it > 0 }?.let { "AS$it" + if (e.org.isNotEmpty()) " " + shortOrg(e.org) else "" },
            T("%d ms", e.latency),
        ).joinToString(" · ")
    }
    Row(
        Modifier.clip(RoundedCornerShape(10.dp))
            .combinedClickable(
                onClick = { if (ok) reveal = !reveal else if (!checking) details = true },
                onLongClick = { if (ok) { dev.efah.nextbox.App.clipboard.setPrimaryClip(android.content.ClipData.newPlainText("NextBox", e!!.ip)); toast.ok(T("已复制")) } },
            )
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(animColor(dot)))
        // what the line says fades into what it says next (the check's result, the IP shown in full)
        val ink = when {
            down -> c.bad
            partly -> c.mid
            else -> c.muted
        }
        NbSwap(text to ink, Modifier.weight(1f, fill = false), contentAlignment = Alignment.Center) { (line, color) ->
            dev.efah.nextbox.ui.FlagText(
                line, style = NbType.small.copy(fontSize = 13.sp), color = color,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
    if (details && e != null) {
        val body = when {
            down -> T("测试地址和备用地址都无法通过这个节点访问，节点可能已失效或在维护。\n\n原因：%s", e.error)
            e.testError.isNotEmpty() -> T("节点能正常使用，但通过它打不开测试地址（%s），所以改用备用地址测出了 %d ms。经 Cloudflare 中转的节点打不开 Cloudflare 的测试地址，可以换一个测试地址。", e.testError, e.latency) +
                (if (e.ip.isNotEmpty()) "\n\n" + T("落地 IP：%s", e.ip) else "")
            else -> T("节点能正常使用，延迟 %d ms，但查不到落地 IP。\n\n原因：%s", e.latency, e.error)
        }
        NbAlertDialog(
            onDismissRequest = { details = false },
            title = { Text(if (down) T("节点连不上") else T("节点可用")) },
            text = { Text(body) },
            confirmButton = {
                NbButton(T("重新检测"), {
                    close {
                        details = false
                        scope.launch { Repo.refreshExit(nodeId, session, force = true) }
                    }
                })
            },
            dismissButton = {
                if (down || e.testError.isNotEmpty()) {
                    NbButton(T("测试地址设置"), { close { details = false; onTestSettings() } }, kind = BtnKind.Secondary)
                } else {
                    NbButton(T("知道了"), { dismiss() }, kind = BtnKind.Secondary)
                }
            },
        )
    }
}

/** 103.151.12.21 → 103.•.•.21; IPv6 keeps its first and last group. */
private fun maskIp(ip: String): String {
    val v4 = ip.split(".")
    if (v4.size == 4) return v4[0] + ".•.•." + v4[3]
    val v6 = ip.split(":").filter { it.isNotEmpty() }
    return if (v6.size >= 2) v6.first() + ":•:" + v6.last() else ip
}

/** "Cloudflare, Inc." → "Cloudflare": the company forms are left out (as on the desktop). */
private fun shortOrg(org: String): String =
    org.replace(Regex("""[,.]?\s+(inc|llc|ltd|limited|co|corp|corporation|gmbh|s\.?a|b\.?v|pte|plc|ag|oy|ab|srl|sas|kk)\b\.?""", RegexOption.IGNORE_CASE), "")
        .trimEnd(',', '.', ' ')
