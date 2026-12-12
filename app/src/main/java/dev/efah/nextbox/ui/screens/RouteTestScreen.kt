package dev.efah.nextbox.ui.screens

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.data.RouteMatch
import dev.efah.nextbox.ui.BarIcon
import dev.efah.nextbox.ui.flagged
import dev.efah.nextbox.ui.GlassScreen
import dev.efah.nextbox.ui.LocalBottomInset
import dev.efah.nextbox.ui.NbAlertDialog
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbField
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import dev.efah.nextbox.ui.TopBar
import kotlinx.coroutines.delay

/**
 * "试一试": type a website or IP (and optionally pick the app making the
 * connection) and the route path shows the step that takes it, and why.
 */
@Composable
fun RouteTestScreen(initialHost: String, initialPkg: String, onClose: () -> Unit) {
    val c = Nb.c
    val ctx = LocalContext.current
    val state by Repo.state.collectAsState()
    val policies by Repo.policies.collectAsState()
    var input by remember { mutableStateOf(initialHost) }
    var pkg by remember { mutableStateOf(initialPkg) }
    var result by remember { mutableStateOf<RouteMatch?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var pickApp by remember { mutableStateOf(false) }
    var recent by remember { mutableStateOf(dev.efah.nextbox.data.Prefs.recentTests()) }
    var adding by remember { mutableStateOf<RuleDraft?>(null) }
    val apps by produceState<List<AppItem>>(emptyList()) { value = InstalledApps.load(ctx) }
    val appLabel = apps.firstOrNull { it.pkg == pkg }?.label ?: pkg
    val s = state.settings
    val direct = s.routeMode == "direct"
    val appName = { p: String -> apps.firstOrNull { it.pkg == p }?.label ?: p }
    val node = remember(state.selectedId) { Repo.selectedNodeLabel() }.ifEmpty { T("首页选中的节点") }
    LaunchedEffect(Unit) { Repo.loadPolicies() }

    // test as the user types, and again when the rules change
    LaunchedEffect(input, pkg, s) {
        if (input.isBlank()) {
            result = null
            error = null
            return@LaunchedEffect
        }
        delay(250)
        Repo.testRoute(input, pkg).onSuccess { result = it; error = null }.onFailure { result = null; error = it.message }
        // kept once the typing has settled
        delay(1500)
        if (error == null) {
            dev.efah.nextbox.data.Prefs.addRecentTest(input)
            recent = dev.efah.nextbox.data.Prefs.recentTests()
        }
    }

    GlassScreen(header = {
        TopBar(T("试一试"), leading = { BarIcon(NbIcons.Back, T("返回"), onClose) })
        Row(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            NbField(
                input, { input = it }, singleLine = true,
                placeholder = { Text(T("输入网址或 IP")) },
                leadingIcon = { Icon(NbIcons.Search, null, tint = c.muted) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Row(
                Modifier.height(52.dp).clip(RoundedCornerShape(22.dp)).border(1.dp, c.line, RoundedCornerShape(22.dp))
                    .clickable { pickApp = true }.padding(start = 6.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (pkg.isEmpty()) {
                    Icon(NbIcons.Apps, null, tint = c.muted, modifier = Modifier.padding(start = 6.dp).size(18.dp))
                    Text(T("应用"), style = NbType.small, color = c.muted)
                } else {
                    AppIcon(pkg, apps, 30.dp)
                    Text(appLabel, style = NbType.small, color = c.text, maxLines = 1, modifier = Modifier.widthIn(max = 84.dp))
                }
            }
        }
    }) { pad ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = LocalBottomInset.current + 24.dp),
        ) {
            val r = result
            // something to try with one tap: common sites, then the last ones tried
            @Composable
            fun TryChips(title: String, list: List<String>) {
                if (list.isEmpty()) return
                Text(title, style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 6.dp))
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    list.forEach { h ->
                        Text(
                            h, style = NbType.small.copy(fontSize = 13.sp), color = if (h == input) c.accentInk else c.text,
                            modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(if (h == input) c.accentSoft else c.text.copy(alpha = 0.05f))
                                .clickable { input = h }.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
            }
            if (r == null) {
                NbCard(padding = PaddingValues(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(c.accentSoft), contentAlignment = Alignment.Center) {
                            Icon(NbIcons.Route, null, tint = c.accentInk, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            error ?: T("输入网址或 IP，看它在第几步被接住、从哪里出去。也可以选上发起连接的应用。"),
                            style = NbType.small, color = if (error != null) c.bad else c.muted, modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            TryChips(T("常用"), listOf("google.com", "chatgpt.com", "youtube.com", "bilibili.com", "8.8.8.8"))
            TryChips(T("最近"), recent)
            Spacer(Modifier.height(12.dp))
            // the route as the rules page shows it: LAN, the steps in order, everything else
            // (the scenes the phone does not show are left out; index is the rule's place in Settings.rules)
            data class Step(val title: String, val on: Boolean, val index: Int)
            val steps = buildList {
                add(Step(T("局域网和本机地址"), true, -1))
                s.rules.forEachIndexed { i, rule ->
                    if (Route.hiddenStep(rule)) return@forEachIndexed
                    val title = when (rule.kind) {
                        "ads" -> T("屏蔽广告")
                        "scene" -> Route.sceneTitle(rule.values.firstOrNull().orEmpty())
                        else -> Route.title(rule, appName)
                    }
                    add(Step(title, Route.active(s, rule), i))
                }
                add(Step(T("其余流量"), true, -1))
            }
            val last = steps.lastIndex
            fun stepOf(rule: Int) = steps.indexOfFirst { it.index == rule }.takeIf { it > 0 } ?: last
            val hit = when (r?.step) {
                null -> -1
                "lan" -> 0
                "rule" -> stepOf(r.rule)
                "ads" -> stepOf(s.rules.indexOfFirst { it.kind == "ads" })
                "scene" -> stepOf(s.rules.indexOfFirst { it.kind == "scene" && it.values.firstOrNull() == r.scene })
                else -> last
            }
            // A25: the steps light up one by one down to the one that takes it,
            // then the result card opens
            var lit by remember { mutableIntStateOf(-1) }
            LaunchedEffect(hit, r?.target) {
                if (r == null) {
                    lit = -1
                    return@LaunchedEffect
                }
                for (k in 0..hit) {
                    lit = k
                    delay(if (k == hit) 0 else 70)
                }
            }
            val landed = r != null && lit >= hit
            val cur = if (r == null) -1 else minOf(lit, hit)
            steps.forEachIndexed { i, st ->
                val isHit = landed && i == hit
                val on = st.on
                val step = if (i == 0) "lan" else ""
                val target = if (r != null && i == hit) r.target else ""
                val tone = when {
                    !isHit -> c.accent
                    target == "final" -> if (direct) RuleUi.targetColors("direct", c).second else c.accentInk
                    step == "lan" -> RuleUi.targetColors("direct", c).second
                    else -> RuleUi.targetColors(target, c).second
                }
                val toneBg = when {
                    !isHit -> c.card
                    target == "final" -> if (direct) RuleUi.targetColors("direct", c).first else c.accentSoft
                    step == "lan" -> RuleUi.targetColors("direct", c).first
                    else -> RuleUi.targetColors(target, c).first
                }
                val passed = r != null && i < hit && i <= lit
                val state2 = when {
                    r == null -> ""
                    isHit -> T("在这一步接住")
                    !on && passed -> T("没开，跳过")
                    passed -> T("没匹配，继续")
                    i > hit -> T("不再经过")
                    else -> ""
                }
                val dot by animateDpAsState(if (isHit) 22.dp else 14.dp, label = "dot")
                val cardBg by animateColorAsState(if (isHit) toneBg else c.card.copy(alpha = if (passed || r == null || i <= hit) 1f else 0.5f), label = "bg")
                val cardLine by animateColorAsState(if (isHit) tone else c.cardBorder, label = "line")
                Row(Modifier.height(IntrinsicSize.Min)) {
                    Column(Modifier.width(26.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                        val lineOn = c.accentStrong.copy(alpha = 0.7f)
                        val lineOff = c.line
                        Box(Modifier.width(2.dp).height(11.dp + (22.dp - dot) / 2).background(if (i == 0) Color.Transparent else if (r != null && i <= cur) lineOn else lineOff))
                        Box(
                            Modifier.size(dot).clip(CircleShape)
                                .background(if (isHit) tone else if (passed) c.card else c.line.copy(alpha = 0.4f))
                                .border(2.dp, if (isHit) tone else if (passed) c.accentStrong else c.line, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) { if (isHit) Icon(NbIcons.Check, null, tint = Color.White, modifier = Modifier.size(12.dp)) }
                        Box(Modifier.width(2.dp).weight(1f).background(if (i == last) Color.Transparent else if (r != null && i < cur) lineOn else lineOff))
                    }
                    Spacer(Modifier.width(10.dp))
                    Row(
                        Modifier.weight(1f).padding(vertical = 2.dp).heightIn(min = 42.dp)
                            .alpha(if (r == null || i <= hit) 1f else 0.55f)
                            .clip(RoundedCornerShape(14.dp)).background(cardBg)
                            .border(1.dp, cardLine, RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            st.title, style = NbType.body.copy(fontSize = 13.5.sp, fontWeight = if (isHit) FontWeight.Bold else FontWeight.Normal),
                            color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                        )
                        Text(state2, style = NbType.small.copy(fontSize = 11.5.sp, fontWeight = if (isHit) FontWeight.Bold else FontWeight.Normal), color = if (isHit) tone else c.muted)
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(
                landed,
                enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
                exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically(),
            ) { if (r != null) Column {
                Spacer(Modifier.height(14.dp))
                val exitTarget = when {
                    r.target == "final" -> if (direct) "direct" else "proxy"
                    else -> r.target
                }
                val exit = when {
                    exitTarget == "proxy" -> node
                    exitTarget.startsWith("policy:") -> {
                        val p = policies.firstOrNull { it.id == RuleUi.policyId(exitTarget) }
                        val chosen = p?.nodes?.firstOrNull { it.id == p.selected } ?: p?.nodes?.minByOrNull { if (it.latency > 0) it.latency else Int.MAX_VALUE }
                        T("分组代理 %s", p?.name ?: "") + (chosen?.let { " · " + flagged(it.name, it.region) } ?: "")
                    }
                    else -> RuleUi.targetLabel(exitTarget, policies)
                }
                val what = when {
                    r.kind == "package" -> T("应用「%s」", apps.firstOrNull { it.pkg == r.value }?.label ?: r.value)
                    r.kind == "geosite" -> T("「%s」", RuleUi.services.firstOrNull { r.value in it.geosite }?.let { T(it.label) } ?: r.value)
                    else -> T("「%s」", r.value)
                }
                val reason = when (r.step) {
                    "ads" -> T("在广告域名列表里，被「屏蔽广告」拦下。")
                    "lan" -> T("这是局域网地址（比如家里的路由器），总是直连。")
                    "scene" -> T("被「%s」接住。", Route.sceneTitle(r.scene))
                    "final" -> when (s.routeMode) {
                        "direct" -> T("现在是全部直连。")
                        "global" -> T("现在是全局代理，规则不生效，走首页选中的节点。")
                        else -> T("前面每一步都没匹配到，走首页选中的节点。")
                    }
                    else -> T("命中「%s」：%s", s.rules.getOrNull(r.rule)?.let { Route.title(it, appName) } ?: "", what) +
                        if (r.kind == "package") "\n" + T("这个应用的所有连接都按这条走，不看网址。") else ""
                } + (if (r.resolved.isNotEmpty()) "\n" + T("按 IP 判断的步骤用直连 DNS 解析出的 %s", r.resolved) else "") +
                    if (r.note.isNotEmpty()) "\n" + r.note else ""
                NbCard(padding = PaddingValues(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(T("结果"), style = NbType.bodyBold.copy(fontSize = 13.sp), color = c.muted, modifier = Modifier.weight(1f))
                        TargetPill(exitTarget, policies, label = exit)
                    }
                    Text(reason, style = NbType.body.copy(fontSize = 13.5.sp), color = c.text, modifier = Modifier.padding(top = 8.dp))
                    dev.efah.nextbox.ui.NbTextButton(T("想换个走法？加一条规则"), {
                        adding = if (pkg.isNotEmpty() && input.isBlank()) RuleDraft(tab = 1, apps = setOf(pkg), target = "direct")
                        else RuleDraft(tab = 0, text = hostOf(input), target = if (exitTarget == "direct") "proxy" else "direct")
                    }, bold = true)
                }
            } }
        }
    }

    if (pickApp) {
        NbAlertDialog(
            onDismissRequest = { pickApp = false },
            title = { Text(T("发起连接的应用")) },
            text = {
                Box(Modifier.fillMaxWidth().height(420.dp)) {
                    AppChooser(
                        selected = setOfNotNull(pkg.ifEmpty { null }),
                        onChange = { sel -> pkg = (sel - pkg).firstOrNull() ?: ""; pickApp = false },
                        showBulkActions = false, padding = PaddingValues(0.dp),
                    )
                }
            },
            confirmButton = { NbButton(T("不指定应用"), { pkg = ""; pickApp = false }) },
        )
    }
    adding?.let { d -> AddRuleSheet(d, onDismiss = { adding = null }) }
}
