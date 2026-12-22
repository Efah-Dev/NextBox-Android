package dev.efah.nextbox.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.data.Policy
import dev.efah.nextbox.data.PolicyView
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.ui.LocalBottomInset
import dev.efah.nextbox.ui.LocalToast
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbField
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.SectionTitle
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.ToastHost
import dev.efah.nextbox.ui.ToastState
import dev.efah.nextbox.ui.policyMode
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import kotlinx.coroutines.launch

/**
 * Where traffic goes, on a page of its own: the basic targets; the policy groups one a row
 * (how many nodes, how one is chosen), searchable when many, and a row that makes a new one;
 * every subscription and group as a whole; and one node. A tap picks and closes it. Used for
 * 其余流量 and the rules (the chips of [TargetChips] open it).
 *
 * The policy groups are always there, with none as well: before 3.0.3 the page then showed the
 * basic targets and one node only, and nothing said that a group can be made. A new group is
 * made in the policy editor, opened over this page; saved, it is the target chosen here.
 * "整个订阅" stands for a policy group too: all the nodes of that subscription (the core finds
 * or makes it, Repo.policyForGroup), so it is seen and changed among the policy groups later.
 */
@Composable
fun TargetPickerPage(
    title: String, sub: String?, selected: String, policies: List<PolicyView>, withBlock: Boolean,
    onDismiss: () -> Unit, onPick: (String) -> Unit,
) {
    val c = Nb.c
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val state by Repo.state.collectAsState()
    val nodes by Repo.allNodes.collectAsState()
    var query by remember { mutableStateOf("") }
    var pickNode by remember { mutableStateOf(false) }
    var newPolicy by remember { mutableStateOf(false) }
    val q = query.trim().lowercase()
    val shown = policies.filter { q.isEmpty() || it.name.lowercase().contains(q) }
    // how many nodes each subscription or group has (the lines of a subscription that are no nodes left out)
    val counts = remember(nodes) { nodes.filter { !it.info }.groupingBy { it.groupId }.eachCount() }
    // the subscription or group whose "whole" is the target now
    val wholeOf = policies.firstOrNull { it.match == "all" && selected == "policy:${it.id}" }?.groupId ?: 0L
    // a tap picks: the page slides away, then the choice is taken
    val page = dev.efah.nextbox.ui.rememberCloser()
    val pick = { t: String -> page.close { onPick(t); onDismiss() } }
    // a whole subscription: its policy group is found or made first (one tap, one group)
    var making by remember { mutableStateOf(false) }
    val pickWhole = { groupId: Long ->
        if (!making) {
            making = true
            scope.launch {
                Repo.policyForGroup(groupId)
                    .onSuccess { pick("policy:${it.id}") }
                    .onFailure { toast.error(it.message ?: T("保存失败")) }
                making = false
            }
        }
    }
    FullPage(title, onDismiss, closer = page) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
            if (sub != null) item("sub") {
                Text(sub, style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 6.dp, bottom = 12.dp))
            }
            item("basic") {
                NbCard(padding = PaddingValues(0.dp)) {
                    TargetRow(NbIcons.Globe, T("代理"), T("当前节点"), selected == "proxy") { pick("proxy") }
                    RowSep()
                    TargetRow(NbIcons.Swap, T("直连"), null, selected == "direct") { pick("direct") }
                    if (withBlock) {
                        RowSep()
                        TargetRow(NbIcons.Close, RuleUi.targetLabel("block", policies), null, selected == "block") { pick("block") }
                    }
                }
            }
            // the policy groups: always there, so that the row that makes one is
            item("ph") {
                SectionTitle(if (policies.isEmpty()) T("分组代理") else T("分组代理 · %d", policies.size), Modifier.padding(top = 18.dp))
                if (policies.size > 10) {
                    NbField(query, { query = it }, Modifier.fillMaxWidth().padding(bottom = 10.dp), singleLine = true, placeholder = { Text(T("搜索分组代理")) })
                }
            }
            item("policies") {
                NbCard(padding = PaddingValues(0.dp)) {
                    if (shown.isEmpty() && policies.isNotEmpty()) {
                        Text(T("没有匹配的分组代理"), style = NbType.small, color = c.muted, modifier = Modifier.padding(16.dp))
                        RowSep()
                    }
                    shown.forEach { p ->
                        TargetRow(NbIcons.Layers, p.name, T("%d 个节点", p.nodes.size) + " · " + policyMode(p.mode), selected == "policy:${p.id}") { pick("policy:${p.id}") }
                        RowSep()
                    }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 58.dp).clickable { newPolicy = true }.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(Modifier.size(30.dp).clip(RoundedCornerShape(10.dp)).background(c.accentSoft), contentAlignment = Alignment.Center) {
                            Icon(NbIcons.Plus, null, tint = c.accentInk, modifier = Modifier.size(17.dp))
                        }
                        Text(T("新建分组代理"), style = NbType.body, color = c.accentInk, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Icon(NbIcons.Chevron, null, tint = c.muted, modifier = Modifier.size(16.dp))
                    }
                }
            }
            // every subscription and group as a whole
            if (state.groups.isNotEmpty()) {
                item("wh") { SectionTitle(T("整个订阅 · 自动选延迟最低的"), Modifier.padding(top = 18.dp)) }
                item("whole") {
                    NbCard(padding = PaddingValues(0.dp)) {
                        state.groups.forEachIndexed { i, g ->
                            if (i > 0) RowSep()
                            TargetRow(if (g.isSubscription) NbIcons.Rss else NbIcons.Folder, g.displayName, T("%d 个节点", counts[g.id] ?: 0), wholeOf == g.id) { pickWhole(g.id) }
                        }
                    }
                }
            }
            item("node") {
                Spacer(Modifier.height(18.dp))
                NbCard(padding = PaddingValues(0.dp)) {
                    val node = selected.takeIf { it.startsWith("node:") }?.let { RuleUi.targetLabel(it, policies) }
                    TargetRow(NbIcons.Chain, T("指定节点…"), node ?: T("从节点列表里选一个"), node != null, chevron = true) { pickNode = true }
                }
            }
        }
    }
    // 新建代理组: saved, it is the target (the caller takes it at once) and the page shows it chosen
    if (newPolicy) NewPolicyPage(onDismiss = { newPolicy = false }) { saved -> onPick("policy:${saved.id}") }
    if (pickNode) {
        NodePicker(
            nodes.filter { !it.info }, title = T("指定节点"), initial = listOfNotNull(RuleUi.nodeId(selected).takeIf { it != 0L }), max = 1,
            onDismiss = { pickNode = false },
        ) { ids ->
            pickNode = false
            ids.firstOrNull()?.let { pick("node:$it") }
        }
    }
}

