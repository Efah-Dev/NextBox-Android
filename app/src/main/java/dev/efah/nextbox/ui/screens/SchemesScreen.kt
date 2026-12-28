package dev.efah.nextbox.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.data.SchemeInfo
import dev.efah.nextbox.ui.BarIcon
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.LocalBottomInset
import dev.efah.nextbox.ui.LocalToast
import dev.efah.nextbox.ui.NbAlertDialog
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbField
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.NbMenu
import dev.efah.nextbox.ui.NbMenuItem
import dev.efah.nextbox.ui.Segmented
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.TopBar
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import kotlinx.coroutines.launch

/**
 * 分流方案 (3.1): the whole routing path under a name, several of them, one in
 * use. The user's own come first, the ones subscriptions brought after them
 * (those follow their subscription: they can only be copied). A tap uses a
 * scheme, a long press has the rest.
 */
@Composable
fun SchemesScreen(onClose: () -> Unit) {
    val c = Nb.c
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val info by Repo.schemes.collectAsState()
    var creating by remember { mutableStateOf<SchemeInfo?>(null) } // a new scheme, offered as a copy of this one
    var renaming by remember { mutableStateOf<SchemeInfo?>(null) }
    var deleting by remember { mutableStateOf<SchemeInfo?>(null) }
    var splitting by remember { mutableStateOf(false) }

    fun use(s: SchemeInfo) {
        if (s.active) return
        scope.launch {
            Repo.useScheme(s.id)
                .onSuccess { toast.ok(T("已切换到方案「%s」", s.name)) }
                .onFailure { toast.error(it.message ?: T("切换失败")) }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(T("分流方案"), leading = { BarIcon(NbIcons.Back, T("返回"), onClose) }) {
            BarIcon(NbIcons.Plus, T("新建方案"), { creating = info.current })
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = LocalBottomInset.current + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val own = info.list.filter { it.from == 0L }.ifEmpty { listOf(info.current) }
            val brought = info.list.filter { it.from != 0L }
            SchemeList(own, ::use, { creating = it }, { renaming = it }, { deleting = it })
            if (brought.isNotEmpty()) {
                Text(T("订阅带来"), style = NbType.section, color = c.muted, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
                SchemeList(brought, ::use, { creating = it }, { renaming = it }, { deleting = it })
            }
            Text(T("长按一个方案：改名、复制、删除"), style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 4.dp))
            // the rules of subscriptions an earlier version put into one path
            if (info.mixed > 0) {
                NbCard {
                    Text(T("有 %d 个订阅的规则混在别的方案里", info.mixed), style = NbType.body, color = c.text)
                    NbButton(T("拆成各自的方案"), { splitting = true }, Modifier.padding(top = 10.dp), kind = BtnKind.Secondary)
                }
            }
        }
    }

    creating?.let { from ->
        var name by remember(from.id) { mutableStateOf("") }
        var copy by remember(from.id) { mutableStateOf(true) }
        NbAlertDialog(
            onDismissRequest = { creating = null },
            title = { Text(T("新建方案")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    NbField(name, { name = it }, label = { Text(T("名称")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Segmented(listOf(T("复制「%s」", from.name), T("空白")), if (copy) 0 else 1, { copy = it == 0 }, height = 38.dp)
                }
            },
            confirmButton = {
                NbButton(T("新建并使用"), {
                    close {
                        creating = null
                        scope.launch { Repo.addScheme(name.trim(), if (copy) from.id else -1L).onFailure { toast.error(it.message ?: T("保存失败")) } }
                    }
                })
            },
            dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
        )
    }
    renaming?.let { s ->
        TextDialog(T("改名"), s.name, T("名称"), { renaming = null }) { v ->
            renaming = null
            if (v.isNotEmpty() && v != s.name) scope.launch { Repo.renameScheme(s.id, v).onFailure { toast.error(it.message ?: T("保存失败")) } }
        }
    }
    deleting?.let { s ->
        NbAlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(T("删除方案「%s」？", s.name)) },
            text = { Text(T("它里面的规则会一起删除。")) },
            confirmButton = {
                NbButton(T("删除"), { close { deleting = null; scope.launch { Repo.deleteScheme(s.id).onFailure { toast.error(it.message ?: T("删除失败")) } } } }, kind = BtnKind.Danger)
            },
            dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
        )
    }
    if (splitting) {
        NbAlertDialog(
            onDismissRequest = { splitting = false },
            title = { Text(T("把订阅的规则拆成各自的方案？")) },
            text = { Text(T("每个订阅的规则会搬进它自己的方案，当前方案里不再有它们。想用哪个订阅的规则，就切到它的方案。")) },
            confirmButton = {
                NbButton(T("拆分"), {
                    close {
                        splitting = false
                        scope.launch { Repo.splitSchemes().onSuccess { toast.ok(it) }.onFailure { toast.error(it.message ?: T("保存失败")) } }
                    }
                })
            },
            dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SchemeList(list: List<SchemeInfo>, onUse: (SchemeInfo) -> Unit, onCopy: (SchemeInfo) -> Unit, onRename: (SchemeInfo) -> Unit, onDelete: (SchemeInfo) -> Unit) {
    val c = Nb.c
    NbCard {
        list.forEachIndexed { i, s ->
            if (i > 0) HorizontalDivider(color = c.line, thickness = 1.dp)
            var menu by remember(s.id) { mutableStateOf(false) }
            Box {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .combinedClickable(onClick = { onUse(s) }, onLongClick = { menu = true })
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(20.dp).clip(CircleShape).border(2.dp, if (s.active) c.accent else c.muted.copy(alpha = 0.6f), CircleShape), contentAlignment = Alignment.Center) {
                        if (s.active) Box(Modifier.size(10.dp).clip(CircleShape).background(c.accent))
                    }
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(s.name, style = NbType.body, color = c.text, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            (if (s.from != 0L) T("随订阅更新") + " · " else "") + T("%d 步 · %d 条规则", s.steps, s.rules),
                            style = NbType.small, color = c.muted,
                        )
                    }
                }
                NbMenu(menu, { menu = false }) {
                    if (s.from == 0L) NbMenuItem(T("改名"), NbIcons.Edit, { menu = false; onRename(s) })
                    NbMenuItem(if (s.from != 0L) T("复制成自己的方案") else T("复制一份"), NbIcons.Copy, { menu = false; onCopy(s) })
                    if (s.from == 0L && s.id != 0L) NbMenuItem(T("删除"), NbIcons.Trash, { menu = false; onDelete(s) }, danger = true)
                }
            }
        }
    }
}
