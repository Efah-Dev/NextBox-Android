package dev.efah.nextbox.ui.screens

import dev.efah.nextbox.ui.LeaveWhenEmpty
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import dev.efah.nextbox.ui.pressPosition
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.data.Group
import dev.efah.nextbox.data.Profile
import dev.efah.nextbox.data.protocolName
import dev.efah.nextbox.data.Prefs
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.ui.BarIcon
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.ChoiceOption
import dev.efah.nextbox.ui.ChoiceSheet
import dev.efah.nextbox.ui.dragRow
import dev.efah.nextbox.ui.EmptyHint
import dev.efah.nextbox.ui.fmtBytes
import dev.efah.nextbox.ui.glass
import dev.efah.nextbox.ui.GlassScreen
import dev.efah.nextbox.ui.label
import dev.efah.nextbox.ui.LocalBottomInset
import dev.efah.nextbox.ui.LocalToast
import dev.efah.nextbox.ui.longPressDrag
import dev.efah.nextbox.ui.NbAlertDialog
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbField
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.NbMenu
import dev.efah.nextbox.ui.NbMenuDivider
import dev.efah.nextbox.ui.NbMenuItem
import dev.efah.nextbox.ui.rememberDragState
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import dev.efah.nextbox.ui.TopBar
import dev.efah.nextbox.ui.dragSelect
import dev.efah.nextbox.ui.NbFab
import dev.efah.nextbox.ui.rememberDragSelectState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.jsonPrimitive

/**
 * Asks the nodes page to show a node (in its group) or a policy group (on
 * the 分组代理 tab): scrolled to and lit up for a moment. Set it before
 * switching to the page (the node card of the home page does).
 */
object NodesReveal {
    data class Target(val node: Long = 0, val policy: Long = 0)

    val request = MutableStateFlow<Target?>(null)
}

