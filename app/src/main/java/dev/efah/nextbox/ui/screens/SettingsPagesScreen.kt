package dev.efah.nextbox.ui.screens

import android.content.Intent
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.border
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.bg.Notifier
import dev.efah.nextbox.BuildConfig
import dev.efah.nextbox.data.BackupInfo
import dev.efah.nextbox.data.BackupParts
import dev.efah.nextbox.data.Prefs
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.data.Updater
import dev.efah.nextbox.libbox.Libbox
import dev.efah.nextbox.ui.BarIcon
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.GlassScreen
import dev.efah.nextbox.ui.LocalBottomInset
import dev.efah.nextbox.ui.LocalToast
import dev.efah.nextbox.ui.NavRow
import dev.efah.nextbox.ui.NbAlertDialog
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbField
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.RowDivider
import dev.efah.nextbox.ui.Segmented
import dev.efah.nextbox.ui.SwitchRow
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import dev.efah.nextbox.ui.theme.fill
import dev.efah.nextbox.ui.TopBar
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One settings sub-page (see SettingsPages). [onOpen] opens another one on top of it. */
@Composable
fun SettingsPageScreen(page: String, onScan: () -> Unit = {}, onOpen: (String) -> Unit = {}, onClose: () -> Unit) {
    val title = when (page) {
        SettingsPages.AUTO_SELECT -> T("自动选择节点")
        SettingsPages.TEST -> T("测速")
        SettingsPages.NOTIFY -> T("通知栏")
        SettingsPages.NOTIFY_STYLE -> T("通知样式")
        SettingsPages.LOOK -> T("主题与背景")
        SettingsPages.ADVANCED -> T("高级")
        SettingsPages.SELF -> T("占用")
        SettingsPages.ABOUT -> T("关于")
        SettingsPages.CREDITS -> T("开源许可与致谢")
        SettingsPages.PRIVACY -> T("隐私说明")
        SettingsPages.BACKUP -> T("备份与恢复")
        SettingsPages.STALL -> T("断流监控")
        else -> if (page.startsWith("stall/")) T("断流记录") else ""
    }
    GlassScreen(header = { TopBar(title, leading = { BarIcon(NbIcons.Back, T("返回"), onClose) }) }) { pad ->
        // the app's own memory and CPU (it was a part of 活动): a page that lays itself out
        if (page == SettingsPages.SELF) {
            SelfUsage(PaddingValues(top = pad.calculateTopPadding(), bottom = LocalBottomInset.current + 8.dp))
            return@GlassScreen
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = LocalBottomInset.current + 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (page) {
                SettingsPages.AUTO_SELECT -> AutoSelectPage()
                SettingsPages.TEST -> TestPage()
                SettingsPages.NOTIFY -> NotifyPage(onOpen)
                SettingsPages.NOTIFY_STYLE -> NotifyStylePage()
                SettingsPages.LOOK -> LookPage()
                SettingsPages.ADVANCED -> AdvancedPage(onOpen)
                SettingsPages.ABOUT -> AboutPage(onOpen)
                SettingsPages.CREDITS -> CreditsPage()
                SettingsPages.PRIVACY -> PrivacyBody()
                SettingsPages.BACKUP -> BackupPage(onScan)
                SettingsPages.STALL -> StallSettingsPage(onOpen)
                else -> if (page.startsWith("stall/")) StallRecordPage(page.removePrefix("stall/"))
            }
        }
    }
}

@Composable
private fun patcher(reloadDefault: Boolean = true): (Boolean, kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) -> Unit {
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    return { reload, block ->
        scope.launch { Repo.updateSettings(buildJsonObject(block), reload && reloadDefault).onFailure { toast.error(it.message ?: T("保存失败")) } }
    }
}

// ---------------------------------------------------------------- auto select

