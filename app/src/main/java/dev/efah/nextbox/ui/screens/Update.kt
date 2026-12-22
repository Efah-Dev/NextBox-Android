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
import dev.efah.nextbox.ui.NbSwap
import dev.efah.nextbox.ui.rememberLast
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
    // One dialog through the steps (each step had a dialog of its own: its window was rebuilt
    // between two steps, and blinked). What it says fades from one step to the next.
    val step = when {
        f?.file != null -> "done"
        f?.error != null -> "error"
        f != null -> "fetch"
        r != null -> "offer"
        updated != null -> "updated"
        else -> null
    }
    // what a step still shows while it fades out, or while the dialog closes
    val fLast = rememberLast(f)
    val rLast = rememberLast(r)
    val updatedLast = rememberLast(updated)
    if (step == null) return
    NbAlertDialog(
        onDismissRequest = {
            when (step) {
                "done", "error" -> Updater.closeFetch()
                "offer" -> Updater.close(later = false)
                "updated" -> updated = null
            }
        },
        // a download is left by its button only
        locked = step == "fetch",
        title = {
            NbSwap(step) { st ->
                Text(
                    when (st) {
                        "done" -> T("下载完成")
                        "error" -> T("下载失败")
                        "fetch" -> T("正在下载 %s", fLast?.release?.version.orEmpty())
                        "offer" -> T("发现新版本 %s", rLast?.version.orEmpty())
                        else -> T("已更新到 %s", updatedLast?.first.orEmpty())
                    },
                )
            }
        },
        text = {
            NbSwap(step) { st ->
                when (st) {
                    "done" -> Text(T("%s 已保存到 Download/NextBox，安装后会自动替换当前版本，节点和设置都会保留。", fLast?.release?.version.orEmpty()))
                    "error" -> Text(fLast?.error.orEmpty() + if (Box.status.value != Status.Started) "\n\n" + T("当前未连接代理，可以连接后再试。") else "", color = c.muted)
                    "fetch" -> Column {
                        val done = fLast?.done ?: 0L
                        val total = fLast?.total ?: 0L
                        if (total > 0) {
                            LinearProgressIndicator(
                                progress = { (done.toFloat() / total).coerceIn(0f, 1f) },
                                color = c.accent, trackColor = c.line,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            )
                            Text(fmtBytes(done) + " / " + fmtBytes(total), style = NbType.small, color = c.muted)
                        } else {
                            LinearProgressIndicator(color = c.accent, trackColor = c.line, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                            Text(if (done > 0) fmtBytes(done) else T("正在连接…"), style = NbType.small, color = c.muted)
                        }
                    }
                    "offer" -> Column {
                        Text(T("当前版本 %s", BuildConfig.VERSION_NAME), color = c.muted, modifier = Modifier.padding(bottom = 10.dp))
                        Notes(rLast?.notes.orEmpty())
                        if (Box.status.value != Status.Started) {
                            Text(T("当前未连接代理，从 GitHub 下载可能较慢或失败。"), style = NbType.small, color = c.mid, modifier = Modifier.padding(top = 10.dp))
                        }
                    }
                    else -> {
                        val notes = updatedLast?.second.orEmpty()
                        if (notes.isNotEmpty()) Notes(notes) else Text(T("升级成功，节点和设置都已保留。"), color = c.muted)
                    }
                }
            }
        },
        confirmButton = {
            when (step) {
                "done" -> NbButton(T("安装"), {
                    close {
                        fLast?.file?.let { file -> if (!Updater.install(ctx, file)) toast.error(T("无法打开安装程序")) }
                        Updater.closeFetch()
                    }
                })
                // (the dialog stays: it goes on to the download)
                "error" -> NbButton(T("重试"), { fLast?.release?.let { Updater.download(ctx.applicationContext, it) } })
                "fetch" -> NbButton(T("取消下载"), { close { Updater.cancelDownload() } }, kind = BtnKind.Secondary)
                "offer" -> NbButton(T("下载"), {
                    val rel = rLast ?: return@NbButton
                    if (Updater.hasApk(rel)) {
                        Updater.download(ctx.applicationContext, rel)
                    } else {
                        // no APK for this device in the release: its page
                        close {
                            Updater.close(later = false)
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(rel.page))) }
                                .onFailure { toast.error(T("没有可以打开链接的应用")) }
                        }
                    }
                })
                else -> NbButton(T("好的"), { dismiss() })
            }
        },
        dismissButton = when (step) {
            "done" -> ({ NbButton(T("稍后"), { dismiss() }, kind = BtnKind.Secondary) })
            "error" -> ({ NbButton(T("关闭"), { dismiss() }, kind = BtnKind.Secondary) })
            "offer" -> ({ NbButton(T("以后再说"), { close { Updater.close(later = true) } }, kind = BtnKind.Secondary) })
            else -> null
        },
    )
}
