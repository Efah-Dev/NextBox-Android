package dev.efah.nextbox.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.data.Group
import dev.efah.nextbox.data.PolicyView
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.ui.LocalToast
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.NbMenu
import dev.efah.nextbox.ui.NbMenuItem
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.dragRow
import dev.efah.nextbox.ui.fmtAgo
import dev.efah.nextbox.ui.fmtBytes
import dev.efah.nextbox.ui.longPressDrag
import dev.efah.nextbox.ui.rememberDragState
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import kotlinx.coroutines.launch

/**
 * The groups of the nodes page, opened from its title: 分组代理 first (when
 * there are policy groups), then every group with its node count, usage and
 * last update. A tap opens one; held still a moment, a group's menu opens;
 * held and moved, it is dragged to another place.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GroupSheet(
    groups: List<Group>,
    current: Long,
    showingPolicies: Boolean,
    policies: List<PolicyView>,
    usedPolicy: Long,
    onPick: (Group) -> Unit,
    onPolicies: () -> Unit,
    onNewGroup: () -> Unit,
    onAction: (Group, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Nb.c
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val counts by produceState(emptyMap<Long, Int>()) { value = Repo.allProfiles().groupingBy { it.groupId }.eachCount() }
    val drag = rememberDragState()
    val list = rememberLazyListState()
    var arranged by remember { mutableStateOf<List<Group>?>(null) }
    val shown = arranged ?: groups
    var menuFor by remember { mutableStateOf<Long?>(null) }

    NbSheet(onDismiss, scroll = false) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(T("切换分组"), style = NbType.title.copy(fontSize = 19.sp), color = c.text, modifier = Modifier.weight(1f))
            Text(
                T("新建分组"), style = NbType.small, color = c.accentInk,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onNewGroup).padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
        if (policies.isNotEmpty()) {
            val used = policies.firstOrNull { it.id == usedPolicy }
            GroupRow(
                NbIcons.Layers, T("分组代理"),
                if (used != null) T("%d 个 · 正在用「%s」", policies.size, used.name) else T("%d 个分组代理", policies.size),
                selected = showingPolicies, draggable = false, onClick = onPolicies,
            )
            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp).height(1.dp).background(c.line))
        }
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxWidth().height(sheetListHeight(0.5f, 480.dp)).staysInSheet(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(shown, key = { it.id }) { g ->
                Box(
                    Modifier.animateItem(placementSpec = if (drag.key != null) null else androidx.compose.animation.core.spring())
                        .dragRow(drag, g.id, shape = RoundedCornerShape(14.dp))
                        .longPressDrag(
                            drag, list, g.id, shown.map { it.id }, gap = 2.dp, enabled = shown.size > 1,
                            onMove = { from, to -> arranged = shown.toMutableList().also { it.add(to, it.removeAt(from)) } },
                            onDrop = {
                                val ids = arranged?.map { it.id }
                                if (ids != null && ids != groups.map { it.id }) {
                                    scope.launch {
                                        Repo.reorderGroups(ids).onFailure { toast.error(it.message ?: T("保存失败")) }
                                        arranged = null
                                    }
                                } else {
                                    arranged = null
                                }
                            },
                            onHold = { menuFor = g.id },
                        ),
                ) {
                    GroupRow(
                        if (g.isSubscription) NbIcons.Rss else NbIcons.Folder, g.displayName, subtitle(g, counts[g.id]),
                        selected = !showingPolicies && g.id == current, draggable = shown.size > 1, onClick = { onPick(g) },
                    )
                    NbMenu(menuFor == g.id, { menuFor = null }, offset = DpOffset(24.dp, 0.dp)) {
                        if (g.default) {
                            NbMenuItem(T("测速这个分组"), NbIcons.Bolt, { menuFor = null; onAction(g, "test") })
                        } else {
                            GroupMenuItems(g, { menuFor = null }) { onAction(g, it) }
                        }
                    }
                }
            }
        }
        Text(
            T("长按分组打开菜单，按住拖动可以排序"), style = NbType.small, color = c.muted,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

/** "86 个节点 · 已用 44.7 GB / 200 GB · 3 小时前更新" */
private fun subtitle(g: Group, count: Int?): String = listOfNotNull(
    count?.let { T("%d 个节点", it) },
    g.usage?.takeIf { it.total > 0 }?.let { T("已用 %s / %s", fmtBytes(it.upload + it.download), fmtBytes(it.total)) },
    if (g.isSubscription) fmtAgo(g.updatedAt) else null,
).joinToString(" · ")

@Composable
private fun GroupRow(icon: ImageVector, title: String, subtitle: String, selected: Boolean, draggable: Boolean, onClick: () -> Unit) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(if (selected) c.accentSoft else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(if (selected) c.accent.copy(alpha = 0.22f) else c.accentSoft), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.accentInk, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = NbType.bodyBold, color = if (selected) c.accentInk else c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotEmpty()) Text(subtitle, style = NbType.small, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (selected) Icon(NbIcons.Check, T("当前分组"), tint = c.accentInk, modifier = Modifier.padding(start = 8.dp).size(18.dp))
        if (draggable) Icon(NbIcons.Grip, null, tint = c.muted.copy(alpha = 0.6f), modifier = Modifier.padding(start = 8.dp).size(18.dp))
    }
}