@Composable
private fun ColumnScope.AutoSelectPage() {
    val c = Nb.c
    val on by Prefs.autoSelect.collectAsState()
    val all by Prefs.autoSelectAll.collectAsState()
    val timeout by Prefs.autoSelectTimeout.collectAsState()
    val watch by Prefs.autoSelectWatch.collectAsState()
    var dialog by remember { mutableStateOf<String?>(null) }
    SetGroup {
        SetSwitch(
            T("自动选择节点"), on, icon = NbIcons.Swap, sub = T("节点失效时自动切换"),
            info = T("连接时若当前节点不可用，从下方范围内测出最快的可用节点并切换。默认关闭。"),
        ) { Prefs.setAutoSelect(it) }
    }
    SetGroup(T("怎么选"), foot = T("使用「测延迟」中的测试地址，结果同步到节点列表。测试地址打不开时，先用备用地址再试一次，都不通才换节点。判定超时不会短于测速的超时时间。")) {
        SetNav(T("从哪些节点里选"), if (all) T("所有节点") else T("当前分组")) { dialog = "scope" }
        SetLine()
        SetNav(T("判定超时"), T("%d 秒", timeout / 1000), sub = T("超过这个时间算连不上")) { dialog = "timeout" }
        SetLine()
        SetSwitch(
            T("连接期间节点失效时切换"), watch, sub = T("亮屏时每 5 分钟检查一次"), enabled = on,
            info = T("连接期间、亮屏时每 5 分钟检查一次当前节点；连续两次失败才切换，避免网络波动误判。"),
        ) { Prefs.setAutoSelectWatch(it) }
    }
    SetGroup(T("点连接后会发生什么")) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(
                T("先确认网络可用，再检查当前节点"),
                T("不可用时同时测试同组其他节点"),
                T("连接最快的可用节点；全部不可用时不连接并提示原因"),
            ).forEachIndexed { i, s ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(24.dp).clip(CircleShape).background(c.accentSoft), contentAlignment = Alignment.Center) {
                        Text("${i + 1}", color = c.accentInk, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(s, style = NbType.body.copy(fontSize = 14.sp), color = c.text)
                }
            }
        }
    }
    when (dialog) {
        "scope" -> ChoiceDialog(T("从哪些节点里选"), listOf(false to T("当前节点所在分组"), true to T("所有节点")), all, { dialog = null }) {
            dialog = null
            Prefs.setAutoSelectAll(it)
        }
        "timeout" -> ChoiceDialog(T("判定超时"), listOf(2000, 3000, 5000, 8000).map { it to T("%d 秒", it / 1000) }, timeout, { dialog = null }) {
            dialog = null
            Prefs.setAutoSelectTimeout(it)
        }
    }
}

// ---------------------------------------------------------------- latency test

private const val CLOUDFLARE_TEST_URL = "https://cp.cloudflare.com/generate_204"

private val testUrls = listOf(
    "gstatic" to "https://www.gstatic.com/generate_204",
    "Google" to "https://www.google.com/generate_204",
    "Cloudflare" to CLOUDFLARE_TEST_URL,
)

private fun testUrlLabel(url: String): String = testUrls.firstOrNull { it.second == url }?.first ?: url.removePrefix("https://").removePrefix("http://")

