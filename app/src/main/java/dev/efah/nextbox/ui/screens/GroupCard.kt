package dev.efah.nextbox.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
) {
    val n = pages.size.coerceAtLeast(1)
    val byGroup = nodes.groupBy { it.groupId }
    Column(modifier) {
        HorizontalPager(
            state = pager,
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
                CardPage(p, byGroup[p.group?.id].orEmpty(), policies, usedPolicy, updating, onOpenList, onRefresh, onSort, onLongPress)
            }
        }
        // where this group is among them
        if (pages.size > 1) {
            Row(Modifier.fillMaxWidth().padding(top = 7.dp), horizontalArrangement = Arrangement.Center) {
                val at = Math.floorMod(pager.currentPage, n)
                repeat(n.coerceAtMost(9)) { i ->
                    val on = i == at.coerceAtMost(8)
                    Box(
                        Modifier.padding(horizontal = 2.dp).size(width = if (on) 14.dp else 5.dp, height = 5.dp)
                            .clip(RoundedCornerShape(3.dp)).background(if (on) Nb.c.accent else Nb.c.line),
                    )
                }
            }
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
                    Modifier.weight(1f).padding(start = 10.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onOpenList)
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
                if (g != null && g.sortBy.isNotEmpty()) {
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
                    Stat(T("最快"), best?.let { "$it ms" } ?: "—", latencyColor(best), Modifier.weight(1f))
                } else {
                    val best = nodes.filter { it.latency > 0 }.minOfOrNull { it.latency }
                    val fastest = nodes.filter { it.speed > 0 }.maxOfOrNull { it.speed }
                    Stat(T("可用"), if (nodes.any { it.latency != 0 }) nodes.count { it.latency > 0 }.toString() else "—", c.good, Modifier.weight(1f))
                    Stat(T("最快"), best?.let { "$it ms" } ?: "—", latencyColor(best), Modifier.weight(1f))
                    Stat(T("最快下载"), fastest?.let { fmtSpeed(it) } ?: "—", c.text, Modifier.weight(1f))
                }
            }
        }
        AnimatedVisibility(busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp), color = c.accent, trackColor = c.accentSoft)
        }
    }
}

@Composable
private fun latencyColor(ms: Int?): Color {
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

@Composable
private fun Stat(label: String, value: String, color: Color, modifier: Modifier) {
    val c = Nb.c
    Column(
        modifier.clip(RoundedCornerShape(12.dp)).background(c.line.copy(alpha = if (c.dark) 0.5f else 0.7f)).padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, color = if (value == "—") c.muted else color, fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, maxLines = 1)
        Text(label, style = NbType.small.copy(fontSize = 10.5.sp), color = c.muted, maxLines = 1)
    }
}

