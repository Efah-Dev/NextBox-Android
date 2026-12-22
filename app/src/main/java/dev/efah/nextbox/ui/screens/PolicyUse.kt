package dev.efah.nextbox.ui.screens

// 分组代理 on the node page: connect through a policy group instead of one
// node (as in NextBox for Windows). An automatic group switches to its
// fastest member by itself; in a manual group a member is picked here.
// Picking a node in any group goes back to that node. Each card tests and
// sorts its own members (latency, download speed); sorting only changes
// what is shown, not the group.

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.data.PolicyView
import androidx.compose.animation.animateContentSize
import dev.efah.nextbox.ui.animColor
import dev.efah.nextbox.ui.fadeInOnChange
import dev.efah.nextbox.ui.FlagText
import dev.efah.nextbox.ui.Motion
import dev.efah.nextbox.ui.NbSwap
import dev.efah.nextbox.ui.selColor
import dev.efah.nextbox.ui.selWidth
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.Sorting
import dev.efah.nextbox.ui.fmtSpeed
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.text.font.FontFamily
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.flagOf
import dev.efah.nextbox.ui.splitFlag
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType

/** How a policy group card sorts its members: by "latency" or "speed", in dir ("" = the group's order). */
data class MemberSort(val by: String = "", val dir: String = "")

/** A policy group card's own tests: what runs, and how to start or stop one. */
class MemberTests(
    val latency: Boolean, // a latency test of this card runs
    val speed: Boolean, // a speed test of this card runs
    val idle: Boolean, // no test runs anywhere
    val onLatency: () -> Unit,
    val onSpeed: () -> Unit,
)

/**
 * One policy group: tap the card to connect through it (again to go back to
 * the node); in a manual group, tap a member to use it. [now] is the member
 * in use while connected through this group (0 otherwise). [latencyOf] and
 * [speedOf] give a member's latest results (from the node list, live while
 * tested); the two tiles sort by them ([onSort]) and test this group ([tests]).
 */
