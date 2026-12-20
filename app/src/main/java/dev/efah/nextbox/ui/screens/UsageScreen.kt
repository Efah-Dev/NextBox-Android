package dev.efah.nextbox.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.bg.Box as Core
import dev.efah.nextbox.bg.Status
import dev.efah.nextbox.data.Prefs
import dev.efah.nextbox.data.protocolName
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.data.UsageReport
import dev.efah.nextbox.ui.BarIcon
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.EmptyHint
import dev.efah.nextbox.ui.flagged
import dev.efah.nextbox.ui.fmtBytes
import dev.efah.nextbox.ui.GlassScreen
import dev.efah.nextbox.ui.NbAlertDialog
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.SectionTitle
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import dev.efah.nextbox.ui.TopBar
import dev.efah.nextbox.ui.UsageBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun UsageScreen(inside: PaddingValues? = null) {
    val c = Nb.c
    val status by Core.status.collectAsState()
    val billingDay by Prefs.billingDay.collectAsState()
    var report by remember { mutableStateOf(UsageReport()) }
    var reload by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val pageActive = dev.efah.nextbox.ui.LocalPageActive.current
    LaunchedEffect(status, billingDay, reload, pageActive) {
        while (pageActive) {
            report = Repo.usage()
            delay(if (status == Status.Started) 5000 else 60000)
        }
    }
    // 3.0: shown inside 活动 (inside = that page's padding), where the page has its own bar;
    // clearing the figures is then a line at the end of the list
    val body: @Composable (PaddingValues) -> Unit = { pad ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "totals") {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TotalCard(T("今日"), report.today.total, report.today.up, report.today.down, Modifier.weight(1f))
                    val periodLabel = if (billingDay == 1) T("本月") else T("本期（%s 起）", report.periodFrom.drop(5))
                    TotalCard(periodLabel, report.period.total, report.period.up, report.period.down, Modifier.weight(1f))
                }
            }
            item(key = "chart") {
                NbCard {
                    Text(T("最近 30 天"), style = NbType.section, color = c.muted)
                    Spacer(Modifier.height(12.dp))
                    DayBars(report, Modifier.fillMaxWidth().height(120.dp))
                    Spacer(Modifier.height(6.dp))
                    Row {
                        Text(report.days.firstOrNull()?.date?.drop(5).orEmpty(), style = NbType.small, color = c.muted, modifier = Modifier.weight(1f))
                        Text(T("今天"), style = NbType.small, color = c.muted)
                    }
                }
            }
            item(key = "nodes-title") {
                SectionTitle(T("节点用量"), Modifier.padding(top = 4.dp))
            }
            if (report.nodes.isEmpty()) {
                item(key = "nodes-empty") { EmptyHint(T("还没有节点用量"), T("连接后，这里会显示每个节点用了多少流量")) }
            }
            val max = report.nodes.maxOfOrNull { it.total }?.coerceAtLeast(1) ?: 1
            items(report.nodes, key = { it.id }) { n ->
                NbCard(padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), modifier = Modifier.animateItem()) {
                    Row {
                        Column(Modifier.weight(1f)) {
                            Text(flagged(n.name, n.region), style = NbType.bodyBold, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text((if (n.group == T("默认分组")) T("默认分组") else n.group) + " · " + protocolName(n.type), style = NbType.small, color = c.muted, maxLines = 1)
                        }
                        Text(fmtBytes(n.total), style = NbType.bodyBold, color = c.text, modifier = Modifier.padding(start = 8.dp))
                    }
                    Spacer(Modifier.height(8.dp))
                    UsageBar(n.total.toFloat() / max)
                    Spacer(Modifier.height(6.dp))
                    Text(T("上传 %s · 下载 %s", fmtBytes(n.up), fmtBytes(n.down)), style = NbType.small, color = c.muted)
                }
            }
            item(key = "note") {
                Text(
                    T("统计的是经过 NextBox 的流量。节点用量只计算实际走代理的部分，直连的流量不算在节点上。"),
                    style = NbType.small, color = c.muted, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
            if (inside != null) {
                item(key = "reset") {
                    dev.efah.nextbox.ui.NbTextButton(T("清空用量统计"), { confirmReset = true }, color = c.bad)
                }
            }
        }
    }
    if (inside != null) {
        body(inside)
    } else {
        GlassScreen(gradient = true, header = {
            TopBar(T("用量")) {
                Box {
                    BarIcon(NbIcons.More, T("更多"), { menu = true })
                    dev.efah.nextbox.ui.NbMenu(menu, { menu = false }) {
                        dev.efah.nextbox.ui.NbMenuItem(T("清空用量统计"), NbIcons.Trash, { menu = false; confirmReset = true }, danger = true)
                    }
                }
            }
        }, content = body)
    }

    if (confirmReset) {
        NbAlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(T("清空用量统计")) },
            text = { Text(T("每日统计和所有节点的流量记录都会清零。")) },
            confirmButton = {
                NbButton(T("清空"), {
                    confirmReset = false
                    scope.launch { Repo.resetUsage(); reload++ }
                }, kind = BtnKind.Danger)
            },
            dismissButton = { NbButton(T("取消"), { confirmReset = false }, kind = BtnKind.Secondary) },
        )
    }
}

