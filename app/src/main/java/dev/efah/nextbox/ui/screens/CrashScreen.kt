package dev.efah.nextbox.ui.screens

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.efah.nextbox.BuildConfig
import dev.efah.nextbox.CrashLog
import dev.efah.nextbox.R
import dev.efah.nextbox.data.Updater
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.GlowBackground
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb

/**
 * 啊哦: the app or its core ended with a serious error last time. Shown once, at the next start,
 * over everything: what happened, when, on which version and phone, the start of the trace, and
 * the two things to do with it — copy the report, open the page where problems are reported.
 * Nothing is sent by itself; the report is redacted (CrashLog.redact). [onClose] forgets it.
 */
@Composable
fun CrashScreen(report: CrashLog.Report, onClose: () -> Unit) {
    val c = Nb.c
    val ctx = LocalContext.current
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Box(Modifier.fillMaxSize().background(c.bg)) {
            GlowBackground(strength = 0.6f)
            Column(
                Modifier.fillMaxSize().systemBarsPadding().padding(start = 16.dp, end = 16.dp, top = 28.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(72.dp).clip(RoundedCornerShape(24.dp)).background(c.bad.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.ic_stat_paw), null, tint = c.bad, modifier = Modifier.size(42.dp))
                    }
                    Text(T("啊哦，NextBox 遇到了严重错误"), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.text, textAlign = TextAlign.Center)
                    Text(
                        if (report.core) T("上次运行时代理内核意外退出了，连接随之中断。你的节点和设置没有丢，可以继续使用。")
                        else T("上次运行时应用意外退出了。你的节点和设置没有丢，可以继续使用。"),
                        fontSize = 13.sp, color = c.muted, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 320.dp),
                    )
                }
                NbCard(padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
                    @Composable
                    fun Line(k: String, v: String) {
                        Row(Modifier.padding(vertical = 3.dp)) {
                            Text(k, fontSize = 13.sp, color = c.muted, modifier = Modifier.width(76.dp))
                            Text(v, fontSize = 13.sp, color = c.text, modifier = Modifier.weight(1f))
                        }
                    }
                    Line(T("发生了什么"), if (report.core) T("内核崩溃") else T("界面崩溃"))
                    Line(T("时间"), java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(report.at)))
                    Line(T("版本"), "NextBox " + BuildConfig.VERSION_NAME + " · NextBox-core " + BuildConfig.CORE_VERSION)
                    Line(T("设备"), "Android " + android.os.Build.VERSION.RELEASE + " · " + android.os.Build.MODEL)
                }
                // the start of the trace: the error and where it was; the whole of it is what 复制报告 copies
                val body = report.lines.dropWhile { it.isNotBlank() }.dropWhile { it.isBlank() }.ifEmpty { report.lines }
                Column(
                    Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF241B2F)).padding(14.dp).verticalScroll(rememberScrollState()),
                ) {
                    body.take(40).forEachIndexed { i, line ->
                        Text(
                            line, fontSize = 12.sp, lineHeight = 18.sp, fontFamily = FontFamily.Monospace,
                            color = if (i == 0) Color(0xFFFCA5A5) else Color(0xFFEDE7F3),
                        )
                    }
                    if (body.size > 40) Text(T("… 还有 %d 行", body.size - 40), fontSize = 12.sp, lineHeight = 18.sp, color = Color(0xFFB9AEC6))
                }
                Text(
                    T("报告里的服务器地址、密码和订阅链接都已遮住。报告不会自动发送。"),
                    fontSize = 12.sp, color = c.muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NbButton(T("复制报告"), {
                        copyToClipboard(report.text)
                        // the app's own toasts are under this page: the system's one
                        android.widget.Toast.makeText(ctx, T("已复制报告"), android.widget.Toast.LENGTH_SHORT).show()
                    }, Modifier.weight(1f).height(48.dp), kind = BtnKind.Secondary, icon = NbIcons.Copy)
                    NbButton(T("去反馈"), {
                        // the report goes along on the clipboard: the page asks for it
                        copyToClipboard(report.text)
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Updater.GITHUB + "/issues/new"))) }
                    }, Modifier.weight(1f).height(48.dp), kind = BtnKind.Secondary, icon = NbIcons.Bug)
                }
                NbButton(T("继续使用"), onClose, Modifier.fillMaxWidth().height(48.dp))
            }
        }
    }
}
