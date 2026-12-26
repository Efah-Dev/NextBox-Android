package dev.efah.nextbox.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.ui.GlowBackground
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType

// 隐私说明 (3.0.3; short since 3.0.6: one plain sentence a point): what NextBox keeps, where it
// connects by itself and what stays on the phone. It tells, it does not ask: there is nothing to
// decline.
//
//  - PrivacyNotice: the whole screen at the first start (MainActivity shows it before the app);
//  - PrivacyBody: the same text as a settings page, from 设置 → 关于 → 隐私说明.

/** One sentence of the notice. [lead]: it begins with what it is about, in bold up to the colon. */
private class PrivacyLine(val text: String, val lead: Boolean = false)

private class PrivacySection(val icon: ImageVector, val title: String, val lines: List<PrivacyLine>)

/** The four parts of the notice, in the app's language. */
@Composable
private fun privacySections(): List<PrivacySection> = listOf(
    PrivacySection(
        NbIcons.Folder, T("你的数据"),
        listOf(
            PrivacyLine(T("节点、订阅和设置只保存在这台手机上。")),
            PrivacyLine(T("NextBox 没有账号，没有服务器，不收集任何数据。")),
            PrivacyLine(T("没有统计和广告。崩溃报告和诊断包不会自动发送。")),
            PrivacyLine(T("备份和局域网分享只在你操作时进行。")),
            PrivacyLine(T("只在你导入时读取剪贴板。应用列表只在本机使用，相机只用于扫码。")),
        ),
    ),
    PrivacySection(
        NbIcons.Globe, T("会联网的地方"),
        listOf(
            PrivacyLine(T("检查更新：打开应用时向 GitHub 查询，可以关闭。"), lead = true),
            PrivacyLine(T("更新订阅：访问你添加的订阅地址。"), lead = true),
            PrivacyLine(T("测速和落地检测：通过节点访问 Google、Cloudflare、ipinfo.io 和 ip.sb。"), lead = true),
            PrivacyLine(T("解锁检测：访问 Netflix、ChatGPT 等网站，只在你点的时候。"), lead = true),
            PrivacyLine(T("规则数据：从 jsDelivr 或 GitHub 下载。"), lead = true),
            PrivacyLine(T("DNS：默认用阿里、Cloudflare 和 Google，可以改。"), lead = true),
            PrivacyLine(T("断流检测：直连访问一次华为、vivo 或苹果的检测地址，可以关闭。"), lead = true),
            PrivacyLine(T("WARP：添加 WARP 节点时向 Cloudflare 注册一个设备。"), lead = true),
        ),
    ),
    PrivacySection(
        NbIcons.Database, T("留在这台手机上的"),
        listOf(
            PrivacyLine(T("日志不保存，退出就清空。")),
            PrivacyLine(T("内核缓存里有访问过的域名。")),
            PrivacyLine(T("断流记录最多 20 条，保留 7 天。")),
            PrivacyLine(T("打开「显示连接所属应用」后，记录当天各应用的流量。")),
        ),
    ),
    PrivacySection(
        NbIcons.Link, T("节点服务商"),
        listOf(
            PrivacyLine(T("流量经过你添加的节点，服务商能看到什么由他们决定。")),
        ),
    ),
)

/** The sentence as it is drawn: what it is about in bold, when it begins with that. */
private fun PrivacyLine.styled(): AnnotatedString {
    // the colon of the language shown (： or :); the bold part ends before it
    val end = if (lead) text.indexOfFirst { it == '：' || it == ':' } else -1
    if (end <= 0) return AnnotatedString(text)
    return buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(text.substring(0, end)) }
        append(text.substring(end))
    }
}

/**
 * The notice itself, for a column that scrolls: its four parts, a card each (icon and title, the
 * sentences under the title).
 */
@Composable
fun PrivacyBody() {
    val c = Nb.c
    privacySections().forEach { part ->
        NbCard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(c.accentSoft), contentAlignment = Alignment.Center) {
                    Icon(part.icon, null, tint = c.accentInk, modifier = Modifier.size(16.dp))
                }
                Text(part.title, style = NbType.bodyBold, color = c.text, modifier = Modifier.padding(start = 10.dp).semantics { heading() })
            }
            // under the title, not under the icon (as the draft has it)
            Column(Modifier.padding(start = 38.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                part.lines.forEach { Text(it.styled(), fontSize = 13.5.sp, lineHeight = 20.sp, color = c.text) }
            }
        }
    }
}

/**
 * The notice at the first start of a version that has it: the whole screen, before anything of
 * the app can be used. It scrolls; the button stays at the bottom. The button and the system's
 * back both mean "read" ([onSeen] stores that and lets the app in): there is no way to decline,
 * since nothing is asked.
 */
@Composable
fun PrivacyNotice(onSeen: () -> Unit) {
    val c = Nb.c
    BackHandler(onBack = onSeen)
    Box(Modifier.fillMaxSize().background(c.bg)) {
        GlowBackground(strength = 0.6f)
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    T("隐私说明"), fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, color = c.text,
                    modifier = Modifier.padding(start = 4.dp, bottom = 2.dp).semantics { heading() },
                )
                PrivacyBody()
            }
            NbButton(
                T("我知道了，开始使用"), onSeen,
                Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp).fillMaxWidth().height(50.dp),
            )
        }
    }
}