@Composable
fun NodesScreen(
    onEdit: (Long) -> Unit,
    onNew: (type: String) -> Unit,
    onImportClipboard: () -> Unit,
    onScan: () -> Unit,
    onNewChain: (exit: Long) -> Unit,
    onEditPolicy: (Long) -> Unit = {},
) {
    val c = Nb.c
    val toast = LocalToast.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val state by Repo.state.collectAsState()
    val profiles by Repo.profiles.collectAsState()
    val testing by Repo.testing.collectAsState()
    // A1: which policy group cards are unfolded (all folded unless opened)
    val policyOpen by dev.efah.nextbox.data.Prefs.policyOpen.collectAsState()
    // whether a download test runs (the live figures change four times a second: only the rows' results read them)
    val speedActive by remember { Repo.speedRun.map { it != null }.distinctUntilChanged() }.collectAsState(false)
    val updating by Repo.updating.collectAsState()
    val scope = rememberCoroutineScope()
    val group = state.groups.firstOrNull { it.id == state.currentGroupId }

    var sheet by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<String?>(null) } // sub | group | edit-group | delete-group | delete-nodes | duplicates | order
    // the group the group dialogs are about (a long press on another group's chip selects it first)
    var dialogGroup by remember { mutableStateOf<Group?>(null) }
    var menu by remember { mutableStateOf(false) }
    // null = not searching
    var query by remember { mutableStateOf<String?>(Prefs.nodeQuery(state.currentGroupId)) }
    // each group brings back its own search (kept until it is closed)
    LaunchedEffect(state.currentGroupId) { query = Prefs.nodeQuery(state.currentGroupId) }
    // null = normal mode, otherwise the ids picked in multi-select mode
    var picked by remember { mutableStateOf<Set<Long>?>(null) }
    // 分组代理: the policy groups, to connect through one (PolicyUse.kt)
    val policies by Repo.policies.collectAsState()
    val runningNode by dev.efah.nextbox.bg.Box.runningNode.collectAsState()
    var showPolicies by remember { mutableStateOf(Prefs.nodesOnPolicies) }
    LaunchedEffect(showPolicies) { Prefs.nodesOnPolicies = showPolicies }
    // 多选 of the policy groups (分组代理 tab): test or delete several
    val policySel = dev.efah.nextbox.ui.rememberSelection<Long>()
    policySel.LeaveWhenEmpty(policies.size)
    if (!showPolicies && policySel.active) policySel.stop()
    LaunchedEffect(Unit) { Repo.loadPolicies() }
    LaunchedEffect(state.selectedPolicy, runningNode) { if (showPolicies) Repo.loadPolicies() }
    if (policies.isEmpty()) showPolicies = false
    var qr by remember { mutableStateOf<QrShow?>(null) } // a node's or subscription's share link
    // the nodes a speed test confirmation is about when not the page's (a node's menu)
    var speedIds by remember { mutableStateOf<List<Long>?>(null) }
    // the policy group card a speed test confirmation is for (0: none)
    var speedFor by remember { mutableLongStateOf(0L) }
    LaunchedEffect(dialog) { if (dialog != "speed") { speedIds = null; speedFor = 0L } }
    // how each policy group card sorts its members (only while the page is open)
    var memberSort by remember { mutableStateOf(mapOf<Long, MemberSort>()) }
    // the card whose own test runs: its id and "lat" or "spd"
    var policyTest by remember { mutableStateOf<Pair<Long, String>?>(null) }
    // B9: the node whose unlock results show (0: none)
    var unlockFor by remember { mutableLongStateOf(0L) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    // the nodes in the order being dragged into, until the new order is saved
    var arranged by remember { mutableStateOf<List<Profile>?>(null) }
    // the nodes the delete confirmation is about
    var deleting by remember { mutableStateOf<Set<Long>>(emptySet()) }
    // the nodes of a group test waiting for the "order afterwards?" answer
    val drag = rememberDragState()
    val list = rememberLazyListState()
    // multi-select mode: long press a node and drag over others to pick them
    val dragPick = rememberDragSelectState()
    // what a reveal (NodesReveal) lights up for a moment: a node id, or "p" + a policy group id
    var flash by remember { mutableStateOf<Any?>(null) }
    // the group list, opened from the group card's pill (GroupSheet.kt)
    var groupSheet by remember { mutableStateOf(false) }
    // the group card (GroupCard.kt): 分组代理 first when there are policy groups, then the groups
    val cardPages = remember(policies.isNotEmpty(), state.groups) {
        (if (policies.isNotEmpty()) listOf(GroupPage(null)) else emptyList()) + state.groups.map { GroupPage(it) }
    }
    val cardAt = if (showPolicies) 0 else cardPages.indexOfFirst { it.group?.id == state.currentGroupId }.coerceAtLeast(0)
    val cardN = cardPages.size.coerceAtLeast(1)
    val allNodes by Repo.allNodes.collectAsState()
    val cardPager = androidx.compose.foundation.pager.rememberPagerState(initialPage = groupStartPage(cardN, cardAt)) { GROUP_LOOPS * cardN }
    val cardNow by androidx.compose.runtime.rememberUpdatedState(cardAt)
    val cardList by androidx.compose.runtime.rememberUpdatedState(cardPages)
    // the group changed by the card: the list already moved with the finger, no slide-in afterwards
    var fromCard by remember { mutableStateOf(false) }
    var cardMenu by remember { mutableStateOf<Group?>(null) }
    // a swipe that passes half way changes the group at once (the nodes are in memory),
    // while the finger is still down
    LaunchedEffect(cardPager) {
        androidx.compose.runtime.snapshotFlow { cardPager.currentPage }.collect { page ->
            val pages = cardList
            val at = Math.floorMod(page, pages.size.coerceAtLeast(1))
            if (at == cardNow || at >= pages.size) return@collect
            val p = pages[at]
            fromCard = true
            picked = null
            if (p.group == null) {
                showPolicies = true
                scope.launch { Repo.loadPolicies() }
            } else {
                showPolicies = false
                Repo.selectGroupNow(p.group.id)
            }
        }
    }
    // the group changed elsewhere (the group list, the home page): the card goes there at once
    LaunchedEffect(cardAt, cardN) {
        if (cardPager.isScrollInProgress) return@LaunchedEffect
        val at = Math.floorMod(cardPager.currentPage, cardN)
        if (at == cardAt) return@LaunchedEffect
        var delta = cardAt - at
        if (delta > cardN / 2) delta -= cardN
        if (delta < -cardN / 2) delta += cardN
        cardPager.scrollToPage(cardPager.currentPage + delta)
    }
    // the card scrolled out of sight: the title offers the group list instead
    val cardOut by remember { androidx.compose.runtime.derivedStateOf { list.firstVisibleItemIndex > 0 } }
    // picking several nodes: sideways moves are ours, not a swipe to the next page
    val busy = picked != null || drag.key != null || policySel.active
    LaunchedEffect(busy) { dev.efah.nextbox.ui.PageSwipe.blocked = busy }
    DisposableEffect(Unit) { onDispose { dev.efah.nextbox.ui.PageSwipe.blocked = false } }

    val base = arranged ?: profiles
    // searching (NodeSearch.kt): text, quick filters, this group or all groups
    var search by remember { mutableStateOf(SearchFilter()) }
    val searchFrom = if (query != null && search.allGroups) allNodes else base
    val shown = remember(searchFrom, query, search) {
        if (query == null) searchFrom else searchNodes(searchFrom, query.orEmpty(), search) { serverOf(it) }
    }
    // picking nodes: back leaves picking first, not the page
    androidx.activity.compose.BackHandler(enabled = picked != null) { picked = null }
    androidx.activity.compose.BackHandler(enabled = query != null && picked == null) {
        query = null
        Prefs.setNodeQuery(state.currentGroupId, null)
        search = SearchFilter()
    }
    val groupNames = remember(state.groups) { state.groups.associate { it.id to it.displayName } }
    // dragging works on the whole list only, not on search results or while picking
    val canDrag = query.isNullOrBlank() && picked == null

    // the home page asked to show a node or a policy group (NodesReveal):
    // its group (or the 分组代理 tab), scrolled to it, lit up for a moment
    // (collected, not keyed on: clearing the request must not cancel its own handling)
    LaunchedEffect(Unit) { NodesReveal.request.filterNotNull().collect { r ->
        NodesReveal.request.value = null
        picked = null
        query = null
        if (r.policy != 0L) {
            showPolicies = true
            Repo.loadPolicies()
            val at = Repo.policies.value.indexOfFirst { it.id == r.policy }
            if (at < 0) return@collect
            list.animateScrollToItem((at - 1).coerceAtLeast(0))
            flash = "p" + r.policy
        } else {
            showPolicies = false
            val node = Repo.allProfiles().firstOrNull { it.id == r.node } ?: return@collect
            if (node.groupId != Repo.state.value.currentGroupId) Repo.selectGroup(node.groupId)
            // the group's nodes come a moment later
            val nodes = kotlinx.coroutines.withTimeoutOrNull(3000) {
                androidx.compose.runtime.snapshotFlow { profiles }.first { l -> l.any { it.id == r.node } }
            } ?: return@collect
            // the cards above the nodes: a subscription being added, the subscription's own
            val before = (if (Repo.ADDING in Repo.updating.value) 1 else 0) +
                (if (Repo.state.value.groups.firstOrNull { it.id == node.groupId }?.isSubscription == true) 1 else 0)
            androidx.compose.runtime.withFrameNanos { } // the list has the new nodes
            list.animateScrollToItem((before + nodes.indexOfFirst { it.id == r.node } - 2).coerceAtLeast(0))
            flash = r.node
        }
        kotlinx.coroutines.delay(1600)
        flash = null
    } }

    // the group is sorted afterwards as the settings say (a single node is
    // never moved); the first test of a whole group asks once
    var sortAsk by remember { mutableStateOf<List<Long>?>(null) }
    // the nodes the page is about: on 分组代理 those of the policy groups, else the nodes shown
    val nodeById = remember(allNodes) { allNodes.associateBy { it.id } }
    val anyTest = testing.isNotEmpty() || speedActive
    LaunchedEffect(anyTest) { if (!anyTest) policyTest = null }
    val pageNodes = if (showPolicies) {
        val inPolicies = policies.flatMap { p -> p.nodes.map { it.id } }.toSet()
        allNodes.filter { it.id in inPolicies }
    } else {
        shown
    }

    fun testGroup(ids: List<Long>) {
        val pref = state.settings.sortAfterTest
        when {
            ids.size < 2 || pref == "none" -> Repo.testLatency(ids)
            pref.isEmpty() -> sortAsk = ids
            else -> Repo.testLatency(ids, pref)
        }
    }

    fun shareLink(p: Profile, then: (String) -> Unit) {
        scope.launch {
            Repo.exportLinks(listOf(p.id)).onSuccess(then).onFailure { toast.error(it.message ?: T("导出失败")) }
        }
    }

    // the share links of the picked nodes; nodes without one (chain proxies,
    // Shadowsocks with ShadowTLS) are left out, the others still copied
    fun copyLinks(ids: Collection<Long>) {
        scope.launch {
            Repo.exportLinks(ids).onSuccess { text ->
                val copied = text.lines().count { it.isNotBlank() }
                copyToClipboard(text)
                val skipped = ids.size - copied
                toast.ok(
                    if (skipped > 0) T("已复制 %d 个节点的链接，跳过 %d 个没有分享链接的节点", copied, skipped)
                    else T("已复制 %d 个节点的链接", copied),
                )
            }.onFailure { toast.error(it.message ?: T("导出失败")) }
        }
    }

    // the hint when a node's address could not be looked up opens its subscription here
    val editRequest by Repo.editGroup.collectAsState()
    LaunchedEffect(editRequest, state.groups) {
        val id = editRequest ?: return@LaunchedEffect
        val g = state.groups.firstOrNull { it.id == id } ?: return@LaunchedEffect
        Repo.requestEditGroup(null)
        dialogGroup = g
        dialog = "edit-group"
    }

    fun groupAction(g: Group, action: String) {
        when (action) {
            "update" -> Repo.updateInBackground(g.id)
            "test" -> testGroup(profiles.map { it.id })
            "speed" -> dialog = "speed"
            "unlock" -> Repo.checkUnlock(profiles.map { it.id })
            // A11: the subscription's address as a QR code
            "qr-sub" -> qr = QrShow(g.displayName, g.url, subQrDetails(g), true)
            "clash" -> Repo.reviewClash(g.id)
            else -> { dialogGroup = g; dialog = action }
        }
    }

    GlassScreen(
        header = {
            val sel = picked
            if (sel != null) {
                val all = sel.size == shown.size && shown.isNotEmpty()
                dev.efah.nextbox.ui.SelectionTopBar(sel.size, all, { picked = if (all) emptySet() else shown.map { it.id }.toSet() }, { picked = null }) {
                    if (sel.isNotEmpty()) BarIcon(NbIcons.Link, T("复制分享链接"), { copyLinks(sel) })
                }
            } else if (policySel.active) {
                val ids = policies.map { it.id }
                dev.efah.nextbox.ui.SelectionTopBar(policySel.count, policySel.all(ids), { policySel.toggleAll(ids) }, { policySel.stop() })
            } else if (query != null) {
                SearchTopBar(query.orEmpty(), { query = it; Prefs.setNodeQuery(state.currentGroupId, it) }, {
                    query = null
                    Prefs.setNodeQuery(state.currentGroupId, null)
                    search = SearchFilter()
                })
                SearchFilters(if (search.allGroups) allNodes else base, shown.size, search) { search = it }
            } else {
                TopBar(T("节点"), titleExtra = {
                    androidx.compose.animation.AnimatedVisibility(
                        cardOut && query == null && cardPages.size > 1,
                        enter = dev.efah.nextbox.ui.Motion.popIn(), exit = dev.efah.nextbox.ui.Motion.popOut(),
                    ) {
                        Row(
                            Modifier.padding(start = 10.dp).clip(RoundedCornerShape(999.dp)).background(c.accentSoft)
                                .clickable { groupSheet = true }.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (showPolicies) T("分组代理") else group?.displayName.orEmpty(), color = c.accentInk, fontSize = 13.sp,
                                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 120.dp),
                            )
                            Icon(NbIcons.ChevronDown, T("切换分组"), tint = c.accentInk, modifier = Modifier.size(16.dp))
                        }
                    }
                }) {
                    // the two tests: each one is its own stop button while it runs
                    androidx.compose.animation.AnimatedContent(testing.isNotEmpty(), transitionSpec = { dev.efah.nextbox.ui.Motion.popIn() togetherWith dev.efah.nextbox.ui.Motion.popOut() }, label = "lat") { on ->
                        if (on) BarIcon(NbIcons.Close, T("停止测延迟"), { Repo.cancelTest() })
                        else BarIcon(NbIcons.Bolt, T("测延迟"), {
                            if (speedActive) return@BarIcon
                            if (showPolicies) Repo.testLatency(pageNodes.map { it.id }) else testGroup(shown.map { it.id })
                        })
                    }
                    androidx.compose.animation.AnimatedContent(speedActive, transitionSpec = { dev.efah.nextbox.ui.Motion.popIn() togetherWith dev.efah.nextbox.ui.Motion.popOut() }, label = "spd") { on ->
                        if (on) BarIcon(NbIcons.Close, T("停止测下载速度"), { Repo.cancelTest() })
                        else BarIcon(NbIcons.Download, T("测下载速度"), { if (testing.isEmpty() && pageNodes.isNotEmpty()) dialog = "speed" })
                    }
                    BarIcon(NbIcons.Search, T("搜索节点"), { query = if (query == null) "" else null })
                    Box {
                        BarIcon(NbIcons.More, T("更多"), { menu = true })
                        NbMenu(menu, { menu = false }) {
                            if (showPolicies) {
                                NbMenuItem(T("多选"), NbIcons.CheckBox, { menu = false; policySel.start() })
                            } else {
                                NbMenuItem(T("多选"), NbIcons.CheckBox, { menu = false; picked = emptySet() })
                                NbMenuItem(T("排列方式…"), NbIcons.Sort, { menu = false; dialog = "order" })
                                NbMenuItem(T("删除重复节点"), NbIcons.Copy, { menu = false; dialog = "duplicates" })
                            }
                            NbMenuDivider()
                            val ids = pageNodes.map { it.id }
                            val busy = testing.isNotEmpty() || speedActive
                            NbMenuItem(T("清除延迟结果"), NbIcons.Eraser, {
                                menu = false
                                scope.launch { Repo.clearResults(ids, latency = true, speed = false).onSuccess { if (it > 0) toast.ok(T("已清除 %d 个节点的延迟结果", it)) } }
                            }, enabled = !busy && pageNodes.any { it.latency != 0 })
                            NbMenuItem(T("清除测速结果"), NbIcons.Eraser, {
                                menu = false
                                scope.launch { Repo.clearResults(ids, latency = false, speed = true).onSuccess { if (it > 0) toast.ok(T("已清除 %d 个节点的测速结果", it)) } }
                            }, enabled = !busy && pageNodes.any { it.speedAt != 0L })
                            if (showPolicies) {
                                NbMenuDivider()
                                NbMenuItem(T("删除所有分组代理"), NbIcons.Trash, { menu = false; dialog = "delete-all-policies" }, danger = true)
                            } else if (group != null && !group.default) {
                                NbMenuDivider()
                                GroupMenuItems(group, { menu = false }) { groupAction(group, it) }
                            }
                        }
                    }
                }
            }
        },
        floating = { backdrop ->
            val sel = picked
            if (policySel.active) {
                val ids = policySel.picked.orEmpty()
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = LocalBottomInset.current + 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    NbButton(T("测速"), {
                        Repo.testLatency(policies.filter { it.id in ids }.flatMap { p -> p.nodes.map { it.id } }.distinct())
                    }, Modifier.weight(1f), kind = BtnKind.Secondary, enabled = ids.isNotEmpty(), icon = NbIcons.Bolt)
                    NbButton(
                        if (ids.isEmpty()) T("删除") else T("删除 %d 个", ids.size), { dialog = "delete-policies" },
                        Modifier.weight(1f), kind = BtnKind.Danger, enabled = ids.isNotEmpty(), icon = NbIcons.Trash,
                    )
                }
            } else if (sel != null) {
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = LocalBottomInset.current + 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    NbButton(T("测速"), { Repo.testLatency(sel.toList()) }, Modifier.weight(1f), kind = BtnKind.Secondary, enabled = sel.isNotEmpty(), icon = NbIcons.Bolt)
                    NbButton(
                        if (sel.isEmpty()) T("删除") else T("删除 %d 个", sel.size), { deleting = sel; dialog = "delete-nodes" },
                        Modifier.weight(1f), kind = BtnKind.Danger, enabled = sel.isNotEmpty(), icon = NbIcons.Trash,
                    )
                }
            } else {
                // a tap adds; a long press tests the nodes shown (and stops a test running)
                val tipShown by dev.efah.nextbox.data.Prefs.fabTipShown.collectAsState()
                var tip by remember { mutableStateOf(false) }
                LaunchedEffect(tipShown) {
                    if (tipShown) return@LaunchedEffect
                    kotlinx.coroutines.delay(600)
                    tip = true
                    dev.efah.nextbox.data.Prefs.setFabTipShown()
                    kotlinx.coroutines.delay(4000)
                    tip = false
                }
                Row(
                    Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = LocalBottomInset.current),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimatedVisibility(tip, enter = fadeIn() + expandHorizontally(expandFrom = Alignment.End), exit = fadeOut() + shrinkHorizontally(shrinkTowards = Alignment.End)) {
                        Text(
                            T("长按可测速"), color = c.bg, fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(end = 4.dp).clip(RoundedCornerShape(10.dp)).background(c.text.copy(alpha = 0.88f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                    NbFab(
                        NbIcons.Plus, label = T("添加"), longLabel = T("测速当前列表"), busy = testing.isNotEmpty(),
                        onClick = { sheet = true },
                        onLongPress = {
                            tip = false
                            if (testing.isNotEmpty()) {
                                Repo.cancelTest()
                                toast(T("已停止测速"))
                            } else {
                                val ids = if (showPolicies) policies.flatMap { p -> p.nodes.map { it.id } }.distinct() else shown.map { it.id }
                                if (ids.isEmpty()) {
                                    toast(T("这里没有可以测速的节点"))
                                } else {
                                    toast(T("正在测速 %d 个节点", ids.size))
                                    if (showPolicies) Repo.testLatency(ids) else testGroup(ids)
                                }
                            }
                        },
                    ) {
                        shadow(10.dp, CircleShape, ambientColor = c.accentStrong, spotColor = c.accentStrong)
                            .glass(backdrop, radius = 28.dp, refraction = 10.dp, tint = c.accentStrong.copy(alpha = 0.78f), solid = c.accentStrong)
                    }
                }
            }
        },
    ) { pad ->
        // another group (or 分组代理): the list comes in from the side of the
        // group's place in the group list, as on Windows
        val swap = remember { androidx.compose.animation.core.Animatable(0f) }
        val sideKey: Any = if (showPolicies) "policies" else state.currentGroupId
        var lastKey by remember { mutableStateOf(sideKey) }
        LaunchedEffect(sideKey) {
            if (sideKey == lastKey) return@LaunchedEffect
            if (fromCard) {
                fromCard = false
                lastKey = sideKey
                return@LaunchedEffect
            }
            val keys: List<Any> = listOf<Any>("policies") + state.groups.map { it.id }
            val dir = if (keys.indexOf(sideKey) >= keys.indexOf(lastKey)) 1f else -1f
            lastKey = sideKey
            swap.snapTo(dir)
            swap.animateTo(0f, dev.efah.nextbox.ui.Motion.slow())
        }
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp + pad.calculateEndPadding(LayoutDirection.Ltr),
                top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 72.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxSize()
                .dragSelect(
                dragPick, list, shown.map { it.id }, picked.orEmpty(), enabled = picked != null,
            ) { picked = it },
        ) {
            // the rows below the card: they come in from the side after a switch, and while the
            // card is dragged they move with the finger (read in the drawing step only)
            val follow = Modifier.graphicsLayer {
                val f = cardPager.currentPageOffsetFraction
                translationX = swap.value * 40.dp.toPx() - f * size.width * 0.55f
                alpha = ((1f - kotlin.math.abs(swap.value)) * (1f - kotlin.math.abs(f) * 1.6f)).coerceIn(0f, 1f)
            }
            if (query == null && picked == null && !policySel.active && cardPages.isNotEmpty()) {
                item(key = "group-card") {
                    // the card's menu opens where the finger is (NbContextMenu)
                    var cardAt by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                    Box(Modifier.padding(bottom = 4.dp).pressPosition { cardAt = it }) {
                        GroupCard(
                            cardPager, cardPages, allNodes, policies, state.selectedPolicy, updating,
                            onOpenList = { groupSheet = true },
                            onRefresh = { g -> Repo.updateInBackground(g.id) },
                            onSort = { g ->
                                scope.launch {
                                    Repo.sortGroup(g.sortBy, dev.efah.nextbox.ui.Sorting.next(g.sortDir)).onFailure { toast.error(it.message ?: T("保存失败")) }
                                }
                            },
                            onLongPress = { g -> cardMenu = g },
                            onSortBy = { g, key ->
                                // A3: the tiles sort; latency starts low → high, speed high → low
                                val cur = if (g.sortBy == key) g.sortDir else ""
                                val dir = if (key == "speed") dev.efah.nextbox.ui.Sorting.nextHighFirst(cur) else dev.efah.nextbox.ui.Sorting.next(cur)
                                scope.launch {
                                    Repo.sortGroup(if (dir.isEmpty()) "" else key, dir).onFailure { toast.error(it.message ?: T("保存失败")) }
                                }
                            },
                        )
                        dev.efah.nextbox.ui.NbContextMenu(cardMenu != null, cardAt, { cardMenu = null }) {
                            cardMenu?.let { g -> GroupMenuItems(g, { cardMenu = null }) { groupAction(g, it) } }
                        }
                    }
                }
            }
            if (showPolicies) {
                items(policies, key = { "p" + it.id }) { p ->
                    val used = state.selectedPolicy == p.id
                    val lit by animateColorAsState(if (flash == "p" + p.id) c.accent else Color.Transparent, dev.efah.nextbox.ui.Motion.slow(), label = "plit")
                    Box(Modifier.animateItem(fadeInSpec = dev.efah.nextbox.ui.Motion.base(), placementSpec = dev.efah.nextbox.ui.Motion.itemPlacement, fadeOutSpec = dev.efah.nextbox.ui.Motion.fast()).then(follow).border(2.dp, lit, RoundedCornerShape(20.dp))) {
                    PolicyUseCard(
                        p, used, if (used) runningNode else 0L,
                        picking = policySel.active, picked = policySel.has(p.id),
                        // a long press opens the group's settings; 多选 is in the ⋮ menu
                        onLongPress = { if (!policySel.active) onEditPolicy(p.id) },
                        onUse = {
                            if (policySel.active) policySel.toggle(p.id) else scope.launch {
                                Repo.usePolicy(if (used) 0L else p.id)
                                    .onSuccess { toast.ok(if (used) T("已改回单个节点") else T("已改用分组代理“%s”", p.name)) }
                                    .onFailure { toast.error(it.message ?: T("切换失败")) }
                                Repo.loadPolicies()
                            }
                        },
                        onPick = { id ->
                            scope.launch {
                                val select = p.mode == "select"
                                if (!select && id == p.pinned) return@launch
                                val r = if (select) Repo.selectPolicyNode(p.id, id) else Repo.pinPolicyNode(p.id, id)
                                r.onFailure { toast.error(it.message ?: T("切换失败")) }
                                if (r.isFailure) return@launch
                                // say where the pick takes effect: the home page shows the connection's
                                val name = p.nodes.firstOrNull { it.id == id }?.name.orEmpty()
                                when {
                                    !select && id == 0L -> toast(T("已恢复自动选择"))
                                    used && dev.efah.nextbox.bg.Box.isRunning -> toast.ok(if (select) T("已切换到 %s", name) else T("已固定，当前连接已切换到 %s", name))
                                    used -> toast.ok(if (select) T("已选中 %s，连接后使用", name) else T("已固定 %s，连接后使用", name))
                                    p.rules > 0 -> toast(if (select) T("已选中，只对走这个分组代理的规则生效") else T("已固定，只对走这个分组代理的规则生效"))
                                    else -> toast(if (select) T("已选中，但当前连接没有使用这个分组代理") else T("已固定，但当前连接没有使用这个分组代理"), T("改用")) {
                                        scope.launch { Repo.usePolicy(p.id) }
                                    }
                                }
                            }
                        },
                        latencyOf = { id -> nodeById[id]?.latency ?: 0 },
                        speedOf = { id -> nodeById[id]?.speed ?: 0L },
                        profileOf = { id -> nodeById[id] },
                        sort = memberSort[p.id] ?: MemberSort(),
                        open = dev.efah.nextbox.data.Prefs.isPolicyOpen(policyOpen, p.id),
                        onToggle = { dev.efah.nextbox.data.Prefs.togglePolicyOpen(p.id) },
                        // latency low → high → high → low → the group's order; speed high first
                        onSort = { key ->
                            val cur = memberSort[p.id]?.takeIf { it.by == key }?.dir ?: ""
                            val dir = if (key == "speed") dev.efah.nextbox.ui.Sorting.nextHighFirst(cur) else dev.efah.nextbox.ui.Sorting.next(cur)
                            memberSort = memberSort + (p.id to MemberSort(if (dir.isEmpty()) "" else key, dir))
                        },
                        tests = MemberTests(
                            latency = policyTest == (p.id to "lat") && testing.isNotEmpty(),
                            speed = policyTest == (p.id to "spd") && speedActive,
                            idle = !anyTest,
                            onLatency = {
                                if (testing.isNotEmpty()) Repo.cancelTest()
                                else if (!speedActive) { policyTest = p.id to "lat"; Repo.testLatency(p.nodes.map { it.id }) }
                            },
                            onSpeed = {
                                if (speedActive) Repo.cancelTest()
                                else if (testing.isEmpty()) { speedIds = p.nodes.map { it.id }; speedFor = p.id; dialog = "speed" }
                            },
                        ),
                    )
                    }
                }
                item(key = "policy-hint") {
                    Text(
                        T("在任意分组里选择一个节点，即可改回单个节点。"), style = NbType.small, color = c.muted,
                        modifier = follow.fillMaxWidth().padding(top = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
                return@LazyColumn
            }
            if (Repo.ADDING in updating) {
                item(key = "adding") {
                    NbCard(follow.fillMaxWidth(), padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = c.accent)
                            Spacer(Modifier.width(12.dp))
                            Text(T("正在添加订阅，请等待……"), style = NbType.small, color = c.text)
                        }
                    }
                }
            }
            if (shown.isEmpty()) {
                item(key = "empty") {
                    Box(follow) {
                    if (profiles.isEmpty()) {
                        EmptyHint(T("这个分组还没有节点"), T("点右下角「添加」：订阅、扫码、剪贴板或手动添加"))
                    } else {
                        EmptyHint(T("没有找到"), if (search.any) T("试试清除筛选，或换个关键词") else T("换个关键词试试"))
                    }
                    }
                }
            }
            items(shown, key = { it.id }) { p ->
                val sel = picked
                var rowMenu by remember { mutableStateOf(false) }
                // the menu opens where the finger is (NbContextMenu)
                var pressAt by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                Box(
                    Modifier.pressPosition { pressAt = it }
                        .animateItem(fadeInSpec = dev.efah.nextbox.ui.Motion.base(), placementSpec = if (drag.key != null) null else dev.efah.nextbox.ui.Motion.itemPlacement, fadeOutSpec = dev.efah.nextbox.ui.Motion.fast())
                        .then(follow)
                        .dragRow(drag, p.id)
                        .longPressDrag(
                            drag, list, p.id, shown.map { it.id }, gap = 6.dp, enabled = canDrag,
                            onMove = { from, to -> arranged = shown.toMutableList().also { it.add(to, it.removeAt(from)) } },
                            onDrop = {
                                val ids = arranged?.map { it.id }
                                if (ids != null && ids != profiles.map { it.id }) {
                                    scope.launch {
                                        Repo.reorderProfiles(ids).onFailure { toast.error(it.message ?: T("保存失败")) }
                                        arranged = null
                                    }
                                } else {
                                    arranged = null
                                }
                            },
                            onHold = { rowMenu = true },
                        ),
                ) {
                    NodeRow(
                        p,
                        selected = p.id == state.selectedId && state.selectedPolicy == 0L,
                        testing = p.id in testing,
                        picked = sel?.contains(p.id),
                        highlight = query.orEmpty().trim(),
                        groupName = if (query != null && search.allGroups) groupNames[p.groupId] else null,
                        lifted = drag.key == p.id,
                        flash = flash == p.id,
                        onClick = {
                            if (sel != null) {
                                picked = if (p.id in sel) sel - p.id else sel + p.id
                            } else {
                                if (p.info) toast(T("“%s”是订阅里的信息条目，不是节点", p.name))
                                else scope.launch { Repo.select(p.id) }
                            }
                        },
                        // in multi-select mode, and in search results (no dragging), a long press is the menu
                        onLongClick = if (!canDrag && sel == null) ({ rowMenu = true }) else null,
                    )
                    dev.efah.nextbox.ui.NbContextMenu(rowMenu, pressAt, { rowMenu = false }) {
                        NbMenuItem(T("编辑"), NbIcons.Edit, { rowMenu = false; onEdit(p.id) })
                        NbMenuItem(T("测延迟"), NbIcons.Bolt, { rowMenu = false; Repo.testLatency(listOf(p.id)) }, enabled = !p.info)
                        // A20: this one node's download speed
                        NbMenuItem(T("测下载速度"), NbIcons.Download, { rowMenu = false; speedIds = listOf(p.id); dialog = "speed" }, enabled = !p.info && !speedActive && testing.isEmpty())
                        NbMenuItem(if (p.unlockAt != 0L) T("解锁结果") else T("检测解锁"), NbIcons.Tv, {
                            rowMenu = false
                            if (p.unlockAt == 0L) Repo.checkUnlock(listOf(p.id))
                            unlockFor = p.id
                        }, enabled = !p.info)
                        NbMenuItem(T("显示二维码"), NbIcons.Qr, { rowMenu = false; shareLink(p) { link -> qr = QrShow(p.name, link, nodeQrDetails(p)) } })
                        if (!p.isChain) NbMenuItem(T("经过其他节点连接…"), NbIcons.Chain, { rowMenu = false; onNewChain(p.id) })
                        NbMenuItem(T("多选"), NbIcons.CheckBox, { rowMenu = false; picked = setOf(p.id) })
                        NbMenuDivider()
                        NbMenuItem(T("删除"), NbIcons.Trash, { rowMenu = false; deleting = setOf(p.id); dialog = "delete-nodes" }, danger = true)
                    }
                }
            }
        }
    }

    if (unlockFor != 0L) UnlockSheet(unlockFor) { unlockFor = 0L }

    if (groupSheet) {
        GroupSheet(
            state.groups, state.currentGroupId, showPolicies, policies, state.selectedPolicy,
            onPick = { g ->
                groupSheet = false
                picked = null
                showPolicies = false
                Repo.selectGroupNow(g.id)
            },
            onPolicies = {
                groupSheet = false
                picked = null
                query = null
                showPolicies = true
                scope.launch { Repo.loadPolicies() }
            },
            onNewGroup = { groupSheet = false; dialog = "group" },
            onAction = { g, action ->
                groupSheet = false
                picked = null
                scope.launch {
                    if (g.id != state.currentGroupId) Repo.selectGroup(g.id)
                    // the page's list may still be the group switched away from
                    if (action == "test") testGroup(Repo.allProfiles().filter { it.groupId == g.id }.map { it.id }) else groupAction(g, action)
                }
            },
            onDismiss = { groupSheet = false },
        )
    }

    if (sheet) {
        NbSheet({ sheet = false }) {
            Text(T("添加"), style = NbType.big, color = c.text, modifier = Modifier.padding(bottom = 12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ImportTile(NbIcons.Rss, T("添加订阅"), Modifier.weight(1f)) { sheet = false; dialog = "sub" }
                ImportTile(NbIcons.Scan, T("扫描二维码"), Modifier.weight(1f)) { sheet = false; onScan() }
                ImportTile(NbIcons.Clipboard, T("剪贴板导入"), Modifier.weight(1f)) { sheet = false; onImportClipboard() }
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.accentSoft.copy(alpha = 0.5f))
                    .border(1.dp, c.accent.copy(alpha = 0.4f), RoundedCornerShape(18.dp))
                    .clickable { sheet = false; onNewChain(0) }.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(c.accentStrong), contentAlignment = Alignment.Center) {
                    Icon(NbIcons.Link, null, tint = Color.White, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(T("新建链式代理"), style = NbType.bodyBold, color = c.text)
                    Text(T("流量依次经过几个节点，网站看到最后一个节点的 IP"), style = NbType.small, color = c.muted)
                }
                Icon(NbIcons.Chevron, null, tint = c.muted, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.height(10.dp))
            // B7: a Cloudflare WARP device as a WireGuard node
            SheetItem(NbIcons.Globe, T("生成 WARP 节点")) {
                sheet = false
                scope.launch {
                    toast(T("正在向 Cloudflare 注册…"))
                    Repo.addWarp().onSuccess { p ->
                        toast.ok(T("已生成 WARP 节点：%s", p.name))
                        Repo.selectGroupNow(p.groupId)
                    }.onFailure { toast.error(it.message ?: T("生成失败")) }
                }
            }
            SheetItem(NbIcons.Folder, T("新建分组")) { sheet = false; dialog = "group" }
        }
    }

    qr?.let { q -> QrDialog(q.name, q.link, q.details, q.subscription) { qr = null } }

    val dg = dialogGroup ?: group
    sortAsk?.let { ids -> SortAfterTestDialog(ids.size, { sortAsk = null }) { by -> sortAsk = null; Repo.testLatency(ids, by) } }
    when (dialog) {
        "speed" -> {
            // one node (its long-press menu), or the page's nodes
            val ids = speedIds ?: pageNodes.filter { !it.info && (!it.isChain || it.members.none { m -> m.name.isEmpty() }) }.map { it.id }
            val (secs, mb) = remember { Repo.speedLimits() }
            val cellular = remember { dev.efah.nextbox.bg.onMobileData(ctx) }
            dev.efah.nextbox.ui.NbAlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text(T("测下载速度")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (cellular) {
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.bad.copy(alpha = 0.12f)).padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(NbIcons.Warning, null, tint = c.bad, modifier = Modifier.size(18.dp))
                                Text(T("正在使用移动数据，测速会消耗手机流量"), color = c.bad, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(start = 8.dp))
                            }
                        }
                        Text(T("依次经每个节点下载测试文件，每个节点最多 %d 秒或 %d MB。共 %d 个节点，最多约消耗 %s 流量。", secs, mb, ids.size, dev.efah.nextbox.ui.fmtBytes(ids.size.toLong() * mb * 1024 * 1024)))
                    }
                },
                confirmButton = { NbButton(T("开始"), { if (speedFor != 0L) policyTest = speedFor to "spd"; dialog = null; Repo.testSpeed(ids) }, kind = if (cellular) BtnKind.Danger else BtnKind.Primary) },
                dismissButton = { NbButton(T("取消"), { dialog = null }, kind = BtnKind.Secondary) },
            )
        }
        "sub" -> TwoFieldDialog(
            title = T("添加订阅"), first = T("名称"), second = T("订阅地址"), initialFirst = "", initialSecond = "",
            confirm = T("添加"), onDismiss = { dialog = null },
        ) { name, url ->
            dialog = null
            Repo.addInBackground(name, url)
        }
        "delete-policies" -> {
            val ids = policySel.picked.orEmpty()
            dev.efah.nextbox.ui.NbAlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text(T("删除分组代理")) },
                text = { Text(T("确定删除选中的 %d 个分组代理吗？用到它们的规则会改走当前节点。", ids.size)) },
                confirmButton = {
                    NbButton(T("删除"), {
                        dialog = null
                        scope.launch {
                            for (id in ids) Repo.deletePolicy(id).onFailure { toast.error(it.message ?: T("删除失败")) }
                            // still picking among the rest; none left: done
                            if (Repo.policies.value.isEmpty()) policySel.stop() else policySel.start()
                        }
                    }, kind = BtnKind.Danger)
                },
                dismissButton = { NbButton(T("取消"), { dialog = null }, kind = BtnKind.Secondary) },
            )
        }
        "delete-all-policies" -> {
            val ids = policies.map { it.id }
            dev.efah.nextbox.ui.NbAlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text(T("删除所有分组代理")) },
                text = { Text(T("确定删除全部 %d 个分组代理吗？用到它们的规则会改走当前节点。", ids.size)) },
                confirmButton = {
                    NbButton(T("全部删除"), {
                        dialog = null
                        scope.launch { for (id in ids) Repo.deletePolicy(id).onFailure { toast.error(it.message ?: T("删除失败")) } }
                    }, kind = BtnKind.Danger)
                },
                dismissButton = { NbButton(T("取消"), { dialog = null }, kind = BtnKind.Secondary) },
            )
        }
        "group" -> TwoFieldDialog(
            title = T("新建分组"), first = T("分组名称"), second = null, initialFirst = "", initialSecond = "",
            confirm = T("创建"), onDismiss = { dialog = null },
        ) { name, _ ->
            dialog = null
            scope.launch { Repo.addGroup(name).onFailure { toast.error(it.message ?: T("创建失败")) } }
        }
        "edit-group" -> if (dg != null) {
            TwoFieldDialog(
                title = if (dg.isSubscription) T("编辑订阅") else T("编辑分组"), first = T("名称"), second = if (dg.isSubscription) T("订阅地址") else null,
                initialFirst = dg.name, initialSecond = dg.url, confirm = T("保存"), onDismiss = { dialog = null },
                third = if (dg.isSubscription) T("节点域名 DNS（可选）") else null,
                initialThird = dg.dns?.resolver.orEmpty(),
                thirdPlaceholder = dg.suggestedDns?.resolver?.takeIf { it.isNotEmpty() } ?: T("留空用直连 DNS"),
                thirdHint = dg.suggestedDns?.resolver?.takeIf { it.isNotEmpty() && dg.dns?.resolver.isNullOrEmpty() }
                    ?.let { T("订阅提供了 %s，填上就会使用。只解析这个订阅的节点地址。", it) }
                    ?: T("只解析这个订阅的节点地址，不影响其他订阅和网站。留空用直连 DNS。"),
                onThird = { r ->
                    if (r != dg.dns?.resolver.orEmpty()) {
                        scope.launch { Repo.setGroupDns(dg.id, dg.dns?.remote.orEmpty(), r).onFailure { toast.error(it.message ?: T("保存失败")) } }
                    }
                },
            ) { name, url ->
                dialog = null
                scope.launch { Repo.editGroup(dg, name, url).onFailure { toast.error(it.message ?: T("保存失败")) } }
            }
        }
        "order" -> ChoiceSheet(
            T("排列方式"),
            listOf(
                ChoiceOption("default", T("默认排序"), if (group?.isSubscription == true) T("订阅里的顺序") else T("添加的先后")),
                ChoiceOption("name", T("按名称"), T("名称里的数字按大小排")),
                ChoiceOption("type", T("按协议"), T("同一种协议排在一起")),
                ChoiceOption("region", T("按地区"), T("同一地区的排在一起")),
            ),
            current = group?.takeIf { it.sortDir.isNotEmpty() }?.sortBy ?: "default",
            onDismiss = { dialog = null }, sub = T("点分组卡片上的「最快延迟」「最快下载」按延迟或速度排序；也可以长按节点拖动排序"),
        ) { by ->
            dialog = null
            val (key, dir) = if (by == "default") "" to "" else by to "asc"
            scope.launch { Repo.sortGroup(key, dir).onFailure { toast.error(it.message ?: T("保存失败")) } }
        }
        "duplicates" -> DuplicatesSheet(onDismiss = { dialog = null })
        "dead" -> dialogGroup?.let { g -> DeadNodesDialog(g) { dialog = null } }
        "delete-group" -> if (dg != null) {
            NbAlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text(T("删除分组")) },
                text = { Text(if (dg.id == group?.id) T("“%s”和其中的 %d 个节点都会被删除。", dg.displayName, profiles.size) else T("“%s”和其中的节点都会被删除。", dg.displayName)) },
                confirmButton = { NbButton(T("删除"), { dialog = null; scope.launch { Repo.deleteGroup(dg.id) } }, kind = BtnKind.Danger) },
                dismissButton = { NbButton(T("取消"), { dialog = null }, kind = BtnKind.Secondary) },
            )
        }
        "delete-nodes" -> {
            val ids = deleting
            NbAlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text(T("删除节点")) },
                text = {
                    val broken = remember(ids) { Repo.chainsUsing(ids) }
                    val what = if (ids.size == 1) T("要删除“%s”吗？", profiles.firstOrNull { it.id in ids }?.name.orEmpty()) else T("要删除选中的 %d 个节点吗？", ids.size)
                    Text(what + if (broken.isEmpty()) "" else "\n\n" + T("这些链式代理会用不了：%s", broken.joinToString("、")))
                },
                confirmButton = {
                    NbButton(T("删除"), {
                        dialog = null
                        picked = null
                        scope.launch { Repo.deleteProfiles(ids) }
                    }, kind = BtnKind.Danger)
                },
                dismissButton = { NbButton(T("取消"), { dialog = null }, kind = BtnKind.Secondary) },
            )
        }
    }
}

