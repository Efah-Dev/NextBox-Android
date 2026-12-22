package dev.efah.nextbox.ui.screens

import android.content.ClipData
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.efah.nextbox.App
import dev.efah.nextbox.ui.BarIcon
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.LocalToast
import dev.efah.nextbox.ui.NbAlertDialog
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.T
import kotlinx.coroutines.launch

private val packageLike = Regex("""^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$""")

/** The package names in a text: one a line, or separated by commas, spaces or semicolons. */
fun packageNames(text: String): List<String> =
    text.split('\n', '\r', ',', '，', ';', '；', ' ', '\t').map { it.trim() }.filter { packageLike.matches(it) }.distinct()

/**
 * The bar's copy and paste of package names, as other clients have them: copy
 * puts the chosen apps' names on the clipboard, one a line; paste reads names
 * from it and asks whether to add them to the chosen apps or replace them.
 * Names of apps not installed are kept (they count once installed).
 */
@Composable
fun RowScope.PackageClipActions(selected: Set<String>, onApply: (Set<String>) -> Unit) {
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    var pasted by remember { mutableStateOf<Pair<List<String>, Int>?>(null) }
    BarIcon(NbIcons.Copy, T("复制包名")) {
        if (selected.isEmpty()) {
            toast(T("还没有选中的应用"))
        } else {
            App.clipboard.setPrimaryClip(ClipData.newPlainText("packages", selected.sorted().joinToString("\n")))
            toast.ok(T("已复制 %d 个包名", selected.size))
        }
    }
    BarIcon(NbIcons.Clipboard, T("从剪贴板导入")) {
        val text = App.clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
        val names = packageNames(text)
        if (names.isEmpty()) {
            toast.error(T("剪贴板里没有应用包名"))
        } else {
            scope.launch {
                val installed = InstalledApps.load(ctx).map { it.pkg }.toSet()
                pasted = names to names.count { it in installed }
            }
        }
    }
    pasted?.let { (names, installed) ->
        NbAlertDialog(
            onDismissRequest = { pasted = null },
            title = { Text(T("从剪贴板导入")) },
            text = {
                Text(
                    if (installed == names.size) T("识别到 %d 个包名，本机都已安装。", names.size)
                    else T("识别到 %d 个包名，本机已安装 %d 个，另有 %d 个未安装（会保留，装上后生效）。", names.size, installed, names.size - installed),
                )
            },
            confirmButton = {
                NbButton(T("添加到已选"), {
                    close {
                        pasted = null
                        onApply(selected + names)
                        toast.ok(T("已添加 %d 个", (names - selected).size))
                    }
                })
            },
            dismissButton = {
                NbButton(T("替换已选"), {
                    close {
                        pasted = null
                        onApply(names.toSet())
                        toast.ok(T("已替换为 %d 个", names.size))
                    }
                }, kind = BtnKind.Secondary)
            },
        )
    }
}
