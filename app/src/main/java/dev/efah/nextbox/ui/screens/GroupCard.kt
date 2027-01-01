package dev.efah.nextbox.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import dev.efah.nextbox.data.Group
import dev.efah.nextbox.data.PolicyView
import dev.efah.nextbox.data.Profile
import dev.efah.nextbox.ui.Motion
import dev.efah.nextbox.ui.NbPop
import dev.efah.nextbox.ui.NbReveal
import dev.efah.nextbox.ui.NbSwap
import dev.efah.nextbox.ui.rememberLast
import dev.efah.nextbox.ui.selColor
import dev.efah.nextbox.ui.spinning
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.UsageBar
import dev.efah.nextbox.ui.fmtAgo
import dev.efah.nextbox.ui.fmtBytes
import dev.efah.nextbox.ui.fmtDate
import dev.efah.nextbox.ui.fmtSpeed
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import kotlin.math.absoluteValue

/** A page of the group card: a group, or 分组代理 ([group] null). */
data class GroupPage(val group: Group?)

/** The pages repeat this many times, so a swipe past the last group comes round to the first. */
const val GROUP_LOOPS = 2000

/** The pager page that shows page [at] of [n], in the middle of the repeats. */
fun groupStartPage(n: Int, at: Int): Int = (GROUP_LOOPS / 2) * n.coerceAtLeast(1) + at.coerceIn(0, (n - 1).coerceAtLeast(0))

