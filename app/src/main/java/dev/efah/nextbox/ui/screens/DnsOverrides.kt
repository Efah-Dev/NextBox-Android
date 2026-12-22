package dev.efah.nextbox.ui.screens

import dev.efah.nextbox.ui.LeaveWhenEmpty
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.efah.nextbox.data.DnsOverride
import dev.efah.nextbox.data.Group
import dev.efah.nextbox.data.GroupDns
import dev.efah.nextbox.data.NbJson
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.LocalToast
import dev.efah.nextbox.ui.NavRow
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.NbLabeledField
import dev.efah.nextbox.ui.NbPop
import dev.efah.nextbox.ui.NbReveal
import dev.efah.nextbox.ui.NbSwap
import dev.efah.nextbox.ui.NbSwitch
import dev.efah.nextbox.ui.rememberCloser
import dev.efah.nextbox.ui.rememberLast
import dev.efah.nextbox.ui.selColor
import dev.efah.nextbox.ui.NbTextButton
import dev.efah.nextbox.ui.Segmented
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.buildJsonObject

/**
 * DNS 复写 (Settings.dnsOverrides): some domains get their addresses from a
 * DNS server of their own (an airport's DNS that unlocks streaming sites) or
 * fixed addresses (like a hosts file), before the remote and direct DNS.
 * Shared with NextBox for Windows through backups.
 */
@Composable
fun DnsOverridesRow(list: List<DnsOverride>) {
    var open by remember { mutableStateOf(false) }
    SetNav(T("DNS 复写"), if (list.isEmpty()) T("未设置") else T("%d 条", list.size), sub = T("指定域名改用别的 DNS 或固定 IP")) { open = true }
    if (open) DnsOverridesSheet(list) { open = false }
}

private fun split(s: String) = s.split(Regex("[\\s,，、;；]+")).map { it.trim() }.filter { it.isNotEmpty() }

/** Title and a line below it, the top of every sheet here. */
@Composable
private fun SheetHead(title: String, note: String) {
    val c = Nb.c
    Text(title, style = NbType.big, color = c.text)
    Text(note, style = NbType.small, color = c.muted, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
}

/** The two buttons at the bottom of a sheet, side by side. */
@Composable
private fun SheetButtons(secondary: String, onSecondary: () -> Unit, primary: String, onPrimary: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        NbButton(secondary, onSecondary, Modifier.weight(1f), kind = BtnKind.Secondary)
        NbButton(primary, onPrimary, Modifier.weight(1f))
    }
}

