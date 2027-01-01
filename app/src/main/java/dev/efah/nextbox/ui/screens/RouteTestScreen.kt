package dev.efah.nextbox.ui.screens

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import dev.efah.nextbox.ui.Motion
import dev.efah.nextbox.ui.NbReveal
import dev.efah.nextbox.ui.rememberLast
import dev.efah.nextbox.ui.selColor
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

            // 3.0: the last addresses tried, on one line, with a way to forget them
            // (the fixed list of common sites is gone)
            NbReveal(recent.isNotEmpty()) {
                Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(T("最近"), style = NbType.small.copy(fontWeight = FontWeight.Bold), color = c.muted, modifier = Modifier.padding(start = 4.dp, end = 8.dp))
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        recent.forEach { h ->
                            Text(
                                h, style = NbType.small.copy(fontSize = 13.sp), color = selColor(h == input, c.accentInk, c.text), maxLines = 1,
                                modifier = Modifier.clip(RoundedCornerShape(16.dp)).background(selColor(h == input, c.accentSoft, c.card))
                                    .clickable { input = h }.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = T("清除最近记录")) {
                            dev.efah.nextbox.data.Prefs.clearRecentTests()
                            recent = emptyList()
                        },
                        contentAlignment = Alignment.Center,
                    ) { Icon(NbIcons.Trash, T("清除最近记录"), tint = c.muted, modifier = Modifier.size(18.dp)) }
                }
            }
            // the hint closes when there is a result, and opens again without one
            NbReveal(r == null) {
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
            // the result: which step, where it goes out, what matched
            // (while it closes, it still shows the result it had)
            val resLast = rememberLast(r)
            val hitLast = rememberLast(hit.takeIf { r != null })
            NbReveal(landed) {
                val res = r ?: resLast
                val at = if (r != null) hit else hitLast ?: 0
                if (res != null) {
                val exitTarget = when {
                    res.target == "final" -> if (direct) "direct" else "proxy"
                    else -> res.target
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
                    res.step == "lan" -> T("局域网地址")
                    res.step == "final" -> T("前面都没有匹配到")
                    res.kind == "package" -> T("应用「%s」", apps.firstOrNull { it.pkg == res.value }?.label ?: res.value)
                    res.kind == "geosite" -> T("网站分类 %s", RuleUi.services.firstOrNull { res.value in it.geosite }?.let { T(it.label) } ?: res.value)
                    res.value.isNotEmpty() -> res.value
                    res.step == "ads" -> T("广告域名列表")
                    else -> steps.getOrNull(at)?.title.orEmpty()
                }
                // what the step is about, when that needs a word
                val note = (listOfNotNull(
                    when {
                        res.step == "final" && s.routeMode == "direct" -> T("现在是全部直连。")
                        res.step == "final" && s.routeMode == "global" -> T("现在是全局代理，规则不生效，走首页选中的节点。")
                        res.kind == "package" -> T("这个应用的所有连接都按这条走，不看网址。")
                        else -> null
                    },
                    res.note.ifEmpty { null },
                ) + run {
                    // the steps gone past that a real connection might have left at: numbered as this page numbers them
                    val lines = res.unsure.mapNotNull { u ->
                        val i = steps.indexOfFirst { it.index == u.rule }
                        if (i < 0) null else T("第 %d 步「%s」里有按%s的条件，这里判断不了。实际可能在那一步就命中了", i + 1, steps[i].title, u.kinds.joinToString(" / ") { RuleUi.kindLabel(it) })
                    }
                    lines.take(3) + if (lines.size > 3) listOf(T("另有 %d 步也是这样", lines.size - 3)) else emptyList()
                }).joinToString("\n")
                val (pillBg, pillFg) = RuleUi.targetColors(exitTarget, c)
                NbCard(padding = PaddingValues(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(c.accent, if (c.duo) c.accent2 else c.accentStrong))),
                            contentAlignment = Alignment.Center,
                        ) { Text("${at + 1}", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(T("在第 %d 步被接住", at + 1), style = NbType.small, color = c.muted, maxLines = 1)
                            Text(steps.getOrNull(at)?.title.orEmpty(), fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text(
                            when (exitTarget) { "direct" -> T("直连"); "block" -> T("屏蔽"); else -> T("代理") },
                            fontSize = 12.sp, fontWeight = FontWeight.Bold, color = pillFg,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(pillBg).padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    Column(Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.line.copy(alpha = if (c.dark) 0.5f else 0.7f)).padding(horizontal = 12.dp)) {
                        @Composable
                        fun Line(k: String, v: String, bold: Boolean = false, first: Boolean = false) {
                            if (!first) Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                            Row(Modifier.heightIn(min = 38.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(k, fontSize = 13.sp, color = c.muted, modifier = Modifier.width(76.dp))
                                Text(v, fontSize = 13.sp, color = c.text, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.weight(1f))
                            }
                        }
                        Line(T("从哪里出去"), if (exitTarget == "block") T("不出去，直接拦下") else exit, bold = true, first = true)
                        Line(T("命中的是"), what)
                        Line(T("解析到"), res.resolved.ifEmpty { T("没有解析（按域名匹配）") })
                    }
                    if (note.isNotEmpty()) Text(note, style = NbType.small, color = c.muted, modifier = Modifier.padding(top = 10.dp))
                    Row(
                        Modifier.padding(top = 12.dp).fillMaxWidth().height(44.dp).clip(RoundedCornerShape(22.dp)).background(c.accentSoft).clickable {
                            adding = if (pkg.isNotEmpty() && input.isBlank()) RuleDraft(tab = 1, apps = setOf(pkg), target = "direct")
                            else RuleDraft(tab = 0, text = hostOf(input), target = if (exitTarget == "direct") "proxy" else "direct")
                        },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(NbIcons.Plus, null, tint = c.accentInk, modifier = Modifier.size(16.dp))
                        Text(T("为它单独加规则"), color = c.accentInk, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp))
                    }
                }
            } }

            // the path it went along: one card, the step that took it marked
            Text(T("经过的路径"), style = NbType.small.copy(fontWeight = FontWeight.Bold), color = c.muted, modifier = Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp))
            NbCard(padding = PaddingValues(0.dp)) {
                steps.forEachIndexed { i, st ->
                    val isHit = landed && i == hit
                    val passed = r != null && i < hit && i <= lit
                    val after = r != null && i > hit
                    val rowBg by animateColorAsState(if (isHit) c.accentSoft else c.accentSoft.copy(alpha = 0f), Motion.base(), label = "bg")
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                    Row(Modifier.fillMaxWidth().height(44.dp).background(rowBg).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(22.dp).clip(CircleShape).background(selColor(isHit, c.accent, c.line)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isHit) Icon(NbIcons.Check, null, tint = Color.White, modifier = Modifier.size(13.dp))
                            else Text("${i + 1}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = c.muted)
                        }
                        Text(
                            st.title, fontSize = 14.sp, fontWeight = if (isHit) FontWeight.Bold else FontWeight.Medium,
                            color = if (isHit) c.accentInk else if (after || (!st.on && r != null)) c.muted else c.text,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                        )
                        Text(
                            when {
                                r == null -> if (st.on) "" else T("没开")
                                isHit -> T("在这一步接住")
                                !st.on && passed -> T("没开，跳过")
                                passed -> T("没有命中")
                                after -> T("不再经过")
                                else -> ""
                            },
                            fontSize = 12.sp, color = if (isHit) c.accentInk else c.muted, fontWeight = if (isHit) FontWeight.Bold else FontWeight.Medium, maxLines = 1,
                        )
                    }
                }
            }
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
                        onChange = { sel -> close { pkg = (sel - pkg).firstOrNull() ?: ""; pickApp = false } },
                        showBulkActions = false, padding = PaddingValues(0.dp),
                    )
                }
            },
            confirmButton = { NbButton(T("不指定应用"), { close { pkg = ""; pickApp = false } }) },
        )
    }
    adding?.let { d -> AddRuleSheet(d, onDismiss = { adding = null }) }
}
