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
import androidx.compose.runtime.collectAsState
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
import dev.efah.nextbox.data.PolicyView
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbField
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.SectionTitle
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.policyMode
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType

/**
 * Where traffic goes, on a page of its own: the basic targets, the policy
 * groups one a row (what they are, the node they use), searchable when many,
 * and one node. A tap picks and closes it. Used for 其余流量 and the rules
 * (the chips of [TargetChips] open it).
 */
@Composable
fun TargetPickerPage(
    title: String, sub: String?, selected: String, policies: List<PolicyView>, withBlock: Boolean,
    onDismiss: () -> Unit, onPick: (String) -> Unit,
) {
    val c = Nb.c
    var query by remember { mutableStateOf("") }
    var pickNode by remember { mutableStateOf(false) }
    val q = query.trim().lowercase()
    val shown = policies.filter { q.isEmpty() || it.name.lowercase().contains(q) }
    // a tap picks: the page slides away, then the choice is taken
    val page = dev.efah.nextbox.ui.rememberCloser()
    val pick = { t: String -> page.close { onPick(t); onDismiss() } }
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
            if (policies.isNotEmpty()) {
                item("ph") {
                    SectionTitle(T("分组代理 · %d", policies.size), Modifier.padding(top = 18.dp))
                    if (policies.size > 10) {
                        NbField(query, { query = it }, Modifier.fillMaxWidth().padding(bottom = 10.dp), singleLine = true, placeholder = { Text(T("搜索分组代理")) })
                    }
                }
                item("policies") {
                    NbCard(padding = PaddingValues(0.dp)) {
                        if (shown.isEmpty()) Text(T("没有匹配的分组代理"), style = NbType.small, color = c.muted, modifier = Modifier.padding(16.dp))
                        shown.forEachIndexed { i, p ->
                            if (i > 0) RowSep()
                            val member = p.nodes.firstOrNull { it.id == p.selected }?.name
                            TargetRow(NbIcons.Layers, p.name, listOfNotNull(policyMode(p.mode), member).joinToString(" · "), selected == "policy:${p.id}") { pick("policy:${p.id}") }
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
    if (pickNode) {
        val all by Repo.allNodes.collectAsState()
        NodePicker(
            all.filter { !it.info }, title = T("指定节点"), initial = listOfNotNull(RuleUi.nodeId(selected).takeIf { it != 0L }), max = 1,
            onDismiss = { pickNode = false },
        ) { ids ->
            pickNode = false
            ids.firstOrNull()?.let { pick("node:$it") }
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
