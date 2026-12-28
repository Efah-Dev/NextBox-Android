package dev.efah.nextbox.ui.screens

import dev.efah.nextbox.ui.LeaveWhenEmpty
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.data.PolicyView
import dev.efah.nextbox.data.Prefs
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.data.Rule
import dev.efah.nextbox.data.Settings
import dev.efah.nextbox.ui.BarIcon
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.dragAbove
import dev.efah.nextbox.ui.longPressReorder
import dev.efah.nextbox.ui.dragRow
import dev.efah.nextbox.ui.GlassScreen
import dev.efah.nextbox.ui.LocalBottomInset
import dev.efah.nextbox.ui.LocalToast
import dev.efah.nextbox.ui.animColor
import dev.efah.nextbox.ui.Motion
import dev.efah.nextbox.ui.NbReveal
import dev.efah.nextbox.ui.NbSwap
import dev.efah.nextbox.ui.rememberCloser
import dev.efah.nextbox.ui.rememberLast
import dev.efah.nextbox.ui.selColor
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbField
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.rememberDragState
import dev.efah.nextbox.ui.Segmented
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import dev.efah.nextbox.ui.TopBar
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val modeOptions = listOf("global" to "全局代理", "rule" to "规则分流", "direct" to "全部直连") // i18n:skip

/**
 * 分流规则: the routing mode and, in rule mode, the route every connection
 * takes from top to bottom (as on NextBox for Windows). LAN addresses come
 * first and "everything else" last; in between, ad blocking, the scenes and
 * the user's rules and rule sets are steps that can be dragged into any
 * order. A step leaves at the first match. With the text mode switch on, the
 * same rules are edited as text instead.
 */