/**
 * The card at the top of the node list: the group shown and how to change
 * it — the name opens the group list ([onOpenList]); swiping goes to the
 * group before or after, round from the last to the first. The pager state
 * belongs to the page, which switches the group as soon as a swipe passes
 * half way and moves the node list along with the finger.
 *
 * Every card has the same three lines, so none is half empty: the group
 * (icon, name, node count, last update, update button); its usage, or a
 * line saying why there is none; and how its nodes are doing (how many
 * work, the fastest latency, the fastest download).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GroupCard(
    pager: PagerState,
    pages: List<GroupPage>,
    nodes: List<Profile>,
    policies: List<PolicyView>,
    usedPolicy: Long,
    updating: Set<Long>,
    onOpenList: () -> Unit,
    onRefresh: (Group) -> Unit,
    onSort: (Group) -> Unit,
    onLongPress: (Group) -> Unit,
    modifier: Modifier = Modifier,
    /** a tap on the fastest latency / fastest download tile: sort by it (A3) */
    onSortBy: (Group, String) -> Unit = { _, _ -> },
    /** 隐藏失效节点 in the menu of the sort button: switched */
    onHideDead: (Group) -> Unit = {},
) {
    val n = pages.size.coerceAtLeast(1)
    val byGroup = nodes.groupBy { it.groupId }
    Column(modifier) {
        HorizontalPager(
            state = pager,
            // A22: the pager reaches the screen edges (the list's side padding moves inside it),
            // so a card swiped aside is cut by the screen, not by a straight edge 16 dp in
            modifier = Modifier.bleed(16.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            pageSpacing = 10.dp,
            beyondViewportPageCount = 1,
            userScrollEnabled = pages.size > 1,
            flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = Motion.settle()),
            key = { it },
        ) { page ->
            val p = pages.getOrNull(Math.floorMod(page, n)) ?: return@HorizontalPager
            // the neighbours sit a little smaller and fainter, and grow as they come in
            Box(
                Modifier.graphicsLayer {
                    val off = ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)
                    val s = lerp(1f, 0.95f, off)
                    scaleX = s
                    scaleY = s
                    alpha = lerp(1f, 0.6f, off)
                },
            ) {
                CardPage(p, byGroup[p.group?.id].orEmpty(), policies, usedPolicy, updating, onOpenList, onRefresh, onSort, onLongPress, onSortBy, onHideDead)
            }
        }
        // where this group is among them (A2): a grey dot for every group, the
        // current one a long one; past 7 groups the window of dots moves along
        // and the dots at its ends shrink, as on iOS
        if (pages.size > 1) {
            PageDots(n, Math.floorMod(pager.currentPage, n), Modifier.fillMaxWidth().padding(top = 7.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CardPage(
    p: GroupPage,
    nodes: List<Profile>,
    policies: List<PolicyView>,
    usedPolicy: Long,
    updating: Set<Long>,
    onOpenList: () -> Unit,
    onRefresh: (Group) -> Unit,
    onSort: (Group) -> Unit,
    onLongPress: (Group) -> Unit,
    onSortBy: (Group, String) -> Unit,
    onHideDead: (Group) -> Unit,
) {
    val c = Nb.c
    val g = p.group
    val busy = g != null && g.id in updating
    NbCard(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .combinedClickable(onClick = {}, onLongClick = { if (g != null && !g.default) onLongPress(g) }),
        padding = PaddingValues(0.dp),
    ) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // 1: the group
            Row(Modifier.height(36.dp), verticalAlignment = Alignment.CenterVertically) {
                val icon: ImageVector = when {
                    g == null -> NbIcons.Layers
                    g.isSubscription -> NbIcons.Rss
                    else -> NbIcons.Folder
                }
                // 3.0: the whole title (tile, name, arrow, the line under it) opens the list of
                // groups; only the name's own column did, and a tap beside it did nothing
                Row(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(11.dp))
                        // A14: a long press on the name opens the group's menu too
                        .combinedClickable(onClickLabel = T("切换分组"), onClick = onOpenList, onLongClick = { if (g != null && !g.default) onLongPress(g) }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(c.accentSoft), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = c.accentInk, modifier = Modifier.size(18.dp))
                }
                Column(Modifier.weight(1f).padding(start = 10.dp, end = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            g?.displayName ?: T("分组代理"), style = NbType.bodyBold, color = c.text,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(NbIcons.ChevronDown, null, tint = c.accentInk, modifier = Modifier.padding(start = 3.dp).size(17.dp))
                    }
                    // 3.0.5: while this group's nodes are being tested, how far the test is
                    val testing by dev.efah.nextbox.data.Repo.testing.collectAsState()
                    val testTotal by dev.efah.nextbox.data.Repo.testTotal.collectAsState()
                    val sub = when {
                        g != null && testTotal > 1 && nodes.any { it.id in testing } -> T("测速中 %d/%d", testTotal - testing.size, testTotal)
                        g == null -> T("%d 个分组代理", policies.size)
                        g.isSubscription -> T("%d 个节点", nodes.size) + " · " + fmtAgo(g.updatedAt)
                        else -> T("%d 个节点", nodes.size) + " · " + T("自建")
                    }
                    // an update under way takes the line's place, and gives it back, with a fade
                    // (3.0.6) and so does the reason its last update failed, until one gets through
                    val failed = g?.updateError.orEmpty()
                    // (3.1.1) and that the last update read only part of it: the button beside it tries again
                    val part = g?.partial != null
                    NbSwap(if (busy) "busy" else if (failed.isEmpty() && part) "part" else failed) { what ->
                        Text(
                            when (what) { "busy" -> T("节点正在更新，请等待……"); "part" -> T("只读到一部分，原来的节点先留着"); "" -> sub; else -> T("更新失败：%s", what) },
                            style = NbType.small, color = when (what) { "busy" -> c.accentInk; "part" -> c.mid; "" -> c.muted; else -> c.bad }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                }
                // the last update left nodes out: a mark that opens the reasons
                val left = g?.skipped?.takeIf { it.count > 0 && !busy }
                val leftShown = rememberLast(left)
                NbPop(left != null) {
                    if (leftShown != null) Text(
                        T("%d 个未导入", leftShown.count), style = NbType.small, color = SkippedInk, maxLines = 1,
                        modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(50)).background(SkippedInk.copy(alpha = 0.16f))
                            .clickable { dev.efah.nextbox.data.Repo.showSkipped(leftShown) }.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                // latency and speed sorts show on their own tiles below, so the
                // chip is only for the other orders (name, region …)
                if (g != null) {
                    var sortMenu by remember { mutableStateOf(false) }
                    // filled while the order is one the tiles below do not show
                    val other = g.sortBy.isNotEmpty() && g.sortBy != "latency" && g.sortBy != "speed"
                    Box(Modifier.padding(end = 8.dp)) {
                        Box(
                            Modifier.size(34.dp).clip(CircleShape).background(selColor(other, c.accent, c.accentSoft))
                                .clickable(onClickLabel = T("排列方式")) { sortMenu = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(NbIcons.Sort, T("排列方式"), tint = selColor(other, Color.White, c.accentInk), modifier = Modifier.size(17.dp))
                        }
                        dev.efah.nextbox.ui.NbMenu(sortMenu, { sortMenu = false }, minWidth = 0.dp) {
                            for (key in listOf("latency", "speed", "name", "region", "type", "favorite", "")) {
                                val on = g.sortBy == key && (key.isEmpty() || g.sortDir.isNotEmpty())
                                Row(
                                    Modifier.width(132.dp).height(38.dp).clip(RoundedCornerShape(10.dp))
                                        .clickable { if (key.isNotEmpty() || g.sortBy.isNotEmpty()) onSortBy(g, key); if (key.isEmpty()) sortMenu = false }
                                        .padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        dev.efah.nextbox.ui.Sorting.keyLabel(key), fontSize = 13.sp, maxLines = 1,
                                        color = if (on) c.accentInk else c.text, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (on && key.isNotEmpty() && key != "favorite") Text(if (g.sortDir == "desc") "↓" else "↑", color = c.accentInk, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            // 3.0.5: what the list leaves out goes with how it is ordered
                            Box(Modifier.width(132.dp).padding(vertical = 4.dp).height(1.dp).background(c.line))
                            Row(
                                Modifier.width(132.dp).height(38.dp).clip(RoundedCornerShape(10.dp))
                                    .clickable { onHideDead(g); sortMenu = false }.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    T("隐藏失效节点"), fontSize = 13.sp, maxLines = 1,
                                    color = if (g.hideDead) c.accentInk else c.text, fontWeight = if (g.hideDead) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                )
                                if (g.hideDead) Icon(NbIcons.Check, null, tint = c.accentInk, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
                if (g != null && g.isSubscription) {
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(c.accentSoft).clickable(enabled = !busy) { onRefresh(g) },
                        contentAlignment = Alignment.Center,
                    ) {
                        // it turns while the update runs, and finishes its turn when that ends
                        Icon(NbIcons.Refresh, if (busy) null else T("更新订阅"), tint = c.accentInk, modifier = Modifier.size(18.dp).spinning(busy))
                    }
                }
            }
            // 2: usage, or why there is none (one height either way)
            Box(Modifier.fillMaxWidth().height(32.dp), contentAlignment = Alignment.Center) {
                val u = g?.usage
                when {
                    g == null -> CentreNote(policies.firstOrNull { it.id == usedPolicy }?.let { T("正在使用“%s”", it.name) } ?: T("未使用分组代理"))
                    u != null && u.total > 0 -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        UsageBar((u.upload + u.download).toFloat() / u.total, color = if (c.duo) c.accent2 else c.accent)
                        Spacer(Modifier.height(5.dp))
                        // one line: the usage, then how old it is or when it ends
                        // (the last update brought no usage: these figures are older)
                        val stale = g.usageAt > 0 && g.updatedAt - g.usageAt > 3600
                        val after = if (stale) T("流量信息来自 %s", fmtAgo(g.usageAt)) else if (u.expire > 0) T("到期 %s", fmtDate(u.expire)) else ""
                        Text(
                            T("已用 %s / %s", fmtBytes(u.upload + u.download), fmtBytes(u.total)) + if (after.isNotEmpty()) " · $after" else "",
                            style = NbType.small, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    g.isSubscription -> CentreNote(T("订阅没有提供流量信息"))
                    else -> CentreNote(T("点右下角「添加」新建或导入节点"))
                }
            }
            // 3: how the nodes are doing
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (g == null) {
                    val members = policies.flatMap { it.nodes }
                    Stat(T("组数"), policies.size.toString(), c.text, Modifier.weight(1f), inline = true)
                    Stat(T("可用"), members.distinctBy { it.id }.count { it.latency > 0 }.toString(), c.good, Modifier.weight(1f), inline = true)
                    val best = members.filter { it.latency > 0 }.minOfOrNull { it.latency }
                    Stat(T("延迟"), best?.let { "$it ms" } ?: "—", latencyColor(best), Modifier.weight(1.4f), inline = true)
                } else {
                    val best = nodes.filter { it.latency > 0 }.minOfOrNull { it.latency }
                    val fastest = nodes.filter { it.speed > 0 }.maxOfOrNull { it.speed }
                    Stat(T("可用"), if (nodes.any { it.latency != 0 }) nodes.count { it.latency > 0 }.toString() else "—", c.good, Modifier.weight(0.8f), inline = true)
                    // tap to sort by it: latency low → high → high → low → normal, speed high first
                    val dirOf = { key: String -> if (g.sortBy == key) g.sortDir else "" }
                    Stat(T("延迟"), best?.let { "$it ms" } ?: "—", latencyColor(best), Modifier.weight(tileWeight(dirOf("latency").isNotEmpty(), 1.45f, 1.2f)), dirOf("latency"), inline = true) { onSortBy(g, "latency") }
                    Stat(T("下载"), fastest?.let { fmtSpeed(it) } ?: "—", c.text, Modifier.weight(tileWeight(dirOf("speed").isNotEmpty(), 1.7f, 1.3f)), dirOf("speed"), inline = true) { onSortBy(g, "speed") }
                }
            }
        }
        NbReveal(busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp), color = c.accent, trackColor = c.accentSoft)
        }
    }
}

/** The share of the row a sort tile takes: more while it is the sort (the arrow needs room), reached over a moment. */
@Composable
private fun tileWeight(on: Boolean, wide: Float, normal: Float): Float {
    val w by androidx.compose.animation.core.animateFloatAsState(if (on) wide else normal, Motion.base(), label = "tilew")
    return w
}

@Composable
internal fun latencyColor(ms: Int?): Color {
    val c = Nb.c
    return when {
        ms == null -> c.muted
        ms < 150 -> c.good
        ms < 300 -> c.mid
        else -> c.slow
    }
}

@Composable
private fun CentreNote(text: String) {
    Text(text, style = NbType.small, color = Nb.c.muted, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
}

/**
 * A figure tile (the group card, a policy group card). Tapping it sorts by it
 * when [onClick] is given. [action] is a small test button at its end (a
 * policy group card: test this group); while [actionBusy] it stops the test,
 * and it is greyed out while [actionEnabled] is false.
 */
@Composable
internal fun Stat(
    label: String, value: String, color: Color, modifier: Modifier, sortDir: String? = null,
    action: ImageVector? = null, actionLabel: String = "", actionBusy: Boolean = false, actionEnabled: Boolean = true, onAction: (() -> Unit)? = null,
    /** 3.0, the group card: label and figure on one line */
    inline: Boolean = false,
    // last, so that a trailing lambda is the tap that sorts (with onAction
    // last, the group card's tiles had their sort taken for a test button)
    onClick: (() -> Unit)? = null,
) {
    val c = Nb.c
    // a tile that sorts (A3): outlined in the theme colour while it is the sort, with its direction
    val on = !sortDir.isNullOrEmpty()
    val bg by androidx.compose.animation.animateColorAsState(if (on) c.accentSoft else c.line.copy(alpha = if (c.dark) 0.5f else 0.7f), Motion.base(), label = "statbg")
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).background(bg)
            .border(1.5.dp, selColor(on, c.accent.copy(alpha = 0.55f), c.accent.copy(alpha = 0f)), RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = if (inline) 8.dp else 6.dp),
    ) {
        if (inline) {
            // the figure and its unit never wrap or shrink ("201 ms" lost its unit at the space);
            // when a tile is narrow it is the label that gives way. The arrow of the sort stands
            // in the row after the figure, not over it.
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    label, fontSize = 10.5.sp, lineHeight = 14.sp, color = c.muted, maxLines = 1, softWrap = false, overflow = TextOverflow.Clip,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(5.dp))
                Text(value, color = if (value == "—") c.muted else color, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                // the arrow keeps its direction while it goes
                val dir = rememberLast(sortDir?.takeIf { it.isNotEmpty() })
                NbPop(on) { Text(if (dir == "desc") " ↓" else " ↑", color = c.accentInk, fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
            }
        } else
        // with a button at the end, the figure keeps the same room on both sides (still centred)
        Column(Modifier.fillMaxWidth().padding(horizontal = if (action != null) 30.dp else 0.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = if (value == "—") c.muted else color, fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, maxLines = 1)
            Text(label, style = NbType.small.copy(fontSize = 10.5.sp), color = c.muted, maxLines = 1)
        }
        androidx.compose.animation.AnimatedVisibility(
            on && !inline, Modifier.align(if (action != null) Alignment.TopStart else Alignment.TopEnd).padding(horizontal = 6.dp),
            enter = Motion.popIn(), exit = Motion.popOut(),
        ) {
            Text(if (sortDir == "desc") "↓" else "↑", color = c.accentInk, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        if (action != null && onAction != null) {
            val enabled = actionEnabled || actionBusy
            Box(
                Modifier.align(Alignment.CenterEnd).padding(end = 4.dp).size(30.dp).clip(CircleShape)
                    .background(if (actionBusy) c.accentSoft else Color.Transparent)
                    .clickable(enabled = enabled, onClickLabel = actionLabel, onClick = onAction),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.animation.AnimatedContent(actionBusy, transitionSpec = { Motion.popIn() togetherWith Motion.popOut() }, label = "statact") { busy ->
                    Icon(
                        if (busy) NbIcons.Close else action, actionLabel,
                        tint = if (busy) c.accentInk else if (enabled) c.accentInk else c.muted.copy(alpha = 0.5f), modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

/**
 * 3.0, the card of 全部节点: the nodes of every group together. The same rows as a group's
 * card, without a usage (each subscription has its own) and without pages.
 */
@Composable
fun AllNodesCard(
    nodes: List<Profile>, groups: Int, sort: Pair<String, String>,
    onOpenList: () -> Unit, onSortBy: (String) -> Unit, modifier: Modifier = Modifier,
) {
    val c = Nb.c
    NbCard(modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)), padding = PaddingValues(0.dp)) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.height(36.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(11.dp)).clickable(onClickLabel = T("切换分组"), onClick = onOpenList),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(c.accentSoft), contentAlignment = Alignment.Center) {
                        Icon(NbIcons.Globe, null, tint = c.accentInk, modifier = Modifier.size(18.dp))
                    }
                    Column(Modifier.weight(1f).padding(start = 10.dp, end = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(T("全部节点"), style = NbType.bodyBold, color = c.text, maxLines = 1)
                            Icon(NbIcons.ChevronDown, null, tint = c.accentInk, modifier = Modifier.padding(start = 3.dp).size(17.dp))
                        }
                        Text(T("%d 个订阅和分组 · %d 个节点", groups, nodes.size), style = NbType.small, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                var sortMenu by remember { mutableStateOf(false) }
                val other = sort.first.isNotEmpty() && sort.first != "latency" && sort.first != "speed"
                Box {
                    Box(
                        Modifier.size(34.dp).clip(CircleShape).background(selColor(other, c.accent, c.accentSoft))
                            .clickable(onClickLabel = T("排列方式")) { sortMenu = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(NbIcons.Sort, T("排列方式"), tint = selColor(other, Color.White, c.accentInk), modifier = Modifier.size(17.dp))
                    }
                    dev.efah.nextbox.ui.NbMenu(sortMenu, { sortMenu = false }, minWidth = 0.dp) {
                        for (key in listOf("latency", "speed", "name", "region", "type", "favorite", "")) {
                            val on = sort.first == key && (key.isEmpty() || sort.second.isNotEmpty())
                            Row(
                                Modifier.width(132.dp).height(38.dp).clip(RoundedCornerShape(10.dp))
                                    .clickable { onSortBy(key); if (key.isEmpty()) sortMenu = false }
                                    .padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    if (key.isEmpty()) T("按订阅") else dev.efah.nextbox.ui.Sorting.keyLabel(key), fontSize = 13.sp, maxLines = 1,
                                    color = if (on) c.accentInk else c.text, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                )
                                if (on && key.isNotEmpty() && key != "favorite") Text(if (sort.second == "desc") "↓" else "↑", color = c.accentInk, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val best = nodes.filter { it.latency > 0 }.minOfOrNull { it.latency }
                val fastest = nodes.filter { it.speed > 0 }.maxOfOrNull { it.speed }
                val dirOf = { key: String -> if (sort.first == key) sort.second else "" }
                Stat(T("可用"), if (nodes.any { it.latency != 0 }) nodes.count { it.latency > 0 }.toString() else "—", c.good, Modifier.weight(0.8f), inline = true)
                Stat(T("延迟"), best?.let { "$it ms" } ?: "—", latencyColor(best), Modifier.weight(tileWeight(dirOf("latency").isNotEmpty(), 1.45f, 1.2f)), dirOf("latency"), inline = true) { onSortBy("latency") }
                Stat(T("下载"), fastest?.let { fmtSpeed(it) } ?: "—", c.text, Modifier.weight(tileWeight(dirOf("speed").isNotEmpty(), 1.7f, 1.3f)), dirOf("speed"), inline = true) { onSortBy("speed") }
            }
        }
    }
}

/** The page dots under the group card. */
@Composable
private fun PageDots(n: Int, at: Int, modifier: Modifier) {
    val c = Nb.c
    val max = 7
    val first = if (n <= max) 0 else (at - max / 2).coerceIn(0, n - max)
    Row(modifier, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        for (i in first until minOf(n, first + max)) {
            val on = i == at
            // the end dots of a window that goes on are smaller
            val edge = n > max && ((i == first && first > 0) || (i == first + max - 1 && first + max < n))
            val w by androidx.compose.animation.core.animateDpAsState(if (on) 14.dp else if (edge) 3.dp else 5.dp, Motion.base(), label = "dotw")
            val color by androidx.compose.animation.animateColorAsState(if (on) c.accent else c.muted.copy(alpha = 0.38f), Motion.base(), label = "dotc")
            Box(Modifier.padding(horizontal = 2.dp).size(width = w, height = if (edge) 3.dp else 5.dp).clip(RoundedCornerShape(3.dp)).background(color))
        }
    }
}


/** Widens an element by [by] on each side, past its parent's padding (it still takes the parent's width in the layout). */
private fun Modifier.bleed(by: androidx.compose.ui.unit.Dp): Modifier = layout { m, c ->
    val extra = by.roundToPx() * 2
    val w = c.maxWidth + extra
    val p = m.measure(c.copy(minWidth = w, maxWidth = w))
    layout(c.maxWidth, p.height) { p.place(-extra / 2, 0) }
}