/** The list, and in its place the editor of one entry (index -1 for a new one). */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun DnsOverridesSheet(initial: List<DnsOverride>, onDismiss: () -> Unit) {
    val c = Nb.c
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    var list by remember { mutableStateOf(initial) }
    var editing by remember { mutableIntStateOf(-2) } // -2 the list, -1 a new entry, else its index
    val sel = dev.efah.nextbox.ui.rememberSelection<Int>()
    var deleting by remember { mutableStateOf(false) }
    sel.LeaveWhenEmpty(list.size)
    // the nodes each override also looks up the server name of
    var hits by remember { mutableStateOf<List<dev.efah.nextbox.data.OverrideHits>>(emptyList()) }
    androidx.compose.runtime.LaunchedEffect(list) { hits = Repo.overrideHits(list) }
    fun save(next: List<DnsOverride>) {
        list = next
        scope.launch {
            val js = NbJson.encodeToJsonElement(ListSerializer(DnsOverride.serializer()), next)
            Repo.updateSettings(buildJsonObject { put("dnsOverrides", js) }).onFailure { toast.error(it.message ?: T("保存失败")) }
        }
    }
    val sheet = rememberCloser()
    // the entry the editor is about (kept while the editor fades out)
    val editingShown = rememberLast(editing.takeIf { it != -2 }) ?: -1
    NbSheet(onDismiss, closer = sheet) {
        // the list and, in its place, the editor: one fades into the other
        NbSwap(editing != -2) { edit -> Column {
        if (edit) {
            DnsOverrideEditor(list.getOrNull(editingShown), { editing = -2 }) { o ->
                save(if (editing < 0) list + o else list.mapIndexed { j, x -> if (j == editing) o else x })
                editing = -2
            }
            return@Column
        }
        SheetHead(T("DNS 复写"), T("优先于远程 / 直连 DNS。机场提供的解锁 DNS 一般需要「经代理查询」。"))
        // 多选 (long press a row): turn several on or off, or delete them
        val indexes = list.indices.toList()
        NbReveal(sel.active) {
            val ids = sel.picked.orEmpty()
            dev.efah.nextbox.ui.SelectionBar(sel.count, sel.all(indexes), { sel.toggleAll(indexes) }, { sel.stop() }, Modifier.padding(bottom = 8.dp)) {
                dev.efah.nextbox.ui.NbTextButton(T("启用"), { save(list.mapIndexed { j, x -> if (j in ids) x.copy(disabled = false) else x }) })
                dev.efah.nextbox.ui.NbTextButton(T("停用"), { save(list.mapIndexed { j, x -> if (j in ids) x.copy(disabled = true) else x }) })
                dev.efah.nextbox.ui.BarIcon(NbIcons.Trash, T("删除"), { if (ids.isNotEmpty()) deleting = true }, tint = c.bad)
            }
        }
        if (list.isEmpty()) {
            Text(T("还没有 DNS 复写"), style = NbType.body, color = c.muted, modifier = Modifier.padding(vertical = 16.dp))
        }
        list.forEachIndexed { i, o ->
            if (i > 0) HorizontalDivider(color = c.line, thickness = 0.5.dp)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(10.dp))
                    .background(selColor(sel.has(i), c.accentSoft, c.accentSoft.copy(alpha = 0f)))
                    .combinedClickable(
                        onClick = { if (sel.active) sel.toggle(i) else editing = i },
                        onLongClick = { if (!sel.active && list.size > 1) sel.start(i) },
                    )
                    .padding(start = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                dev.efah.nextbox.ui.SelectTick(sel.active, sel.has(i))
                Column(Modifier.weight(1f)) {
                    Text(o.domains.joinToString(", "), style = NbType.bodyBold, color = if (o.disabled) c.muted else c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val to = if (o.ips.isNotEmpty()) "IP · " + o.ips.joinToString(", ") else "DNS · " + o.server + if (o.viaProxy) T(" · 经代理") else ""
                    Text(to + if (o.disabled) T(" · 已停用") else "", style = NbType.small, color = c.muted, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val n = hits.getOrNull(i)?.count ?: 0
                    if (n > 0 && !o.disabled) Text(T("含 %d 个节点", n), style = NbType.small, color = c.good)
                }
                NbPop(!sel.active) {
                    IconButton(onClick = { save(list.filterIndexed { j, _ -> j != i }) }) {
                        Icon(NbIcons.Trash, T("删除"), tint = c.muted, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        SheetButtons(T("添加"), { editing = -1 }, T("完成")) { sheet.dismiss() }
        } }
    }
    if (deleting) {
        val ids = sel.picked.orEmpty()
        dev.efah.nextbox.ui.NbAlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(T("删除 DNS 复写")) },
            text = { Text(T("确定删除选中的 %d 条 DNS 复写吗？", ids.size)) },
            confirmButton = {
                NbButton(T("删除"), {
                    close {
                        deleting = false
                        save(list.filterIndexed { j, _ -> j !in ids })
                        sel.start() // still picking among the rest (LeaveWhenEmpty ends it when none are left)
                    }
                }, kind = BtnKind.Danger)
            },
            dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
        )
    }
}

@Composable
private fun ColumnScope.DnsOverrideEditor(initial: DnsOverride?, onCancel: () -> Unit, onSave: (DnsOverride) -> Unit) {
    var kind by remember { mutableIntStateOf(if (initial?.ips?.isNotEmpty() == true) 1 else 0) }
    var domains by remember { mutableStateOf(initial?.domains?.joinToString("\n").orEmpty()) }
    var server by remember { mutableStateOf(initial?.server.orEmpty()) }
    var viaProxy by remember { mutableStateOf(initial?.viaProxy ?: true) }
    var ips by remember { mutableStateOf(initial?.ips?.joinToString("\n").orEmpty()) }
    // problems show once 保存 was tapped, under the field they are about
    var tried by remember { mutableStateOf(false) }
    val domainError = if (tried && split(domains).isEmpty()) T("至少填一个域名") else ""
    // an address the core cannot use is said here, when it is saved, not when connecting
    val serverProblem = remember(server) { runCatching { dev.efah.nextbox.nbcore.Nbcore.checkDNSServer(server.trim()) }.getOrDefault("") }
    val serverError = when {
        !tried || kind != 0 -> ""
        server.isBlank() -> T("填写 DNS 服务器地址")
        else -> serverProblem
    }
    val ipError = if (tried && kind == 1 && split(ips).isEmpty()) T("至少填一个 IP") else ""

    Text(if (initial == null) T("添加 DNS 复写") else T("编辑 DNS 复写"), style = NbType.big, color = Nb.c.text, modifier = Modifier.padding(bottom = 14.dp))
    Segmented(listOf(T("DNS 服务器"), T("固定 IP")), kind, onSelect = { kind = it }, height = 40.dp)
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        NbLabeledField(
            if (kind == 0) T("域名（含子域名）") else T("完整域名"), domains, { domains = it },
            placeholder = if (kind == 0) "netflix.com" else "nas.home.arpa", hint = T("每行一个，也可以用逗号分开"),
            error = domainError, singleLine = false, minLines = 2,
        )
        NbSwap(kind) { k ->
            if (k == 0) {
                NbLabeledField(
                    T("DNS 服务器"), server, { server = it }, placeholder = "10.8.0.53", error = serverError, mono = true,
                    hint = T("填 rcode://success 表示这些域名不解析（等于拦截）"),
                )
            } else {
                NbLabeledField("IP", ips, { ips = it }, placeholder = "192.168.1.20", hint = T("每行一个，也可以用逗号分开"), error = ipError, singleLine = false, mono = true)
            }
        }
    }
    // which nodes it also looks up the server name of, as it is typed
    var draftHits by remember { mutableStateOf<dev.efah.nextbox.data.OverrideHits?>(null) }
    androidx.compose.runtime.LaunchedEffect(kind, domains, ips) {
        kotlinx.coroutines.delay(250)
        val d = split(domains)
        draftHits = if (d.isEmpty()) null
        else Repo.overrideHits(listOf(if (kind == 0) DnsOverride(domains = d, server = "-") else DnsOverride(domains = d, ips = split(ips)))).firstOrNull()
    }
    val hitsShown = rememberLast(draftHits?.takeIf { it.count > 0 })
    NbReveal((draftHits?.count ?: 0) > 0) {
        val h = hitsShown ?: return@NbReveal
        Column(
            Modifier.fillMaxWidth().padding(top = 12.dp).clip(RoundedCornerShape(10.dp))
                .background(Nb.c.good.copy(alpha = 0.10f)).padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Text(T("也用于 %d 个节点的服务器地址", h.count), style = NbType.small.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), color = Nb.c.text)
            Text(h.names.orEmpty().joinToString(" · ") + if (h.count > h.names.orEmpty().size) " · …" else "", style = NbType.small, color = Nb.c.muted, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (kind == 0 && viaProxy) Text(T("解析节点地址时直接查询，不经代理：这时节点还没连上。"), style = NbType.small, color = Nb.c.muted)
        }
    }
    NbReveal(kind == 0) {
        // lined up with the fields (a SwitchRow is indented for cards)
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(10.dp)).clickable { viaProxy = !viaProxy }.padding(start = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(T("经代理查询"), style = NbType.body, color = Nb.c.text)
                Text(T("机场提供的解锁 DNS 一般需要打开"), style = NbType.small, color = Nb.c.muted)
            }
            NbSwitch(viaProxy, { viaProxy = it })
        }
    }
    SheetButtons(T("取消"), onCancel, T("保存")) {
        tried = true
        val ok = split(domains).isNotEmpty() && if (kind == 0) server.isNotBlank() && serverProblem.isEmpty() else split(ips).isNotEmpty()
        if (!ok) return@SheetButtons
        val base = initial ?: DnsOverride()
        onSave(
            if (kind == 0) base.copy(domains = split(domains), server = server.trim(), viaProxy = viaProxy, ips = emptyList())
            else base.copy(domains = split(domains), ips = split(ips), server = "", viaProxy = false),
        )
    }
}

/**
 * 订阅专属 DNS: the DNS a subscription names (found when it is added or
 * updated) is used for its own nodes. A switch per subscription; 编辑 for a
 * DNS of one's own, which few people need.
 */
@Composable
fun SubscriptionDnsRow(groups: List<Group>) {
    var open by remember { mutableStateOf(false) }
    val subs = groups.filter { it.isSubscription }
    val inUse = subs.count { it.dns?.isSet == true || it.autoResolver.isNotEmpty() }
    SetNav(T("订阅专属 DNS"), if (inUse > 0) T("%d 个在用", inUse) else T("未使用"), sub = T("按订阅里的配置，只用于它的节点")) { open = true }
    if (open) SubscriptionDnsSheet(subs) { open = false }
}

@Composable
private fun SubscriptionDnsSheet(subs: List<Group>, onDismiss: () -> Unit) {
    val c = Nb.c
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    var editing by remember { mutableStateOf<Group?>(null) }
    fun addrs(d: GroupDns) = listOfNotNull(
        d.remote.takeIf { it.isNotEmpty() }?.let { T("远程 %s", it) },
        d.resolver.takeIf { it.isNotEmpty() }?.let { T("节点域名 %s", it) },
    )
    val sheet = rememberCloser()
    val editingShown = rememberLast(editing)
    NbSheet(onDismiss, closer = sheet) {
        // the list and, in its place, the editor of one subscription: one fades into the other
        NbSwap(editing != null) { edit -> Column {
        if (edit) {
            val g = editing ?: editingShown ?: return@Column
            SubscriptionDnsEditor(g, { editing = null }) { remote, resolver ->
                editing = null
                scope.launch { Repo.setGroupDns(g.id, remote, resolver).onFailure { toast.error(it.message ?: T("保存失败")) } }
            }
            return@Column
        }
        SheetHead(T("订阅专属 DNS"), T("添加或更新订阅时会自动识别。只用于这个订阅的节点，不影响其他订阅。"))
        if (subs.isEmpty()) Text(T("还没有添加订阅"), style = NbType.body, color = c.muted, modifier = Modifier.padding(vertical = 12.dp))
        subs.forEachIndexed { i, g ->
            if (i > 0) HorizontalDivider(color = c.line, thickness = 0.5.dp)
            val auto = g.autoResolver
            val using = g.dns?.isSet == true || auto.isNotEmpty()
            val offered = g.suggestedDns?.isSet == true
            val (state, lines) = when {
                auto.isNotEmpty() -> T("自动使用订阅自带的 DNS 解析节点") to listOf(T("节点域名 %s", auto))
                using -> (if (g.clash?.subDns == true || g.clash?.subRemote == true) T("使用订阅自带的 DNS") else T("手动设置")) to addrs(g.dns!!) +
                    // the subscription's remote DNS is only taken when asked for
                    listOfNotNull(g.suggestedDns?.remote?.takeIf { it.isNotEmpty() && g.dns!!.remote.isEmpty() }?.let { T("订阅提供的远程 %s 未使用", it) })
                offered -> T("订阅提供了 DNS，未使用") to addrs(g.suggestedDns)
                else -> T("订阅没有提供，使用全局 DNS") to emptyList()
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(g.displayName, style = NbType.bodyBold, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(state, style = NbType.small, color = if (using) c.accentInk else c.muted)
                    lines.forEach { Text(it, style = NbType.small, color = c.muted, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                NbTextButton(T("编辑"), { editing = g })
                if (using || offered) {
                    NbSwitch(using, { on ->
                        if (on && !offered) editing = g
                        else scope.launch { Repo.useSubscriptionDns(g.id, on).onFailure { toast.error(it.message ?: T("保存失败")) } }
                    })
                }
            }
        }
        NbButton(T("完成"), { sheet.dismiss() }, Modifier.fillMaxWidth().padding(top = 16.dp))
        } }
    }
}

@Composable
private fun SubscriptionDnsEditor(g: Group, onCancel: () -> Unit, onSave: (remote: String, resolver: String) -> Unit) {
    var remote by remember { mutableStateOf(g.dns?.remote.orEmpty()) }
    var resolver by remember { mutableStateOf(g.dns?.resolver.orEmpty()) }
    SheetHead(T("订阅专属 DNS：%s", g.displayName), T("只用于这个订阅的节点：连接它的节点时代替远程 DNS，并用来解析它的节点地址。手动设置后，更新订阅不会再覆盖。"))
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        NbLabeledField(T("专属远程 DNS"), remote, { remote = it }, placeholder = "https://1.1.1.1/dns-query", hint = T("留空用全局的远程 DNS"), mono = true)
        NbLabeledField(T("节点域名解析 DNS"), resolver, { resolver = it }, placeholder = "https://223.5.5.5/dns-query", hint = T("留空用直连 DNS"), mono = true)
    }
    SheetButtons(T("取消"), onCancel, T("保存")) { onSave(remote.trim(), resolver.trim()) }
}
