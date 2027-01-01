package dev.efah.nextbox.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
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
 * The groups of the nodes page, opened from the group card's name: every group
 * with its node count, usage and last update (the policy groups were listed
 * first up to 2.5; since 3.0 they are the 代理组 tab of the nodes page). A tap opens one; held still a moment, a group's menu opens;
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
    /** 3.0 全部节点: whether it is what the nodes page shows, how many nodes there are, and the tap on it */
    allSelected: Boolean = false,
    allCount: Int = 0,
    onAll: (() -> Unit)? = null,
    onPolicies: () -> Unit,
    onNewGroup: () -> Unit,
    onAction: (Group, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Nb.c
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    // from the nodes in memory, so the lines under the names are complete in the page's first frame
    val allNodes by Repo.allNodes.collectAsState()
    val counts = remember(allNodes) { allNodes.groupingBy { it.groupId }.eachCount() }
    val drag = rememberDragState()
    val list = rememberLazyListState()
    var arranged by remember { mutableStateOf<List<Group>?>(null) }
    val shown = arranged ?: groups
    var menuFor by remember { mutableStateOf<Long?>(null) }
    // 3.0.5: the list pulled down at its top updates every subscription, one after the other
    // (Repo.updateAllInBackground): how far that is, and which one is being updated right now
    val updateAll by Repo.updateAll.collectAsState()
    val updating by Repo.updating.collectAsState()

    // 3.0: a page that fills the screen, not a bottom sheet. A sheet whose list can grow as tall as
    // the screen fights with the list over the same finger (see sheetListHeight in RuleSheets.kt),
    // which is why the list here used to be half a screen at most; a page scrolls like any list.
    androidx.activity.compose.BackHandler(onBack = onDismiss)
    var q by remember { mutableStateOf("") }
    val filtered = if (q.isBlank()) shown else shown.filter { it.displayName.contains(q.trim(), ignoreCase = true) }
    val canDrag = q.isBlank() && shown.size > 1
    Box(
        Modifier.fillMaxSize().background(c.bg)
            // what is under this page gets no touches
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {},
    ) {
        dev.efah.nextbox.ui.GlowBackground(strength = 0.6f)
        dev.efah.nextbox.ui.GlassScreen(header = {
            dev.efah.nextbox.ui.TopBar(T("切换订阅"), leading = { dev.efah.nextbox.ui.BarIcon(NbIcons.Back, T("返回"), onDismiss) }) {
                dev.efah.nextbox.ui.NbTextButton(T("新建分组"), onNewGroup)
            }
            if (groups.size > 6) {
                dev.efah.nextbox.ui.NbField(
                    q, { q = it }, singleLine = true,
                    placeholder = { Text(T("搜索订阅")) },
                    leadingIcon = { Icon(NbIcons.Search, null, tint = c.muted, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
                )
            }
        }) { pad ->
            val pull = dev.efah.nextbox.ui.rememberPullDown(enabled = drag.key == null && menuFor == null && updateAll == null) { Repo.updateAllInBackground() }
            dev.efah.nextbox.ui.PullHint(
                pull, T("下拉更新全部"), T("松开更新全部"), NbIcons.Refresh,
                Modifier.padding(top = pad.calculateTopPadding()),
            )
            // the way back, as the page came: the list pushed up past its end closes it
            val density = androidx.compose.ui.platform.LocalDensity.current
            val leave by androidx.compose.runtime.rememberUpdatedState(onDismiss)
            val pushUp = remember(density) {
                object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
                    val need = with(density) { 120.dp.toPx() }
                    var pushed = 0f
                    override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                        if (source != androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput) return androidx.compose.ui.geometry.Offset.Zero
                        // (what the list scrolled itself does not count: only the push it could not follow)
                        if (available.y < 0f) pushed -= available.y else if (consumed.y != 0f || available.y > 0f) pushed = 0f
                        return androidx.compose.ui.geometry.Offset.Zero
                    }
                    override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                        val go = pushed >= need
                        pushed = 0f
                        if (go) leave()
                        return androidx.compose.ui.unit.Velocity.Zero
                    }
                }
            }
            LazyColumn(
                state = list,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 16.dp,
                ),
                modifier = Modifier.fillMaxSize()
                    .nestedScroll(pushUp)
                    .nestedScroll(pull.connection)
                    .graphicsLayer { translationY = pull.offset },
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                item(key = "hint") {
                    Column {
                        // every subscription is being updated: how far it is
                        dev.efah.nextbox.ui.NbReveal(updateAll != null) {
                            val at = dev.efah.nextbox.ui.rememberLast(updateAll)
                            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                androidx.compose.material3.CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = c.accent)
                                Text(
                                    T("更新中 %d/%d", at?.first ?: 0, at?.second ?: 0), fontSize = 13.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                    color = c.accentInk, modifier = Modifier.padding(start = 10.dp),
                                )
                            }
                        }
                        Text(
                            T("共 %d 个 · 长按打开菜单，拖动排序，下拉更新全部", groups.size), style = NbType.small, color = c.muted,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                        )
                    }
                }
                if (onAll != null && q.isBlank() && groups.size > 1) {
                    item(key = "all") {
                        GroupRow(
                            NbIcons.Globe, T("全部节点"), T("%d 个订阅和分组 · %d 个节点，放在一起排序和搜索", groups.size, allCount),
                            selected = allSelected, draggable = false, onClick = onAll,
                        )
                    }
                }
                items(filtered, key = { it.id }) { g ->
                    Box(
                        Modifier.animateItem(dev.efah.nextbox.ui.Motion.base(), if (drag.key != null) null else dev.efah.nextbox.ui.Motion.itemPlacement, dev.efah.nextbox.ui.Motion.fast())
                            .dragRow(drag, g.id, shape = RoundedCornerShape(14.dp))
                            .longPressDrag(
                                drag, list, g.id, shown.map { it.id }, gap = 2.dp, enabled = canDrag,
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
                            if (g.isSubscription) NbIcons.Rss else NbIcons.Folder, g.displayName, if (g.id in updating) T("正在更新…") else if (g.updateError.isNotEmpty()) T("更新失败：%s", g.updateError) else if (g.partial != null) T("只读到一部分，原来的节点先留着") else subtitle(g, counts[g.id]),
                            selected = !showingPolicies && !allSelected && g.id == current, draggable = canDrag, onClick = { onPick(g) },
                            bad = g.updateError.isNotEmpty() && g.id !in updating,
                            warn = g.partial != null && g.updateError.isEmpty() && g.id !in updating,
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
                if (filtered.isEmpty()) {
                    item(key = "none") { dev.efah.nextbox.ui.EmptyHint(T("没有找到"), T("换个关键词试试")) }
                }
            }
        }
    }
}

