package dev.efah.nextbox.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.efah.nextbox.data.Deduped
import dev.efah.nextbox.ui.FlagText
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType

/**
 * Which nodes an update of a subscription left out as duplicates (设置 → 节点与订阅 →
 * 更新订阅时去掉重复节点), each with the node that stayed in its place: to see whether something
 * that is no node at all (a line of the provider about traffic or expiry) went that way. A
 * page of its own, as the list can be long (the core gives the first 200). Opened from 查看
 * in the message of the update.
 */
@Composable
fun DedupedPage(info: Deduped, onDismiss: () -> Unit) {
    val c = Nb.c
    FullPage(T("去掉的重复节点"), onDismiss) {
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp)) {
            item(key = "about") {
                Text(
                    T("“%s”这次更新去掉了 %d 个节点：它们的协议和连接参数与留下的节点完全相同，只是名称不同。", info.group, info.count),
                    style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 10.dp),
                )
            }
            itemsIndexed(info.items) { _, it ->
                NbCard(Modifier.fillMaxWidth().padding(bottom = 6.dp), padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp), radius = 14.dp) {
                    Column {
                        FlagText(it.name, style = NbType.body, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        FlagText(T("与“%s”相同", it.same), style = NbType.small, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (info.count > info.items.size) {
                item(key = "more") {
                    Text(T("还有 %d 个没有列出", info.count - info.items.size), style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
                }
            }
        }
    }
}