@Composable
private fun ColumnScope.TestPage() {
    val toast = LocalToast.current
    val state by Repo.state.collectAsState()
    val s = state.settings
    val patch = patcher(reloadDefault = false)
    var edit by remember { mutableStateOf<String?>(null) }
    SetGroup(
        T("延迟测试"),
        foot = if (s.testMode != "url") {
            T("TCP 只测与服务器端口建立连接的时间，速度快，但不能说明节点可用。Hysteria2、TUIC 等基于 UDP 的协议和链式代理始终使用 URL 测试。")
        } else {
            T("经节点请求测试地址，结果即实际可用的延迟。")
        },
    ) {
        SetSeg(T("测试方式"), listOf(T("TCP 测试"), T("URL 测试")), if (s.testMode == "url") 1 else 0) { i ->
            patch(false) { put("testMode", if (i == 1) "url" else "tcp") }
        }
        SetLine()
        SetNav(T("测试地址"), testUrlLabel(s.testUrl), sub = T("URL 测试访问的地址")) { edit = "url" }
        SetLine()
        SetNav(T("超时时间"), T("%d 毫秒", s.testTimeout), sub = T("超过这个时间算作失败")) { edit = "timeout" }
        SetLine()
        SetNav(T("同时测试数"), T("%d 个", s.testConcurrency), sub = T("一次并行测试的节点数")) { edit = "concurrency" }
        SetLine()
        SetNav(T("测延迟后的排序"), sortChoices().firstOrNull { it.first == s.sortAfterTest }?.second ?: T("第一次测速时询问"), sub = T("测完整个分组之后节点怎么排；已排序的分组保持原排序")) { edit = "sort" }
        SetLine()
        // 3.0.5: the marks on nodes whose own parameters make them risky (Risk.kt)
        SetSwitch(T("节点安全提示"), !s.hideRisk, sub = T("标记未加密、跳过证书验证的节点")) { on -> patch(false) { put("hideRisk", !on) } }
    }
    // the download speed test (节点页顶栏的下载按钮), the same settings as NextBox for Windows
    SetGroup(T("下载测速")) {
        SetNav(T("每个节点最多"), T("%d 秒", s.speedTestSeconds.takeIf { it > 0 } ?: 10), sub = T("到时间就换下一个节点")) { edit = "speedSecs" }
        SetLine()
        SetNav(T("每个节点最多下载"), "${s.speedTestMb.takeIf { it > 0 } ?: 100} MB", sub = T("下够就换下一个节点，也是每个节点最多消耗的流量")) { edit = "speedMb" }
        SetLine()
        // (3.1.1) two files to choose from, each the other's fallback; or an address of one's own
        SetNav(
            T("测试文件"), when (s.speedTestUrl) { "" -> "Cloudflare"; SPEED_FILE_2 -> "CacheFly"; else -> s.speedTestUrl },
            sub = T("节点对一个地址限速时，换另一个"),
        ) { edit = "speedFile" }
    }
    when (edit) {
        "sort" -> dev.efah.nextbox.ui.ChoiceSheet(
            T("测延迟后的排序"),
            sortChoices().map { (v, t, d) -> dev.efah.nextbox.ui.ChoiceOption(v, t, d) },
            s.sortAfterTest, { edit = null },
        ) { v -> edit = null; patch(false) { put("sortAfterTest", v) } }
        "url" -> TestUrlDialog(s.testUrl, { edit = null }) { v -> edit = null; patch(false) { put("testUrl", v) } }
        "timeout" -> TextDialog(T("超时时间（毫秒）"), s.testTimeout.toString(), "1000 - 30000", { edit = null }, number = true) { v ->
            edit = null
            val ms = v.toIntOrNull()
            if (ms == null || ms !in 1000..30000) toast.error(T("请输入 1000 到 30000")) else patch(false) { put("testTimeout", ms) }
        }
        "speedSecs" -> TextDialog(T("每个节点最多（秒）"), (s.speedTestSeconds.takeIf { it > 0 } ?: 10).toString(), "1 - 60", { edit = null }, number = true) { v ->
            edit = null
            val n = v.toIntOrNull()
            if (n == null || n !in 1..60) toast.error(T("请输入 1 到 60")) else patch(false) { put("speedTestSeconds", n) }
        }
        "speedMb" -> TextDialog(T("每个节点最多下载（MB）"), (s.speedTestMb.takeIf { it > 0 } ?: 100).toString(), "1 - 1024", { edit = null }, number = true) { v ->
            edit = null
            val n = v.toIntOrNull()
            if (n == null || n !in 1..1024) toast.error(T("请输入 1 到 1024")) else patch(false) { put("speedTestMb", n) }
        }
        "speedFile" -> dev.efah.nextbox.ui.ChoiceSheet(
            T("测试文件"),
            listOf(
                dev.efah.nextbox.ui.ChoiceOption("", "Cloudflare", T("默认")),
                dev.efah.nextbox.ui.ChoiceOption(SPEED_FILE_2, "CacheFly", ""),
                dev.efah.nextbox.ui.ChoiceOption("own", T("自己填"), ""),
            ),
            when (s.speedTestUrl) { "", SPEED_FILE_2 -> s.speedTestUrl; else -> "own" }, { edit = null },
        ) { v -> if (v == "own") edit = "speedUrl" else { edit = null; patch(false) { put("speedTestUrl", v) } } }
        "speedUrl" -> TextDialog(T("测试文件"), s.speedTestUrl, "https://…", { edit = null }) { v ->
            edit = null
            val u = v.trim()
            if (u.isNotEmpty() && !u.startsWith("http://") && !u.startsWith("https://")) toast.error(T("请输入 http:// 或 https:// 开头的地址")) else patch(false) { put("speedTestUrl", u) }
        }
        "concurrency" -> TextDialog(T("同时测试数"), s.testConcurrency.toString(), "1 - 64", { edit = null }, number = true) { v ->
            edit = null
            val n = v.toIntOrNull()
            if (n == null || n !in 1..64) toast.error(T("请输入 1 到 64")) else patch(false) { put("testConcurrency", n) }
        }
    }
}

@Composable
private fun TestUrlDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val c = Nb.c
    val preset = testUrls.firstOrNull { it.second == current }
    var choice by remember { mutableStateOf(preset?.first ?: "custom") }
    var custom by remember { mutableStateOf(if (preset == null) current else "") }
    NbAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(T("测试地址")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                (testUrls + ("custom" to "")).forEach { (name, url) ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { choice = name }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = choice == name, onClick = { choice = name })
                        Column {
                            Text(
                                when (name) {
                                    "custom" -> T("自定义")
                                    "gstatic" -> T("gstatic（推荐）")
                                    else -> name
                                },
                                style = NbType.body, color = c.text,
                            )
                            if (url.isNotEmpty()) Text(url, style = NbType.small, color = c.muted)
                            if (url == CLOUDFLARE_TEST_URL) {
                                Text(T("经 Cloudflare 中转的节点（Workers、优选 IP）打不开 Cloudflare 自己的网站，用这个地址会测不通"), style = NbType.small, color = c.mid)
                            }
                        }
                    }
                }
                dev.efah.nextbox.ui.NbReveal(choice == "custom") {
                    NbField(custom, { custom = it }, singleLine = true, placeholder = { Text("https://") }, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            NbButton(T("保存"), {
                val url = testUrls.firstOrNull { it.first == choice }?.second ?: custom.trim()
                close { if (url.startsWith("http://") || url.startsWith("https://")) onConfirm(url) else onDismiss() }
            })
        },
        dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
    )
}