@OptIn(ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PolicyUseCard(
    p: PolicyView, used: Boolean, now: Long, onUse: () -> Unit, onPick: (Long) -> Unit,
    picking: Boolean = false, picked: Boolean = false, onLongPress: (() -> Unit)? = null,
    latencyOf: (Long) -> Int = { 0 }, speedOf: (Long) -> Long = { 0L },
    sort: MemberSort = MemberSort(), onSort: ((String) -> Unit)? = null, tests: MemberTests? = null,
    open: Boolean = true, onToggle: (() -> Unit)? = null,
    /** A member's node (its transport, its last error), from the node list. */
    profileOf: (Long) -> dev.efah.nextbox.data.Profile? = { null },
) {
    val c = Nb.c
    // a member's latency: live from the node list, else the one the group reported
    val lat = { id: Long -> latencyOf(id).takeIf { it != 0 } ?: p.nodes.firstOrNull { it.id == id }?.latency ?: 0 }
    // a member the user fixed in an automatic group (2.5.0)
    val pinned = p.pinned.takeIf { id -> p.mode != "select" && id != 0L && p.nodes.any { it.id == id } } ?: 0L
    val current = when {
        // the member the core runs, as the home page and the notification show it
        used && now != 0L -> now
        pinned != 0L -> pinned
        p.mode == "select" -> p.selected.takeIf { id -> p.nodes.any { it.id == id } } ?: p.nodes.firstOrNull()?.id ?: 0L
        // 下载最快: the member the last download test picked
        p.mode == "speed" || p.mode == "fallback" -> p.selected.takeIf { id -> p.nodes.any { it.id == id } } ?: 0L
        else -> 0L
    }
    // 3.0: the card's rows reach its edges (the members and the two figures were set in twice
    // under the circle, which left a band of the card empty); each part pads itself
    val nowNode = p.nodes.firstOrNull { it.id == current }
    val folded = onToggle != null && !open && !picking
    NbCard(
        // a long press starts multi-select (多选); while picking, a tap ticks
        onClick = onUse,
        onLongClick = onLongPress,
        padding = PaddingValues(0.dp),
        // the card's tint, line and mark follow the pick and the use over a moment
        color = animColor(if (picked) c.accentSoft else dev.efah.nextbox.ui.cardSurface()),
        border = animColor(if (used && !picking) c.accent.copy(alpha = 0.6f) else c.cardBorder),
    ) {
        Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            dev.efah.nextbox.ui.SelectTick(picking, picked)
            // the round mark gives way to the tick while picking
            androidx.compose.animation.AnimatedVisibility(!picking, enter = Motion.revealAcross(), exit = Motion.concealAcross()) {
                Row {
                    Box(
                        Modifier.size(22.dp).clip(CircleShape)
                            .border(selWidth(used, 6.dp, 2.dp), selColor(used, c.accent, c.line), CircleShape),
                    )
                    Spacer(Modifier.width(12.dp))
                }
            }
            Column(Modifier.weight(1f)) {
                Text(p.name, style = NbType.bodyBold.copy(fontSize = 16.sp), color = selColor(used, c.accentInk, c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
                // how it chooses (or that a member is fixed), and the node it goes through now
                Text(
                    listOfNotNull(
                        if (pinned != 0L) T("已固定") else dev.efah.nextbox.ui.policyHow(p),
                        nowNode?.let { n -> T("现在走 %s", splitFlag(n.name).second) + (lat(n.id).takeIf { it > 0 }?.let { " · $it ms" } ?: "") },
                    ).joinToString(" · "),
                    style = NbType.small, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            // what the card says at its end: one fades into the other
            NbSwap(
                when {
                    p.nodes.isEmpty() -> "empty"
                    pinned != 0L && !picking -> "pinned"
                    used -> "used"
                    else -> ""
                },
                contentAlignment = Alignment.CenterEnd,
            ) { badge ->
                when (badge) {
                    "empty" -> Text(T("没有可用节点"), style = NbType.small, color = c.bad, modifier = Modifier.padding(end = 6.dp))
                    "pinned" -> Text(
                        T("恢复自动"), style = NbType.small.copy(fontWeight = FontWeight.Bold), color = c.accentInk,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(c.accentSoft).clickable { onPick(0L) }.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                    "used" -> Text(T("正在使用"), style = NbType.small.copy(fontWeight = FontWeight.SemiBold), color = c.accentInk, modifier = Modifier.padding(end = if (onToggle == null) 6.dp else 0.dp))
                }
            }
            // A1: fold the card to one line of figures
            if (onToggle != null && p.nodes.isNotEmpty() && !picking) {
                val turn by androidx.compose.animation.core.animateFloatAsState(if (open) 180f else 0f, dev.efah.nextbox.ui.Motion.base(), label = "pfold")
                Box(
                    Modifier.size(width = 40.dp, height = 44.dp).clip(CircleShape).clickable(onClickLabel = if (open) T("收起") else T("展开"), onClick = onToggle),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.material3.Icon(NbIcons.ChevronDown, if (open) T("收起") else T("展开"), tint = c.muted, modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = turn })
                }
            }
        }
        @Composable
        fun Member(n: dev.efah.nextbox.data.PolicyNode, on: Boolean) {
            val (flag, name) = splitFlag(n.name)
            Row(
                Modifier
                    .widthIn(max = 200.dp)
                    .clip(RoundedCornerShape(50))
                    .background(selColor(on, c.accentSoft, c.card))
                    .border(1.dp, selColor(on, c.accent, c.line), RoundedCornerShape(50))
                    .then(if (!picking) Modifier.clickable { onPick(n.id) } else Modifier)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val f = flag.ifEmpty { flagOf(n.region) }
                if (f.isNotEmpty()) {
                    FlagText(f, fontSize = 12.sp)
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    name, fontSize = 12.sp, color = if (on) c.text else c.muted,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                val speed = speedOf(n.id)
                if (speed > 0) {
                    Spacer(Modifier.width(6.dp))
                    Text(fmtSpeed(speed), fontSize = 10.5.sp, color = c.muted, fontFamily = FontFamily.Monospace, maxLines = 1)
                }
                val ms = lat(n.id)
                if (ms != 0) {
                    Spacer(Modifier.width(6.dp))
                    LatencyText(ms)
                }
            }
        }
        // folded: the member in use and the group's figures on one line
        androidx.compose.animation.AnimatedVisibility(folded && p.nodes.isNotEmpty(), enter = dev.efah.nextbox.ui.Motion.reveal(), exit = dev.efah.nextbox.ui.Motion.conceal()) {
            val lats = p.nodes.map { lat(it.id) }
            val best = lats.filter { it > 0 }.minOrNull()
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                nowNode?.let { n ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(T("正在用"), style = NbType.small, color = c.muted)
                        Spacer(Modifier.width(6.dp))
                        Member(n, true)
                    }
                }
                if (p.mode != "select" && p.schedule == "daily") {
                    Text(T("下次测试 %s", dev.efah.nextbox.ui.nextDailyTest(p.times)), style = NbType.small, color = c.muted)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(T("%d 个节点", p.nodes.size), style = NbType.small, color = c.text, fontWeight = FontWeight.SemiBold)
                    if (lats.any { it != 0 }) {
                        Text(" · " + T("可用"), style = NbType.small, color = c.muted)
                        Text(" " + lats.count { it > 0 }, style = NbType.small, color = c.good, fontWeight = FontWeight.SemiBold)
                        Text(" · " + T("最快"), style = NbType.small, color = c.muted)
                        Text(" " + (best?.let { "$it ms" } ?: "—"), style = NbType.small, color = latencyColor(best), fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
        // unfolded: one member a row across the whole card — the name, its protocol and
        // transport, the download speed and the latency lined up on the right
        @Composable
        fun MemberRow(n: dev.efah.nextbox.data.PolicyNode, on: Boolean) {
            val (flag, name) = splitFlag(n.name)
            val prof = profileOf(n.id)
            val ms = lat(n.id)
            val speed = speedOf(n.id)
            Column(Modifier.fillMaxWidth().background(selColor(on, c.accentSoft, c.accentSoft.copy(alpha = 0f)))) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
                Row(
                    Modifier.fillMaxWidth().height(56.dp)
                        .then(if (!picking) Modifier.clickable { onPick(n.id) } else Modifier)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val f = flag.ifEmpty { flagOf(n.region) }
                    Box(Modifier.width(28.dp), contentAlignment = Alignment.CenterStart) { if (f.isNotEmpty()) FlagText(f, fontSize = 14.sp) }
                    Column(Modifier.weight(1f)) {
                        Text(
                            name, fontSize = 14.sp, lineHeight = 19.sp, color = selColor(on, c.accentInk, c.text),
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        val transport = prof?.let { dev.efah.nextbox.ui.transportLabel(it.type, it.outbound) }.orEmpty()
                        Text(
                            listOf(dev.efah.nextbox.data.protocolName(n.type), transport).filter { it.isNotEmpty() }.joinToString(" · "),
                            fontSize = 12.sp, lineHeight = 16.sp, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // the speed of an earlier test: faint while the node fails now
                    Text(
                        if (speed > 0) fmtSpeed(speed) else "", fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, softWrap = false,
                        color = if (ms < 0) c.muted.copy(alpha = 0.45f) else c.muted,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                    Box(Modifier.widthIn(min = 58.dp).padding(start = 8.dp), contentAlignment = Alignment.CenterEnd) {
                        LatencyText(ms, error = prof?.latencyError.orEmpty())
                    }
                }
            }
        }
        // one of the two figures under the members: the button at its start tests this line
        // (or stops the test), the rest sorts the members by the figure
        @Composable
        fun Figure(
            modifier: Modifier, icon: androidx.compose.ui.graphics.vector.ImageVector, value: String, color: Color, label: String, dir: String,
            actionLabel: String, busy: Boolean, enabled: Boolean, onAction: () -> Unit, onSort: () -> Unit,
        ) {
            val on = dir.isNotEmpty()
            Row(
                modifier.height(48.dp).clip(RoundedCornerShape(14.dp)).background(selColor(on, c.accentSoft, c.line.copy(alpha = if (c.dark) 0.5f else 0.7f)))
                    .border(1.5.dp, selColor(on, c.accent.copy(alpha = 0.55f), c.accent.copy(alpha = 0f)), RoundedCornerShape(14.dp))
                    .clickable(onClick = onSort).padding(start = 4.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
            ) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).clickable(enabled = enabled || busy, onClickLabel = actionLabel, onClick = onAction),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.material3.Icon(
                        if (busy) NbIcons.Close else icon, actionLabel,
                        tint = selColor(enabled || busy, c.accentInk, c.muted.copy(alpha = 0.5f)), modifier = Modifier.size(18.dp).fadeInOnChange(busy),
                    )
                }
                Column(Modifier.padding(start = 2.dp)) {
                    Text(
                        value + if (on) (if (dir == "desc") " ↓" else " ↑") else "", color = if (value == "—") c.muted else color,
                        fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                    )
                    Text(label, fontSize = 11.sp, lineHeight = 14.sp, color = c.muted, maxLines = 1, softWrap = false)
                }
            }
        }
        var showAll by remember(p.id) { mutableStateOf(false) }
        androidx.compose.animation.AnimatedVisibility(!folded && p.nodes.isNotEmpty(), enter = dev.efah.nextbox.ui.Motion.reveal(), exit = dev.efah.nextbox.ui.Motion.conceal()) {
          // 显示全部 / 收起: the card grows and shrinks to its rows
          Column(Modifier.animateContentSize(Motion.settle())) {
            val members = when (sort.by) {
                "latency" -> Sorting.byLatency(p.nodes, sort.dir) { lat(it.id) }
                "speed" -> Sorting.bySpeed(p.nodes, sort.dir) { speedOf(it.id) }
                else -> p.nodes
            }
            // the first 8, with the member in use among them always
            val shown = if (showAll || members.size <= 8) members else {
                val first = members.take(8)
                if (first.any { it.id == current }) first else (members.filter { it.id == current } + first.take(7))
            }
            shown.forEach { n -> MemberRow(n, n.id == current) }
            if (members.size > 8) {
                Text(
                    if (showAll) T("收起") else T("显示全部 %d 个", members.size),
                    fontSize = 12.sp, color = c.accentInk, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(8.dp)).clickable { showAll = !showAll }.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(c.line))
            if (onSort != null && tests != null && !picking) {
                val best = p.nodes.map { lat(it.id) }.filter { it > 0 }.minOrNull()
                val fastest = p.nodes.map { speedOf(it.id) }.filter { it > 0 }.maxOrNull()
                val dirOf = { key: String -> if (sort.by == key) sort.dir else "" }
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Figure(
                        Modifier.weight(1f), NbIcons.Bolt, best?.let { "$it ms" } ?: "—", latencyColor(best), T("最快延迟"), dirOf("latency"),
                        if (tests.latency) T("停止测延迟") else T("测这一组的延迟"), tests.latency, tests.idle, tests.onLatency,
                    ) { onSort("latency") }
                    Figure(
                        Modifier.weight(1f), NbIcons.Download, fastest?.let { fmtSpeed(it) } ?: "—", c.text, T("最快下载"), dirOf("speed"),
                        if (tests.speed) T("停止测下载速度") else T("测这一组的下载速度"), tests.speed, tests.idle, tests.onSpeed,
                    ) { onSort("speed") }
                }
            } else {
                Spacer(Modifier.height(6.dp))
            }
          }
        }
    }
}