@Composable
fun RulesScreen(onClose: (() -> Unit)?, onTest: (String) -> Unit, onPerApp: () -> Unit, onEditSet: (Int) -> Unit, onEditPolicy: (Long) -> Unit, onSchemes: () -> Unit = {}) {
    // 多选 of the policy groups (分组代理 below the rules)
    val policySel = dev.efah.nextbox.ui.rememberSelection<Long>()
    var deletingPolicies by remember { mutableStateOf(false) }
    val c = Nb.c
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val state by Repo.state.collectAsState()
    val policies by Repo.policies.collectAsState()
    policySel.LeaveWhenEmpty(policies.size)
    val textMode by Prefs.ruleTextMode.collectAsState()
    val detailed by Prefs.ruleCardsDetailed.collectAsState()
    val routeScope by Prefs.routeScope.collectAsState()
    val appMode by Prefs.perAppMode.collectAsState()
    val apps by Prefs.perAppList.collectAsState()
    val s = state.settings
    val node = remember(state.selectedId) { Repo.selectedNodeLabel() }.ifEmpty { T("首页选中的节点") }
    val labels by produceState(emptyMap<String, String>()) { value = InstalledApps.load(ctx).associate { it.pkg to it.label } }
    val appLabel = { p: String -> labels[p] ?: p }
    LaunchedEffect(Unit) { Repo.loadPolicies() }

    // while a step is dragged, the order lives here; it is saved when the finger lifts
    val drag = rememberDragState()
    var local by remember { mutableStateOf<List<Rule>?>(null) }
    val rules = local ?: s.rules
    LaunchedEffect(drag.key) {
        val moved = local
        if (drag.key == null && moved != null) {
            Repo.saveRules(moved).onFailure { toast.error(it.message ?: T("保存失败")) }
            local = null
        }
    }
    var adding by remember { mutableStateOf<RuleDraft?>(null) }
    var pickService by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(-1) }
    var sceneSheet by remember { mutableStateOf<String?>(null) }
    var finalSheet by remember { mutableStateOf(false) }
    var adsSheet by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }

    fun save(next: List<Rule>) = scope.launch { Repo.saveRules(next).onFailure { toast.error(it.message ?: T("保存失败")) } }

    val exitLabel = { t: String ->
        when {
            t == "proxy" -> node
            else -> RuleUi.targetLabel(t, policies)
        }
    }

    GlassScreen(header = {
        // as a tab (3.0) there is nothing to go back to
        TopBar(if (onClose == null) T("分流") else T("分流规则"), leading = if (onClose != null) ({ BarIcon(NbIcons.Back, T("返回"), onClose) }) else null) {
            // 3.0 (design D): the page shows the path and nothing else; its choices are in this menu
            var barMenu by remember { mutableStateOf(false) }
            // 3.1: the scheme in use, and the way to the others (分流方案)
            val schemes by Repo.schemes.collectAsState()
            androidx.compose.foundation.layout.Row(
                Modifier
                    .padding(end = 2.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(999.dp))
                    .background(Nb.c.accentSoft)
                    .clickable(onClick = onSchemes)
                    .padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    schemes.current.name.ifEmpty { T("默认") }, style = NbType.small, color = Nb.c.accentInk, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 132.dp),
                )
                Icon(NbIcons.ChevronDown, T("分流方案"), tint = Nb.c.accentInk, modifier = Modifier.size(16.dp))
            }
            Box {
                BarIcon(NbIcons.More, T("更多"), { barMenu = true })
                dev.efah.nextbox.ui.NbMenu(barMenu, { barMenu = false }) {
                    dev.efah.nextbox.ui.NbMenuItem(T("试一试"), NbIcons.Search, { barMenu = false; onTest("") })
                    dev.efah.nextbox.ui.NbMenuItem(if (textMode) T("卡片模式") else T("文本模式"), null, { barMenu = false; Prefs.setRuleTextMode(!textMode) })
                    if (!textMode) {
                        dev.efah.nextbox.ui.NbMenuItem(if (detailed) T("简约列表") else T("详细卡片"), null, { barMenu = false; Prefs.setRuleCardsDetailed(!detailed) })
                        dev.efah.nextbox.ui.NbMenuItem(if (s.routeHideOff) T("显示未开启的步骤") else T("隐藏未开启的步骤"), null, {
                            barMenu = false
                            scope.launch { Repo.updateSettings(buildJsonObject { put("routeHideOff", !s.routeHideOff) }, reload = false) }
                        })
                    }
                    dev.efah.nextbox.ui.NbMenuItem(T("恢复默认"), null, { barMenu = false; confirmReset = true }, danger = true)
                }
            }
        }
        Segmented(
            modeOptions.map { T(it.second) }, modeOptions.indexOfFirst { it.first == s.routeMode }.coerceAtLeast(0),
            onSelect = { i -> scope.launch { Repo.setRouteMode(modeOptions[i].first) } },
            modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp), height = 38.dp,
        )
    }) { pad ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 6.dp, bottom = LocalBottomInset.current + 24.dp),
        ) {
            // the mode the banner is about (kept while the banner closes)
            val bannerMode = rememberLast(s.routeMode.takeIf { it != "rule" })
            NbReveal(s.routeMode != "rule") {
                // what this mode does, and the way to the mode the path is for
                NbCard(Modifier.fillMaxWidth().padding(bottom = 12.dp), padding = PaddingValues(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp), color = c.accentSoft.copy(alpha = 0.6f)) {
                    Text(
                        if (bannerMode == "global") T("全局代理：除局域网和广告拦截外，全部流量经当前节点；以下步骤暂不生效。")
                        else T("全部直连：不经过代理；以下步骤暂不生效。"),
                        style = NbType.small.copy(fontSize = 13.sp, lineHeight = 19.sp), color = c.text,
                    )
                    Text(
                        T("切换到规则分流"), color = c.accentInk, fontWeight = FontWeight.Bold, fontSize = 13.5.sp,
                        modifier = Modifier.padding(top = 10.dp).clip(RoundedCornerShape(10.dp)).background(c.card)
                            .clickable { scope.launch { Repo.setRouteMode("rule") } }.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }

            // rule-sets the connection went without: said here, quietly, with a way to get them
            val unused by Repo.ruleSetsUnused.collectAsState()
            val unusedShown = rememberLast(unused.takeIf { it.isNotEmpty() })
            NbReveal(unused.isNotEmpty()) { UnusedRuleSets(unusedShown.orEmpty()) }

            // 文本 ↔ 卡片: one fades into the other
            NbSwap(textMode) { asText -> Column {
            if (asText) {
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        T("文本模式 · 每行一条规则"),
                        style = NbType.small.copy(fontSize = 12.5.sp), color = c.muted, modifier = Modifier.weight(1f),
                    )
                    Text(
                        T("返回卡片模式"), color = c.accentInk, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { Prefs.setRuleTextMode(false) }.padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
                RulesText(s, policies)
            } else {
                // what the list is, and the way to the text form
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        T("路由路径 · 从上往下，先匹配到的生效"),
                        style = NbType.small.copy(fontSize = 12.5.sp), color = c.muted, modifier = Modifier.weight(1f),
                    )
                    Text(
                        T("文本模式"), color = c.accentInk, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { Prefs.setRuleTextMode(true) }.padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
                val shown = rules.indices.filter { !Route.hidden(s, rules[it]) }
                val keys = Route.keys(rules)
                val shownKeys = shown.map { keys[it] }
                // 简约 ↔ 详细: the whole path fades from one look into the other
                NbSwap(detailed) { full -> Column {
                // where connections come from (with the detailed cards; the list starts at step 1)
                if (full) {
                val start = when {
                    routeScope != Prefs.SCOPE_APPS -> T("手机上所有应用")
                    appMode == Prefs.APPS_EXCLUDE -> T("除了排除的 %d 个应用", apps.size)
                    else -> T("选中的 %d 个应用", apps.size)
                }
                Row(Modifier.railLine(first = true).clip(RoundedCornerShape(16.dp)).clickable(onClick = onPerApp)) {
                    Rail { StartDot() }
                    Row(
                        Modifier.weight(1f).padding(bottom = 6.dp).heightIn(min = DotTop * 2 + DotSize).padding(start = 2.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(start, style = NbType.bodyBold, color = c.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(T("代理范围"), style = NbType.small, color = c.muted)
                        Icon(NbIcons.Chevron, null, tint = c.muted, modifier = Modifier.padding(start = 2.dp).size(14.dp))
                    }
                }
                }

                // 1: LAN, fixed
                StepCard(
                    number = 1, active = true, last = false, fixed = true, detailed = full,
                    title = T("局域网和本机地址"), tag = null, sub = T("192.168.x.x、10.x.x.x、127.0.0.1 等"),
                    exit = T("直连"), exitTarget = "direct",
                )

                // keyed: a moved step keeps its own composition (and the drag
                // gesture running in it), instead of the slot it moved out of
                // (every step that can show: ad blocking that is off and hidden stays in the
                // column, folded, so that it opens and closes instead of popping in and out)
                rules.indices.filter { !Route.hiddenStep(rules[it]) }.forEach { i -> key(keys[i]) {
                    val r = rules[i]
                    val key = keys[i]
                    // the steps shown before this one: its number on the path, after the fixed first
                    val k = shown.count { it < i }
                    val on = Route.active(s, r)
                    val target = Route.target(s, r)
                    val handle = Modifier.longPressReorder(drag, key, shownKeys, gap = if (full) 6.dp else 0.dp) { from, to ->
                        local = Route.move(local ?: s.rules, (local ?: s.rules).indices.filter { !Route.hidden(s, (local ?: s.rules)[it]) }, from, to)
                    }
                    // only the card moves: the numbers and the line stay where they are
                    val card = Modifier.dragRow(drag, key)
                    Box(Modifier.dragAbove(drag, key)) {
                        when {
                            r.kind == "ads" -> NbReveal(!Route.hidden(s, r)) { StepCard(
                                number = k + 2, active = on, last = false, reorder = handle, cardModifier = card, detailed = full,
                                title = T("屏蔽广告"), tag = T("内置"),
                                sub = when {
                                    !s.blockAds -> T("已关闭")
                                    s.adBlockSource.isEmpty() -> T("常见的广告和跟踪域名")
                                    else -> T(Repo.adSources.firstOrNull { it.id == s.adBlockSource }?.name ?: s.adBlockSource)
                                },
                                exit = T("屏蔽"), exitTarget = "block",
                                option = if (s.adBlockSource.isEmpty()) T("内置规则") else T(Repo.adSources.firstOrNull { it.id == s.adBlockSource }?.name ?: s.adBlockSource),
                                onOption = { adsSheet = true },
                                checked = s.blockAds,
                                onToggle = { v -> scope.launch { Repo.updateSettings(buildJsonObject { put("blockAds", v) }) } },
                                onClick = { adsSheet = true },
                            ) }
                            r.kind == "scene" -> {
                                val id = r.values.firstOrNull().orEmpty()
                                StepCard(
                                    number = k + 2, active = on, last = false, reorder = handle, cardModifier = card, detailed = full,
                                    title = Route.sceneTitle(id), tag = T("内置"),
                                    sub = when {
                                        !Route.sceneOn(s, id) -> T("已关闭")
                                        s.routeMode != "rule" -> T("规则分流时生效")
                                        else -> Route.sceneDesc(id) + " · " + ResolveDns.label(s.bypassResolve)
                                    },
                                    exit = exitLabel(target), exitTarget = target,
                                    // bypassing mainland China always goes direct; its choice is how names resolve
                                    onTarget = if (id == "cn") null else ({ t -> scope.launch { Repo.saveRules(s.rules, s.scenes.map { if (it.id == id) it.copy(target = t) else it }) } }),
                                    option = if (id == "cn") ResolveDns.short(s.bypassResolve) else null,
                                    onOption = if (id == "cn") ({ sceneSheet = id }) else null,
                                    checked = Route.sceneOn(s, id),
                                    onToggle = { v -> scope.launch { Repo.saveRules(s.rules, s.scenes.map { if (it.id == id) it.copy(enabled = v) else it }) } },
                                    // off, the step stays on the path and is switched on right there, as on the home page
                                    onEnable = if (id == "cn" && !Route.sceneOn(s, id)) ({ scope.launch { Repo.setBypass(true) } }) else null,
                                    onClick = { sceneSheet = id },
                                )
                            }
                            else -> StepCard(
                                number = k + 2, active = on, last = false, reorder = handle, cardModifier = card, detailed = full,
                                title = Route.title(r, appLabel), tag = if (r.isSet) T("规则集") else null,
                                sub = when {
                                    r.kind == "process" -> T("电脑程序，只在 Windows 版生效")
                                    r.disabled -> T("已停用")
                                    !r.filled -> T("还没填内容")
                                    else -> Route.summary(r, appLabel)
                                },
                                exit = exitLabel(target), exitTarget = target,
                                onTarget = { t -> save(rules.toMutableList().also { it[i] = r.copy(target = t) }) },
                                option = if (r.isSet) T("%d 项", r.items.size) else null,
                                onOption = if (r.isSet) ({ onEditSet(i) }) else null,
                                checked = !r.disabled,
                                onToggle = if (r.kind == "process") null else ({ v -> save(rules.toMutableList().also { it[i] = r.copy(disabled = !v) }) }),
                                onClick = { if (r.isSet) onEditSet(i) else editing = i },
                            )
                        }
                    }
                } }

                // last: everything else, fixed; in rule mode it goes where the user says
                val finalTarget = Route.finalTarget(s, policies)
                StepCard(
                    number = shown.size + 2, active = true, last = true, fixed = true, detailed = full,
                    title = T("其余流量"), tag = null, sub = T("上面都没有命中的"),
                    exit = exitLabel(finalTarget), exitTarget = finalTarget,
                    onExitClick = if (s.routeMode == "rule") ({ finalSheet = true }) else null,
                    onClick = if (s.routeMode == "rule") ({ finalSheet = true }) else null,
                )
                } }

                var addMenu by remember { mutableStateOf(false) }
                val dash = c.muted.copy(alpha = 0.55f)
                Box(Modifier.padding(top = 12.dp)) {
                    Row(
                        Modifier.fillMaxWidth().height(46.dp).clip(RoundedCornerShape(23.dp))
                            .drawBehind {
                                drawRoundRect(
                                    dash, cornerRadius = androidx.compose.ui.geometry.CornerRadius(23.dp.toPx()),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
                                )
                            }
                            .clickable { addMenu = true },
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
                    ) {
                        Icon(NbIcons.Plus, null, tint = c.muted, modifier = Modifier.size(18.dp))
                        Text(T("添加规则或规则集"), color = c.muted, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp))
                    }
                    // 3.0: a short panel from the bottom (three fixed rows, nothing to scroll)
                    // instead of a menu that opened at the button's left edge
                    val addPanel = rememberCloser()
                    // the panel slides away, then what was chosen opens
                    if (addMenu) NbSheet(onDismiss = { addMenu = false }, scroll = false, closer = addPanel) {
                        Text(T("添加到路由路径"), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = c.text, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            AddWay(NbIcons.Plus, T("一条规则"), T("一个域名、一个应用或一段 IP，直接指定怎么走")) { addPanel.close { addMenu = false; adding = RuleDraft() } }
                            AddWay(NbIcons.Layers, T("规则集"), T("把很多条规则收成一步，整组一起指定去向")) { addPanel.close { addMenu = false; onEditSet(-1) } }
                            AddWay(NbIcons.Apps, T("按服务添加"), T("从常用服务里选：YouTube、Telegram、OpenAI…")) { addPanel.close { addMenu = false; pickService = true } }
                        }
                    }
                }
                // try an address: the step that takes it is told right here, as it is typed;
                // the line opens the page with the whole path (and the app to try it as)
                var tryHost by remember { mutableStateOf("") }
                var tryHit by remember { mutableStateOf<dev.efah.nextbox.data.RouteMatch?>(null) }
                LaunchedEffect(tryHost, s) {
                    val q = tryHost.trim()
                    if (q.isEmpty()) {
                        tryHit = null
                        return@LaunchedEffect
                    }
                    kotlinx.coroutines.delay(300)
                    tryHit = Repo.testRoute(q).getOrNull()
                }
                NbCard(Modifier.fillMaxWidth().padding(top = 12.dp), padding = PaddingValues(14.dp)) {
                    Text(T("试一试：输入网址，看它走哪一步"), style = NbType.small, color = c.muted)
                    dev.efah.nextbox.ui.NbField(
                        tryHost, { tryHost = it }, singleLine = true,
                        placeholder = { Text("www.youtube.com") },
                        leadingIcon = { Icon(NbIcons.Search, null, tint = c.muted, modifier = Modifier.size(18.dp)) },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri, imeAction = androidx.compose.ui.text.input.ImeAction.Search,
                        ),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onTest(tryHost.trim()) }),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                    val hitLast = rememberLast(tryHit)
                    NbReveal(tryHit != null) {
                        val m = tryHit ?: hitLast ?: return@NbReveal
                        fun at(i: Int) = shown.indexOf(i).takeIf { it >= 0 }
                        val (n, title) = when (m.step) {
                            "lan" -> 1 to T("局域网和本机地址")
                            "ads" -> at(rules.indexOfFirst { it.kind == "ads" })?.let { it + 2 to T("屏蔽广告") }
                            "scene" -> at(rules.indexOfFirst { it.kind == "scene" && it.values.firstOrNull() == m.scene })?.let { it + 2 to Route.sceneTitle(m.scene) }
                            "rule" -> at(m.rule)?.let { it + 2 to Route.title(rules[m.rule], appLabel) }
                            else -> null
                        } ?: (shown.size + 2 to T("其余流量"))
                        Row(
                            Modifier.fillMaxWidth().padding(top = 6.dp).clip(RoundedCornerShape(10.dp)).clickable { onTest(tryHost.trim()) }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                T("在第 %d 步被接住：%s → %s", n, title, exitLabel(m.target)),
                                style = NbType.small.copy(fontSize = 13.sp), color = c.text, modifier = Modifier.weight(1f),
                            )
                            Icon(NbIcons.Chevron, null, tint = c.muted, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            } }

            if (onClose != null) {
            // 分组代理: groups of nodes a rule or a scene can send traffic to (as in the Windows settings)
            Text(T("分组代理"), style = NbType.bodyBold.copy(fontSize = 15.sp), color = c.text, modifier = Modifier.padding(start = 4.dp, top = 22.dp))
            Text(
                T("一组节点（例如全部日本节点），自动选用最快的或手动指定。可作为规则的出口，也可在节点页直接用它连接。"),
                style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 8.dp),
            )
            // 多选 (long press a group): test or delete several
            val policyIds = policies.map { it.id }
            NbReveal(policySel.active) {
                dev.efah.nextbox.ui.SelectionBar(
                    policySel.count, policySel.all(policyIds), { policySel.toggleAll(policyIds) }, { policySel.stop() },
                    Modifier.padding(bottom = 8.dp),
                ) {
                    val ids = policySel.picked.orEmpty()
                    dev.efah.nextbox.ui.BarIcon(NbIcons.Bolt, T("测速"), {
                        Repo.testLatency(policies.filter { it.id in ids }.flatMap { p -> p.nodes.map { it.id } }.distinct())
                    })
                    dev.efah.nextbox.ui.BarIcon(NbIcons.Trash, T("删除"), { if (ids.isNotEmpty()) deletingPolicies = true }, tint = c.bad)
                }
            }
            NbCard(padding = PaddingValues(0.dp)) {
                policies.forEach { p ->
                    val sub = when {
                        p.nodes.isEmpty() -> T("没有节点")
                        p.mode == "select" -> T("手动选择 · 用 %s", (p.nodes.firstOrNull { it.id == p.selected } ?: p.nodes.first()).let { dev.efah.nextbox.ui.flagged(it.name, it.region) })
                        else -> T("%s · %d 个节点", dev.efah.nextbox.ui.policyMode(p.mode), p.nodes.size)
                    }
                    dev.efah.nextbox.ui.NavRow(
                        p.name, sub, picking = policySel.active, picked = policySel.has(p.id),
                        onLongClick = { if (!policySel.active && policies.size > 1) policySel.start(p.id) },
                        onClick = { if (policySel.active) policySel.toggle(p.id) else onEditPolicy(p.id) },
                    )
                    dev.efah.nextbox.ui.RowDivider()
                }
                NbReveal(!policySel.active) { Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { onEditPolicy(0) }.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(NbIcons.Plus, null, tint = c.accentInk, modifier = Modifier.size(18.dp))
                    Text(T("新建分组代理"), color = c.accentInk, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
                } }
            }

            Spacer(Modifier.height(12.dp))
            NbCard(padding = PaddingValues(0.dp)) {
                if (!textMode) {
                    dev.efah.nextbox.ui.SwitchRow(T("隐藏未开启的步骤"), T("关闭的步骤不显示"), s.routeHideOff, { v ->
                        scope.launch { Repo.updateSettings(buildJsonObject { put("routeHideOff", v) }, reload = false) }
                    })
                }
                dev.efah.nextbox.ui.SwitchRow(T("文本模式"), T("每行一条规则，适合一次改很多条"), textMode, { Prefs.setRuleTextMode(it) })
            }
            dev.efah.nextbox.ui.NbTextButton(T("恢复默认"), { confirmReset = true }, Modifier.align(Alignment.End), color = c.muted)
            }
        }
    }

    if (deletingPolicies) {
        val ids = policySel.picked.orEmpty()
        dev.efah.nextbox.ui.NbAlertDialog(
            onDismissRequest = { deletingPolicies = false },
            title = { Text(T("删除分组代理")) },
            text = { Text(T("确定删除选中的 %d 个分组代理吗？用到它们的规则会改走当前节点。", ids.size)) },
            confirmButton = {
                NbButton(T("删除"), {
                    close {
                        deletingPolicies = false
                        scope.launch {
                            for (id in ids) Repo.deletePolicy(id).onFailure { toast.error(it.message ?: T("删除失败")) }
                            policySel.stop()
                        }
                    }
                }, kind = BtnKind.Danger)
            },
            dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
        )
    }
    adding?.let { d -> AddRuleSheet(d, onDismiss = { adding = null }) }
    // 按服务添加: the list of services first (a page), then the same sheet with them chosen
    if (pickService) ServicePicker(emptySet(), onDone = { picked -> pickService = false; if (picked.isNotEmpty()) adding = RuleDraft(services = picked, target = "proxy") }, onDismiss = { pickService = false })
    if (editing >= 0 && editing < s.rules.size) RuleEditSheet(editing, onDismiss = { editing = -1 })
    sceneSheet?.let { id ->
        NbSheet(onDismiss = { sceneSheet = null }) {
            Text(Route.sceneTitle(id), style = NbType.big, color = c.text)
            Text(Route.sceneDesc(id), style = NbType.small, color = c.muted, modifier = Modifier.padding(top = 2.dp, bottom = 14.dp))
            EnabledCard(T("开启"), Route.sceneOn(s, id)) { v ->
                scope.launch { Repo.saveRules(s.rules, s.scenes.map { if (it.id == id) it.copy(enabled = v) else it }) }
            }
            Spacer(Modifier.height(14.dp))
            // always direct; what can be chosen is how names are resolved
            ResolveDnsChoice(s.bypassResolve)
        }
    }
    if (adsSheet) {
        NbSheet(onDismiss = { adsSheet = false }) {
            Text(T("屏蔽广告"), style = NbType.big, color = c.text)
            Text(T("常见的广告和跟踪域名"), style = NbType.small, color = c.muted, modifier = Modifier.padding(top = 2.dp, bottom = 14.dp))
            EnabledCard(T("开启"), s.blockAds) { v -> scope.launch { Repo.updateSettings(buildJsonObject { put("blockAds", v) }) } }
            // B11: which list blocks the ads; a downloaded one stands in once it is there
            Text(T("规则来源"), style = NbType.bodyBold.copy(fontSize = 14.sp), color = c.text, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Repo.adSources.forEach { src ->
                    dev.efah.nextbox.ui.ChoiceCard(s.adBlockSource == src.id, T(src.name), T(src.note), onClick = {
                        if (s.adBlockSource == src.id) return@ChoiceCard
                        scope.launch {
                            Repo.updateSettings(buildJsonObject { put("adBlockSource", src.id) })
                                .onSuccess { Repo.refreshRuleSets() }
                                .onFailure { toast.error(it.message ?: T("保存失败")) }
                        }
                    })
                }
            }
            Text(
                T("第三方列表连接后在后台下载，每天更新一次；下载好之前和下载失败时用内置列表。"),
                style = NbType.small, color = c.muted, modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
    if (finalSheet) {
        // a page of its own: a sheet as long as the screen jerked while scrolling;
        // no blocking: it would cut the phone off everything not listed above
        TargetPickerPage(
            T("其余流量"), T("上面的步骤都没有命中的流量。只让部分网站走节点时，可以选「直连」。"),
            Route.finalTarget(s, policies), policies, withBlock = false, onDismiss = { finalSheet = false },
        ) { t ->
            scope.launch {
                Repo.updateSettings(buildJsonObject { put("finalTarget", if (t == "proxy") "" else t) })
                    .onFailure { toast.error(it.message ?: T("保存失败")) }
            }
        }
    }
    if (confirmReset) {
        dev.efah.nextbox.ui.NbAlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(T("恢复默认分流规则")) },
            text = { Text(T("会删除你添加的所有规则和规则集，步骤顺序恢复成刚安装时的样子，并开启「绕过中国大陆」。路由模式、屏蔽广告和分组代理不变。")) },
            confirmButton = {
                NbButton(T("恢复默认"), {
                    close {
                        confirmReset = false
                        val (r, sc) = Route.defaults()
                        scope.launch { Repo.saveRules(r, sc).onSuccess { toast.ok(T("已恢复默认分流规则")) } }
                    }
                }, kind = BtnKind.Danger)
            },
            dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
        )
    }
}

/** The rules as text (see Route.toText); saved a moment after typing stops, when it reads without errors. */
@Composable
private fun RulesText(s: Settings, policies: List<PolicyView>) {
    val c = Nb.c
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(Route.toText(s.rules, policies)) }
    var errors by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(text) {
        kotlinx.coroutines.delay(600)
        val p = Route.fromText(text, policies, s.rules)
        errors = p.errors
        if (p.errors.isNotEmpty()) return@LaunchedEffect
        // (the core may refuse: a site category or an IP region there is not; its words, in the place of the errors)
        if (p.rules != s.rules) scope.launch { Repo.saveRules(p.rules, s.scenes).onFailure { errors = listOf(it.message ?: T("保存失败")) } }
    }
    NbField(
        text, { text = it },
        textStyle = NbType.small.copy(fontFamily = FontFamily.Monospace, fontSize = 12.5.sp, lineHeight = 18.sp),
        minLines = 12,
        modifier = Modifier.fillMaxWidth(),
    )
    NbSwap(errors.isNotEmpty()) { bad -> Column {
    if (bad) {
        errors.take(5).forEach { Text(it, style = NbType.small, color = c.bad, modifier = Modifier.padding(top = 4.dp)) }
    } else {
        Text(
            T("修改会自动保存。类型：geosite、suffix（域名）、domain（完整域名）、keyword、regex、geoip、cidr（IP 段）、package（安卓应用）；规则集里还可以用 url（规则集网址）。"),
            style = NbType.small, color = c.muted, modifier = Modifier.padding(top = 6.dp, start = 4.dp),
        )
    }
    } }
}

/**
 * The rule-sets the connection went without (their files could not be downloaded, or are no
 * rule-sets), each with the reason: the steps that use them match less than they say, or
 * nothing. 重新下载 asks for them again; what arrives is used at once (the core is reloaded).
 */
@Composable
private fun UnusedRuleSets(items: List<dev.efah.nextbox.data.RuleSetMissing>) {
    val c = Nb.c
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    NbCard(Modifier.fillMaxWidth().padding(bottom = 12.dp), padding = PaddingValues(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), radius = 16.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(NbIcons.Warning, null, tint = SkippedInk, modifier = Modifier.size(16.dp))
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                items.take(3).forEach { Text(T("规则集「%s」这次没有用上：%s", it.name, it.reason), style = NbType.small.copy(fontSize = 12.5.sp, lineHeight = 18.sp), color = c.muted) }
                if (items.size > 3) Text(T("还有 %d 个没有列出", items.size - 3), style = NbType.small.copy(fontSize = 12.5.sp, lineHeight = 18.sp), color = c.muted)
            }
            Text(
                if (busy) T("正在下载…") else T("重新下载"), color = if (busy) c.muted else c.accentInk, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = !busy) {
                    busy = true
                    scope.launch {
                        val n = Repo.retryRuleSets()
                        if (n > 0) toast.ok(T("已下载 %d 个规则集", n)) else toast.error(T("还是没有下载到"))
                        busy = false
                    }
                }.padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun StartDot() {
    Box(Modifier.size(DotSize).clip(CircleShape).background(Nb.c.text), contentAlignment = Alignment.Center) {
        Icon(NbIcons.Phone, null, tint = Nb.c.bg, modifier = Modifier.size(14.dp))
    }
}

private val DotSize = 26.dp

/** Where a dot sits: centred on a one-line step card (44 dp of content and 6 dp of padding above and below). */
private val DotTop = 15.dp

/**
 * The line through every step of the path, drawn behind a row over the
 * height the row has right now: each row draws its own piece, so the pieces
 * meet; the first starts and the last ends at its dot. (Measured ahead with
 * IntrinsicSize, the row took a card's final height at once, and the steps
 * below jumped when a card got shorter.)
 */
@Composable
private fun Modifier.railLine(first: Boolean = false, last: Boolean = false): Modifier {
    val line = Nb.c.accent.copy(alpha = 0.35f)
    return drawBehind {
        val x = RailWidth.toPx() / 2
        val mid = (DotTop + DotSize / 2).toPx()
        val top = if (first) mid else 0f
        val bottom = if (last) mid else size.height
        if (bottom > top) drawLine(line, Offset(x, top), Offset(x, bottom), strokeWidth = 2.dp.toPx())
    }
}

private val RailWidth = 30.dp

/** The left column of the path: a step's dot, on the line of railLine. */
@Composable
private fun Rail(dot: @Composable () -> Unit) {
    Box(Modifier.width(RailWidth).padding(top = DotTop), contentAlignment = Alignment.TopCenter) { dot() }
    Spacer(Modifier.width(10.dp))
}

/**
 * One step of the route, in two lines and the exit under them, so that long
 * names and lists show: its number on the path; the title and the switch;
 * what it matches (up to two lines); where it goes. [reorder] makes the card
 * draggable (a long press, see longPressReorder); a tap is [onClick].
 * [onExitClick] makes the exit a button of its own (the last step).
 */
@Composable
fun StepCard(
    number: Int,
    active: Boolean,
    last: Boolean,
    title: String,
    tag: String?,
    sub: String,
    exit: String,
    exitTarget: String,
    fixed: Boolean = false,
    reorder: Modifier? = null,
    checked: Boolean = false,
    onToggle: ((Boolean) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    onExitClick: (() -> Unit)? = null,
    highlight: Boolean = false,
    /** Every detail (two lines, the exit below, the switch) instead of one line; the switch is then in the step's sheet. */
    detailed: Boolean = true,
    /** 详细: the exit at the bottom left opens a row of targets (直连 / 代理 / 屏蔽, and [onClick] for the rest). */
    onTarget: ((String) -> Unit)? = null,
    /** 详细: a small choice of the step at the bottom right (its list, its resolving). */
    option: String? = null,
    onOption: (() -> Unit)? = null,
    /** On the card only (see dragRow): the dot and the line stay in place. */
    cardModifier: Modifier = Modifier,
    /** 简约: the step is off and can be switched on right here — 启用 takes the exit's place (详细 has the switch). */
    onEnable: (() -> Unit)? = null,
) {
    val c = Nb.c
    val (bg, fg) = RuleUi.targetColors(exitTarget, c)
    // a dot takes the colours of the step that moves into its place
    val anim = Motion.base<Color>()
    // 1 while the step takes part, 0 while it is off: it greys and lights up over a moment
    val live by androidx.compose.animation.core.animateFloatAsState(if (active || highlight) 1f else 0f, Motion.base(), label = "live")
    val dotFill by animateColorAsState(if (highlight) fg else if (active) c.card else c.line.copy(alpha = 0.4f), anim, label = "dotFill")
    val dotRing by animateColorAsState(if (active || highlight) fg else c.line, anim, label = "dotRing")
    val dotText by animateColorAsState(if (active) fg else c.muted, anim, label = "dotText")
    if (!detailed) {
        // 3.0 (design D): the steps are the rows of one card — the number, what it is and what it
        // matches, where it goes, and a handle where it can be moved. The first row has the card's
        // upper corners and the last its lower ones.
        val shape = RoundedCornerShape(
            topStart = if (number == 1) 20.dp else 0.dp, topEnd = if (number == 1) 20.dp else 0.dp,
            bottomStart = if (last) 20.dp else 0.dp, bottomEnd = if (last) 20.dp else 0.dp,
        )
        Column(
            Modifier.fillMaxWidth().then(cardModifier).then(reorder ?: Modifier).clip(shape).background(animColor(if (highlight) bg else c.card))
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        ) {
            if (number > 1) Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
            // a step that takes no part is greyed, each piece by itself: 启用 keeps its full colour
            val dim = Modifier.alpha(0.55f + 0.45f * live)
            Row(
                Modifier.heightIn(min = 58.dp).padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(dim.size(24.dp).clip(CircleShape).background(if (highlight) fg else c.line), contentAlignment = Alignment.Center) {
                    if (highlight) Icon(NbIcons.Check, null, tint = Color.White, modifier = Modifier.size(13.dp))
                    else Text("$number", color = c.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Column(Modifier.weight(1f).padding(start = 12.dp).then(dim)) {
                    StepTitle(null, title)
                    Text(sub, style = NbType.small.copy(fontSize = 12.sp), color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (onEnable != null) EnablePill(onEnable, Modifier.padding(start = 8.dp))
                else ExitPill(exit, active || highlight, bg, fg, onExitClick, Modifier.padding(start = 8.dp).widthIn(max = 104.dp).then(dim), arrow = false)
                if (reorder != null) {
                    Icon(NbIcons.Grip, T("拖动排序"), tint = c.muted.copy(alpha = 0.6f), modifier = Modifier.padding(start = 6.dp, end = 4.dp).size(18.dp).then(dim))
                } else {
                    Spacer(Modifier.width(28.dp))
                }
            }
        }
        return
    }
    Row(Modifier.railLine(last = last)) {
        Rail {
            Box(
                Modifier.size(DotSize).clip(CircleShape).background(dotFill).border(2.dp, dotRing, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (highlight) Icon(NbIcons.Check, null, tint = Color.White, modifier = Modifier.size(13.dp))
                else Text("$number", color = dotText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        NbCard(
            Modifier.weight(1f).padding(bottom = 6.dp).then(cardModifier).then(reorder ?: Modifier).alpha(0.7f + 0.3f * live)
                .animateContentSize(Motion.settle()),
            onClick = onClick,
            // the title row is centred on the dot (DotTop + DotSize / 2 from the top)
            padding = PaddingValues(start = 14.dp, end = if (detailed) 8.dp else 10.dp, top = 10.dp, bottom = 10.dp),
            radius = 16.dp,
            color = if (highlight) bg else if (active) c.card else c.card.copy(alpha = 0.5f),
            border = animColor(if (highlight) fg else c.cardBorder),
        ) {
            // A1: 简约 ↔ 详细 crossfades while the card changes height
            androidx.compose.animation.AnimatedContent(
                detailed,
                transitionSpec = { (dev.efah.nextbox.ui.Motion.fadeIn() togetherWith dev.efah.nextbox.ui.Motion.fadeOut()).using(androidx.compose.animation.SizeTransform(clip = false)) },
                label = "detail",
            ) { full -> Column {
            if (full) {
                Row(Modifier.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                    StepTitle(tag, title, Modifier.weight(1f))
                    if (onToggle != null) dev.efah.nextbox.ui.NbSwitch(checked, onToggle, Modifier.padding(start = 6.dp), scale = 0.8f)
                }
                Text(
                    sub, style = NbType.small.copy(fontSize = 12.sp, lineHeight = 17.sp), color = c.muted, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 6.dp),
                )
                // the exit on the left (opening the targets), the step's own choice on the right
                var choosing by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    ExitPill(
                        exit, active || highlight, bg, fg,
                        onExitClick ?: onTarget?.let { { choosing = !choosing } },
                        Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.weight(1f))
                    if (option != null) OptionChip(option, onOption)
                }
                androidx.compose.animation.AnimatedVisibility(
                    choosing && onTarget != null,
                    enter = dev.efah.nextbox.ui.Motion.reveal(), exit = dev.efah.nextbox.ui.Motion.conceal(),
                ) {
                    androidx.compose.foundation.layout.FlowRow(
                        Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf("direct" to T("直连"), "proxy" to T("代理"), "block" to T("屏蔽")).forEach { (t, label) ->
                            TargetQuick(label, t == exitTarget) { choosing = false; onTarget?.invoke(t) }
                        }
                        if (onClick != null) TargetQuick(T("节点 / 分组代理…"), exitTarget.startsWith("node:") || exitTarget.startsWith("policy:")) { choosing = false; onClick() }
                    }
                }
            } else {
                // one line: what it is (and what it matches) on the left, where it goes on the right
                Row(Modifier.heightIn(min = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        StepTitle(tag, title)
                        Text(sub, style = NbType.small.copy(fontSize = 11.5.sp), color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    ExitPill(exit, active || highlight, bg, fg, onExitClick, Modifier.padding(start = 8.dp).widthIn(max = 104.dp), arrow = false)
                }
            }
            } }
        }
    }
}

/** One of the targets offered under a step (详细). */
@Composable
private fun TargetQuick(label: String, on: Boolean, onClick: () -> Unit) {
    val c = Nb.c
    Text(
        label, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = selColor(on, c.accentInk, c.text),
        modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(selColor(on, c.accentSoft, c.text.copy(alpha = 0.05f)))
            .border(1.dp, selColor(on, c.accent.copy(alpha = 0.5f), c.accent.copy(alpha = 0f)), RoundedCornerShape(9.dp))
            .clickable(onClick = onClick).padding(horizontal = 11.dp, vertical = 6.dp),
    )
}

/** A step's own small choice at the bottom right of its card (详细). */
@Composable
private fun OptionChip(label: String, onClick: (() -> Unit)?) {
    val c = Nb.c
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).border(1.dp, c.line, RoundedCornerShape(8.dp))
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(start = 8.dp, end = if (onClick != null) 4.dp else 8.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 11.5.sp, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 120.dp))
        if (onClick != null) Icon(NbIcons.ChevronDown, null, tint = c.muted, modifier = Modifier.padding(start = 2.dp).size(14.dp))
    }
}

/** A step's tag ("内置", "规则集") and title, on one line. */
@Composable
private fun StepTitle(tag: String?, title: String, modifier: Modifier = Modifier) {
    val c = Nb.c
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (tag != null) {
            Text(
                tag, color = c.accentInk, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(end = 6.dp).clip(RoundedCornerShape(6.dp)).background(c.accentSoft).padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
        Text(title, style = NbType.body.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Medium), color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Where a step sends traffic; a button of its own with [onClick] (the last step). */
@Composable
private fun ExitPill(exit: String, lit: Boolean, bg: Color, fg: Color, onClick: (() -> Unit)?, modifier: Modifier = Modifier, arrow: Boolean = true) {
    val c = Nb.c
    Row(
        modifier.clip(RoundedCornerShape(8.dp))
            .background(animColor(if (lit) bg else c.line.copy(alpha = 0.4f)))
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(start = 8.dp, end = if (onClick != null) 4.dp else 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (arrow) "→ $exit" else exit, color = animColor(if (lit) fg else c.muted), fontSize = 12.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
        if (onClick != null) Icon(NbIcons.ChevronDown, null, tint = fg, modifier = Modifier.padding(start = 2.dp).size(16.dp))
    }
}

/** 启用, where a step that is off would show its exit: a tap switches the step on. */
@Composable
private fun EnablePill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Nb.c
    Text(
        T("启用"), color = c.accentInk, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = modifier.clip(RoundedCornerShape(8.dp)).background(c.accentSoft).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** A switch in a card of its own, at the top of a step's sheet. */
@Composable
fun EnabledCard(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    NbCard(padding = PaddingValues(0.dp), radius = 16.dp) {
        dev.efah.nextbox.ui.SwitchRow(label, null, checked, onChange)
    }
}

/** Editing one rule: its name, values, target, on / off, or deleting it. */
@Composable
private fun RuleEditSheet(index: Int, onDismiss: () -> Unit) {
    val c = Nb.c
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val state by Repo.state.collectAsState()
    val policies by Repo.policies.collectAsState()
    val rule = remember { state.settings.rules[index] }
    var name by remember { mutableStateOf(rule.name) }
    var text by remember { mutableStateOf(rule.values.joinToString(if (rule.kind == "regex") "\n" else "\n")) }
    var target by remember { mutableStateOf(rule.target) }
    var regions by remember { mutableStateOf(if (rule.kind == "geoip") rule.values.toSet() else emptySet()) }
    var apps by remember { mutableStateOf(if (rule.kind == "package") rule.values.toSet() else emptySet()) }
    var picking by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(!rule.disabled) }
    val installed by produceState<List<AppItem>>(emptyList()) { value = InstalledApps.load(ctx) }

    fun values(): List<String> = when (rule.kind) {
        "geoip" -> regions.toList()
        "package" -> apps.toList()
        "regex" -> text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        else -> text.split('\n', ',', '，', ' ').map { it.trim() }.filter { it.isNotEmpty() }
    }

    val sheet = rememberCloser()
    // the sheet slides away, then the rules are saved
    fun save(next: List<Rule>, msg: String) = sheet.close {
        onDismiss()
        dev.efah.nextbox.ui.AfterClose.launch { Repo.saveRules(next).onSuccess { toast.ok(msg) }.onFailure { toast.error(it.message ?: T("保存失败")) } }
    }

    NbSheet(onDismiss, closer = sheet) {
        Text(T("编辑规则"), style = NbType.big, color = c.text)
        Text(Route.kindLabel(rule.kind), style = NbType.small, color = c.muted, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))
        if (rule.kind != "process") {
            EnabledCard(T("启用这条规则"), enabled) { enabled = it }
            Spacer(Modifier.height(12.dp))
        }
        NbField(
            name, { name = it }, singleLine = true,
            label = { Text(T("名称（可选）")) },
            supportingText = { Text(T("活动页会用这个名称显示命中这条规则的连接")) },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        when (rule.kind) {
            "geoip" -> RegionField(regions) { regions = it }
            "package" -> {
                AppsField(apps, installed) { picking = true }
            }
            "process" -> Text(T("电脑程序，只在 Windows 版生效"), style = NbType.small, color = c.muted)
            else -> NbField(
                text, { text = it }, minLines = 3, maxLines = 8,
                label = { Text(T("一行一个")) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(T("走哪里"), style = NbType.bodyBold.copy(fontSize = 14.sp), color = c.text)
        Spacer(Modifier.height(8.dp))
        TargetChips(target, policies) { target = it }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NbButton(T("删除"), { save(state.settings.rules.filterIndexed { i, _ -> i != index }, T("已删除")) }, Modifier.weight(1f).height(48.dp), kind = BtnKind.Danger)
            NbButton(T("保存"), {
                    val v = values().map { RuleUi.normalize(rule.kind, it) }.filter { it.isNotEmpty() }.distinct()
                    if (v.isEmpty() && rule.kind != "process") { toast.error(T("还没填内容")); return@NbButton }
                    val next = state.settings.rules.toMutableList()
                    if (index < next.size) next[index] = rule.copy(name = name.trim(), values = if (rule.kind == "process") rule.values else v, target = target, disabled = !enabled)
                    save(next, T("已保存"))
                }, Modifier.weight(2f).height(48.dp))
        }
    }
    if (picking) AppPicker(apps, onDone = { apps = it; picking = false }, onDismiss = { picking = false })
}

/** The regions of an IP region rule as chips, and the picker to change them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RegionField(selected: Set<String>, onChange: (Set<String>) -> Unit) {
    val c = Nb.c
    var open by remember { mutableStateOf(false) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        selected.forEach { code -> dev.efah.nextbox.ui.Chip(Regions.name(code), true, onClick = { onChange(selected - code) }) }
        dev.efah.nextbox.ui.Chip(if (selected.isEmpty()) T("选择地区") else T("＋ 地区"), false, onClick = { open = true })
    }
    if (open) RegionPicker(selected, onDone = { onChange(it); open = false }, onDismiss = { open = false })
}

/** The apps of an app rule as chips, and the button that opens the chooser. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppsField(selected: Set<String>, installed: List<AppItem>, onPick: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        selected.forEach { p -> dev.efah.nextbox.ui.Chip(installed.firstOrNull { it.pkg == p }?.label ?: p, true, onClick = onPick) }
        dev.efah.nextbox.ui.Chip(if (selected.isEmpty()) T("选择应用") else T("＋ 应用"), false, onClick = onPick)
    }
}

/** An installed app's icon, or its first letter. */
@Composable
fun AppIcon(pkg: String, apps: List<AppItem>, size: Dp) {
    val c = Nb.c
    val a = apps.firstOrNull { it.pkg == pkg }
    // read when the row shows (InstalledApps keeps it)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val icon by androidx.compose.runtime.produceState(InstalledApps.iconNow(pkg), pkg) { value = InstalledApps.icon(ctx, pkg) }
    if (icon != null) {
        Image(icon!!.asImageBitmap(), null, Modifier.size(size))
    } else {
        Box(Modifier.size(size).clip(RoundedCornerShape(size / 3)).background(c.accentSoft), contentAlignment = Alignment.Center) {
            Text((a?.label ?: pkg.substringAfterLast('.')).take(1).uppercase(), color = c.accentInk, fontSize = (size.value * 0.42f).sp, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * Direct, proxy and block as chips, and one more that opens the page with the
 * policy groups, whole subscriptions and one node (TargetPickerPage): many
 * groups made a long, ragged run of chips here.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TargetChips(selected: String, policies: List<PolicyView>, withBlock: Boolean = true, onPick: (String) -> Unit) {
    val c = Nb.c
    var page by remember { mutableStateOf(false) }
    if (page) {
        TargetPickerPage(T("选择去向"), null, selected, policies, withBlock, onDismiss = { page = false }, onPick = onPick)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val basic = listOfNotNull("direct", "proxy", if (withBlock) "block" else null)
        val more = selected.startsWith("policy:") || selected.startsWith("node:")
        (basic + "more").forEach { t ->
            val on = if (t == "more") more else t == selected
            val (bg, fg) = RuleUi.targetColors(if (t == "more") selected.ifEmpty { "policy:" } else t, c)
            val label = when {
                t != "more" -> RuleUi.targetLabel(t, policies)
                selected.startsWith("node:") -> T("节点 · %s", RuleUi.targetLabel(selected, policies))
                selected.startsWith("policy:") -> T("分组代理 · %s", RuleUi.targetLabel(selected, policies))
                // (the same with and without policy groups: the page it opens always has them)
                else -> T("节点 / 分组代理…")
            }
            Box(
                Modifier.height(38.dp).clip(RoundedCornerShape(19.dp))
                    .background(selColor(on, bg, bg.copy(alpha = 0f)))
                    .border(1.dp, selColor(on, fg.copy(alpha = 0.5f), c.line), RoundedCornerShape(19.dp))
                    .clickable { if (t == "more") page = true else onPick(t) }.padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = selColor(on, fg, c.muted), fontSize = 13.5.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
}

/** One of the ways to add to the route path, in the panel the add button opens. */
@Composable
private fun AddWay(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, sub: String, onClick: () -> Unit) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).clip(RoundedCornerShape(18.dp)).background(c.line.copy(alpha = if (c.dark) 0.5f else 0.7f))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(c.accentSoft), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.accentInk, modifier = Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, fontWeight = FontWeight.Bold, color = c.text)
            Text(sub, style = NbType.small, color = c.muted)
        }
        Icon(NbIcons.Chevron, null, tint = c.muted, modifier = Modifier.size(18.dp))
    }
}