// ---------------------------------------------------------------- notification

@Composable
private fun ColumnScope.NotifyPage(onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val speed by Prefs.notifySpeed.collectAsState()
    val stats by Prefs.notifyStats.collectAsState()
    val billingDay by Prefs.billingDay.collectAsState()
    val style by Prefs.notifyStyle.collectAsState()
    var edit by remember { mutableStateOf(false) }
    if (!Notifier.permitted()) {
        SetGroup {
            SetNav(T("通知未开启"), T("去开启"), icon = NbIcons.Warning, sub = T("开启后才能在通知栏看到网速和流量")) { openNotificationSettings(ctx) }
        }
    }
    SetGroup {
        SetNav(T("通知样式"), if (style == Prefs.NOTIFY_CARD) T("双行卡片") else T("标准")) { onOpen(SettingsPages.NOTIFY_STYLE) }
    }
    SetGroup(T("显示什么"), foot = T("结算日用来算「本月」从哪一天开始。")) {
        SetSwitch(T("常驻实时网速"), speed, sub = T("通知里显示上传 / 下载速度")) { Prefs.setNotifySpeed(it) }
        SetLine()
        SetSwitch(T("显示流量统计"), stats, sub = T("本次、今日和本月用量")) { Prefs.setNotifyStats(it) }
        SetLine()
        SetNav(T("每月结算日"), if (billingDay == 1) T("每月 1 日") else T("每月 %d 日", billingDay)) { edit = true }
    }
    if (edit) {
        TextDialog(T("每月结算日"), billingDay.toString(), "1 - 28", { edit = false }, number = true) { v ->
            edit = false
            val d = v.toIntOrNull()
            if (d == null || d !in 1..28) toast.error(T("请输入 1 到 28")) else Prefs.setBillingDay(d)
        }
    }
}

/**
 * 通知样式: the two styles as two cards, each with a drawing of the notification it makes, so the
 * choice is seen and not read (and no phone maker is named: which phones fold the system's own
 * style differs by version too).
 */
@Composable
private fun ColumnScope.NotifyStylePage() {
    val c = Nb.c
    val style by Prefs.notifyStyle.collectAsState()
    @Composable
    fun Drawing(card: Boolean) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.text.copy(alpha = 0.07f)).padding(12.dp)) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (c.dark) Color(0xFF2B2733) else Color.White).padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(if (card) 6.dp else 3.dp),
            ) {
                val ink = if (c.dark) Color(0xFFF2EEF6) else Color(0xFF241B2F)
                val faint = if (c.dark) Color(0xFFB9AEC6) else Color(0xFF655B70)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(20.dp).clip(CircleShape).background(c.fill), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(dev.efah.nextbox.R.drawable.ic_stat_paw), null, tint = Color.White, modifier = Modifier.size(12.dp))
                    }
                    Text("NextBox", fontSize = 12.sp, color = faint, modifier = Modifier.padding(start = 8.dp).weight(1f))
                    // the system's own style: the speed is the notification's second text, which a folded one puts beside the name
                    if (!card) Text("↓ 1.2 MB/s  ↑ 86 KB/s", fontSize = 12.sp, color = faint, maxLines = 1)
                }
                Text("Tokyo 01 · " + T("已连接"), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = ink, maxLines = 1)
                if (card) Text("↓ 1.2 MB/s  ↑ 86 KB/s · " + T("今日 %s", "3.2 GB"), fontSize = 12.sp, color = faint, maxLines = 1)
            }
        }
    }
    @Composable
    fun Option(value: String, title: String, sub: String) {
        val on = style == value
        NbCard(onClick = { Prefs.setNotifyStyle(value) }, padding = PaddingValues(14.dp), border = dev.efah.nextbox.ui.selColor(on, c.accent, c.cardBorder)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(20.dp).clip(CircleShape).border(dev.efah.nextbox.ui.selWidth(on, 6.dp, 2.dp), dev.efah.nextbox.ui.selColor(on, c.accent, c.line), CircleShape))
                Column(Modifier.padding(start = 10.dp).weight(1f)) {
                    Text(title, fontWeight = FontWeight.Bold, color = c.text)
                    Text(sub, style = NbType.small, color = c.muted)
                }
            }
            Spacer(Modifier.height(12.dp))
            Drawing(value == Prefs.NOTIFY_CARD)
        }
    }
    Option(Prefs.NOTIFY_STANDARD, T("标准"), T("系统自带的样式：大多数手机收起时也显示网速"))
    Option(Prefs.NOTIFY_CARD, T("双行卡片"), T("自己画的两行：系统把常驻通知收成一行、看不到网速时用它"))
    Text(T("上面是示意图，实际外观随系统的通知样式略有不同。"), style = NbType.small, color = c.muted, modifier = Modifier.padding(horizontal = 4.dp))
}

