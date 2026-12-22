package dev.efah.nextbox.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.data.NbJson
import dev.efah.nextbox.data.Profile
import dev.efah.nextbox.data.protocolName
import dev.efah.nextbox.nbcore.Nbcore
import dev.efah.nextbox.ui.BarIcon
import dev.efah.nextbox.ui.Motion
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.flagOf
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer

/**
 * The words that name each country (the shared places table): a search for
 * 日本 or tokyo finds the nodes of JP, as on Windows.
 */
object Places {
    private val words: Map<String, List<String>> by lazy {
        runCatching {
            NbJson.decodeFromString(MapSerializer(String.serializer(), ListSerializer(String.serializer())), Nbcore.placeWords())
        }.getOrDefault(emptyMap())
    }

    /** The name a chip shows for a country code: its first Chinese word, or the code. */
    fun name(code: String): String = words[code]?.firstOrNull() ?: code

    /** Whether the query names the country (日本, 东京, japan, jp). */
    fun named(code: String, q: String): Boolean =
        code.equals(q, ignoreCase = true) || words[code].orEmpty().any { it.contains(q, ignoreCase = true) || q.contains(it, ignoreCase = true) && it.length >= 2 }
}

/** The quick filters under the search field: usable nodes, a region, a protocol, and where to search. */
data class SearchFilter(val usable: Boolean = false, val region: String = "", val type: String = "", val allGroups: Boolean = false) {
    val any: Boolean get() = usable || region.isNotEmpty() || type.isNotEmpty()
}

/** The nodes that match the text (name, protocol, server or region name) and the filters. */
fun searchNodes(list: List<Profile>, query: String, f: SearchFilter, server: (Profile) -> String): List<Profile> {
    val q = query.trim().lowercase()
    return list.filter { p ->
        (!f.usable || p.latency > 0) &&
            (f.region.isEmpty() || p.region == f.region) &&
            (f.type.isEmpty() || p.type == f.type) &&
            (q.isEmpty() || p.name.lowercase().contains(q) || p.type.contains(q) || server(p).lowercase().contains(q) ||
                (p.region.isNotEmpty() && Places.named(p.region, q)))
    }
}

/** The top bar while searching: the field takes its place, with the keyboard up at once. */
@Composable
fun SearchTopBar(query: String, onQuery: (String) -> Unit, onClose: () -> Unit) {
    val c = Nb.c
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().height(64.dp).padding(start = 4.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarIcon(NbIcons.Back, T("关闭搜索"), onClose)
        Row(
            Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(22.dp)).background(c.card)
                .border(1.5.dp, c.accent.copy(alpha = 0.45f), RoundedCornerShape(22.dp)).padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(NbIcons.Search, null, tint = c.muted, modifier = Modifier.size(18.dp))
            Box(Modifier.weight(1f).padding(start = 8.dp)) {
                androidx.compose.animation.AnimatedVisibility(query.isEmpty(), enter = Motion.fadeIn(), exit = Motion.fadeOut()) {
                    Text(T("名称、协议、服务器或地区"), style = NbType.body, color = c.muted, maxLines = 1)
                }
                BasicTextField(
                    query, onQuery, singleLine = true, textStyle = NbType.body.copy(color = c.text),
                    cursorBrush = SolidColor(c.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
            }
            dev.efah.nextbox.ui.NbPop(query.isNotEmpty()) { BarIcon(NbIcons.Close, T("清除"), { onQuery("") }) }
        }
    }
}

/** The quick filters (usable, regions and protocols of [from], with counts), the count found and the scope. */
@Composable
fun SearchFilters(from: List<Profile>, found: Int, f: SearchFilter, onChange: (SearchFilter) -> Unit) {
    val c = Nb.c
    val regions = remember(from) { from.filter { it.region.isNotEmpty() }.groupingBy { it.region }.eachCount().entries.sortedByDescending { it.value } }
    val types = remember(from) { from.groupingBy { it.type }.eachCount().entries.sortedByDescending { it.value } }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
    ) {
        item(key = "usable") { FilterChip(T("可用"), null, f.usable) { onChange(f.copy(usable = !f.usable)) } }
        items(regions, key = { "r" + it.key }) { (code, n) ->
            FilterChip(flagOf(code) + " " + Places.name(code), n, f.region == code) { onChange(f.copy(region = if (f.region == code) "" else code)) }
        }
        items(types, key = { "t" + it.key }) { (type, n) ->
            FilterChip(protocolName(type), n, f.type == type) { onChange(f.copy(type = if (f.type == type) "" else type)) }
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(T("找到 %d 个", found), style = NbType.small, color = c.muted, modifier = Modifier.weight(1f))
        dev.efah.nextbox.ui.NbPop(f.any) {
            Text(
                T("清除筛选"), style = NbType.small, color = c.accentInk,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onChange(SearchFilter(allGroups = f.allGroups)) }.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Text(
            if (f.allGroups) T("所有分组") + " ▾" else T("本分组") + " ▾", style = NbType.small.copy(fontWeight = FontWeight.SemiBold), color = c.accentInk,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onChange(f.copy(allGroups = !f.allGroups, region = "", type = "")) }.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun FilterChip(label: String, count: Int?, on: Boolean, onClick: () -> Unit) {
    val c = Nb.c
    val bg by animateColorAsState(if (on) c.accentSoft else c.card, Motion.base(), label = "fchip")
    val border by animateColorAsState(if (on) c.accent.copy(alpha = 0.5f) else c.line, Motion.base(), label = "fchipb")
    Row(
        Modifier.clip(RoundedCornerShape(999.dp)).background(bg).border(1.dp, border, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 13.sp, color = dev.efah.nextbox.ui.selColor(on, c.accentInk, c.text), fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
        if (count != null) Text(" $count", fontSize = 11.sp, color = c.muted, fontFamily = FontFamily.Monospace)
    }
}
