package dev.efah.nextbox.ui.screens

import android.os.Debug
import android.os.Process
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.bg.Box as Core
import dev.efah.nextbox.bg.Status
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.fmtBytes
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** How often the page samples NextBox's own memory and CPU while it is shown. */
private const val SAMPLE_MS = 2000L

/** One minute of samples. */
private const val SAMPLES = 30

/**
 * NextBox's own memory and CPU (A4). On Android NextBox is one process: the
 * interface, the VPN and the sing-box core all run in it, so this process is
 * everything NextBox uses. Memory is what the system counts for it (PSS),
 * split into the core's part (Go, from its status stream) and the rest; CPU
 * is the share of one core over the last two seconds. Sampled only while
 * this page is shown.
 */
@Composable
fun SelfUsage(pad: PaddingValues) {
    val c = Nb.c
    val status by Core.status.collectAsState()
    val core by Core.core.collectAsState()
    val startedAt by Core.startedAt.collectAsState()
    var pss by remember { mutableStateOf(0L) }
    var cpu by remember { mutableStateOf(0f) }
    var cpuHistory by remember { mutableStateOf(listOf<Float>()) }
    var memHistory by remember { mutableStateOf(listOf<Float>()) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    val pageActive = dev.efah.nextbox.ui.LocalPageActive.current
    LaunchedEffect(pageActive) {
        if (!pageActive) return@LaunchedEffect
        var lastCpu = Process.getElapsedCpuTime()
        var lastAt = SystemClock.elapsedRealtime()
        while (true) {
            val mem = withContext(Dispatchers.Default) {
                Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }.totalPss.toLong() * 1024
            }
            val cpuNow = Process.getElapsedCpuTime()
            val at = SystemClock.elapsedRealtime()
            val share = if (at > lastAt) ((cpuNow - lastCpu).toFloat() / (at - lastAt) * 100f).coerceIn(0f, 800f) else 0f
            lastCpu = cpuNow
            lastAt = at
            pss = mem
            if (cpuHistory.isNotEmpty() || share > 0f) cpu = share
            cpuHistory = (cpuHistory + share).takeLast(SAMPLES)
            memHistory = (memHistory + mem.toFloat()).takeLast(SAMPLES)
            now = System.currentTimeMillis()
            delay(SAMPLE_MS)
        }
    }
    val running = status == Status.Started
    val coreMem = if (running) core.memory else 0L
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // memory and CPU: two halves of the same height (the line under each
        // number always takes two lines, so one card never ends up shorter)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Figure(T("内存"), if (pss > 0) fmtBytes(pss) else "—",
                if (running && coreMem > 0) T("内核 %s · 界面及其他 %s", fmtBytes(coreMem), fmtBytes((pss - coreMem).coerceAtLeast(0))) else T("未连接时只有界面"),
                Modifier.weight(1f))
            val avg = if (cpuHistory.isEmpty()) 0f else cpuHistory.average().toFloat()
            Figure(T("CPU"), if (cpuHistory.size < 2) "—" else pct(cpu), T("1 分钟平均 %s", pct(avg)), Modifier.weight(1f))
        }
        NbCard {
            Text(T("CPU · 最近 1 分钟"), style = NbType.small, color = c.muted)
            Line(cpuHistory, c.accent, Modifier.fillMaxWidth().height(56.dp).padding(top = 6.dp), floor = 5f)
            Text(T("内存 · 最近 1 分钟"), style = NbType.small, color = c.muted, modifier = Modifier.padding(top = 12.dp))
            Line(memHistory, c.accent2, Modifier.fillMaxWidth().height(56.dp).padding(top = 6.dp), floor = 0f)
        }
        NbCard(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            Row3(T("连接数"), if (running) core.connections.toString() else "—")
            HorizontalDivider(color = c.line, thickness = 0.5.dp)
            Row3(T("内核协程"), if (running) core.goroutines.toString() else "—")
            HorizontalDivider(color = c.line, thickness = 0.5.dp)
            Row3(T("已连接"), if (running && startedAt > 0) dev.efah.nextbox.ui.fmtDuration((now - startedAt) / 1000) else "—")
        }
        Text(
            T("NextBox 的界面、VPN 和 NextBox-core 内核在同一个进程里，这里就是它的全部占用。只在打开这一页时采样，不额外耗电。"),
            style = NbType.small, color = c.muted, modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

private fun pct(v: Float) = if (v < 10f) "%.1f%%".format(v) else "%.0f%%".format(v)

@Composable
private fun Figure(label: String, value: String, sub: String, modifier: Modifier) {
    val c = Nb.c
    NbCard(modifier, padding = PaddingValues(14.dp)) {
        Text(label, style = NbType.small, color = c.muted)
        Text(value, color = c.text, fontSize = 22.sp, fontWeight = FontWeight.Black, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
        Text(sub, style = NbType.small.copy(fontSize = 11.sp), color = c.muted, minLines = 2, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

@Composable
private fun Row3(label: String, value: String) {
    val c = Nb.c
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(label, style = NbType.body, color = c.text, modifier = Modifier.weight(1f))
        Text(value, style = NbType.bodyBold, color = c.text)
    }
}

/** A line over the samples, from the lowest to the highest (at least [floor] high). */
@Composable
private fun Line(values: List<Float>, color: Color, modifier: Modifier, floor: Float) {
    val c = Nb.c
    Canvas(modifier) {
        drawLine(c.line, Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), strokeWidth = 1f)
        if (values.size < 2) return@Canvas
        val lo = if (floor > 0f) 0f else values.min() * 0.9f
        val hi = maxOf(values.max(), lo + floor, lo + 1f)
        val step = size.width / (SAMPLES - 1)
        val start = size.width - step * (values.size - 1)
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = start + step * i
            val y = (size.height - 3f) - (v - lo) / (hi - lo) * (size.height - 6f)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}