// ---------------------------------------------------------------- theme and background

/** 主题与背景: light or dark, the colours, the background picture and the glass — one page (they were two sheets and two rows). */
/** The second download test file offered (speedtest.Files in the core). */
private const val SPEED_FILE_2 = "https://cachefly.cachefly.net/100mb.test"

@Composable
private fun ColumnScope.LookPage() {
    val state by Repo.state.collectAsState()
    val s = state.settings
    val patch = patcher(reloadDefault = false)
    ThemeEditor(ThemePick(s.theme, s.accentColor, s.themeStyle, s.accentColor2, s.recentColors)) { p ->
        patch(false) {
            put("theme", p.theme)
            put("accentColor", p.accent)
            put("themeStyle", p.style)
            put("accentColor2", p.accent2)
            put("recentColors", kotlinx.serialization.json.JsonArray(p.recent.map { kotlinx.serialization.json.JsonPrimitive(it) }))
        }
    }
    BackgroundGroup()
    // (3.1.1: from 设置 → 测速, where nobody looked for it)
    SetGroup(T("节点列表")) {
        SetSwitch(T("隐藏服务器地址"), s.hideServer, sub = T("节点列表不显示地址")) { on -> patch(false) { put("hideServer", on) } }
    }
}

// ---------------------------------------------------------------- advanced

