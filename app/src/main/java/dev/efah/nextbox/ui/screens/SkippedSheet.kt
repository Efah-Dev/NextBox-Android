package dev.efah.nextbox.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.efah.nextbox.data.Skipped
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.LocalToast
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType

/** The colour of the "not imported" marks: an amber that reads on both themes. */
val SkippedInk = Color(0xFFD39A16)

/**
 * Which nodes an import or a subscription update left out and why: the
 * reasons with how many nodes each took. The nodes themselves are not listed
 * here (a long list does not belong in a sheet); 复制清单 copies all of them,
 * one per line, to send on.
 */
@Composable
fun SkippedSheet(info: Skipped, onDismiss: () -> Unit) {
    val c = Nb.c
    val toast = LocalToast.current
    val sheet = dev.efah.nextbox.ui.rememberCloser()
    NbSheet(onDismiss, closer = sheet) {
        Text(T("有 %d 个节点没有导入", info.count), style = NbType.big, color = c.text)
        Text(
            T("这些节点用到了内核不支持的协议或选项，其余节点已正常导入。"),
            style = NbType.small, color = c.muted, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (r in info.reasons) {
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier.widthIn(min = 26.dp).background(SkippedInk.copy(alpha = 0.16f), RoundedCornerShape(50)).padding(horizontal = 7.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center,
                    ) { Text(r.count.toString(), style = NbType.small, color = SkippedInk) }
                    Text(r.reason, style = NbType.body, color = c.text, modifier = Modifier.weight(1f))
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NbButton(T("复制清单"), {
                copyToClipboard(info.items.joinToString("\n") { (if (it.name.isNotEmpty()) it.name + "：" else "") + it.reason })
                toast.ok(T("已复制"))
            }, Modifier.weight(1f), kind = BtnKind.Secondary)
            NbButton(T("知道了"), { sheet.dismiss() }, Modifier.weight(1f))
        }
    }
}