/**
 * The policy editor for a new group, over the page it was asked for on. That page is a window
 * of its own (FullPage), so the editor cannot be one of the app's pages under it: it gets a
 * window too, and with it what the app gives its pages (the space at the bottom, and a place
 * for its messages, which the app shows under every window). [onSaved]: the group as saved.
 */
@Composable
private fun NewPolicyPage(onDismiss: () -> Unit, onSaved: (Policy) -> Unit) {
    val page = dev.efah.nextbox.ui.rememberCloser()
    val toasts = remember { ToastState() }
    PageWindow(onDismiss, closer = page) { back ->
        val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        CompositionLocalProvider(LocalBottomInset provides navInset, LocalToast provides toasts.toaster) {
            Box(Modifier.fillMaxSize().imePadding()) {
                PolicyEditorScreen(0, onSaved = onSaved, onClose = back)
                ToastHost(toasts, Modifier.align(Alignment.BottomCenter).padding(bottom = navInset + 12.dp))
            }
        }
    }
}

@Composable
private fun RowSep() = HorizontalDivider(color = Nb.c.line, thickness = 0.5.dp, modifier = Modifier.padding(start = 56.dp))

/** One target: its icon, name and what it is, the round mark when chosen (or an arrow). */
@Composable
private fun TargetRow(icon: ImageVector, title: String, sub: String?, on: Boolean, chevron: Boolean = false, onClick: () -> Unit) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().heightIn(min = 58.dp).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(30.dp).clip(RoundedCornerShape(10.dp)).background(c.accentSoft), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.accentInk, modifier = Modifier.size(17.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = NbType.body, color = c.text, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!sub.isNullOrEmpty()) Text(sub, style = NbType.small, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (chevron) {
            Icon(NbIcons.Chevron, null, tint = c.muted, modifier = Modifier.size(16.dp))
        } else {
            Box(
                Modifier.size(20.dp).clip(CircleShape)
                    .border(dev.efah.nextbox.ui.selWidth(on, 6.dp, 2.dp), dev.efah.nextbox.ui.selColor(on, c.accent, c.line), CircleShape),
            )
        }
    }
}