@Composable
private fun ColumnScope.AdvancedPage(onOpen: (String) -> Unit) {
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val state by Repo.state.collectAsState()
    val s = state.settings
    val fakeIp by Prefs.fakeIp.collectAsState()
    val showApps by Prefs.showApps.collectAsState()
    val patch = patcher()
    var edit by remember { mutableStateOf<String?>(null) }
    var updating by remember { mutableStateOf(false) }
    SetGroup(T("DNS")) {
        SetNav(T("远程 DNS"), s.remoteDns, sub = T("通过代理查询")) { edit = "remoteDns" }
        SetLine()
        // asked when the remote DNS gives no answer (a node whose server does not get to it)
        SetNav(T("备用远程 DNS"), s.remoteDnsBackup.ifEmpty { T("自动") }, sub = T("远程 DNS 没有回答时改问它")) { edit = "remoteDnsBackup" }
        SetLine()
        SetNav(T("直连 DNS"), directDnsLabel(s.directDns), sub = T("国内域名、直连流量；节点域名默认也用它")) { edit = "directDnsMode" }
        SetLine()
        DnsOverridesRow(s.dnsOverrides)
        SetLine()
        SubscriptionDnsRow(state.groups)
        SetLine()
        SetSwitch(
            "FakeIP", fakeIp, sub = T("为代理域名分配保留地址"),
            info = T("代理域名先获得保留地址，真实地址由代理服务器解析，省去一次经代理的 DNS 查询。"),
        ) { on ->
            Prefs.setFakeIp(on)
            dev.efah.nextbox.bg.Box.reloadIfRunning()
        }
        // (3.1) only where a subscription brought overrides: whether they hold names back from FakeIP
        if (s.dnsOverrides.any { it.from != 0L }) {
            SetLine()
            SetSwitch(
                T("订阅的复写不拦 FakeIP"), s.fakeOverSubDns, sub = T("订阅带来的复写让给 FakeIP"),
                info = T("开着 FakeIP 时，订阅带来、直连查询的复写不使用，域名交给节点解析。你自己加的、经代理查询的和内网服务器的不受影响。"),
            ) { on -> patch(true) { put("fakeOverSubDns", on) } }
        }
    }
    SetGroup(T("网络")) {
        SetSwitch("IPv6", s.enableIpv6, sub = T("为 VPN 分配 IPv6 地址并解析 IPv6")) { on -> patch(true) { put("enableIpv6", on) } }
        SetLine()
        // (3.1) what was open through the node is closed at these moments: it is often dead by then
        SetSwitch(T("网络变化时重置连接"), !s.noResetOnNetwork, sub = T("换了热点或地址以后")) { on -> patch(false) { put("noResetOnNetwork", !on) } }
        SetLine()
        SetSwitch(
            T("唤醒时重置连接"), !s.noResetOnWake, sub = T("手机休眠过以后"),
            info = T("手机休眠，或者熄屏超过 10 分钟后，经过节点的旧连接常常已经失效，应用会一直等到超时。打开后这时重置它们，直连的不动。"),
        ) { on -> patch(false) { put("noResetOnWake", !on) } }
        SetLine()
        // (3.1.1) who can reach the port is said on its row: in VPN mode nobody, unless one of the two switches below is on
        val portOpen = !s.tunEnabled || s.localPort || s.allowLan
        SetNav(
            T("本地代理端口"), s.mixedPort.toString(),
            sub = "HTTP + SOCKS5 · " + (if (s.allowLan) T("局域网可连") else if (portOpen) T("仅本机") else T("未开放")),
            info = T("要手动填代理地址的应用用这个端口。VPN 模式下默认不开放：开着的端口没有密码，手机上的应用都能用它。"),
        ) { edit = "mixedPort" }
        SetLine()
        SetSwitch(
            T("开放本机端口"), s.localPort || s.allowLan, sub = T("本机应用可以填 127.0.0.1:%d", s.mixedPort),
        ) { on ->
            // (other devices reach the port only while it is open: closing it closes that too)
            patch(true) { put("localPort", on); if (!on) put("allowLan", false) }
        }
        SetLine()
        SetSwitch(T("允许局域网连接"), s.allowLan, sub = T("其他设备可以用这台手机的代理端口")) { on -> patch(true) { put("allowLan", on) } }
        SetLine()
        SetSwitch(
            T("显示连接所属应用"), showApps, sub = T("在「活动」页显示，略增耗电"),
            info = T("在「活动」页显示发起每个连接的应用。每个连接需多查询一次系统，耗电略有增加。"),
        ) { on ->
            Prefs.setShowApps(on)
            dev.efah.nextbox.bg.Box.reloadIfRunning()
        }
    }
    SetGroup(T("规则与诊断")) {
        // which rule-sets are not there and why (looked at when the page opens, and after an update)
        val missing by androidx.compose.runtime.produceState(emptyList<dev.efah.nextbox.data.RuleSetMissing>(), updating) {
            if (!updating) value = Repo.ruleSetStatus()?.missing.orEmpty()
        }
        val lacks = if (missing.isEmpty()) null else T("还缺 %d 个：%s", missing.size, missing.take(2).joinToString(T("、")) { T("%s（%s）", it.name, it.reason) } + if (missing.size > 2) "…" else "")
        SetAction(if (updating) T("正在更新规则集…") else T("更新规则集"), sub = lacks ?: T("重新下载当前需要的规则集"), enabled = !updating) {
            updating = true
            scope.launch {
                Repo.updateRuleSets().onSuccess { toast.ok(it) }.onFailure { toast.error(it.message ?: T("更新失败")) }
                updating = false
            }
        }
        SetLine()
        SetNav(T("占用"), T("内存、CPU"), sub = T("NextBox 自己用了多少")) { onOpen(SettingsPages.SELF) }
    }
    when (edit) {
        "remoteDnsBackup" -> DnsAddressDialog(T("备用远程 DNS"), s.remoteDnsBackup, T("留空自动选择（现在是 %s）", runCatching { dev.efah.nextbox.nbcore.Nbcore.autoBackupDNS(s.remoteDns) }.getOrDefault("")), { edit = null }, allowEmpty = true) { v -> edit = null; patch(true) { put("remoteDnsBackup", v.trim()) } }
        "remoteDns" -> DnsAddressDialog(T("远程 DNS"), s.remoteDns, "1.1.1.1", { edit = null }) { v -> edit = null; patch(true) { put("remoteDns", v) } }
        // encrypted (the default), the system's, or one typed in
        "directDnsMode" -> dev.efah.nextbox.ui.ChoiceSheet(
            T("直连 DNS"),
            listOf(
                dev.efah.nextbox.ui.ChoiceOption("doh", T("加密 DNS（推荐）"), T("阿里 DNS，不会被宽带拦截")),
                dev.efah.nextbox.ui.ChoiceOption("local", T("系统 DNS"), T("用当前网络的 DNS，适合公司、学校内网")),
                dev.efah.nextbox.ui.ChoiceOption("custom", T("自定义…"), T("填写 DNS 地址")),
            ),
            directDnsMode(s.directDns), { edit = null },
        ) { m ->
            when (m) {
                "doh" -> { edit = null; patch(true) { put("directDns", DEFAULT_DIRECT_DNS) } }
                "local" -> { edit = null; patch(true) { put("directDns", "local") } }
                else -> edit = "directDns"
            }
        }
        "directDns" -> DnsAddressDialog(T("直连 DNS"), if (directDnsMode(s.directDns) == "custom") s.directDns else "", "223.5.5.5", { edit = null }) { v -> edit = null; patch(true) { put("directDns", v) } }
        "mixedPort" -> TextDialog(T("本地代理端口"), s.mixedPort.toString(), "1024 - 65535", { edit = null }, number = true) { v ->
            edit = null
            val port = v.toIntOrNull()
            if (port == null || port !in 1024..65535) toast.error(T("端口无效")) else patch(true) { put("mixedPort", port) }
        }
    }
}