/** The menu items of a group (not the default one): on the ⋮ menu, a long press on its card or its chip. */
@Composable
internal fun GroupMenuItems(g: Group, close: () -> Unit, onAction: (String) -> Unit) {
    fun act(a: String) { close(); onAction(a) }
    if (g.isSubscription) NbMenuItem(T("更新订阅"), NbIcons.Refresh, { act("update") })
    NbMenuItem(if (g.isSubscription) T("编辑订阅") else T("编辑分组"), NbIcons.Edit, { act("edit-group") })
    NbMenuItem(T("检测解锁"), NbIcons.Tv, { act("unlock") }, sub = T("Netflix、ChatGPT 等能不能用"))
    if (g.isSubscription) NbMenuItem(T("订阅二维码"), NbIcons.Qr, { act("qr-sub") })
    // only for a Clash subscription (asked about its other parts once)
    if (g.isSubscription && g.clash != null) NbMenuItem(T("订阅附带的分组和规则"), NbIcons.Layers, { act("clash") }, sub = T("机场的分组、规则、DNS"))
    NbMenuDivider()
    NbMenuItem(T("删除失效节点"), NbIcons.Trash, { act("dead") }, danger = true, sub = T("最近一次测试失败的节点"))
    NbMenuItem(T("删除分组"), NbIcons.Trash, { act("delete-group") }, danger = true)
}

