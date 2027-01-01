package dev.efah.nextbox.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.ui.BarIcon
import dev.efah.nextbox.ui.LocalBottomInset
import dev.efah.nextbox.ui.LocalToast
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbField
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.NbSwitch
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import dev.efah.nextbox.ui.TopBar
import kotlinx.coroutines.launch

/**
 * A subscription on a page of its own (3.0.6): its name, its links one a row
 * with what the last update read from each, what an update keeps, and the
 * two settings few need. Before, the links were lines of one text field in a
 * dialog.
 *
 * 3.1: the nodes the group's nodes are dialed through and leave through
 * (前置代理, 落地代理), and the common User-Agents to pick from. A group of
 * one's own is edited here too: its name and those two nodes.
 */
@Composable
fun SubscriptionEditScreen(id: Long, onClose: () -> Unit) {
    val c = Nb.c
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val state by Repo.state.collectAsState()
    // the subscription as it was when the page opened: what is typed is not lost to an update behind it
    val group = remember(id) { state.groups.firstOrNull { it.id == id } }
    if (group == null) {
        onClose()
        return
    }
    var name by remember { mutableStateOf(group.name) }
    val links = remember { mutableStateListOf<String>().apply { addAll(group.links.ifEmpty { listOf("") }) } }
    var keep by remember { mutableStateOf(group.keepWorking) }
    var dns by remember { mutableStateOf(group.dns?.resolver.orEmpty()) }
    var ua by remember { mutableStateOf(group.userAgent) }
    val sub = group.isSubscription
    var front by remember { mutableStateOf(group.front) }
    var landing by remember { mutableStateOf(group.landing) }
    var pick by remember { mutableStateOf<String?>(null) } // "front" or "landing": the node picker is open for it
    val nodes by Repo.allNodes.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    // what the last update read from a link, found by the link's text (rows come and go)
    val read = remember { group.links.withIndex().associate { (i, l) -> l to group.linkState.getOrNull(i) } }

    fun save() {
        val kept = links.map { it.trim() }.filter { it.isNotEmpty() }
        if (sub && kept.isEmpty()) {
            error = T("请填写订阅链接")
            return
        }
        if (name.isBlank()) {
            error = T("请填写名称")
            return
        }
        scope.launch {
            (if (sub) Repo.editSubscription(group, name.trim(), kept.joinToString("\n"), ua.trim(), keep) else Repo.editGroup(group, name.trim(), ""))
                .onSuccess {
                    if (front != group.front || landing != group.landing) {
                        Repo.setGroupThrough(group.id, front, landing).onFailure { toast.error(it.message ?: T("保存失败")) }
                    }
                    if (!sub) {
                        toast.ok(T("已保存"))
                        onClose()
                        return@onSuccess
                    }
                    if (dns.trim() != group.dns?.resolver.orEmpty()) {
                        Repo.setGroupDns(group.id, group.dns?.remote.orEmpty(), dns.trim()).onFailure { toast.error(it.message ?: T("保存失败")) }
                    }
                    if (kept != group.links) Repo.updateInBackground(group.id)
                    toast.ok(T("已保存"))
                    onClose()
                }
                .onFailure { error = it.message ?: T("保存失败") }
        }
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(if (sub) T("编辑订阅") else T("编辑分组"), leading = { BarIcon(NbIcons.Back, T("返回"), onClose) }) {
            NbButton(T("保存"), ::save, Modifier.padding(end = 8.dp))
        }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = LocalBottomInset.current + 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val shownError = dev.efah.nextbox.ui.rememberLast(error)
            dev.efah.nextbox.ui.NbReveal(error != null) {
                Text(shownError.orEmpty(), style = NbType.small, color = c.bad, modifier = Modifier.padding(horizontal = 4.dp))
            }
            Part(T("基本")) {
                NbField(name, { name = it }, label = { Text(T("名称")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            if (sub) Part(T("订阅链接")) {
                // the last update read only part of it (a source of nodes its configuration names did
                // not download): said until an update reads all of it. As it is now, not as it was
                // when the page opened: trying again from here changes it.
                val updating by Repo.updating.collectAsState()
                state.groups.firstOrNull { it.id == id }?.partial?.let { p ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.mid.copy(alpha = 0.14f)).padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            T("只读到一部分：%d 个来源里有 %d 个没下载到，它原来的节点先留着", p.sources, p.failed),
                            style = NbType.small, color = c.mid, modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                        )
                        dev.efah.nextbox.ui.NbTextButton(T("重试"), { Repo.updateInBackground(id) }, enabled = id !in updating)
                    }
                }
                links.forEachIndexed { i, link ->
                    LinkRow(
                        index = i, link = link, many = links.size > 1,
                        read = read[link.trim()],
                        onChange = { links[i] = it; error = null },
                        onRemove = { links.removeAt(i) },
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.clip(RoundedCornerShape(999.dp)).clickable { links.add("") }.padding(start = 2.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(NbIcons.Plus, null, tint = c.accentInk, modifier = Modifier.size(16.dp))
                        Text(T("添加链接"), style = NbType.small, color = c.accentInk, modifier = Modifier.padding(start = 6.dp))
                    }
                }
                Text(T("日期可以写 {yyyy} {mm} {dd}"), style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 4.dp))
            }
            Part(T("经过其他节点")) {
                fun nameOf(id: Long) = if (id == 0L) T("无") else nodes.firstOrNull { it.id == id }?.let { dev.efah.nextbox.ui.flagged(it.name, it.region) } ?: T("节点已不存在")
                ThroughRow(T("前置代理"), nameOf(front)) { pick = "front" }
                ThroughRow(T("落地代理"), nameOf(landing)) { pick = "landing" }
                if (front != 0L || landing != 0L) {
                    Text(
                        when {
                            front != 0L && landing != 0L -> T("先连前置，再连本组节点，最后经落地节点出去。")
                            front != 0L -> T("先连前置，再连本组节点。前置要支持 UDP，本组里走 UDP 的节点才连得上。")
                            else -> T("先连本组节点，再经落地节点出去。")
                        },
                        style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 4.dp),
                    )
                }
            }
            if (sub) Part(T("更新")) {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { keep = !keep },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(T("保留仍可用的节点"), style = NbType.body, color = c.text)
                        Text(T("上次测试通过的旧节点留下"), style = NbType.small, color = c.muted)
                    }
                    NbSwitch(keep, { keep = it }, Modifier.padding(start = 8.dp))
                }
            }
            if (sub) Part(T("高级")) {
                NbField(
                    dns, { dns = it }, label = { Text(T("节点域名 DNS（可选）")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(group.suggestedDns?.resolver?.takeIf { it.isNotEmpty() } ?: T("留空用直连 DNS")) },
                )
                Text(
                    group.suggestedDns?.resolver?.takeIf { it.isNotEmpty() && group.dns?.resolver.isNullOrEmpty() }
                        ?.let { T("订阅提供了 %s，填上就会使用。只解析这个订阅的节点地址。", it) }
                        ?: T("只解析这个订阅的节点地址。"),
                    style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 4.dp),
                )
                NbField(
                    ua, { ua = it }, label = { Text(T("User-Agent（可选）")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text(T("留空用设置里的")) },
                )
                UaChoices(ua) { ua = it }
                Text(T("只用于下载这个订阅。"), style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 4.dp))
            }
        }
    }
    // 前置 / 落地: one node of any group, none when nothing is ticked
    pick?.let { which ->
        val other = if (which == "front") landing else front
        val now = if (which == "front") front else landing
        NodePicker(
            nodes.filter { !it.isChain && !it.info && it.id != other },
            title = if (which == "front") T("前置代理") else T("落地代理"),
            initial = listOfNotNull(now.takeIf { it != 0L }), max = 1,
            onDismiss = { pick = null },
        ) { ids ->
            if (which == "front") front = ids.firstOrNull() ?: 0L else landing = ids.firstOrNull() ?: 0L
            pick = null
        }
    }
}
/** 前置代理 / 落地代理: the label, the node chosen, and the way to the picker. */
@Composable
private fun ThroughRow(label: String, value: String, onClick: () -> Unit) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = NbType.body, color = c.text)
        Text(
            value, style = NbType.body, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f).padding(start = 12.dp),
        )
        Icon(NbIcons.Chevron, null, tint = c.muted, modifier = Modifier.padding(start = 4.dp).size(18.dp))
    }
}