// ---------------------------------------------------------------- about

/** The core by its own name: NextBox-core and its version, then the sing-box it is built on. */
internal fun coreLine(): String {
    val base = runCatching { Libbox.version() }.getOrDefault("")
    return "NextBox-core " + BuildConfig.CORE_VERSION + if (base.isNotEmpty()) T("（基于 sing-box %s）", base) else ""
}

@Composable
private fun ColumnScope.AboutPage(onOpen: (String) -> Unit) {
    val c = Nb.c
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val autoUpdate by Prefs.autoUpdate.collectAsState()
    val newRelease by Updater.latest.collectAsState()
    var checking by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(false) }
    fun open(url: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
    }
    fun check() {
        if (checking) return
        checking = true
        scope.launch {
            Updater.check(manual = true)
                .onSuccess { if (it == null) { checked = true; toast.ok(T("已是最新版本")) } }
                .onFailure { toast.error(T("检查更新失败：") + (it.message ?: it.javaClass.simpleName)) }
            checking = false
        }
    }
    val base = remember { runCatching { Libbox.version() }.getOrDefault("") }
    // who it is, then its versions as a small table: one fact a line, nothing wraps
    NbCard(padding = PaddingValues(0.dp)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(60.dp).clip(RoundedCornerShape(18.dp)).background(c.fill), contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(
                    androidx.compose.ui.res.painterResource(dev.efah.nextbox.R.drawable.ic_stat_paw), null,
                    tint = Color.White, modifier = Modifier.size(34.dp),
                )
            }
            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                Text("NextBox", fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, color = c.text)
                Text("for Android", fontSize = 13.sp, lineHeight = 18.sp, color = c.muted)
            }
        }
        SetLine()
        AboutFact(T("版本"), BuildConfig.VERSION_NAME)
        SetLine()
        AboutFact(T("内核"), "NextBox-core " + BuildConfig.CORE_VERSION)
        if (base.isNotEmpty()) {
            SetLine()
            AboutFact(T("内核基于"), "sing-box $base")
        }
    }
    SetGroup(T("更新")) {
        SetAction(
            if (newRelease != null) T("更新到 %s", newRelease!!.version) else T("检查更新"), icon = NbIcons.Refresh,
            note = when {
                checking -> T("检查中…")
                newRelease != null -> T("有新版本")
                checked -> T("已是最新版本")
                else -> ""
            },
            enabled = !checking,
        ) { check() }
        SetLine()
        SetSwitch(T("自动检查更新"), autoUpdate, sub = T("打开 App 时检查，有新版本会询问是否下载")) { Prefs.setAutoUpdate(it) }
    }
    SetGroup(T("链接")) {
        SetNav(T("官网"), "nextbox.efah.dev", icon = NbIcons.Globe) { open(Updater.WEBSITE) }
        SetLine()
        SetNav("GitHub", Updater.REPO, icon = NbIcons.Github) { open(Updater.GITHUB) }
        SetLine()
        SetNav(T("Telegram 频道"), "nextboxofficial", icon = NbIcons.Send) { open(Updater.TELEGRAM) }
    }
    SetGroup(T("其他")) {
        SetNav(T("反馈问题"), icon = NbIcons.Bug) { open(Updater.GITHUB + "/issues") }
        SetLine()
        SetNav(T("开源许可与致谢"), icon = NbIcons.File) { onOpen(SettingsPages.CREDITS) }
        SetLine()
        SetNav(T("隐私说明"), icon = NbIcons.Shield) { onOpen(SettingsPages.PRIVACY) }
    }
}

