package dev.efah.nextbox.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import dev.efah.nextbox.data.Group
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.ui.AfterClose
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.LocalToast
import dev.efah.nextbox.ui.NbAlertDialog
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import kotlinx.coroutines.launch

/**
 * 删除失效节点: the nodes of a group whose last test failed, how many go and
 * which (the first names), how many were never tested, and for a
 * subscription whether an update may bring them back.
 */
@Composable
fun DeadNodesDialog(g: Group, onDismiss: () -> Unit) {
    val c = Nb.c
    val toast = LocalToast.current
    var info by remember { mutableStateOf<Repo.DeadInfo?>(null) }
    // 3.0.5: for a subscription the choice that lasts is the one made beforehand. Up to 3.0.4 it
    // was off, and the next update of the subscription brought every deleted node back.
    var exclude by remember { mutableStateOf(g.isSubscription) }
    LaunchedEffect(g.id) { info = Repo.deadNodes(g.id) }
    val i = info ?: return
    NbAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(T("删除失效节点")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (i.count == 0) {
                    Text(T("没有测试失败的节点"), style = NbType.body, color = c.text)
                } else {
                    Text(
                        T("将删除 %d 个最近测试失败的节点：%s", i.count, i.names.joinToString("、") + if (i.count > i.names.size) T(" 等") else ""),
                        style = NbType.body, color = c.text,
                    )
                }
                if (i.untested > 0) Text(T("还有 %d 个节点没测过，建议先测一遍。", i.untested), style = NbType.small, color = c.muted)
                if (i.count > 0 && g.isSubscription) {
                    dev.efah.nextbox.ui.SwitchRow(T("删除并不再导入"), T("更新订阅时不会再加回来"), exclude, { exclude = it })
                }
            }
        },
        dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Text) },
        confirmButton = {
            if (i.count > 0) {
                NbButton(T("删除 %d 个", i.count), {
                    close {
                        onDismiss()
                        // (not the dialog's own scope: it ends with the dialog, see AfterClose)
                        AfterClose.launch {
                            Repo.deleteDeadNodes(g.id, exclude)
                                .onSuccess { toast.ok(T("已删除 %d 个节点", it)) }
                                .onFailure { toast.error(it.message ?: T("删除失败")) }
                        }
                    }
                }, kind = BtnKind.Danger)
            } else {
                NbButton(T("知道了"), { dismiss() }, kind = BtnKind.Text)
            }
        },
    )
}