/** The User-Agents subscriptions commonly ask for; "" follows the one of the settings. */
internal val commonUserAgents = listOf("" to "跟随设置", "clash-verge/v2.4.2" to "Clash Verge", "clash.meta" to "Clash Meta", "sing-box" to "sing-box", "v2rayN" to "v2rayN")

/** The common User-Agents as chips under the field; the one in the field is marked. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun UaChoices(current: String, onPick: (String) -> Unit) {
    val c = Nb.c
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        commonUserAgents.forEach { (value, label) ->
            val on = current.trim() == value
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .then(if (on) Modifier.background(c.accentSoft) else Modifier.background(c.line.copy(alpha = 0.5f)))
                    .clickable { onPick(value) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text(if (value.isEmpty()) T(label) else label, style = NbType.small, color = if (on) c.accentInk else c.text)
            }
        }
    }
}

/** One link: its field, the cross that takes it away, and under it what the last update read from it. */
@Composable
private fun LinkRow(index: Int, link: String, many: Boolean, read: dev.efah.nextbox.data.LinkState?, onChange: (String) -> Unit, onRemove: () -> Unit) {
    val c = Nb.c
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            NbField(
                link, onChange,
                label = { Text(if (many) T("链接 %d", index + 1) else T("链接")) },
                placeholder = { Text("https://") },
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = c.text),
                maxLines = 3,
                modifier = Modifier.weight(1f),
            )
            if (many) {
                Box(
                    Modifier.padding(start = 6.dp).size(36.dp).clip(CircleShape).clickable(onClick = onRemove),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(NbIcons.Close, T("删除这条链接"), tint = c.muted, modifier = Modifier.size(18.dp))
                }
            }
        }
        // a dated link: the address it is read from today
        val today = remember(link) { Repo.linkToday(link) }
        val note = when {
            read != null && read.error.isNotEmpty() -> T("上次读取失败：%s", read.error)
            read != null && many && read.partial != null -> T("%d 个节点", read.nodes) + " · " + T("只读到一部分")
            read != null && many -> T("%d 个节点", read.nodes)
            else -> ""
        }
        if (note.isNotEmpty()) {
            Text(
                note, style = NbType.small, color = if (read?.error?.isNotEmpty() == true) c.bad else if (read?.partial != null) c.mid else c.muted,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp, top = 4.dp),
            )
        }
        if (today.isNotEmpty()) {
            Text(
                T("今天读取：%s", today), style = NbType.small, color = c.muted,
                maxLines = 2, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.padding(start = 4.dp, top = 4.dp),
            )
        }
    }
}

/** A card with its caption, as on the node's page. */
@Composable
private fun Part(title: String, content: @Composable ColumnScope.() -> Unit) {
    NbCard {
        Text(title, style = NbType.section, color = Nb.c.muted, modifier = Modifier.padding(bottom = 10.dp))
        Column(Modifier.animateContentSize(dev.efah.nextbox.ui.Motion.settle()), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}
