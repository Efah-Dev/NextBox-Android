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
import dev.efah.nextbox.ui.FlagText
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
    NbCard(
        // a long press starts multi-select (多选); while picking, a tap ticks
        onClick = onUse,
        onLongClick = onLongPress,
        padding = PaddingValues(14.dp),
        color = if (picked) c.accentSoft else c.card,
        border = if (used && !picking) c.accent.copy(alpha = 0.6f) else c.cardBorder,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            dev.efah.nextbox.ui.SelectTick(picking, picked)
            if (!picking) {
                Box(
                    Modifier.size(18.dp).clip(CircleShape)
                        .border(if (used) 5.dp else 2.dp, if (used) c.accent else c.line, CircleShape),
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(p.name, style = NbType.bodyBold, color = if (used) c.accentInk else c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // a fixed member: where it takes effect (the home page shows the connection's)
                Text(
                    when {
                        pinned == 0L -> dev.efah.nextbox.ui.policyHow(p)
                        used -> T("已固定 · 测试照常进行")
                        p.rules > 0 -> T("已固定 · 只对走这个分组代理的规则生效")
                        else -> T("已固定 · 当前连接未使用这个分组代理")
                    },
                    style = NbType.small, color = if (pinned != 0L && (used || p.rules > 0)) c.accentInk else c.muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            when {
                p.nodes.isEmpty() -> Text(T("没有可用节点"), style = NbType.small, color = c.bad)
                pinned != 0L && !picking -> Text(
                    T("恢复自动"), style = NbType.small.copy(fontWeight = FontWeight.SemiBold), color = c.accentInk,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(c.accentSoft).clickable { onPick(0L) }.padding(horizontal = 8.dp, vertical = 4.dp),
                )
                used -> Text(T("正在使用"), style = NbType.small.copy(fontWeight = FontWeight.SemiBold), color = c.accentInk)
            }
            // A1: fold the card to one line of figures
            if (onToggle != null && p.nodes.isNotEmpty() && !picking) {
                val turn by androidx.compose.animation.core.animateFloatAsState(if (open) 180f else 0f, dev.efah.nextbox.ui.Motion.base(), label = "pfold")
                Box(
                    Modifier.padding(start = 4.dp).size(30.dp).clip(CircleShape).clickable(onClickLabel = if (open) T("收起") else T("展开"), onClick = onToggle),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.material3.Icon(NbIcons.ChevronDown, if (open) T("收起") else T("展开"), tint = c.muted, modifier = Modifier.size(18.dp).graphicsLayer { rotationZ = turn })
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
                    .background(if (on) c.accentSoft else c.card)
                    .border(1.dp, if (on) c.accent else c.line, RoundedCornerShape(50))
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
        val folded = onToggle != null && !open && !picking
        // folded: the member in use and the group's figures on one line
        androidx.compose.animation.AnimatedVisibility(folded && p.nodes.isNotEmpty(), enter = dev.efah.nextbox.ui.Motion.reveal(), exit = dev.efah.nextbox.ui.Motion.conceal()) {
            val lats = p.nodes.map { lat(it.id) }
            val best = lats.filter { it > 0 }.minOrNull()
            Column(Modifier.padding(start = 30.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                p.nodes.firstOrNull { it.id == current }?.let { n ->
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
        // unfolded: one member a row, the whole name, its protocol and transport,
        // the download speed and latency lined up on the right
        @Composable
        fun MemberRow(n: dev.efah.nextbox.data.PolicyNode, on: Boolean) {
            val (flag, name) = splitFlag(n.name)
            val prof = profileOf(n.id)
            val ms = lat(n.id)
            val speed = speedOf(n.id)
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                    .background(if (on) c.accentSoft else Color.Transparent)
                    .then(if (!picking) Modifier.clickable { onPick(n.id) } else Modifier)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val f = flag.ifEmpty { flagOf(n.region) }
                if (f.isNotEmpty()) {
                    FlagText(f, fontSize = 13.sp)
                    Spacer(Modifier.width(8.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(name, fontSize = 13.sp, color = c.text, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val transport = prof?.let { dev.efah.nextbox.ui.transportLabel(it.type, it.outbound) }.orEmpty()
                    Text(
                        listOf(dev.efah.nextbox.data.protocolName(n.type), transport).filter { it.isNotEmpty() }.joinToString(" · "),
                        fontSize = 10.5.sp, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (speed > 0) {
                    // the speed of an earlier test: faint while the node fails now
                    Text(
                        fmtSpeed(speed), fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1,
                        color = if (ms < 0) c.muted.copy(alpha = 0.45f) else c.muted,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                Box(Modifier.widthIn(min = 58.dp).padding(start = 8.dp), contentAlignment = Alignment.CenterEnd) {
                    LatencyText(ms, error = prof?.latencyError.orEmpty())
                }
            }
        }
        var showAll by remember(p.id) { mutableStateOf(false) }
        androidx.compose.animation.AnimatedVisibility(!folded && p.nodes.isNotEmpty(), enter = dev.efah.nextbox.ui.Motion.reveal(), exit = dev.efah.nextbox.ui.Motion.conceal()) {
          Column {
            Spacer(Modifier.height(8.dp))
            Column(Modifier.padding(start = 22.dp)) {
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
                        modifier = Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(8.dp)).clickable { showAll = !showAll }.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
            if (onSort != null && tests != null && !picking) {
                val best = p.nodes.map { lat(it.id) }.filter { it > 0 }.minOrNull()
                val fastest = p.nodes.map { speedOf(it.id) }.filter { it > 0 }.maxOrNull()
                val dirOf = { key: String -> if (sort.by == key) sort.dir else "" }
                Row(Modifier.fillMaxWidth().padding(start = 30.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Stat(
                        T("最快延迟"), best?.let { "$it ms" } ?: "—", latencyColor(best), Modifier.weight(1f), dirOf("latency"), onClick = { onSort("latency") },
                        action = NbIcons.Bolt, actionLabel = if (tests.latency) T("停止测延迟") else T("测这一组的延迟"),
                        actionBusy = tests.latency, actionEnabled = tests.idle, onAction = tests.onLatency,
                    )
                    Stat(
                        T("最快下载"), fastest?.let { fmtSpeed(it) } ?: "—", c.text, Modifier.weight(1f), dirOf("speed"), onClick = { onSort("speed") },
                        action = NbIcons.Download, actionLabel = if (tests.speed) T("停止测下载速度") else T("测这一组的下载速度"),
                        actionBusy = tests.speed, actionEnabled = tests.idle, onAction = tests.onSpeed,
                    )
                }
            }
          }
        }
    }
}