/**
 * 3.0, at the top of 活动: today's and this period's traffic and the last fourteen days,
 * in one card. A tap opens the whole of it (the 用量 part of that page).
 */
@Composable
fun UsageSummary(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val c = Nb.c
    val status by Core.status.collectAsState()
    val billingDay by Prefs.billingDay.collectAsState()
    var report by remember { mutableStateOf(UsageReport()) }
    val pageActive = dev.efah.nextbox.ui.LocalPageActive.current
    LaunchedEffect(status, billingDay, pageActive) {
        while (pageActive) {
            report = Repo.usage()
            kotlinx.coroutines.delay(5000)
        }
    }
    NbCard(modifier, onClick = onOpen, padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(T("今日"), style = NbType.small, color = c.muted, maxLines = 1)
                Text(fmtBytes(report.today.total), style = NbType.bodyBold.copy(fontSize = 17.sp), color = c.text, maxLines = 1)
            }
            Column(Modifier.weight(1f)) {
                Text(if (billingDay == 1) T("本月") else T("本期（%s 起）", report.periodFrom.drop(5)), style = NbType.small, color = c.muted, maxLines = 1)
                Text(fmtBytes(report.period.total), style = NbType.bodyBold.copy(fontSize = 17.sp), color = c.text, maxLines = 1)
            }
            DayBars(report.copy(days = report.days.takeLast(14)), Modifier.weight(1.3f).height(40.dp))
        }
    }
}

@Composable
private fun TotalCard(label: String, total: Long, up: Long, down: Long, modifier: Modifier) {
    val c = Nb.c
    NbCard(modifier, padding = PaddingValues(16.dp)) {
        Text(label, style = NbType.small, color = c.muted, maxLines = 1)
        Text(fmtBytes(total), style = NbType.big.copy(fontSize = 22.sp), color = c.text)
        Spacer(Modifier.height(4.dp))
        Text("↑ ${fmtBytes(up)}  ↓ ${fmtBytes(down)}", style = NbType.small, color = c.muted, maxLines = 1)
    }
}

/** One bar per day; today in the accent color. Bars grow in when shown. */
@Composable
private fun DayBars(report: UsageReport, modifier: Modifier) {
    val c = Nb.c
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, tween(700, easing = FastOutSlowInEasing)) }
    Canvas(modifier) {
        val days = report.days
        if (days.isEmpty()) return@Canvas
        val max = days.maxOf { it.total }.coerceAtLeast(1).toFloat()
        val gap = 4.dp.toPx()
        val w = (size.width - gap * (days.size - 1)) / days.size
        days.forEachIndexed { i, d ->
            val h = (d.total / max) * size.height * grow.value
            val x = i * (w + gap)
            val color = if (i == days.lastIndex) c.accent else c.accentSoft
            if (d.total > 0) {
                drawRoundRect(color, Offset(x, size.height - h.coerceAtLeast(3f)), Size(w, h.coerceAtLeast(3f)), CornerRadius(w / 3, w / 3))
            } else {
                drawRoundRect(c.line, Offset(x, size.height - 3f), Size(w, 3f), CornerRadius(1.5f, 1.5f))
            }
        }
    }
}