/** One fact of the About page: what it is at the start of the line, the value at its end. */
@Composable
private fun AboutFact(label: String, value: String) {
    val c = Nb.c
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 14.sp, lineHeight = 20.sp, color = c.muted, maxLines = 1)
        Text(
            value, fontSize = 14.sp, lineHeight = 20.sp, color = c.text, fontWeight = FontWeight.Medium, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = Modifier.weight(1f).padding(start = 16.dp),
        )
    }
}

@Composable
private fun ColumnScope.CreditsPage() {
    val ctx = LocalContext.current
    fun open(url: String) {
        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
    }
    // (the same projects as the README's 致谢)
    val credits = listOf(
        Triple("NextBox-core", "GPL-3.0", "https://github.com/Efah-Dev/NextBox-core"),
        Triple("sing-box", "GPL-3.0", "https://github.com/SagerNet/sing-box"),
        Triple("Xray-core", "MPL-2.0", "https://github.com/XTLS/Xray-core"),
        Triple("mieru", "GPL-3.0", "https://github.com/enfein/mieru"),
        Triple("Juicity", T("协议参考"), "https://github.com/juicity/juicity"),
        Triple("TrustTunnel", T("协议参考"), "https://github.com/TrustTunnel/TrustTunnel"),
        Triple("cronet-go", "GPL-3.0", "https://github.com/SagerNet/cronet-go"),
        Triple("usque", T("协议参考"), "https://github.com/Diniboy1123/usque"),
        Triple("sing-box-for-android", "GPL-3.0", "https://github.com/SagerNet/sing-box-for-android"),
        Triple("gomobile", "BSD-3-Clause", "https://github.com/SagerNet/gomobile"),
        Triple("sing-geosite · sing-geoip", T("分流规则集"), "https://github.com/SagerNet/sing-geosite"),
        Triple("anti-AD", T("广告规则"), "https://github.com/privacy-protection-tools/anti-ad.github.io"),
        Triple("AdRules", T("广告规则"), "https://github.com/Cats-Team/AdRules"),
        Triple("217heidai/adblockfilters", T("广告规则"), "https://github.com/217heidai/adblockfilters"),
        Triple(T("秋风广告规则"), T("广告规则"), "https://github.com/TG-Twilight/AWAvenue-Ads-Rule"),
        Triple("Jetpack Compose", "Apache-2.0", "https://developer.android.com/jetpack/compose"),
        Triple("kotlinx.serialization", "Apache-2.0", "https://github.com/Kotlin/kotlinx.serialization"),
        Triple("ZXing", "Apache-2.0", "https://github.com/zxing/zxing"),
        Triple("Simple Icons", "CC0-1.0", "https://github.com/simple-icons/simple-icons"),
        Triple("NekoBox for PC", "GPL-3.0", "https://github.com/MatsuriDayo/nekoray"),
    )
    SetGroup(foot = T("内核 %s", coreLine()) + "\nwith_quic · with_utls · with_wireguard · with_naive_outbound · with_openvpn") {
        credits.forEachIndexed { i, (name, license, url) ->
            if (i > 0) SetLine()
            SetNav(name, license) { open(url) }
        }
    }
}

// ---------------------------------------------------------------- backup

@Composable
private fun ColumnScope.BackupPage(onScan: () -> Unit) {
    val ctx = LocalContext.current
    val toast = LocalToast.current
    var exporting by remember { mutableStateOf(false) }
    // an import under way: the document, from a file, WebDAV or the other device
    var doc by remember { mutableStateOf<BackupDoc?>(null) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.getOrNull()
        if (text == null) toast.error(T("读取文件失败")) else doc = BackupDoc(text)
    }
    SetGroup(T("备份文件")) {
        SetNav(T("导出备份"), icon = NbIcons.Upload, sub = T("节点、规则和设置存成一个文件，用密码加密")) { exporting = true }
        SetLine()
        SetNav(T("导入备份"), icon = NbIcons.Download, sub = T("手机版或 Windows 版导出的文件，也支持 profiles.json")) {
            importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }
    }
    // WebDAV and 局域网分享 (KeepCards.kt)
    KeepGroups(onScan) { text, pw -> doc = BackupDoc(text, pw) }

    if (exporting) ExportSheet { exporting = false }
    BackupImportFlow(doc, onDone = { doc = null })
}

/** The direct DNS NextBox uses by default (store.DefaultDirectDNS). */
private const val DEFAULT_DIRECT_DNS = "https://223.5.5.5/dns-query"

private fun directDnsMode(v: String): String = when (v.trim()) {
    "", DEFAULT_DIRECT_DNS -> "doh"
    "local" -> "local"
    else -> "custom"
}

private fun directDnsLabel(v: String): String = when (directDnsMode(v)) {
    "doh" -> T("加密 DNS")
    "local" -> T("系统 DNS")
    else -> v
}
