package dev.efah.nextbox.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.data.Policy
import dev.efah.nextbox.data.PolicyNode
import dev.efah.nextbox.data.Profile
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.ui.BarIcon
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.Chip
import dev.efah.nextbox.ui.flagged
import dev.efah.nextbox.ui.flagOf
import dev.efah.nextbox.ui.GlassScreen
import dev.efah.nextbox.ui.LocalBottomInset
import dev.efah.nextbox.ui.LocalToast
import dev.efah.nextbox.ui.NbAlertDialog
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbField
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.Segmented
import dev.efah.nextbox.ui.NbSwap
import dev.efah.nextbox.ui.selColor
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import dev.efah.nextbox.ui.TopBar
import kotlinx.coroutines.launch

/**
 * A policy group ("分组代理"): nodes chosen by region, keyword or by hand, or all the nodes of
 * one subscription or group, used automatically (the fastest) or as picked. Rules can send
 * traffic to it. [onSaved] gets the group as it was saved, before [onClose] (a new one made
 * from the page where a rule's target is chosen).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PolicyEditorScreen(id: Long, onSaved: ((Policy) -> Unit)? = null, onClose: () -> Unit) {
    val c = Nb.c
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val state by Repo.state.collectAsState()
    val policies by Repo.policies.collectAsState()
    val existing = policies.firstOrNull { it.id == id }
    var p by remember { mutableStateOf(existing?.toPolicy() ?: Policy(name = "", match = "manual", mode = "auto")) }
    var preview by remember { mutableStateOf<List<PolicyNode>>(emptyList()) }
    var allRegions by remember { mutableStateOf(false) }
    var pickNodes by remember { mutableStateOf(false) }
    var all by remember { mutableStateOf<List<Profile>>(emptyList()) }
    var confirmDelete by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { all = Repo.allProfiles() }
    LaunchedEffect(p) { preview = Repo.previewPolicy(p) }

    GlassScreen(header = {
        TopBar(if (id == 0L) T("新建分组代理") else T("编辑分组代理"), leading = { BarIcon(NbIcons.Back, T("返回"), onClose) }) {
            if (id != 0L) BarIcon(NbIcons.Trash, T("删除"), tint = c.bad) { confirmDelete = true }
        }
    }) { pad ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = LocalBottomInset.current + 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            NbField(p.name, { p = p.copy(name = it) }, label = { Text(T("名称")) }, placeholder = { Text(T("例如：日本自动")) }, singleLine = true, modifier = Modifier.fillMaxWidth())

            Text(T("从哪些节点里选"), style = NbType.section, color = c.muted, modifier = Modifier.padding(start = 4.dp))
            // "all": every node of one subscription or group (what 整个订阅 of a rule's target makes)
            val matches = listOf("manual", "country", "keyword", "all")
            Segmented(listOf(T("手动挑选"), T("按地区"), T("按关键字"), T("整个分组")), matches.indexOf(p.match).coerceAtLeast(0), onSelect = { p = p.copy(match = matches[it]) })
            NbSwap(p.match) { match -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when (match) {
                "country" -> {
                    // the regions the nodes (of the chosen group) are in, most nodes first;
                    // every other region is one tap further, in a searchable list
                    val counts = all.filter { !it.isChain && it.region.isNotEmpty() && (p.groupId == 0L || it.groupId == p.groupId) }
                        .groupingBy { it.region }.eachCount()
                    val names = Repo.places.associate { it.code to it.name }
                    val tiles = counts.entries.sortedWith(compareBy({ -it.value }, { it.key })).map { it.key }
                        .let { if (p.country.isNotEmpty() && p.country !in it) listOf(p.country) + it else it }
                    if (tiles.isNotEmpty()) {
                        RegionGrid(tiles, names, counts, p.country) { p = p.copy(country = it) }
                    }
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
                            .border(1.dp, c.line, RoundedCornerShape(14.dp)).clickable { allRegions = true }.padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (tiles.isEmpty()) T("选择地区") else T("其他地区"),
                            style = NbType.body, color = c.accentInk, modifier = Modifier.weight(1f),
                        )
                        Text(T("%d 个地区", Repo.places.size), style = NbType.small, color = c.muted)
                        Icon(NbIcons.Chevron, null, tint = c.muted, modifier = Modifier.padding(start = 4.dp).size(18.dp))
                    }
                    Text(T("按节点名称识别地区，例如「东京」「JP」和国旗。"), style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 4.dp))
                }
                // (the core's rule: nbcore previewPolicy lists what it finds, below)
                "keyword" -> NbField(
                    p.keyword, { p = p.copy(keyword = it) }, singleLine = true,
                    label = { Text(T("关键字")) }, placeholder = { Text("IPLC，专线") },
                    supportingText = { Text(T("多个词用逗号隔开表示任意一个；一个词里的空格表示同时满足；可以写地区，如 JP、日本")) },
                    modifier = Modifier.fillMaxWidth(),
                )
                // nothing more to choose: the subscription or group, below
                "all" -> {}
                else -> NbButton(if (p.members.isEmpty()) T("选择节点") else T("已选 %d 个节点，点击修改", p.members.size), { pickNodes = true }, Modifier.fillMaxWidth())
            }

            if (match != "manual") {
                Text(if (match == "all") T("用哪个订阅或分组的全部节点") else T("只在这个订阅或分组里找"), style = NbType.section, color = c.muted, modifier = Modifier.padding(start = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // (all the nodes of one: there has to be one; saving without says 请选择分组)
                    if (match != "all") Chip(T("所有分组"), p.groupId == 0L, onClick = { p = p.copy(groupId = 0) })
                    state.groups.forEach { g -> Chip(g.displayName, p.groupId == g.id, onClick = { p = p.copy(groupId = g.id) }) }
                }
            }
            } }

            Text(T("怎么选"), style = NbType.section, color = c.muted, modifier = Modifier.padding(start = 4.dp))
            val modes = listOf("auto", "speed", "fallback", "select")
            Segmented(listOf(T("延迟最低"), T("下载最快"), T("按顺序"), T("手动选择")), modes.indexOf(p.mode).coerceAtLeast(0), onSelect = {
                val m = modes[it]
                // 下载最快 tests at 21:00 each day unless told otherwise
                p = if (m == "speed" && p.mode != "speed" && p.schedule != "daily") p.copy(mode = m, schedule = "daily", times = p.times.ifEmpty { listOf("21:00") }) else p.copy(mode = m)
            })
            NbSwap(p.mode) { mode -> Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (mode == "select") {
                Text(T("在下面的列表里点一个节点。"), style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 4.dp))
            } else {
                Text(
                    when (mode) {
                        "speed" -> T("测下载速度，用下载最快的节点。测下载会用掉一些流量，建议每天测一两次。")
                        "fallback" -> T("用排在最前、可用的节点；前面的节点恢复后自动换回去（同 Clash 的 fallback）。")
                        else -> T("测延迟，用延迟最低的节点；当前节点不可用时立即换掉。")
                    },
                    style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 4.dp),
                )
                // when the group tests its members (Policy.schedule / interval / times, shared with Windows)
                Text(T("测试时间"), style = NbType.section, color = c.muted, modifier = Modifier.padding(start = 4.dp))
                Segmented(listOf(T("按间隔"), T("每天定时")), if (p.schedule == "daily") 1 else 0, onSelect = {
                    p = if (it == 1) p.copy(schedule = "daily", times = p.times.ifEmpty { listOf("21:00") }) else p.copy(schedule = "")
                })
                if (p.schedule == "daily") {
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    androidx.compose.foundation.layout.FlowRow(
                        Modifier.fillMaxWidth().padding(start = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        dev.efah.nextbox.ui.dailyTimes(p.times).forEach { t ->
                            Chip("$t  ✕", true, onClick = { p = p.copy(times = dev.efah.nextbox.ui.dailyTimes(p.times) - t) })
                        }
                        Chip(T("＋ 添加时间"), false, onClick = {
                            android.app.TimePickerDialog(ctx, { _, h, m ->
                                val t = "%02d:%02d".format(h, m)
                                p = p.copy(times = dev.efah.nextbox.ui.dailyTimes(p.times + t))
                            }, 21, 0, true).show()
                        })
                    }
                    Text(
                        T("每天到了这些时间测一次；那时没有连接就跳过，手机休眠时系统可能会推迟几分钟。切换网络后会立即测一次延迟。点时间可以删掉。"),
                        style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 4.dp),
                    )
                } else {
                    val min = if (mode == "speed") 30 else 1
                    val every = maxOf(min, if (p.interval > 0) p.interval else 10)
                    Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(T("测试间隔"), style = NbType.section, color = c.muted, modifier = Modifier.weight(1f))
                        dev.efah.nextbox.ui.NbStepper(
                            every, steps = if (mode == "speed") listOf(30, 60, 120, 180, 360, 720) else listOf(3, 5, 10, 15, 30, 60), range = min..1440,
                            label = { T("%d 分钟", it) }, inputTitle = T("间隔（分钟）"),
                            onChange = { p = p.copy(interval = it) },
                        )
                    }
                    Text(
                        T("连接期间按这个间隔测一次组内节点；换网络后会马上测一次。间隔越短越耗电，建议不低于 5 分钟。点中间的数字可以直接输入。"),
                        style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 4.dp),
                    )
                }
                if (mode == "speed") {
                    // a download test takes the members with the lowest latency
                    val top = if (p.speedTop > 0) p.speedTop else 5
                    val perNode = remember { Repo.speedLimits().second }
                    Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(T("测下载的节点数"), style = NbType.section, color = c.muted, modifier = Modifier.weight(1f))
                        dev.efah.nextbox.ui.NbStepper(
                            top, steps = listOf(3, 5, 8, 10), range = 1..20,
                            label = { T("前 %d 个", it) }, inputTitle = T("测下载的节点数"),
                            onChange = { p = p.copy(speedTop = it) },
                        )
                    }
                    Text(
                        T("先测全部节点的延迟，再对延迟最低的 %d 个测下载速度。每次最多用 %d MB 流量（%d 个加正在用的节点，每个 %d MB，大小在「设置 → 测速」里改）。新节点要比正在用的快 20%% 以上才切换。", top, (top + 1) * perNode, top, perNode),
                        style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 4.dp),
                    )
                }
                // 3.0.6: not the nodes with a security hint
                Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(T("跳过有安全提示的节点"), style = NbType.section, color = c.muted)
                        Text(T("未加密、跳过证书验证或加密方式过时的节点"), style = NbType.small, color = c.muted)
                    }
                    dev.efah.nextbox.ui.NbSwitch(p.skipRisky, { p = p.copy(skipRisky = it) }, Modifier.padding(start = 8.dp))
                }
            }
            } }

            Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(T("现在的节点 · %d 个", preview.size), style = NbType.section.copy(fontWeight = FontWeight.Bold), color = c.text)
                if (p.match != "manual") Text(T("订阅更新后自动跟着变"), style = NbType.small, color = c.muted)
            }
            if (preview.isNotEmpty()) {
                NbCard(padding = PaddingValues(0.dp)) {
                    preview.take(30).forEachIndexed { i, n ->
                        if (i > 0) HorizontalDivider(color = c.line, thickness = 1.dp, modifier = Modifier.padding(start = 16.dp))
                        val chosen = p.mode == "select" && (p.selected == n.id || (p.selected == 0L && i == 0))
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .clickable(enabled = p.mode == "select") { p = p.copy(selected = n.id) }
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(flagged(n.name, n.region), style = NbType.body.copy(fontSize = 14.sp), color = c.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            dev.efah.nextbox.ui.NbPop(chosen) {
                                Text(
                                    T("正在用"), color = c.accentInk, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(end = 8.dp).clip(RoundedCornerShape(7.dp)).background(c.accentSoft).padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                            LatencyText(n.latency)
                        }
                    }
                }
                if (preview.size > 30) Text(T("还有 %d 个没有列出", preview.size - 30), style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 4.dp))
            }

            NbButton(T("保存"), {
                    scope.launch {
                        Repo.savePolicy(if (p.mode == "select") p.copy(skipRisky = false) else p).onSuccess { saved -> onSaved?.invoke(saved); onClose() }.onFailure { toast.error(it.message ?: T("保存失败")) }
                    }
                }, Modifier.fillMaxWidth().height(50.dp))
        }
    }

    if (pickNodes) {
        NodePicker(all, title = T("选择节点"), initial = p.members, onDismiss = { pickNodes = false }) { ids ->
            // members keep the order of the node lists
            p = p.copy(members = all.map { it.id }.filter { it in ids })
            pickNodes = false
        }
    }

    if (allRegions) {
        RegionPage(p.country, onDismiss = { allRegions = false }) {
            p = p.copy(country = it)
            allRegions = false
        }
    }

    if (confirmDelete) {
        NbAlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(T("删除分组代理")) },
            text = {
                Text(
                    if ((existing?.rules ?: 0) > 0) T("有 %d 条规则用到它，删除后改走首页选中的节点。", existing?.rules ?: 0) else T("确定删除“%s”吗？", p.name),
                )
            },
            confirmButton = {
                NbButton(T("删除"), {
                    close {
                        confirmDelete = false
                        scope.launch { Repo.deletePolicy(id).onSuccess { onClose() } }
                    }
                }, kind = BtnKind.Danger)
            },
            dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
        )
    }
}

/** The regions the nodes are in, as tiles of three: flag, name, how many nodes. */
@Composable
private fun RegionGrid(codes: List<String>, names: Map<String, String>, counts: Map<String, Int>, selected: String, onPick: (String) -> Unit) {
    val c = Nb.c
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        codes.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { code ->
                    val on = code == selected
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                            .background(selColor(on, c.accentSoft, c.card))
                            .border(if (on) 1.5.dp else 1.dp, selColor(on, c.accent, c.cardBorder), RoundedCornerShape(16.dp))
                            .clickable { onPick(code) }.padding(vertical = 10.dp, horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        dev.efah.nextbox.ui.FlagText(flagOf(code).ifEmpty { code }, fontSize = 26.sp)
                        Text(
                            names[code] ?: code, style = NbType.body.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = selColor(on, c.accentInk, c.text), fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                        Text(
                            (counts[code] ?: 0).let { if (it == 0) T("暂无节点") else T("%d 个节点", it) },
                            style = NbType.small.copy(fontSize = 11.5.sp), color = c.muted, maxLines = 1,
                        )
                    }
                }
                // keep the last row's tiles the same width
                repeat(3 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/** Every region a policy group can match, searchable by name or code; a tap picks one. */
@Composable
private fun RegionPage(selected: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val c = Nb.c
    var query by remember { mutableStateOf("") }
    val q = query.trim().lowercase()
    val shown = Repo.places.filter { q.isEmpty() || it.name.lowercase().contains(q) || it.code.lowercase().contains(q) }
    // a page of its own: a long list in a bottom sheet fights the sheet over every swipe
    // (a tap picks: the page slides away, then the region is taken)
    val page = dev.efah.nextbox.ui.rememberCloser()
    PickerPage(T("选择地区"), 0, onDone = onDismiss, onDismiss = onDismiss, closer = page) {
        NbField(
            query, { query = it }, singleLine = true, placeholder = { Text(T("搜索地区，例如 日本 或 JP")) },
            leadingIcon = { Icon(NbIcons.Search, null, tint = c.muted) },
            shape = RoundedCornerShape(22.dp), modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
        )
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp)) {
            LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp)) {
                items(shown, key = { it.code }) { pl ->
                    val on = pl.code == selected
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp))
                            .background(if (on) c.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable { page.close { onPick(pl.code) } }.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        dev.efah.nextbox.ui.FlagText(flagOf(pl.code), Modifier.padding(end = 12.dp), fontSize = 22.sp)
                        Text(pl.name, style = NbType.body, color = if (on) c.accentInk else c.text, modifier = Modifier.weight(1f))
                        Text(pl.code, style = NbType.small, color = c.muted)
                    }
                }
            }
        }
    }
}
