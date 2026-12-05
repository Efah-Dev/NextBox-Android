package dev.efah.nextbox.ui.screens

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.efah.nextbox.BuildConfig
import dev.efah.nextbox.bg.Box
import dev.efah.nextbox.bg.Status
import dev.efah.nextbox.data.Updater
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.LocalToast
import dev.efah.nextbox.ui.NbAlertDialog
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.fmtBytes
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType

/**
 * The app's own update (A6), one dialog through its steps: a newer release is
 * offered, its APK downloads into Download/NextBox (with progress, can be
 * cancelled), then the system installer opens; after the update, what changed.
 */
@Composable
fun UpdateDialogs() {
    val c = Nb.c
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val offer by Updater.prompt.collectAsState()
    val fetch by Updater.fetch.collectAsState()
    var updated by remember { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(Unit) { updated = Updater.takeUpdated() }

    @Composable
    fun Notes(text: String) {
        if (text.isNotEmpty()) {
            Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                Text(text, style = NbType.small, color = c.text)
            }
        }
    }

    val f = fetch
    val r = offer
    when {
        f?.file != null -> NbAlertDialog(
            onDismissRequest = { Updater.closeFetch() },
            title = { Text(T("下载完成")) },
            text = { Text(T("%s 已保存到 Download/NextBox，安装后会自动替换当前版本，节点和设置都会保留。", f.release.version)) },
            confirmButton = {
                NbButton(T("安装"), {
                    if (!Updater.install(ctx, f.file)) toast.error(T("无法打开安装程序"))
                    Updater.closeFetch()
                })
            },
            dismissButton = { NbButton(T("稍后"), { Updater.closeFetch() }, kind = BtnKind.Secondary) },
        )
        f?.error != null -> NbAlertDialog(
            onDismissRequest = { Updater.closeFetch() },
            title = { Text(T("下载失败")) },
            text = { Text(f.error + if (Box.status.value != Status.Started) "\n\n" + T("当前未连接代理，可以连接后再试。") else "", color = c.muted) },
            confirmButton = { NbButton(T("重试"), { Updater.download(ctx.applicationContext, f.release) }) },
            dismissButton = { NbButton(T("关闭"), { Updater.closeFetch() }, kind = BtnKind.Secondary) },
        )
        f != null -> NbAlertDialog(
            onDismissRequest = {},
            title = { Text(T("正在下载 %s", f.release.version)) },
            text = {
                Column {
                    if (f.total > 0) {
                        LinearProgressIndicator(
                            progress = { (f.done.toFloat() / f.total).coerceIn(0f, 1f) },
                            color = c.accent, trackColor = c.line,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        )
                        Text(fmtBytes(f.done) + " / " + fmtBytes(f.total), style = NbType.small, color = c.muted)
                    } else {
                        LinearProgressIndicator(color = c.accent, trackColor = c.line, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                        Text(if (f.done > 0) fmtBytes(f.done) else T("正在连接…"), style = NbType.small, color = c.muted)
                    }
                }
            },
            confirmButton = { NbButton(T("取消下载"), { Updater.cancelDownload() }, kind = BtnKind.Secondary) },
        )
        r != null -> NbAlertDialog(
            onDismissRequest = { Updater.close(later = false) },
            title = { Text(T("发现新版本 %s", r.version)) },
            text = {
                Column {
                    Text(T("当前版本 %s", BuildConfig.VERSION_NAME), color = c.muted, modifier = Modifier.padding(bottom = 10.dp))
                    Notes(r.notes)
                    if (Box.status.value != Status.Started) {
                        Text(T("当前未连接代理，从 GitHub 下载可能较慢或失败。"), style = NbType.small, color = c.mid, modifier = Modifier.padding(top = 10.dp))
                    }
                }
            },
            confirmButton = {
                NbButton(T("下载"), {
                    if (Updater.hasApk(r)) {
                        Updater.download(ctx.applicationContext, r)
                    } else {
                        // no APK for this device in the release: its page
                        Updater.close(later = false)
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(r.page))) }
                            .onFailure { toast.error(T("没有可以打开链接的应用")) }
                    }
                })
            },
            dismissButton = { NbButton(T("以后再说"), { Updater.close(later = true) }, kind = BtnKind.Secondary) },
        )
        updated != null -> updated?.let { (version, notes) ->
            NbAlertDialog(
                onDismissRequest = { updated = null },
                title = { Text(T("已更新到 %s", version)) },
                text = { if (notes.isNotEmpty()) Notes(notes) else Text(T("升级成功，节点和设置都已保留。"), color = c.muted) },
                confirmButton = { NbButton(T("好的"), { updated = null }) },
            )
        }
    }
}
