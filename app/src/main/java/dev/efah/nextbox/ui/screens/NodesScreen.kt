package dev.efah.nextbox.ui.screens

import dev.efah.nextbox.ui.LeaveWhenEmpty
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import dev.efah.nextbox.ui.pressPosition
import dev.efah.nextbox.ui.Motion
import dev.efah.nextbox.ui.nbItem
import dev.efah.nextbox.ui.NbPop
import dev.efah.nextbox.ui.NbReveal
import dev.efah.nextbox.ui.NbSwap
import dev.efah.nextbox.ui.rememberCloser
import dev.efah.nextbox.ui.rememberLast
import dev.efah.nextbox.ui.selColor
import dev.efah.nextbox.ui.selWidth
import dev.efah.nextbox.ui.TabPage
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.data.Group
import dev.efah.nextbox.data.isAmnezia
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
    /** takes what a chosen file holds, when it is not a backup: nodes, a subscription's content, a share */
    onImportText: (String) -> Unit = {},
    onScan: () -> Unit,
    onNewChain: (exit: Long) -> Unit,
    onEditPolicy: (Long) -> Unit = {},
    /** a subscription is edited on a page of its own (a group that is none, in a dialog here) */
    onEditSubscription: (Long) -> Unit = {},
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
    // 3.0, from the 添加 panel: the page that makes a WARP node, the wait for a computer's share, a chosen file
    var warpPage by remember { mutableStateOf(false) }
    var receiving by remember { mutableStateOf(false) }
    var fileDoc by remember { mutableStateOf<BackupDoc?>(null) }
    // an OpenVPN node written back as a .ovpn file, where the user says
    var ovpnText by remember { mutableStateOf("") }
    val ovpnSaver = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val text = ovpnText
        ovpnText = ""
        if (uri == null || text.isEmpty()) return@rememberLauncherForActivityResult
        runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } }
            .onSuccess { toast.ok(T("已导出")) }.onFailure { toast.error(it.message ?: T("导出失败")) }
    }
    val filePicker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        // a backup, a list of links, a Clash or sing-box file: all text, never large
        val text = runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(64 * 1024)
                while (buf.size() <= 16 * 1024 * 1024) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    buf.write(chunk, 0, n)
                }
                if (buf.size() > 16 * 1024 * 1024) null else buf.toByteArray().decodeToString()
            }
        }.getOrNull()
        when {
            text == null -> toast.error(T("读取文件失败，或者文件太大"))
            text.isBlank() -> toast.error(T("文件是空的"))
            else -> fileDoc = BackupDoc(text)
        }
    }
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
    // opened by a pull on the list (3.0.5): then the page comes down from the top and leaves that way
    var groupPulled by remember { mutableStateOf(false) }
    // The two pages that stand inside this tab slide in and out (TabPage): targetState is whether
    // one is asked for, currentState stays true until it has left the screen.
    val groupPage = remember { MutableTransitionState(false) }
    groupPage.targetState = groupSheet
    val warpShown = remember { MutableTransitionState(false) }
    // what the group page asked for that opens something else (a dialog): done once the page has
    // left, not on top of its exit
    val afterGroupPage = remember { arrayOfNulls<() -> Unit>(1) }
    LaunchedEffect(groupPage) {
        androidx.compose.runtime.snapshotFlow { !groupPage.targetState && !groupPage.currentState }.collect { gone ->
            if (gone) afterGroupPage[0]?.let { then -> afterGroupPage[0] = null; then() }
        }
    }
    // Android 17 asks before the app may talk to other devices on the local network (从电脑接收)
    val lan = rememberLanAccess()
    // 3.0 全部节点 (chosen at the top of the group list): the nodes of every group in one list,
    // with its own order (key, direction) that is not stored
    var allMode by remember { mutableStateOf(false) }
    var allSort by remember { mutableStateOf("" to "") }
    // the group card (GroupCard.kt): one page for each group. Up to 2.5 the policy groups were its
    // first page; since 3.0 they are the 代理组 tab of this screen (the switch above the card)
    val cardPages = remember(state.groups) { state.groups.map { GroupPage(it) } }
    val cardAt = cardPages.indexOfFirst { it.group?.id == state.currentGroupId }.coerceAtLeast(0)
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
    val busy = picked != null || drag.key != null || policySel.active || groupSheet || warpPage
    LaunchedEffect(busy) { dev.efah.nextbox.ui.PageSwipe.blocked = busy }
    // the list of subscriptions stands inside this tab: left for another tab, it is closed
    val tabShown = dev.efah.nextbox.ui.LocalPageActive.current
    LaunchedEffect(tabShown) { if (!tabShown) groupSheet = false }
    DisposableEffect(Unit) { onDispose { dev.efah.nextbox.ui.PageSwipe.blocked = false } }

    warpShown.targetState = warpPage
    // which list the page shows: the policy groups, every node, or one group's nodes
    val sideKey: Any = if (showPolicies) "policies" else if (allMode) "all" else state.currentGroupId
    // When that changes the list is replaced as a whole: its rows are just there, they do not fade
    // or move one by one on top of the slide. The same while a page of this tab is up or leaving:
    // it slides away over a list that already shows the group picked, and nothing else moves.
    val listSwitchedAt = remember { longArrayOf(0L) }
    val listKeySeen = remember { arrayOf(sideKey) }
    if (listKeySeen[0] != sideKey) {
        listKeySeen[0] = sideKey
        listSwitchedAt[0] = android.os.SystemClock.uptimeMillis()
    }
    val itemMotion = remember {
        dev.efah.nextbox.ui.ItemMotion {
            groupPage.targetState || groupPage.currentState || warpShown.targetState || warpShown.currentState ||
                android.os.SystemClock.uptimeMillis() - listSwitchedAt[0] < 250
        }
    }

    val groupOrder = remember(state.groups) { state.groups.withIndex().associate { (i, g) -> g.id to i } }
    val allSorted = remember(allNodes, allSort, groupOrder, allMode) {
        // only when it is what the page shows: sorting every node each time the page was built
        // cost time on every switch to this tab
        if (!allMode) return@remember emptyList()
        val (key, dir) = allSort
        val nodes = allNodes.filter { !it.info }
        when (key) {
            "latency" -> dev.efah.nextbox.ui.Sorting.byLatency(nodes, dir) { it.latency }
            "speed" -> dev.efah.nextbox.ui.Sorting.bySpeed(nodes, dir) { it.speed }
            "name" -> if (dir == "desc") nodes.sortedByDescending { it.name.lowercase() } else nodes.sortedBy { it.name.lowercase() }
            "region" -> if (dir == "desc") nodes.sortedByDescending { it.region } else nodes.sortedBy { it.region.ifEmpty { "~" } }
            "type" -> if (dir == "desc") nodes.sortedByDescending { it.type } else nodes.sortedBy { it.type }
            // the starred ones first, the rest as they were (both sorts keep the order of equals)
            "favorite" -> nodes.sortedBy { groupOrder[it.groupId] ?: Int.MAX_VALUE }.sortedByDescending { it.favorite }
            else -> nodes.sortedBy { groupOrder[it.groupId] ?: Int.MAX_VALUE }
        }
    }
    // 隐藏失效节点 (per group, 3.0.5): the nodes whose last test failed are left out of the list.
    // They stay in the group and are tested with it, so one that gets through shows again by
    // itself; the node in use is never hidden. 显示 brings them all back until the group is left.
    val shownGroup = state.groups.firstOrNull { it.id == state.currentGroupId }
    val hidesDead = !allMode && shownGroup?.hideDead == true
    var showDead by remember(state.currentGroupId) { mutableStateOf(false) }
    val isDead = { p: Profile -> p.latency < 0 && !(p.id == state.selectedId && state.selectedPolicy == 0L) }
    val deadCount = if (hidesDead) profiles.count(isDead) else 0
    val hidingDead = hidesDead && !showDead && deadCount > 0
    // 只看收藏 (3.0.6): the nodes with a star alone; the star in the bar, there once a node has one
    var onlyFav by remember { mutableStateOf(false) }
    val favCount = (if (allMode) allSorted else profiles).count { it.favorite }
    if (favCount == 0 && onlyFav) onlyFav = false
    val base = (if (allMode) allSorted else (arranged ?: profiles).let { l -> if (hidingDead) l.filterNot(isDead) else l })
        .let { l -> if (onlyFav) l.filter { it.favorite } else l }
    // searching (NodeSearch.kt): text, quick filters, this group or all groups
    var search by remember { mutableStateOf(SearchFilter()) }
    val searchFrom = if (query != null && search.allGroups) allNodes else base
    // what is typed, taken apart once (several terms: NodeQuery); what it finds, and how many each term finds
    val asked = remember(query) { NodeQuery(query.orEmpty()) }
    val found = remember(searchFrom, query == null, asked, search) {
        if (query == null) SearchResult(searchFrom, emptyList()) else searchNodes(searchFrom, asked, search) { serverOf(it) }
    }
    val shown = found.nodes
    // picking nodes: back leaves picking first, not the page
    androidx.activity.compose.BackHandler(enabled = picked != null) { picked = null }
    androidx.activity.compose.BackHandler(enabled = query != null && picked == null) {
        query = null
        Prefs.setNodeQuery(state.currentGroupId, null)
        search = SearchFilter()
    }
    val groupNames = remember(state.groups) { state.groups.associate { it.id to it.displayName } }
    // dragging works on the whole list only, not on search results or while picking
    val canDrag = query.isNullOrBlank() && picked == null && !allMode && !hidingDead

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
            allMode = false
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
            ids.size < 2 -> Repo.testLatency(ids)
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
        if (g.isSubscription) onEditSubscription(g.id) else {
            dialogGroup = g
            dialog = "edit-group"
        }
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
            "hide-dead" -> scope.launch { Repo.setHideDead(g.id, !g.hideDead).onFailure { toast.error(it.message ?: T("保存失败")) } }
            "restore-excluded" -> scope.launch { Repo.restoreExcluded(g.id).onFailure { toast.error(it.message ?: T("保存失败")) } }
            // (3.0.6: a subscription has a page; the dialog below is for a group that is none)
            // (3.1) a group of one's own is edited on that page too: its name, and the nodes its nodes go through
            "edit-group" -> onEditSubscription(g.id)
            else -> { dialogGroup = g; dialog = action }
        }
    }

    GlassScreen(
        header = {
            // the bar of what the page is doing: one fades into the other (the bar that leaves
            // still shows what it showed: the nodes picked, the words searched for)
            val barMode = when {
                picked != null -> "pick"
                policySel.active -> "policies"
                query != null -> "search"
                else -> "plain"
            }
            val pickedLast = rememberLast(picked)
            val policiesLast = rememberLast(policySel.picked)
            val queryLast = rememberLast(query)
            NbSwap(barMode, resize = false) { mode -> Column {
            if (mode == "pick") {
                val sel = picked ?: pickedLast.orEmpty()
                val all = sel.size == shown.size && shown.isNotEmpty()
                dev.efah.nextbox.ui.SelectionTopBar(sel.size, all, { picked = if (all) emptySet() else shown.map { it.id }.toSet() }, { picked = null }) {
                    if (sel.isNotEmpty()) BarIcon(NbIcons.Link, T("复制分享链接"), { copyLinks(sel) })
                }
            } else if (mode == "policies") {
                val ids = policies.map { it.id }
                val sel = policySel.picked ?: policiesLast.orEmpty()
                dev.efah.nextbox.ui.SelectionTopBar(sel.size, ids.isNotEmpty() && sel.containsAll(ids), { policySel.toggleAll(ids) }, { policySel.stop() })
            } else if (mode == "search") {
                // (other words typed: all the terms are looked at again, not one alone)
                SearchTopBar(query ?: queryLast.orEmpty(), { query = it; Prefs.setNodeQuery(state.currentGroupId, it); if (search.term.isNotEmpty()) search = search.copy(term = "") }, {
                    query = null
                    Prefs.setNodeQuery(state.currentGroupId, null)
                    search = SearchFilter()
                })
                SearchFilters(if (search.allGroups) allNodes else base, shown.size, search, asked.terms, found.counts) { search = it }
            } else {
                TopBar(T("节点"), titleExtra = {
                    androidx.compose.animation.AnimatedVisibility(
                        cardOut && query == null && cardPages.size > 1,
                        enter = dev.efah.nextbox.ui.Motion.popIn(), exit = dev.efah.nextbox.ui.Motion.popOut(),
                    ) {
                        Row(
                            Modifier.padding(start = 10.dp).clip(RoundedCornerShape(999.dp)).background(c.accentSoft)
                                .clickable { groupPulled = false; groupSheet = true }.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                if (showPolicies) T("分组代理") else if (allMode) T("全部节点") else group?.displayName.orEmpty(), color = c.accentInk, fontSize = 13.sp,
                                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false).widthIn(max = 120.dp),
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
                            // every node of every subscription at once would take long and use data
                            if (allMode && !showPolicies && shown.size > 300) {
                                toast(T("这里有 %d 个节点，一起测太久。请先搜索缩小范围，或到单个订阅里测", shown.size))
                                return@BarIcon
                            }
                            if (showPolicies) Repo.testLatency(pageNodes.map { it.id }) else testGroup(if (hidingDead && query == null) profiles.map { it.id } else shown.map { it.id })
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
                                // 只看收藏: here and not in the bar, which has no room for one more button
                                if (favCount > 0) NbMenuItem(if (onlyFav) T("显示全部节点") else T("只看收藏"), NbIcons.Star, { menu = false; onlyFav = !onlyFav })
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
            } }
        },
        floating = { backdrop ->
            // what sits at the bottom: the buttons for the policy groups or the nodes picked, or
            // 添加. One sinks while the other comes up.
            val bottomMode = if (policySel.active) "policies" else if (picked != null) "pick" else "fab"
            val pickedLast = rememberLast(picked)
            val policiesLast = rememberLast(policySel.picked)
            androidx.compose.animation.AnimatedContent(
                bottomMode, Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                // no clipping (the button's shadow), and the place is the new content's at once
                transitionSpec = { (Motion.riseIn() togetherWith Motion.sinkOut()) using androidx.compose.animation.SizeTransform(clip = false) { _, _ -> androidx.compose.animation.core.snap() } },
                contentAlignment = Alignment.BottomCenter, label = "bottom",
            ) { mode ->
            if (mode == "policies") {
                val ids = policySel.picked ?: policiesLast.orEmpty()
                Row(
                    Modifier.fillMaxWidth()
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
            } else if (mode == "pick") {
                val sel = picked ?: pickedLast.orEmpty()
                Row(
                    Modifier.fillMaxWidth()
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
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomEnd) {
                Row(
                    Modifier.padding(end = 10.dp, bottom = LocalBottomInset.current),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimatedVisibility(
                        tip,
                        enter = Motion.fadeIn() + expandHorizontally(Motion.slow(), expandFrom = Alignment.End),
                        exit = Motion.fadeOut() + shrinkHorizontally(Motion.base(), shrinkTowards = Alignment.End),
                    ) {
                        Text(
                            T("长按可测速"), color = c.bg, fontSize = 12.5.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(end = 4.dp).clip(RoundedCornerShape(10.dp)).background(c.text.copy(alpha = 0.88f))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                    // 3.0.5: while a test runs the button says how far it is, and a tap stops it
                    val testTotal by Repo.testTotal.collectAsState()
                    val testRuns = testing.isNotEmpty() && testTotal > 1
                    NbFab(
                        NbIcons.Plus, label = if (testRuns) T("停止") else T("添加"), longLabel = T("测速当前列表"), busy = testing.isNotEmpty(),
                        progress = if (testRuns) "${testTotal - testing.size}/$testTotal" else null,
                        onClick = {
                            if (testRuns) {
                                Repo.cancelTest()
                                toast(T("已停止测速"))
                            } else {
                                sheet = true
                            }
                        },
                        onLongPress = {
                            tip = false
                            if (testing.isNotEmpty()) {
                                Repo.cancelTest()
                                toast(T("已停止测速"))
                            } else {
                                val ids = if (showPolicies) policies.flatMap { p -> p.nodes.map { it.id } }.distinct() else if (hidingDead && query == null) profiles.map { it.id } else shown.map { it.id }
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
            }
            }
        },
    ) { pad ->
        // another group (or 分组代理): the list comes in from the side of the
        // group's place in the group list, as on Windows
        val swap = remember { androidx.compose.animation.core.Animatable(0f) }
        var lastKey by remember { mutableStateOf(sideKey) }
        LaunchedEffect(sideKey) {
            if (sideKey == lastKey) return@LaunchedEffect
            // changed by the card (the list moved with the finger), or from a page of this tab
            // (it slides away over the new list): the list has no slide of its own then
            if (fromCard || groupPage.currentState || warpShown.currentState) {
                fromCard = false
                lastKey = sideKey
                return@LaunchedEffect
            }
            val keys: List<Any> = listOf<Any>("policies", "all") + state.groups.map { it.id }
            val dir = if (keys.indexOf(sideKey) >= keys.indexOf(lastKey)) 1f else -1f
            lastKey = sideKey
            swap.snapTo(dir)
            swap.animateTo(0f, dev.efah.nextbox.ui.Motion.slow())
        }
        // 3.0.5: the list at its top pulled further down opens the list of subscriptions (not
        // while nodes are being picked or a row is dragged, and not under a page of this tab)
        val pull = dev.efah.nextbox.ui.rememberPullDown(enabled = picked == null && !policySel.active && drag.key == null && !groupSheet && !warpPage) {
            groupPulled = true
            groupSheet = true
        }
        dev.efah.nextbox.ui.PullHint(
            pull, T("下拉查看订阅"), T("松开查看订阅"), NbIcons.Down,
            Modifier.padding(top = pad.calculateTopPadding()),
        )
        LazyColumn(
            state = list,
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp + pad.calculateEndPadding(LayoutDirection.Ltr),
                top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 72.dp,
            ),
            modifier = Modifier.fillMaxSize()
                .nestedScroll(pull.connection)
                .graphicsLayer { translationY = pull.offset }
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
            if (query == null && picked == null && !policySel.active) {
                item(key = "mode-switch") {
                    Column(nbItem(itemMotion).padding(bottom = 10.dp)) {
                        dev.efah.nextbox.ui.Segmented(
                            listOf(T("节点 %d", allNodes.size), T("代理组 %d", policies.size)), if (showPolicies) 1 else 0,
                            { at ->
                                picked = null
                                showPolicies = at == 1
                                if (at == 1) scope.launch { Repo.loadPolicies() }
                            },
                            height = 42.dp,
                        )
                        NbReveal(showPolicies) {
                            Text(
                                T("代理组：从一批节点里自动挑一个来用。可以当出口，也可以让某条规则走它。"),
                                style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp),
                            )
                        }
                    }
                }
            }
            if (query == null && picked == null && !policySel.active && !showPolicies && allMode) {
                item(key = "all-card") {
                    AllNodesCard(
                        allSorted, state.groups.size, allSort,
                        onOpenList = { groupPulled = false; groupSheet = true },
                        onSortBy = { key ->
                            val cur = if (allSort.first == key) allSort.second else ""
                            // (收藏在前 is on or off: it has one direction)
                            val dir = if (key.isEmpty()) "" else if (key == "favorite") (if (cur.isEmpty()) "asc" else "") else if (key == "speed") dev.efah.nextbox.ui.Sorting.nextHighFirst(cur) else dev.efah.nextbox.ui.Sorting.next(cur)
                            allSort = (if (dir.isEmpty()) "" else key) to dir
                        },
                        modifier = nbItem(itemMotion).padding(bottom = 10.dp),
                    )
                }
            }
            if (query == null && picked == null && !policySel.active && !showPolicies && !allMode && cardPages.isNotEmpty()) {
                item(key = "group-card") {
                    // the card's menu opens where the finger is (NbContextMenu)
                    var cardAt by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                    Box(nbItem(itemMotion).padding(bottom = 10.dp).pressPosition { cardAt = it }) {
                        GroupCard(
                            cardPager, cardPages, allNodes, policies, state.selectedPolicy, updating,
                            onOpenList = { groupPulled = false; groupSheet = true },
                            onRefresh = { g -> Repo.updateInBackground(g.id) },
                            onHideDead = { g -> groupAction(g, "hide-dead") },
                            onSort = { g ->
                                scope.launch {
                                    Repo.sortGroup(g.sortBy, dev.efah.nextbox.ui.Sorting.next(g.sortDir)).onFailure { toast.error(it.message ?: T("保存失败")) }
                                }
                            },
                            onLongPress = { g -> cardMenu = g },
                            onSortBy = { g, key ->
                                // A3: the tiles sort; latency starts low → high, speed high → low
                                val cur = if (g.sortBy == key) g.sortDir else ""
                                val dir = if (key.isEmpty()) "" else if (key == "favorite") (if (cur.isEmpty()) "asc" else "") else if (key == "speed") dev.efah.nextbox.ui.Sorting.nextHighFirst(cur) else dev.efah.nextbox.ui.Sorting.next(cur)
                                scope.launch {
                                    Repo.sortGroup(if (dir.isEmpty()) "" else key, dir).onFailure { toast.error(it.message ?: T("保存失败")) }
                                }
                            },
                        )
                        // the menu keeps its rows while it fades out (cardMenu is null by then)
                        val menuGroup = rememberLast(cardMenu)
                        dev.efah.nextbox.ui.NbContextMenu(cardMenu != null, cardAt, { cardMenu = null }) {
                            menuGroup?.let { g -> GroupMenuItems(g, { cardMenu = null }) { groupAction(g, it) } }
                        }
                    }
                }
            }
            if (showPolicies) {
                items(policies, key = { "p" + it.id }) { p ->
                    val used = state.selectedPolicy == p.id
                    val lit by animateColorAsState(if (flash == "p" + p.id) c.accent else Color.Transparent, dev.efah.nextbox.ui.Motion.slow(), label = "plit")
                    Box(Modifier.padding(bottom = 8.dp).then(nbItem(itemMotion)).then(follow).border(2.dp, lit, RoundedCornerShape(20.dp))) {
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
                if (policies.isEmpty()) {
                    item(key = "policy-empty") { EmptyHint(T("还没有代理组"), T("把几个节点编成一个代理组，让它自己挑最快的"), nbItem(itemMotion)) }
                }
                item(key = "policy-new") {
                    Box(
                        nbItem(itemMotion).then(follow).fillMaxWidth().height(46.dp).clip(RoundedCornerShape(23.dp))
                            .border(1.5.dp, c.muted.copy(alpha = 0.45f), RoundedCornerShape(23.dp))
                            .clickable { onEditPolicy(0) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(T("＋ 新建代理组"), style = NbType.bodyBold, color = c.muted)
                    }
                }
                if (policies.isNotEmpty()) {
                    item(key = "policy-hint") {
                        Text(
                            T("在“节点”里选择一个节点，即可改回单个节点。"), style = NbType.small, color = c.muted,
                            modifier = nbItem(itemMotion).then(follow).fillMaxWidth().padding(top = 6.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
                return@LazyColumn
            }
            if (Repo.ADDING in updating) {
                item(key = "adding") {
                    NbCard(nbItem(itemMotion).then(follow).fillMaxWidth().padding(bottom = 8.dp), padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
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
                    Box(nbItem(itemMotion).then(follow)) {
                    if (profiles.isEmpty()) {
                        EmptyHint(T("这个分组还没有节点"), T("点右下角「添加」：订阅、扫码、文件、剪贴板或手动填写"))
                    } else if (hidingDead && query == null) {
                        EmptyHint(T("节点全部失效，已隐藏"), T("点下面的「显示」查看"))
                    } else {
                        EmptyHint(T("没有找到"), if (search.any) T("试试清除筛选，或换个关键词") else T("换个关键词试试"))
                    }
                    }
                }
            }
            itemsIndexed(shown, key = { _, it -> it.id }) { at, p ->
                val sel = picked
                var rowMenu by remember { mutableStateOf(false) }
                // the menu opens where the finger is (NbContextMenu)
                var pressAt by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                Box(
                    Modifier.pressPosition { pressAt = it }
                        .then(nbItem(itemMotion, place = drag.key == null))
                        .then(follow)
                        .dragRow(drag, p.id)
                        .longPressDrag(
                            drag, list, p.id, shown.map { it.id }, gap = 0.dp, enabled = canDrag,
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
                        highlight = asked.words,
                        groupName = if (allMode || (query != null && search.allGroups)) groupNames[p.groupId] else null,
                        // in the line under the name: that its subscription lists it no more, or, for a
                        // node of the second link and later ones, which link it came from (the first
                        // link's nodes, most of them, say nothing: the list stays quiet)
                        tag = if (p.gone) T("已不在订阅中") else if (p.link > 0 && shownGroup?.moreUrls?.isNotEmpty() == true) T("链接 %d", p.link + 1) else null,
                        tagWarn = p.gone,
                        lifted = drag.key == p.id,
                        flash = flash == p.id,
                        first = at == 0, last = at == shown.lastIndex,
                        marks = !state.settings.hideRisk,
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
                        if (!state.settings.hideRisk && p.risk.isNotEmpty()) {
                            dev.efah.nextbox.ui.RiskNote(p.risk, advice = false, modifier = Modifier.width(248.dp).padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 6.dp))
                        }
                        NbMenuItem(T("编辑"), NbIcons.Edit, { rowMenu = false; onEdit(p.id) })
                        NbMenuItem(if (p.favorite) T("取消收藏") else T("收藏"), NbIcons.Star, {
                            rowMenu = false
                            scope.launch { Repo.setFavorite(listOf(p.id), !p.favorite).onFailure { toast.error(it.message ?: T("保存失败")) } }
                        }, enabled = !p.info)
                        NbMenuItem(T("测延迟"), NbIcons.Bolt, { rowMenu = false; Repo.testLatency(listOf(p.id)) }, enabled = !p.info)
                        // A20: this one node's download speed
                        NbMenuItem(T("测下载速度"), NbIcons.Download, { rowMenu = false; speedIds = listOf(p.id); dialog = "speed" }, enabled = !p.info && !speedActive && testing.isEmpty())
                        NbMenuItem(if (p.unlockAt != 0L) T("解锁结果") else T("检测解锁"), NbIcons.Tv, {
                            rowMenu = false
                            if (p.unlockAt == 0L) Repo.checkUnlock(listOf(p.id))
                            unlockFor = p.id
                        }, enabled = !p.info)
                        NbMenuItem(T("显示二维码"), NbIcons.Qr, { rowMenu = false; shareLink(p) { link ->
                            // (an OpenVPN profile with its certificates is more than a code holds)
                            if (link.length > 2300) toast.error(T("内容太长，放不进二维码")) else qr = QrShow(p.name, link, nodeQrDetails(p))
                        } })
                        if (p.type == "openvpn-client") NbMenuItem(T("导出 .ovpn 文件"), NbIcons.File, {
                            rowMenu = false
                            scope.launch {
                                Repo.exportOvpn(p.id).onSuccess { text ->
                                    ovpnText = text
                                    val name = p.name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "openvpn" }
                                    runCatching { ovpnSaver.launch("$name.ovpn") }.onFailure { toast.error(it.message ?: T("导出失败")) }
                                }.onFailure { toast.error(it.message ?: T("导出失败")) }
                            }
                        })
                        if (!p.isChain) NbMenuItem(T("经过其他节点连接…"), NbIcons.Chain, { rowMenu = false; onNewChain(p.id) })
                        NbMenuItem(T("多选"), NbIcons.CheckBox, { rowMenu = false; picked = setOf(p.id) })
                        NbMenuDivider()
                        NbMenuItem(T("删除"), NbIcons.Trash, { rowMenu = false; deleting = setOf(p.id); dialog = "delete-nodes" }, danger = true)
                    }
                }
            }
            // only the favourites are shown: said under them, with the way back
            if (onlyFav && query == null && picked == null && !showPolicies) {
                item(key = "only-fav") {
                    Row(
                        nbItem(itemMotion).fillMaxWidth().heightIn(min = 48.dp).padding(start = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(NbIcons.StarFilled, null, tint = StarInk, modifier = Modifier.size(16.dp))
                        Text(T("只显示收藏的 %d 个节点", favCount), style = NbType.small, color = c.muted, modifier = Modifier.weight(1f).padding(start = 8.dp))
                        dev.efah.nextbox.ui.NbTextButton(T("显示全部"), { onlyFav = false })
                    }
                }
            }
            if (hidesDead && deadCount > 0 && query == null && picked == null && !showPolicies) {
                item(key = "hidden-dead") {
                    Row(
                        nbItem(itemMotion).fillMaxWidth().heightIn(min = 48.dp).padding(start = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(NbIcons.EyeOff, null, tint = c.muted, modifier = Modifier.size(16.dp))
                        Text(
                            if (showDead) T("其中 %d 个节点已失效", deadCount) else T("已隐藏 %d 个失效节点", deadCount),
                            style = NbType.small, color = c.muted, modifier = Modifier.weight(1f).padding(start = 8.dp),
                        )
                        dev.efah.nextbox.ui.NbTextButton(if (showDead) T("隐藏") else T("显示"), { showDead = !showDead })
                    }
                }
            }
        }
    }
    if (unlockFor != 0L) UnlockSheet(unlockFor) { unlockFor = 0L }

    // The group list: a page of this tab that slides in from the right and out again, back and
    // a pick included. While it leaves, the list under it is already the group picked.
    TabPage(groupPage, fromTop = groupPulled) {
        GroupSheet(
            state.groups, state.currentGroupId, showPolicies, policies, state.selectedPolicy,
            allSelected = allMode && !showPolicies,
            allCount = allNodes.count { !it.info },
            onAll = {
                groupSheet = false
                picked = null
                showPolicies = false
                allMode = true
            },
            onPick = { g ->
                groupSheet = false
                picked = null
                showPolicies = false
                allMode = false
                Repo.selectGroupNow(g.id)
            },
            onPolicies = {
                groupSheet = false
                picked = null
                query = null
                showPolicies = true
                scope.launch { Repo.loadPolicies() }
            },
            onNewGroup = { groupSheet = false; afterGroupPage[0] = { dialog = "group" } },
            onAction = { g, action ->
                groupSheet = false
                picked = null
                afterGroupPage[0] = {
                    scope.launch {
                        if (g.id != Repo.state.value.currentGroupId) Repo.selectGroup(g.id)
                        // the page's list may still be the group switched away from
                        if (action == "test") testGroup(Repo.allProfiles().filter { it.groupId == g.id }.map { it.id }) else groupAction(g, action)
                    }
                }
            },
            onDismiss = { groupSheet = false },
        )
    }

    // 3.0: the ways to add, as two rows of four (bring in / make new) and one more row.
    // A fixed panel: nothing in it scrolls.
    if (sheet) {
        val panel = rememberCloser()
        // a tile: the panel slides away first, then what the tile stands for opens
        fun go(then: () -> Unit) = panel.close { sheet = false; then() }
        NbSheet({ sheet = false }, scroll = false, closer = panel) {
            Text(T("添加节点"), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = c.text, modifier = Modifier.padding(start = 4.dp))
            AddCaption(T("导入"))
            Row {
                AddTile(NbIcons.Rss, T("订阅链接"), Modifier.weight(1f)) { go { dialog = "sub" } }
                AddTile(NbIcons.Scan, T("扫二维码"), Modifier.weight(1f)) { go { onScan() } }
                AddTile(NbIcons.File, T("文件"), Modifier.weight(1f)) { go { filePicker.launch(arrayOf("*/*")) } }
                AddTile(NbIcons.Clipboard, T("剪贴板"), Modifier.weight(1f)) { go { onImportClipboard() } }
            }
            AddCaption(T("新建"))
            Row {
                AddTile(NbIcons.Edit, T("手动填写"), Modifier.weight(1f)) { go { onNew("vless") } }
                AddTile(NbIcons.Link, T("链式代理"), Modifier.weight(1f)) { go { onNewChain(0) } }
                AddTile(NbIcons.Cloud, T("WARP 节点"), Modifier.weight(1f)) { go { warpPage = true } }
                AddTile(NbIcons.Folder, T("新建分组"), Modifier.weight(1f)) { go { dialog = "group" } }
            }
            Row(
                Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(min = 68.dp).clip(RoundedCornerShape(18.dp)).background(c.line.copy(alpha = if (c.dark) 0.5f else 0.7f))
                    .clickable { go { lan { receiving = true } } }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(c.accentSoft), contentAlignment = Alignment.Center) {
                    Icon(NbIcons.Computer, null, tint = c.accentInk, modifier = Modifier.size(22.dp))
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(T("从电脑接收"), fontWeight = FontWeight.Bold, color = c.text)
                    Text(T("同一个 Wi-Fi 下，把电脑上的节点和规则拿过来"), style = NbType.small, color = c.muted)
                }
                Icon(NbIcons.Chevron, null, tint = c.muted, modifier = Modifier.size(18.dp))
            }
        }
    }
    // 从电脑接收: the phone shows its digits and waits; what arrives is a backup document
    if (receiving) ReceiveDialog({ receiving = false }) { content -> receiving = false; fileDoc = BackupDoc(content) }
    // a file: a NextBox backup opens the usual import (its password, what to take); anything else
    // is read as nodes or a subscription's content
    BackupImportFlow(fileDoc, onDone = { fileDoc = null }, onNotBackup = onImportText)
    TabPage(warpShown) { WarpPage(state.groups, onDismiss = { warpPage = false }) }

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
                confirmButton = { NbButton(T("开始"), { close { if (speedFor != 0L) policyTest = speedFor to "spd"; dialog = null; Repo.testSpeed(ids) } }, kind = if (cellular) BtnKind.Danger else BtnKind.Primary) },
                dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
            )
        }
        "sub" -> {
            // (3.1) the User-Agent it is downloaded with: the settings' one, or one of the common ones
            var ua by remember { mutableStateOf("") }
            TwoFieldDialog(
                title = T("添加订阅"), first = T("名称"), second = T("订阅地址"), initialFirst = "", initialSecond = "",
                confirm = T("添加"), onDismiss = { dialog = null }, firstHint = T("留空则使用订阅自带的名称"),
                extra = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("User-Agent", style = NbType.small, color = c.muted)
                        UaChoices(ua) { ua = it }
                    }
                },
            ) { name, url ->
                dialog = null
                // (an empty name: the core takes the server's title, else the host)
                Repo.addInBackground(name, url, ua)
            }
        }
        "delete-policies" -> {
            val ids = policySel.picked.orEmpty()
            dev.efah.nextbox.ui.NbAlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text(T("删除分组代理")) },
                text = { Text(T("确定删除选中的 %d 个分组代理吗？用到它们的规则会改走当前节点。", ids.size)) },
                confirmButton = {
                    NbButton(T("删除"), {
                        close {
                            dialog = null
                            scope.launch {
                                for (id in ids) Repo.deletePolicy(id).onFailure { toast.error(it.message ?: T("删除失败")) }
                                // still picking among the rest; none left: done
                                if (Repo.policies.value.isEmpty()) policySel.stop() else policySel.start()
                            }
                        }
                    }, kind = BtnKind.Danger)
                },
                dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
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
                        close {
                            dialog = null
                            scope.launch { for (id in ids) Repo.deletePolicy(id).onFailure { toast.error(it.message ?: T("删除失败")) } }
                        }
                    }, kind = BtnKind.Danger)
                },
                dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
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
            var editedUa by remember(dg.id) { mutableStateOf(dg.userAgent) }
            // 3.0.6: a subscription can have several links (one a line), and keep what still works
            var keep by remember(dg.id) { mutableStateOf(dg.keepWorking) }
            TwoFieldDialog(
                title = if (dg.isSubscription) T("编辑订阅") else T("编辑分组"), first = T("名称"), second = if (dg.isSubscription) T("订阅链接") else null,
                initialFirst = dg.name, initialSecond = dg.links.joinToString("\n"), confirm = T("保存"), onDismiss = { dialog = null },
                secondLines = dg.isSubscription,
                secondHint = if (dg.isSubscription) T("每行一条。日期可以写 {yyyy} {mm} {dd}") else null,
                extra = if (!dg.isSubscription) null else ({
                    // how the last update went for each link
                    if (dg.linkState.size > 1) Text(
                        dg.linkState.mapIndexed { i, st -> T("链接 %d", i + 1) + "：" + (st.error.ifEmpty { T("%d 个", st.nodes) }) }.joinToString(" · "),
                        style = NbType.small, color = if (dg.linkState.any { it.error.isNotEmpty() }) Nb.c.bad else Nb.c.muted,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                    // (set in like the fields' own labels, and as quiet as they are)
                    Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(T("保留仍可用的节点"), style = NbType.small, color = Nb.c.text)
                            Text(T("上次测试通过的旧节点留下"), style = NbType.small, color = Nb.c.muted)
                        }
                        dev.efah.nextbox.ui.NbSwitch(keep, { keep = it }, Modifier.padding(start = 8.dp), scale = 0.85f)
                    }
                }),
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
                fourth = if (dg.isSubscription) T("User-Agent（可选）") else null,
                initialFourth = dg.userAgent,
                fourthPlaceholder = T("留空用设置里的"),
                fourthHint = T("只用于下载这个订阅。部分订阅按它决定返回的格式。"),
                onFourth = { editedUa = it },
            ) { name, url ->
                dialog = null
                scope.launch {
                    if (dg.isSubscription) {
                        val before = dg.links
                        Repo.editSubscription(dg, name, url, editedUa, keep)
                            .onSuccess { if (url.lines().map { it.trim() }.filter { it.isNotEmpty() } != before) Repo.updateInBackground(dg.id) }
                            .onFailure { toast.error(it.message ?: T("保存失败")) }
                    } else {
                        Repo.editGroup(dg, name, url, dg.userAgent).onFailure { toast.error(it.message ?: T("保存失败")) }
                    }
                }
            }
        }
        "order" -> ChoiceSheet(
            T("排列方式"),
            listOf(
                ChoiceOption("default", T("默认排序"), if (group?.isSubscription == true) T("订阅里的顺序") else T("添加的先后")),
                ChoiceOption("name", T("按名称"), T("名称里的数字按大小排")),
                ChoiceOption("type", T("按协议"), T("同一种协议排在一起")),
                ChoiceOption("region", T("按地区"), T("同一地区的排在一起")),
                ChoiceOption("favorite", T("收藏在前"), T("带星标的排在最前")),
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
                confirmButton = { NbButton(T("删除"), { close { dialog = null; scope.launch { Repo.deleteGroup(dg.id).onFailure { toast.error(it.message ?: T("删除失败")) } } } }, kind = BtnKind.Danger) },
                dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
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
                        close {
                            dialog = null
                            // (nodes that could not be deleted stay selected)
                            scope.launch {
                                Repo.deleteProfiles(ids)
                                    .onSuccess { picked = null }
                                    .onFailure { toast.error(it.message ?: T("删除失败")) }
                            }
                        }
                    }, kind = BtnKind.Danger)
                },
                dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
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
    if (g.isSubscription && g.excluded.isNotEmpty()) {
        NbMenuItem(T("恢复已排除的节点（%d）", g.excluded.size), NbIcons.Download, { act("restore-excluded") })
    }
    NbMenuDivider()
    NbMenuItem(if (g.hideDead) T("显示失效节点") else T("隐藏失效节点"), NbIcons.EyeOff, { act("hide-dead") })
    NbMenuItem(T("删除失效节点"), NbIcons.Trash, { act("dead") }, danger = true, sub = T("最近一次测试失败的节点"))
    NbMenuItem(T("删除分组"), NbIcons.Trash, { act("delete-group") }, danger = true)
}

/** "host:port" of a node, "" for a chain or a node without one. */
internal fun serverOf(p: Profile): String {
    var from: kotlinx.serialization.json.JsonObject = p.outbound
    var host = runCatching { from["server"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
    var portKey = "server_port"
    if (host.isEmpty()) {
        // an OpenVPN node made from a profile with several servers has them in a list: the first one
        val first = runCatching { (p.outbound["servers"] as? kotlinx.serialization.json.JsonArray)?.firstOrNull() as? kotlinx.serialization.json.JsonObject }.getOrNull()
        if (first != null) {
            from = first
            host = runCatching { from["server"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
        } else {
            // a WireGuard node (AmneziaWG too) has its servers as peers: the first one
            from = runCatching { (p.outbound["peers"] as? kotlinx.serialization.json.JsonArray)?.firstOrNull() as? kotlinx.serialization.json.JsonObject }.getOrNull() ?: return ""
            host = runCatching { from["address"]?.jsonPrimitive?.content }.getOrNull().orEmpty()
            portKey = "port"
        }
    }
    if (host.isEmpty()) return ""
    val port = runCatching { from[portKey]?.jsonPrimitive?.content }.getOrNull().orEmpty()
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
    "trusttunnel" -> "TT"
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
    highlight: List<String> = emptyList(),
    /** Searching all groups: the group the node is in. */
    groupName: String? = null,
    /** A word in the line under the name (which link it came from, or that its subscription lists it no more). */
    tag: String? = null,
    tagWarn: Boolean = false,
    lifted: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    /** Lit up for a moment (the home page asked to show this node). */
    flash: Boolean = false,
    /** 3.0: the first and the last row of the list have the card's corners. */
    first: Boolean = false,
    last: Boolean = false,
    /** Whether a node whose parameters make it risky carries the mark (Settings.hideRisk). */
    marks: Boolean = true,
) {
    val c = Nb.c
    // The node in use: its name bold in the theme colour, the row tinted with a line
    // around it (the name alone was hard to find in a long list). Up to 3.0.4 a tick stood
    // at its end as well: it pushed that row's figures out of line with every other row's,
    // and they jumped as it came. The same tint without the line is for what is ticked
    // while picking several, and a stronger one for the row the home page points at.
    val inUse = selected && picked == null && !lifted
    // picked just now: the row lights up as the one the home page points at does, and
    // settles into the tint of the node in use (the plain change of tint went unnoticed).
    // Not for a row that comes on screen already in use.
    var lit by remember { mutableStateOf(false) }
    val wasInUse = remember { booleanArrayOf(inUse) }
    LaunchedEffect(inUse) {
        if (inUse && !wasInUse[0]) {
            lit = true
            kotlinx.coroutines.delay(220)
            lit = false
        }
        wasInUse[0] = inUse
    }
    @Suppress("NAME_SHADOWING") val flash = flash || lit
    // lit up at once; the light goes out slowly, every other change takes the usual time
    val wasFlash = remember { booleanArrayOf(false) }
    val fade: androidx.compose.animation.core.FiniteAnimationSpec<Color> = if (!flash && wasFlash[0]) tween(700) else Motion.base()
    androidx.compose.runtime.SideEffect { wasFlash[0] = flash }
    val bg by animateColorAsState(
        when {
            lifted -> c.card
            flash -> c.accentSoft.copy(alpha = 0.95f)
            picked == true -> c.accentSoft.copy(alpha = if (c.dark) 0.6f else 0.55f)
            inUse -> c.accentSoft.copy(alpha = if (c.dark) 0.5f else 0.62f)
            else -> c.card
        },
        fade, label = "rowbg",
    )
    // while it is dragged a row is a card of its own
    val shape = if (lifted) RoundedCornerShape(16.dp) else RoundedCornerShape(
        topStart = if (first) 20.dp else 0.dp, topEnd = if (first) 20.dp else 0.dp,
        bottomStart = if (last) 20.dp else 0.dp, bottomEnd = if (last) 20.dp else 0.dp,
    )
    // the line around the node in use (and the lit or lifted row) comes and goes with the tint
    val ring by animateColorAsState(c.accent.copy(alpha = if (flash) 1f else if (lifted || inUse) 0.6f else 0f), fade, label = "rowring")
    val nameColor = selColor(selected, c.accentInk, c.text)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(bg).border(1.5.dp, ring, shape),
    ) {
    if (!first && !lifted) Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
    Row(
        Modifier
            .fillMaxWidth()
            // 3.0: every row is 60 high, whatever its second line holds (a row with "WS · TLS"
            // was 8 dp taller than one without: that text had Material's 24 sp line). Only a
            // search across groups, which adds the group's name as a third line, is taller.
            .then(if (groupName == null) Modifier.height(60.dp) else Modifier.heightIn(min = 60.dp))
            // with dragging on, the long press belongs to longPressDrag: an empty one here keeps it from being a tap
            .combinedClickable(onClick = onClick, onLongClick = onLongClick ?: {}, hapticFeedbackEnabled = onLongClick != null)
            // (what the tick said to a screen reader)
            .semantics { if (inUse) stateDescription = T("正在使用") }
            .padding(start = 14.dp, end = 14.dp, top = if (groupName == null) 0.dp else 8.dp, bottom = if (groupName == null) 0.dp else 8.dp)
            // an information entry of the subscription ("剩余流量…") is shown, not used
            .graphicsLayer { alpha = if (p.info) 0.5f else 1f },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // multi-select: the tick box slides in on the left
        dev.efah.nextbox.ui.SelectTick(picked != null, picked == true)
        // the flag in a column of its own: the name and the line below it start
        // at the same place, whatever the width of the flag
        val (flag, bare) = dev.efah.nextbox.ui.splitFlag(p.label)
        // one line height for every text of the row: none of them takes the theme's
        val line = androidx.compose.ui.text.TextStyle(platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false))
        Box(Modifier.width(26.dp), contentAlignment = Alignment.CenterStart) {
            if (flag.isNotEmpty()) dev.efah.nextbox.ui.FlagText(flag, fontSize = 15.sp, style = line.copy(lineHeight = 20.sp))
        }
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                dev.efah.nextbox.ui.FlagText(
                    bare, color = nameColor, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, highlight = highlight, style = line.copy(lineHeight = 20.sp),
                    modifier = Modifier.weight(1f, fill = false),
                )
                // the user's star, after the name: every name starts at the same place
                if (p.favorite) Icon(NbIcons.StarFilled, T("已收藏"), tint = StarInk, modifier = Modifier.padding(start = 5.dp).size(13.dp))
            }
            if (groupName != null) Text(groupName, style = line.copy(fontSize = 11.sp, lineHeight = 15.sp), color = c.accentInk, maxLines = 1)
            Row(Modifier.padding(top = 3.dp).height(18.dp), verticalAlignment = Alignment.CenterVertically) {
                // a tight line height: the default one made the tag, and the row, taller than the text
                Text(
                    if (p.info) T("信息") else if (p.isAmnezia) "AWG" else protocolTag(p.type), fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, color = c.muted, maxLines = 1,
                    style = androidx.compose.ui.text.TextStyle(platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)),
                    modifier = Modifier.border(1.dp, c.muted.copy(alpha = 0.45f), RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 2.dp),
                )
                if (tag != null) {
                    val ink = if (tagWarn) c.mid else c.muted
                    Text(
                        tag, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1, softWrap = false,
                        style = androidx.compose.ui.text.TextStyle(platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)),
                        modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(5.dp)).background(ink.copy(alpha = 0.14f)).padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
                // transport and encryption beyond the protocol's defaults ("WS · TLS")
                val transport = if (p.isChain || p.info) "" else dev.efah.nextbox.ui.transportLabel(p.type, p.outbound)
                if (transport.isNotEmpty()) {
                    Text(transport, style = line.copy(fontSize = 11.sp, lineHeight = 16.sp), color = c.accentInk, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 6.dp))
                }
                if (marks && p.risk.isNotEmpty()) {
                    Icon(
                        NbIcons.Warning, dev.efah.nextbox.ui.Risk.title(p.risk[0]), tint = dev.efah.nextbox.ui.Risk.color(p.risk, c),
                        modifier = Modifier.padding(start = 6.dp).size(14.dp),
                    )
                }
                // (设置 → 隐藏服务器地址: the address stays out of the list; the editor still shows it)
                val hideServer = Repo.state.collectAsState().value.settings.hideServer
                val detail = if (p.isChain) p.members.joinToString(" → ") { it.name.ifEmpty { T("已删除") } } else if (hideServer) "" else serverOf(p)
                if (detail.isNotEmpty()) {
                    Text(
                        detail, style = NbType.small.copy(fontSize = 12.sp, lineHeight = 16.sp, fontFamily = if (p.isChain) FontFamily.Default else FontFamily.Monospace),
                        color = c.muted, maxLines = 1, overflow = if (p.isChain) TextOverflow.Ellipsis else TextOverflow.MiddleEllipsis,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
        if (!p.info) dev.efah.nextbox.ui.TestResults(p, testing, Modifier.padding(start = 8.dp).widthIn(min = 64.dp))
    }
    }
}

/** A caption over a row of the 添加 panel. */
@Composable
private fun AddCaption(text: String) {
    Text(text, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Nb.c.muted, modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 4.dp))
}

/** One way to add, in the 添加 panel: an icon on a tile, its name under it. */
@Composable
private fun AddTile(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val c = Nb.c
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = label, onClick = onClick).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(c.line.copy(alpha = if (c.dark) 0.5f else 0.7f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.accentInk, modifier = Modifier.size(24.dp))
        }
        Text(label, fontSize = 12.sp, lineHeight = 15.sp, color = c.text, maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 6.dp))
    }
}

/**
 * 生成 WARP 节点 (3.0): one page for what were two bare lines of the 添加 sheet — the way the
 * node connects (WireGuard, or MASQUE over HTTPS) and the group it goes to. Registering makes a
 * new device at Cloudflare, so the page says so before the button.
 */
@Composable
private fun WarpPage(groups: List<Group>, onDismiss: () -> Unit) {
    val c = Nb.c
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    var masque by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // 0 = the "WARP" group (made when it is not there); else a group of the user's own
    var groupId by remember { mutableStateOf(0L) }
    var pickGroup by remember { mutableStateOf(false) }
    val own = groups.filter { !it.isSubscription }
    androidx.activity.compose.BackHandler(enabled = !busy, onBack = onDismiss)
    Box(
        Modifier.fillMaxSize().background(c.bg)
            // what is under this page gets no touches
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {},
    ) {
        dev.efah.nextbox.ui.GlowBackground(strength = 0.6f)
        GlassScreen(header = {
            TopBar(T("生成 WARP 节点"), leading = { BarIcon(NbIcons.Back, T("返回")) { if (!busy) onDismiss() } })
        }) { pad ->
            Column(
                // the page stands inside the nodes tab: its last button stays above the tab bar
                Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    T("用 Cloudflare WARP 注册一台新设备，生成一个可以直接使用的节点。注册即表示同意 Cloudflare 的服务条款。"),
                    fontSize = 13.sp, color = c.muted, modifier = Modifier.padding(horizontal = 4.dp),
                )
                @Composable
                fun Way(on: Boolean, title: String, sub: String, onClick: () -> Unit) {
                    NbCard(onClick = onClick, padding = PaddingValues(14.dp), border = selColor(on, c.accent, c.cardBorder)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(20.dp).clip(CircleShape).border(selWidth(on, 6.dp, 2.dp), selColor(on, c.accent, c.line), CircleShape))
                            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                                Text(title, fontWeight = FontWeight.Bold, color = c.text)
                                Text(sub, style = NbType.small, color = c.muted)
                            }
                        }
                    }
                }
                Way(!masque, "WireGuard", T("传统方式，速度快，兼容性最好")) { if (!busy) masque = false }
                Way(masque, "MASQUE", T("走 HTTPS，WireGuard 被封锁的网络里也能用；生成 HTTP/3 和 HTTP/2 两个节点")) { if (!busy) masque = true }
                SetGroup(T("放到哪个分组")) {
                    SetNav(T("分组"), own.firstOrNull { it.id == groupId }?.displayName ?: "WARP", icon = NbIcons.Folder, enabled = !busy) { pickGroup = true }
                }
                Spacer(Modifier.weight(1f))
                dev.efah.nextbox.ui.NbButton(
                    if (busy) T("正在向 Cloudflare 注册…") else T("注册并生成"),
                    {
                        busy = true
                        scope.launch {
                            (if (masque) Repo.addWarpMasque(groupId) else Repo.addWarp(groupId)).onSuccess { p ->
                                toast.ok(if (masque) T("已生成 WARP MASQUE 节点：%s 及其 HTTP/2 版本", p.name) else T("已生成 WARP 节点：%s", p.name))
                                Repo.selectGroupNow(p.groupId)
                                onDismiss()
                            }.onFailure { toast.error(it.message ?: T("生成失败")) }
                            busy = false
                        }
                    },
                    Modifier.fillMaxWidth().height(48.dp), enabled = !busy, icon = NbIcons.Cloud,
                )
            }
        }
    }
    if (pickGroup) {
        ChoiceDialog(
            T("放到哪个分组"), listOf(0L to T("WARP（没有时新建）")) + own.filter { it.name != "WARP" }.map { it.id to it.displayName },
            groupId, { pickGroup = false },
        ) { pickGroup = false; groupId = it }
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
    /** a line under the first field (what leaving it empty means) */
    firstHint: String? = null,
    /** the second field takes several lines (a subscription's links, one a line), with a line under it */
    secondLines: Boolean = false,
    secondHint: String? = null,
    /** more, under the second field */
    extra: (@Composable () -> Unit)? = null,
    /** an optional third field (a subscription's node domain DNS), given to [onThird] before [onConfirm] */
    third: String? = null,
    initialThird: String = "",
    thirdPlaceholder: String = "",
    thirdHint: String = "",
    onThird: (String) -> Unit = {},
    /** an optional fourth field (a subscription's own User-Agent), given to [onFourth] before [onConfirm] */
    fourth: String? = null,
    initialFourth: String = "",
    fourthPlaceholder: String = "",
    fourthHint: String = "",
    onFourth: (String) -> Unit = {},
    onConfirm: (String, String) -> Unit,
) {
    var a by remember { mutableStateOf(initialFirst) }
    var b by remember { mutableStateOf(initialSecond) }
    var c3 by remember { mutableStateOf(initialThird) }
    var d4 by remember { mutableStateOf(initialFourth) }
    NbAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            // four fields and the keyboard do not fit a small screen: the fields scroll
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (note != null) Text(note, style = NbType.small, color = Nb.c.muted)
                NbField(a, { a = it }, label = { Text(first) }, singleLine = true, modifier = Modifier.fillMaxWidth(), supportingText = firstHint?.let { hint -> { Text(hint) } })
                if (second != null) {
                    NbField(
                        b, { b = it }, label = { Text(second) }, singleLine = !secondLines, maxLines = if (secondLines) 6 else 1, modifier = Modifier.fillMaxWidth(),
                        supportingText = secondHint?.let { hint -> { Text(hint) } },
                    )
                }
                extra?.invoke()
                if (third != null) {
                    dev.efah.nextbox.ui.NbLabeledField(third, c3, { c3 = it }, placeholder = thirdPlaceholder, hint = thirdHint, mono = true)
                }
                if (fourth != null) {
                    dev.efah.nextbox.ui.NbLabeledField(fourth, d4, { d4 = it }, placeholder = fourthPlaceholder, hint = fourthHint, mono = true)
                }
            }
        },
        confirmButton = {
            NbButton(confirm, {
                close {
                    if (third != null) onThird(c3.trim())
                    if (fourth != null) onFourth(d4.trim())
                    onConfirm(a.trim(), b.trim())
                }
            })
        },
        dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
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
        T("协议") to protocolName(p),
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

/** The colour of a favourite's star: amber on both themes. */
private val StarInk = androidx.compose.ui.graphics.Color(0xFFE0A21B)
