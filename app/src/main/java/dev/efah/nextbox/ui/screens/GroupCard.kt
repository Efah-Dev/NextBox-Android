package dev.efah.nextbox.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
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
                CardPage(p, byGroup[p.group?.id].orEmpty(), policies, usedPolicy, updating, onOpenList, onRefresh, onSort, onLongPress, onSortBy)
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
) {
    val c = Nb.c
    val g = p.group
    val busy = g != null && g.id in updating
    NbCard(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .combinedClickable(onClick = {}, onLongClick = { if (g != null && !g.default) onLongPress(g) }),
        padding = PaddingValues(0.dp),
    ) {
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // 1: the group
            Row(Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                val icon: ImageVector = when {
                    g == null -> NbIcons.Layers
                    g.isSubscription -> NbIcons.Rss
                    else -> NbIcons.Folder
                }
                Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp)).background(c.accentSoft), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = c.accentInk, modifier = Modifier.size(19.dp))
                }
                Column(
                    Modifier.weight(1f).padding(start = 10.dp).clip(RoundedCornerShape(10.dp))
                        // A14: a long press on the name opens the group's menu too
                        .combinedClickable(onClick = onOpenList, onLongClick = { if (g != null && !g.default) onLongPress(g) })
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            g?.displayName ?: T("分组代理"), style = NbType.bodyBold, color = c.text,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(NbIcons.ChevronDown, T("切换分组"), tint = c.accentInk, modifier = Modifier.padding(start = 3.dp).size(17.dp))
                    }
                    val sub = when {
                        g == null -> T("%d 个分组代理", policies.size)
                        busy -> T("节点正在更新，请等待……")
                        g.isSubscription -> T("%d 个节点", nodes.size) + " · " + fmtAgo(g.updatedAt)
                        else -> T("%d 个节点", nodes.size) + " · " + T("自建")
                    }
                    Text(sub, style = NbType.small, color = if (busy) c.accentInk else c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // the last update left nodes out: a mark that opens the reasons
                val left = g?.skipped
                if (left != null && left.count > 0 && !busy) {
                    Text(
                        T("%d 个未导入", left.count), style = NbType.small, color = SkippedInk, maxLines = 1,
                        modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(50)).background(SkippedInk.copy(alpha = 0.16f))
                            .clickable { dev.efah.nextbox.data.Repo.showSkipped(left) }.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                // latency and speed sorts show on their own tiles below, so the
                // chip is only for the other orders (name, region …)
                if (g != null && g.sortBy.isNotEmpty() && g.sortBy != "latency" && g.sortBy != "speed") {
                    dev.efah.nextbox.ui.SortChip(
                        g.sortDir, dev.efah.nextbox.ui.Sorting.keyLabel(g.sortBy),
                        dev.efah.nextbox.ui.Sorting.keyLabel(g.sortBy) + " · " + dev.efah.nextbox.ui.Sorting.dirLabel(g.sortDir),
                        { onSort(g) }, Modifier.padding(end = 6.dp),
                    )
                }
                if (g != null && g.isSubscription) {
                    Box(
                        Modifier.size(38.dp).clip(CircleShape).background(c.accentSoft).clickable(enabled = !busy) { onRefresh(g) },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (busy) {
                            val spin = rememberInfiniteTransition(label = "spin")
                            val angle by spin.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "angle")
                            Icon(NbIcons.Refresh, null, tint = c.accentInk, modifier = Modifier.size(18.dp).rotate(angle))
                        } else {
                            Icon(NbIcons.Refresh, T("更新订阅"), tint = c.accentInk, modifier = Modifier.size(18.dp))
                        }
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
                        Spacer(Modifier.height(6.dp))
                        // one centred line: the usage, then how old it is or when it ends
                        // (the last update brought no usage: these figures are older)
                        val stale = g.usageAt > 0 && g.updatedAt - g.usageAt > 3600
                        val after = if (stale) T("流量信息来自 %s", fmtAgo(g.usageAt)) else if (u.expire > 0) T("到期 %s", fmtDate(u.expire)) else ""
                        Text(
                            T("已用 %s / %s", fmtBytes(u.upload + u.download), fmtBytes(u.total)) + if (after.isEmpty()) "" else " · $after",
                            style = NbType.small, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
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
                    Stat(T("组数"), policies.size.toString(), c.text, Modifier.weight(1f))
                    Stat(T("可用"), members.distinctBy { it.id }.count { it.latency > 0 }.toString(), c.good, Modifier.weight(1f))
                    val best = members.filter { it.latency > 0 }.minOfOrNull { it.latency }
                    Stat(T("最快延迟"), best?.let { "$it ms" } ?: "—", latencyColor(best), Modifier.weight(1f))
                } else {
                    val best = nodes.filter { it.latency > 0 }.minOfOrNull { it.latency }
                    val fastest = nodes.filter { it.speed > 0 }.maxOfOrNull { it.speed }
                    Stat(T("可用"), if (nodes.any { it.latency != 0 }) nodes.count { it.latency > 0 }.toString() else "—", c.good, Modifier.weight(1f))
                    // tap to sort by it: latency low → high → high → low → normal, speed high first
                    val dirOf = { key: String -> if (g.sortBy == key) g.sortDir else "" }
                    Stat(T("最快延迟"), best?.let { "$it ms" } ?: "—", latencyColor(best), Modifier.weight(1f), dirOf("latency")) { onSortBy(g, "latency") }
                    Stat(T("最快下载"), fastest?.let { fmtSpeed(it) } ?: "—", c.text, Modifier.weight(1f), dirOf("speed")) { onSortBy(g, "speed") }
                }
            }
        }
        AnimatedVisibility(busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp), color = c.accent, trackColor = c.accentSoft)
        }
    }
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
            .then(if (on) Modifier.border(1.5.dp, c.accent.copy(alpha = 0.55f), RoundedCornerShape(12.dp)) else Modifier)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 6.dp),
    ) {
        // with a button at the end, the figure keeps the same room on both sides (still centred)
        Column(Modifier.fillMaxWidth().padding(horizontal = if (action != null) 30.dp else 0.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, color = if (value == "—") c.muted else color, fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, maxLines = 1)
            Text(label, style = NbType.small.copy(fontSize = 10.5.sp), color = c.muted, maxLines = 1)
        }
        androidx.compose.animation.AnimatedVisibility(
            on, Modifier.align(if (action != null) Alignment.TopStart else Alignment.TopEnd).padding(horizontal = 6.dp),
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
