package dev.efah.nextbox.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.bg.StallWatch
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.data.StallBrief
import dev.efah.nextbox.data.StallRecord
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.EmptyHint
import dev.efah.nextbox.ui.LocalPageActive
import dev.efah.nextbox.ui.LocalToast
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.Toaster
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// The stall monitor on the screens (bg/StallWatch.kt): the card of the home page, the page of one
// record, and the page of the settings with the switches and the records kept.

/** The page key of the record [id] (SettingsPageScreen). */
fun stallPage(id: String) = "stall/$id"

/**
 * A stall's verdict (stall.Ours, stall.Reportable): the program may be at fault; the record is worth
 * sending to us, unless it says itself that it is not ([noReport]: the cause could not be looked for).
 */
private fun stallOurs(verdict: String) = verdict == "core" || verdict == "stuck"
private fun stallReportable(verdict: String, noReport: Boolean) = !noReport && (stallOurs(verdict) || verdict == "tun" || verdict == "unknown")

@Composable
private fun stallTone(verdict: String): Color {
    val c = Nb.c
    return when (verdict) {
        "node", "slow", "conn" -> c.mid
        "core", "stuck" -> c.bad
        "dns", "tun" -> c.accentInk
        else -> c.muted
    }
}

@Composable
private fun StallPill(label: String, verdict: String) {
    if (label.isEmpty()) return
    val tone = stallTone(verdict)
    Text(
        label, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, color = tone, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(tone.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

private fun clock(unix: Long, form: String = "HH:mm:ss") = SimpleDateFormat(form, Locale.getDefault()).format(Date(unix * 1000))

/** "今天 21:14", "昨天 09:02", "12 月 18 日 23:40". */
private fun stallDay(unix: Long): String {
    val then = Calendar.getInstance().apply { timeInMillis = unix * 1000 }
    val today = Calendar.getInstance()
    fun day(c: Calendar) = c.get(Calendar.YEAR) * 400 + c.get(Calendar.DAY_OF_YEAR)
    return when (day(today) - day(then)) {
        0 -> T("今天 ") + clock(unix, "HH:mm")
        1 -> T("昨天 ") + clock(unix, "HH:mm")
        else -> clock(unix, if (Locale.getDefault().language == "zh") "M 月 d 日 HH:mm" else "MMM d HH:mm")
    }
}

private fun span(seconds: Long): String =
    if (seconds < 60) T("%d 秒", seconds) else T("%d 分 %02d 秒", seconds / 60, seconds % 60)

/** The report into the clipboard, and the page where problems are told. */
private suspend fun stallFeedback(ctx: Context, id: String, keepHosts: Boolean, toast: Toaster) {
    val r = withContext(Dispatchers.IO) { StallWatch.report(id, keepHosts) }
    if (r == null) {
        toast.error(T("读取记录失败"))
        return
    }
    copyToClipboard(r.body)
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    toast.ok(T("报告已复制，粘贴到打开的页面里就可以"))
}

/**
 * The home page's card: a stall going on, with two ways out; then, in the same place, the stall
 * that just ended, how long it was and whose fault. Nothing shows while all is well.
 */
@Composable
fun StallHomeCard(onOpen: (String) -> Unit, onNodes: () -> Unit) {
    val c = Nb.c
    LaunchedEffect(Unit) { StallWatch.start() }
    val st by StallWatch.state.collectAsState()
    val now = st.now
    val last = if (now == null) st.last else null
    val it: StallBrief = now ?: last ?: return
    val ours = stallOurs(it.verdict)
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    val ctx = LocalContext.current
    // how long it lasts, counted while the page is looked at
    val active = LocalPageActive.current
    var at by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(now?.id, active) {
        while (now != null && active) {
            at = System.currentTimeMillis()
            delay(1000)
        }
    }
    NbCard(
        Modifier.fillMaxWidth(), padding = PaddingValues(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        border = if (now != null) c.mid.copy(alpha = 0.55f) else c.cardBorder,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(NbIcons.Activity, null, tint = if (now != null) c.mid else stallTone(it.verdict), modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f).padding(start = 10.dp, end = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (now != null) T("连接好像断了 · 已经 %s", span(((at / 1000) - now.start).coerceAtLeast(0))) else T("刚才断流了 %s", it.dur),
                        style = NbType.bodyBold, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    StallPill(it.label, it.verdict)
                }
                Text(
                    it.text.ifEmpty { T("正在检查原因…") }, style = NbType.small.copy(fontSize = 13.sp, lineHeight = 18.sp), color = c.muted,
                    maxLines = 3, overflow = TextOverflow.Ellipsis,
                )
            }
            if (last != null) {
                Box(Modifier.size(32.dp).clip(CircleShape).clickable { StallWatch.dismiss() }, contentAlignment = Alignment.Center) {
                    Icon(NbIcons.Close, T("关闭"), tint = c.muted, modifier = Modifier.size(16.dp))
                }
            }
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (now != null) {
                NbButton(T("换一个节点"), onNodes, Modifier.weight(1f), BtnKind.Secondary, icon = NbIcons.Swap)
                NbButton(T("重新连接"), { scope.launch { StallWatch.reconnect() } }, Modifier.weight(1f), BtnKind.Secondary, icon = NbIcons.Refresh)
            } else {
                NbButton(T("查看"), { onOpen(stallPage(it.id)) }, Modifier.weight(1f), BtnKind.Secondary)
                // (what the node or the network did is not for us: no button asks for it)
                if (stallReportable(it.verdict, it.noReport)) NbButton(
                    T("去反馈"), { scope.launch { stallFeedback(ctx, it.id, false, toast) } }, Modifier.weight(1f),
                    if (ours) BtnKind.Primary else BtnKind.Secondary, icon = NbIcons.Bug,
                )
            }
        }
    }
}

/** One stall: how long, whose fault, every probe on a time line, what each check found, the log of that time. */
@Composable
fun ColumnScope.StallRecordPage(id: String) {
    val c = Nb.c
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    val ctx = LocalContext.current
    var keep by remember { mutableStateOf(false) }
    val loaded by produceState<Pair<Boolean, StallRecord?>>(false to null, id, keep) {
        value = true to withContext(Dispatchers.IO) { StallWatch.record(id, keep) }
    }
    val rec = loaded.second
    if (rec == null) {
        if (loaded.first) EmptyHint(T("这条记录已经不在了"), T("记录只保留最近 20 条、最多 7 天"))
        return
    }
    val probes = rec.probes.orEmpty()
    NbCard(Modifier.fillMaxWidth(), padding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // (a record is kept from the moment the stall is declared: it may still be going on)
            Text(if (rec.end == 0L) T("还在断流") else T("断流 %s", rec.dur), fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, color = c.text)
            StallPill(rec.label, rec.verdict)
        }
        Text(
            listOf(
                clock(rec.start, if (Locale.getDefault().language == "zh") "M 月 d 日 HH:mm:ss" else "MMM d HH:mm:ss") + if (rec.end != 0L) " – " + clock(rec.end) else "",
                rec.info.route, rec.info.nodeType, rec.info.network,
            ).filter { it.isNotEmpty() }.joinToString(" · "),
            style = NbType.small, color = c.muted, modifier = Modifier.padding(top = 4.dp),
        )
        Text(rec.text, style = NbType.body.copy(fontSize = 14.sp, lineHeight = 20.sp), color = c.text, modifier = Modifier.padding(top = 8.dp))
        if (probes.isNotEmpty()) {
            // every probe, in order
            Row(Modifier.fillMaxWidth().padding(top = 12.dp).height(30.dp), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
                for (p in probes.takeLast(60)) {
                    Box(
                        Modifier.weight(1f).height(if (p.s == 2) 10.dp else 30.dp).clip(RoundedCornerShape(2.dp))
                            .background(when (p.s) { 1 -> c.good; 0 -> c.bad; else -> c.muted.copy(alpha = 0.3f) }),
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(clock(probes.takeLast(60).first().at), fontSize = 11.sp, lineHeight = 14.sp, color = c.muted)
                Text(T("每一格是一次探测"), fontSize = 11.sp, lineHeight = 14.sp, color = c.muted, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                Text(clock(probes.last().at), fontSize = 11.sp, lineHeight = 14.sp, color = c.muted)
            }
        }
    }
    // what each check found
    NbCard(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp)) {
        // a row: fine or not, what was checked (and, under it, which node), what came of it
        data class CheckRow(val ok: Boolean, val label: String, val result: String, val sub: String = "")
        val rows = rec.checks.orEmpty().map {
            CheckRow(it.ok, it.label, it.result, if (it.kind == "node") rec.info.nodeName else "")
        } + listOfNotNull(
            if (rec.pending > 0) CheckRow(false, T("卡住的连接"), T("%d 条一直没有收到数据", rec.pending)) else null,
            // (what happened meanwhile is not a fault by itself, a reset that was made least of all:
            // only one that could not be made is)
            rec.notes.orEmpty().let { n ->
                CheckRow(n.none { it.text == T("重置没有成功") }, T("期间的变动"), if (n.isEmpty()) T("无") else n.joinToString("；") { clock(it.at) + " " + it.text })
            },
            if (rec.endedBy.isNotEmpty()) CheckRow(true, T("结束于"), rec.endedBy) else null,
        )
        rows.forEachIndexed { i, (ok, label, result, sub) ->
            if (i > 0) SetLine()
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                val tone = if (ok) c.good else c.bad
                Box(Modifier.size(20.dp).clip(CircleShape).background(tone.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                    Icon(if (ok) NbIcons.Check else NbIcons.Close, null, tint = tone, modifier = Modifier.size(12.dp))
                }
                Column(Modifier.weight(1f).padding(start = 10.dp, end = 8.dp)) {
                    Text(label, fontSize = 14.sp, lineHeight = 19.sp, color = c.text)
                    if (sub.isNotEmpty()) Text(sub, fontSize = 12.sp, lineHeight = 16.sp, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // at the row's end, as wide as it needs and no wider than half the row
                Text(
                    result, fontSize = 13.sp, lineHeight = 18.sp, color = if (ok) c.muted else c.bad, fontWeight = if (ok) FontWeight.Normal else FontWeight.Bold,
                    textAlign = TextAlign.End, modifier = Modifier.widthIn(max = 150.dp),
                )
            }
        }
    }
    // the log of that time
    val logs = rec.logs.orEmpty()
    if (logs.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF241B2F)).padding(14.dp)) {
            for (line in logs.take(40)) {
                Text(
                    line, fontSize = 11.sp, lineHeight = 16.sp, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = when {
                        "ERROR" in line || "失败" in line -> Color(0xFFFCA5A5)
                        "WARN" in line -> Color(0xFFFCD34D)
                        else -> Color(0xFFEDE7F3)
                    },
                )
            }
            if (logs.size > 40) Text(T("… 还有 %d 行", logs.size - 40), fontSize = 11.sp, lineHeight = 16.sp, color = Color(0xFFB9AEC6))
        }
    }
    SetGroup(
        foot = (if (rec.snapshot) T("这条记录带有内核当时的运行快照。") else "") +
            T("节点地址、密码和订阅链接都已遮住，节点名不会写进报告。报告不会自动发送。"),
    ) {
        SetSwitch(T("保留访问的域名"), keep, sub = T("关着时，日志里的域名只留下后缀")) { keep = it }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NbButton(T("复制报告"), {
            scope.launch {
                val r = withContext(Dispatchers.IO) { StallWatch.report(rec.id, keep) }
                if (r == null) toast.error(T("读取记录失败")) else { copyToClipboard(r.title + "\n\n" + r.body); toast.ok(T("报告已复制")) }
            }
        }, Modifier.weight(1f), BtnKind.Secondary, icon = NbIcons.Copy)
        if (stallReportable(rec.verdict, rec.noReport)) NbButton(T("去反馈"), { scope.launch { stallFeedback(ctx, rec.id, keep, toast) } }, Modifier.weight(1f), BtnKind.Primary, icon = NbIcons.Bug)
    }
}

/** 设置 › 断流监控: the three switches, and the stalls kept. */
@Composable
fun ColumnScope.StallSettingsPage(onOpen: (String) -> Unit) {
    val c = Nb.c
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    val state by Repo.state.collectAsState()
    val s = state.settings
    val changes by StallWatch.changes.collectAsState()
    val records by produceState(emptyList<StallBrief>(), changes) { value = withContext(Dispatchers.IO) { StallWatch.records() } }
    fun patch(key: String, value: Boolean) {
        scope.launch { Repo.updateSettings(buildJsonObject { put(key, value) }, false).onFailure { toast.error(it.message ?: T("保存失败")) } }
    }
    SetGroup(foot = T("平时只看内核里的连接，不额外发请求；只在屏幕亮着的时候工作。")) {
        SetSwitch(T("断流监控"), !s.stallMonitorOff, icon = NbIcons.Activity, sub = T("连接着却不通时，记下情况并判断原因")) { patch("stallMonitorOff", !it) }
        SetLine()
        // (dropping the connections is the switch below's business, not this one's)
        SetSwitch(T("恢复后提示"), !s.stallQuiet, icon = NbIcons.Bell, sub = T("断流结束后，首页出现一张卡片"), enabled = !s.stallMonitorOff) { patch("stallQuiet", !it) }
        SetLine()
        SetSwitch(
            T("自动恢复"), !s.stallNoRecover, icon = NbIcons.Refresh, sub = T("查出只是旧连接断了时，重置当前节点的连接，不动直连"),
            enabled = !s.stallMonitorOff,
        ) { patch("stallNoRecover", !it) }
    }
    SetGroup(T("最近的断流"), foot = T("只存在这台手机上，保留最近 20 条、最多 7 天，卸载应用时一起删除。")) {
        if (records.isEmpty()) {
            Text(T("还没有记录到断流"), fontSize = 14.sp, lineHeight = 20.sp, color = c.muted, modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp))
        }
        records.forEachIndexed { i, r ->
            if (i > 0) SetLine()
            Row(
                Modifier.fillMaxWidth().heightIn(min = 54.dp).clickable { onOpen(stallPage(r.id)) }.padding(start = 14.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    // (end 0: the stall is going on, and its length is the one last written down)
                    Text(if (r.end == 0L) T("还在断流") else r.dur, style = NbType.bodyBold, color = c.text, maxLines = 1)
                    // what ended it, when that was not the connection coming back
                    Text(
                        listOf(stallDay(r.start), r.endedBy).filter { it.isNotEmpty() }.joinToString(" · "),
                        style = NbType.small, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                StallPill(r.label, r.verdict)
                Icon(NbIcons.Chevron, null, tint = c.muted.copy(alpha = 0.7f), modifier = Modifier.padding(start = 4.dp).size(18.dp))
            }
        }
        if (records.isNotEmpty()) {
            SetLine()
            SetAction(T("清空记录"), icon = NbIcons.Trash) { StallWatch.clear() }
        }
    }
}
