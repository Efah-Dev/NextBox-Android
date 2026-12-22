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

// 隐私说明 (3.0.3): what NextBox keeps, what it does on the network by itself and what it does
// not do, said in full. The wording is the one agreed for both apps; this is the phone's part of
// it. It tells, it does not ask: there is nothing to decline.
//
//  - PrivacyNotice: the whole screen at the first start (MainActivity shows it before the app);
//  - PrivacyBody: the same text as a settings page, from 设置 → 关于 → 隐私说明.

/** One sentence of the notice. [lead]: it begins with what it is about, in bold up to the colon. */
private class PrivacyLine(val text: String, val lead: Boolean = false)

private class PrivacySection(val icon: ImageVector, val title: String, val lines: List<PrivacyLine>)

/** The five parts of the notice, in the app's language. */
@Composable
private fun privacySections(): List<PrivacySection> = listOf(
    PrivacySection(
        NbIcons.Folder, T("你的数据放在哪"),
        listOf(
            PrivacyLine(T("节点、订阅、规则和设置只保存在这台手机上，在应用自己的私有目录里。NextBox 没有账号，项目也没有自己的服务器。")),
            PrivacyLine(T("只有你自己操作时它们才会离开设备：导出备份、WebDAV 备份、局域网分享。")),
            PrivacyLine(T("备份设了密码才会加密。WebDAV 上的备份文件名里带有设备名。")),
            PrivacyLine(T("节点和订阅目前不加密保存，依靠系统对应用数据的隔离。")),
        ),
    ),
    PrivacySection(
        NbIcons.Globe, T("NextBox 自己会联网做什么"),
        listOf(
            PrivacyLine(T("检查更新：打开应用时向 GitHub 查询新版本（最多 6 小时一次），请求里只有程序名和版本号。可以关闭；下载和安装都要你同意。"), lead = true),
            PrivacyLine(T("更新订阅：访问你添加的订阅地址，只发送 User-Agent。机场能看到你的 IP（已连接时是节点的出口 IP）和访问时间。自动更新可以关闭。"), lead = true),
            PrivacyLine(T("落地检测：连接后通过正在用的节点访问 Cloudflare、ipinfo.io 和 ip.sb，查询出口 IP、地区和运营商。它们看到的是节点的出口 IP。"), lead = true),
            PrivacyLine(T("测延迟、测速、解锁检测：通过被测的节点访问测试地址（Google、Cloudflare）以及 Netflix、ChatGPT 等网站。解锁检测只在你点的时候进行。"), lead = true),
            PrivacyLine(T("规则数据：需要时从 jsDelivr 或 GitHub 下载规则集和 IP 库。"), lead = true),
            PrivacyLine(T("DNS：默认直连 DNS 是阿里（223.5.5.5），远程 DNS 是 Cloudflare（1.1.1.1），备用是 Google（8.8.8.8），都可以改。直连 DNS 的服务商能看到你的 IP 和查询的域名。"), lead = true),
            PrivacyLine(T("断流检测：判定断流时，会不经过节点、直接访问一次华为、vivo 或苹果的联网检测地址，确认本机网络是否正常。可以关闭。"), lead = true),
            PrivacyLine(T("WARP：只有你添加 WARP 节点时，才向 Cloudflare 注册一个新设备，用的是随机生成的密钥，不含这台设备的信息。"), lead = true),
            PrivacyLine(T("局域网分享：只在同一个网络里进行，不经过任何服务器。分享的那几分钟里，同一网络的设备能看到这台设备的名称。"), lead = true),
        ),
    ),
    PrivacySection(
        NbIcons.Shield, T("NextBox 不做什么"),
        listOf(
            PrivacyLine(T("不收集、不上传你的浏览记录、节点、订阅或任何统计数据。程序里没有统计、广告和崩溃上报组件。")),
            PrivacyLine(T("崩溃报告、问题报告和诊断包都不会自动发送：它们在本机生成并打码，是否发给别人由你决定。")),
            PrivacyLine(T("只在你按下「从剪贴板导入」或粘贴时读取剪贴板。")),
            PrivacyLine(T("已安装应用的列表只在本机用于「代理范围」和规则，不会发送（你导出的备份里会带上你选中的那几个应用）；相机只用于扫码。")),
        ),
    ),
    PrivacySection(
        NbIcons.Database, T("这台设备上会留下什么"),
        listOf(
            PrivacyLine(T("日志只在内存里，退出就没有了。")),
            PrivacyLine(T("内核的缓存文件里有访问过的域名和它们的临时地址的对应关系（FakeIP 需要）。")),
            PrivacyLine(T("断流记录保留最近 20 条、最多 7 天，只在本机。")),
            PrivacyLine(T("打开「显示连接所属应用」后，会记录当天各应用的流量。")),
        ),
    ),
    PrivacySection(
        NbIcons.Link, T("你的节点服务商"),
        listOf(
            PrivacyLine(T("你的流量经过你自己添加的节点。节点的服务商能看到什么、记录什么，由他们决定，NextBox 管不到。")),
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
 * The notice itself, for a column that scrolls: the sentence that opens it, then its five parts,
 * a card each (icon and title, the sentences under the title).
 */
@Composable
fun PrivacyBody() {
    val c = Nb.c
    Text(
        T("NextBox 是一个开源的本地工具。下面是它实际会做的事，没有省略。"),
        fontSize = 14.sp, lineHeight = 21.sp, color = c.text, modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 4.dp),
    )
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