/** "host:port" of a node, "" for a chain or a node without one. */
private fun serverOf(p: Profile): String {
    val host = runCatching { p.outbound["server"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
    if (host.isEmpty()) return ""
    val port = runCatching { p.outbound["server_port"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
    val h = if (':' in host) "[$host]" else host
    return if (port.isEmpty()) h else "$h:$port"
}

/** The short name of a protocol in the tag before the address. */
private fun protocolTag(type: String): String = when (type) {
    "shadowsocks" -> "SS"
    "hysteria2" -> "HY2"
    "hysteria" -> "HY"
    "naive" -> "Naive"
    "wireguard" -> "WG"
    "chain" -> T("链式")
    else -> protocolName(type)
}

/**
 * picked: null in normal mode, otherwise whether the row is ticked in
 * multi-select mode (the box takes the place of the check mark, on the
 * right). The row's menu and dragging come from its parent (longPressDrag);
 * [onLongClick] is for when dragging is off.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NodeRow(
    p: Profile,
    selected: Boolean,
    testing: Boolean,
    picked: Boolean?,
    /** The words searched for, marked in the name. */
    highlight: String = "",
    /** Searching all groups: the group the node is in. */
    groupName: String? = null,
    lifted: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    /** Lit up for a moment (the home page asked to show this node). */
    flash: Boolean = false,
) {
    val c = Nb.c
    val lit = picked ?: selected
    val fade = tween<Color>(if (flash) 250 else 700)
    val bg by animateColorAsState(
        when {
            lifted -> c.card
            flash -> c.accentSoft.copy(alpha = 0.95f)
            lit -> c.accentSoft.copy(alpha = if (c.dark) 0.6f else 0.55f)
            else -> c.card
        },
        fade, label = "rowbg",
    )
    val border by animateColorAsState(if (flash) c.accent else if (lifted || lit) c.accent.copy(alpha = 0.6f) else c.cardBorder, fade, label = "rowb")
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(if (lit || lifted || flash) 1.5.dp else 1.dp, border, RoundedCornerShape(16.dp))
            // with dragging on, the long press belongs to longPressDrag: an empty one here keeps it from being a tap
            .combinedClickable(onClick = onClick, onLongClick = onLongClick ?: {}, hapticFeedbackEnabled = onLongClick != null)
            .padding(start = 14.dp, end = 14.dp, top = 9.dp, bottom = 9.dp)
            // an information entry of the subscription ("剩余流量…") is shown, not used
            .graphicsLayer { alpha = if (p.info) 0.5f else 1f },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // multi-select: the tick box slides in on the left
        dev.efah.nextbox.ui.SelectTick(picked != null, picked == true)
        // the flag in a column of its own: the name and the line below it start
        // at the same place, whatever the width of the flag
        val (flag, bare) = dev.efah.nextbox.ui.splitFlag(p.label)
        Box(Modifier.width(26.dp).align(Alignment.Top).padding(top = 1.dp), contentAlignment = Alignment.CenterStart) {
            if (flag.isNotEmpty()) dev.efah.nextbox.ui.FlagText(flag, fontSize = 15.sp)
        }
        Column(Modifier.weight(1f)) {
            dev.efah.nextbox.ui.FlagText(
                bare, color = c.text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, highlight = highlight,
            )
            if (groupName != null) Text(groupName, style = NbType.small.copy(fontSize = 11.sp), color = c.accentInk, maxLines = 1)
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                // a tight line height: the default one made the tag, and the row, taller than the text
                Text(
                    if (p.info) T("信息") else protocolTag(p.type), fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, color = c.muted, maxLines = 1,
                    style = androidx.compose.ui.text.TextStyle(platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)),
                    modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(c.line).padding(horizontal = 5.dp, vertical = 2.dp),
                )
                // transport and encryption beyond the protocol's defaults ("WS · TLS")
                val transport = if (p.isChain || p.info) "" else dev.efah.nextbox.ui.transportLabel(p.type, p.outbound)
                if (transport.isNotEmpty()) {
                    Text(transport, fontSize = 11.sp, color = c.accentInk, maxLines = 1, modifier = Modifier.padding(start = 6.dp))
                }
                val detail = if (p.isChain) p.members.joinToString(" → ") { it.name.ifEmpty { T("已删除") } } else serverOf(p)
                if (detail.isNotEmpty()) {
                    Text(
                        detail, style = NbType.small.copy(fontSize = 12.sp, fontFamily = if (p.isChain) FontFamily.Default else FontFamily.Monospace),
                        color = c.muted, maxLines = 1, overflow = if (p.isChain) TextOverflow.Ellipsis else TextOverflow.MiddleEllipsis,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
        // the node in use shows by its colours (no mark taking room on the right)
        if (!p.info) dev.efah.nextbox.ui.TestResults(p, testing, Modifier.padding(start = 8.dp).widthIn(min = 64.dp))
    }
}

@Composable
private fun ImportTile(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val c = Nb.c
    Column(
        modifier.height(86.dp).clip(RoundedCornerShape(18.dp)).border(1.dp, c.line, RoundedCornerShape(18.dp)).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = c.accentInk, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(8.dp))
        Text(label, style = NbType.small.copy(fontSize = 13.sp), color = c.text, maxLines = 1)
    }
}

@Composable
private fun SheetItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    val c = Nb.c
    Row(
        Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = c.accentInk, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, style = NbType.body, color = c.text)
    }
}

@Composable
fun TwoFieldDialog(
    title: String,
    first: String,
    second: String?,
    initialFirst: String,
    initialSecond: String,
    confirm: String,
    onDismiss: () -> Unit,
    note: String? = null,
    /** an optional third field (a subscription's node domain DNS), given to [onThird] before [onConfirm] */
    third: String? = null,
    initialThird: String = "",
    thirdPlaceholder: String = "",
    thirdHint: String = "",
    onThird: (String) -> Unit = {},
    onConfirm: (String, String) -> Unit,
) {
    var a by remember { mutableStateOf(initialFirst) }
    var b by remember { mutableStateOf(initialSecond) }
    var c3 by remember { mutableStateOf(initialThird) }
    NbAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (note != null) Text(note, style = NbType.small, color = Nb.c.muted)
                NbField(a, { a = it }, label = { Text(first) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (second != null) {
                    NbField(b, { b = it }, label = { Text(second) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                if (third != null) {
                    dev.efah.nextbox.ui.NbLabeledField(third, c3, { c3 = it }, placeholder = thirdPlaceholder, hint = thirdHint, mono = true)
                }
            }
        },
        confirmButton = {
            NbButton(confirm, {
                if (third != null) onThird(c3.trim())
                onConfirm(a.trim(), b.trim())
            })
        },
        dismissButton = { NbButton(T("取消"), onDismiss, kind = BtnKind.Secondary) },
    )
}

fun copyToClipboard(text: String) {
    dev.efah.nextbox.App.clipboard.setPrimaryClip(android.content.ClipData.newPlainText("NextBox", text))
}

/** What the QR dialog shows (A11). */
data class QrShow(val name: String, val link: String, val details: List<Pair<String, String>> = emptyList(), val subscription: Boolean = false)

/** "downloadcf.example.com" → "downloadcf•••.com": enough to tell, not to copy. */
private fun maskHost(h: String): String = if (h.length <= 10) h else h.take(10) + "•••" + h.takeLast(4)

private fun nodeQrDetails(p: Profile): List<Pair<String, String>> {
    val host = runCatching { p.outbound["server"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
    val port = runCatching { p.outbound["server_port"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
    return listOfNotNull(
        T("协议") to protocolName(p.type),
        if (p.region.isNotEmpty()) T("地区") to (dev.efah.nextbox.ui.flagOf(p.region) + " " + Places.name(p.region)) else null,
        if (host.isNotEmpty()) T("地址") to maskHost(host) else null,
        if (port.isNotEmpty()) T("端口") to port else null,
    )
}

private fun subQrDetails(g: Group): List<Pair<String, String>> {
    val host = runCatching { android.net.Uri.parse(g.url).host }.getOrNull().orEmpty()
    val u = g.usage
    return listOfNotNull(
        T("地址") to maskHost(host),
        T("节点") to T("%d 个", Repo.allNodes.value.count { it.groupId == g.id && !it.info }),
        if (u != null && u.total > 0) T("已用") to (dev.efah.nextbox.ui.fmtBytes(u.upload + u.download) + " / " + dev.efah.nextbox.ui.fmtBytes(u.total)) else null,
    )
}