/** "86 个节点 · 已用 44.7 GB / 200 GB · 3 小时前更新" */
private fun subtitle(g: Group, count: Int?): String = listOfNotNull(
    count?.let { T("%d 个节点", it) },
    g.usage?.takeIf { it.total > 0 }?.let { T("已用 %s / %s", fmtBytes(it.upload + it.download), fmtBytes(it.total)) },
    if (g.isSubscription) fmtAgo(g.updatedAt) else null,
).joinToString(" · ")

@Composable
private fun GroupRow(icon: ImageVector, title: String, subtitle: String, selected: Boolean, draggable: Boolean, bad: Boolean = false, warn: Boolean = false, onClick: () -> Unit) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(dev.efah.nextbox.ui.selColor(selected, c.accentSoft, c.accentSoft.copy(alpha = 0f)))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(11.dp)).background(dev.efah.nextbox.ui.selColor(selected, c.accent.copy(alpha = 0.22f), c.accentSoft)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.accentInk, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = NbType.bodyBold, color = dev.efah.nextbox.ui.selColor(selected, c.accentInk, c.text), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotEmpty()) Text(subtitle, style = NbType.small, color = if (bad) c.bad else if (warn) c.mid else c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        dev.efah.nextbox.ui.NbPop(selected) { Icon(NbIcons.Check, T("当前分组"), tint = c.accentInk, modifier = Modifier.padding(start = 8.dp).size(18.dp)) }
        if (draggable) Icon(NbIcons.Grip, null, tint = c.muted.copy(alpha = 0.6f), modifier = Modifier.padding(start = 8.dp).size(18.dp))
    }
}
