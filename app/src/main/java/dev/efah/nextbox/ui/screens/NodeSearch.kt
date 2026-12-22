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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.text.style.TextOverflow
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
import dev.efah.nextbox.ui.nbItem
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
    fun named(code: String, q: String): Boolean = code.equals(q, ignoreCase = true) || names(words[code].orEmpty(), q)

    private fun names(of: List<String>, q: String): Boolean = of.any { it.contains(q, ignoreCase = true) || q.contains(it, ignoreCase = true) && it.length >= 2 }

    /**
     * The countries one of whose words names the query: [named] for all of them at once. A
     * search asks this once for each word typed, not once for each node.
     */
    fun codesNamed(q: String): Set<String> = words.entries.filter { names(it.value, q) }.mapTo(HashSet()) { it.key }
}

/**
 * What is typed into a search for nodes, taken apart once (and not for every node; a list has
 * thousands). The rule of NextBox for Windows: a comma (also ， ; ； |) is between terms, and a
 * node is found when it matches any of them; inside a term the words between spaces must all
 * match. "JP,SG,TW,HK" is the nodes of four regions, "香港 IEPL" the ones with both words. A
 * word matches when it is in the name, the protocol or the server of the node (the case does
 * not matter), or names its region ([Places.named]: "JP" finds a node that only says 东京).
 */
class NodeQuery(text: String) {
    /** One of the alternatives: [text] as it was typed (its chip), [key] to tell it from the others. */
    class Term internal constructor(val text: String, val key: String, internal val words: List<Word>) {
        internal fun matches(node: Hay): Boolean = words.all { node.has(it) }
    }

    /** A word in lower case, and the regions it names by a place word. */
    internal class Word(val text: String) {
        val regions: Set<String> = Places.codesNamed(text)
    }

    /** A node as the words look at it: its name and server in lower case, made once (the server only when a word gets that far). */
    internal class Hay(private val p: Profile, private val serverOf: (Profile) -> String) {
        private val name = p.name.lowercase()
        private var server: String? = null

        fun has(w: Word): Boolean {
            if (name.contains(w.text) || p.type.contains(w.text)) return true
            if (p.region.isNotEmpty() && (p.region.equals(w.text, ignoreCase = true) || p.region in w.regions)) return true
            val s = server ?: serverOf(p).lowercase().also { server = it }
            return s.contains(w.text)
        }
    }

    /** The terms, each one once; none: everything matches. */
    val terms: List<Term> = text.split(',', '，', ';', '；', '|').mapNotNull { part ->
        // any white space parts the words (a full-width one too)
        val typed = part.split(' ', '\t', '\n', '\u3000', '\u00a0').filter { it.isNotEmpty() }
        if (typed.isEmpty()) null else Term(typed.joinToString(" "), typed.joinToString(" ") { it.lowercase() }, typed.map { Word(it.lowercase()) })
    }.distinctBy { it.key }

    /** Every word typed, in lower case (what a row marks in the name of its node). */
    val words: List<String> = terms.flatMap { t -> t.words.map { it.text } }.distinct()

    /** Whether the node matches one of the terms (or nothing was typed); [server] gives its "host:port". */
    fun matches(p: Profile, server: (Profile) -> String): Boolean {
        if (terms.isEmpty()) return true
        val node = Hay(p, server)
        return terms.any { it.matches(node) }
    }
}

/**
 * The quick filters under the search field: usable nodes, a region, a protocol, and where to
 * search. [term]: the one of several terms that is looked at alone (a tap on its chip; its
 * [NodeQuery.Term.key]), "" for all of them. One that is no longer among the terms counts as "".
 */
data class SearchFilter(val usable: Boolean = false, val region: String = "", val type: String = "", val allGroups: Boolean = false, val term: String = "") {
    val any: Boolean get() = usable || region.isNotEmpty() || type.isNotEmpty()
}

/** What a search found: the nodes, and how many each term of the query finds (under the same filters). */
class SearchResult(val nodes: List<Profile>, val counts: List<Int>)

/** The nodes that match the query (any of its terms, or the one looked at alone) and the filters. */
fun searchNodes(list: List<Profile>, query: NodeQuery, f: SearchFilter, server: (Profile) -> String): SearchResult {
    val terms = query.terms
    val only = if (f.term.isEmpty()) -1 else terms.indexOfFirst { it.key == f.term }
    val counts = IntArray(terms.size)
    val found = ArrayList<Profile>()
    for (p in list) {
        if (f.usable && p.latency <= 0) continue
        if (f.region.isNotEmpty() && p.region != f.region) continue
        if (f.type.isNotEmpty() && p.type != f.type) continue
        if (terms.isEmpty()) {
            found.add(p)
            continue
        }
        val node = NodeQuery.Hay(p, server)
        var take = false
        for (i in terms.indices) {
            if (!terms[i].matches(node)) continue
            counts[i]++
            if (only < 0 || only == i) take = true
        }
        if (take) found.add(p)
    }
    return SearchResult(found, counts.asList())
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
                    // short enough for a narrow phone: what else a word is looked for in (protocol, server) is not said
                    Text(T("名称、地区等；多个词用逗号隔开"), style = NbType.body, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

/**
 * The quick filters (usable, regions and protocols of [from], with counts), the count found and
 * the scope. Several [terms] typed: before the filters one chip for each with the number it
 * finds ([counts]); a tap looks at that term alone, another tap at all of them again.
 */
@Composable
fun SearchFilters(from: List<Profile>, found: Int, f: SearchFilter, terms: List<NodeQuery.Term>, counts: List<Int>, onChange: (SearchFilter) -> Unit) {
    val c = Nb.c
    val regions = remember(from) { from.filter { it.region.isNotEmpty() }.groupingBy { it.region }.eachCount().entries.sortedByDescending { it.value } }
    val types = remember(from) { from.groupingBy { it.type }.eachCount().entries.sortedByDescending { it.value } }
    val several = terms.size > 1
    val row = rememberLazyListState()
    // The chips of the terms come in before the first filter, and a lazy row keeps the item it
    // began with in view (by its key): they would arrive out of sight on its left. So the row
    // is told to begin with them, in the same pass that lays them out (they still fade in).
    val had = remember { booleanArrayOf(several) }
    SideEffect {
        if (several && !had[0]) row.requestScrollToItem(0)
        had[0] = several
    }
    // The chips come, go and make room in this row (nbItem): the header keeps its height, by
    // which the list under it is laid out.
    LazyRow(
        state = row,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
    ) {
        if (several) {
            itemsIndexed(terms, key = { _, t -> "q" + t.key }) { i, t ->
                FilterChip(t.text, counts.getOrElse(i) { 0 }, f.term == t.key, nbItem()) { onChange(f.copy(term = if (f.term == t.key) "" else t.key)) }
            }
            // a line between what was typed and the filters
            item(key = "terms-end") { Box(nbItem().padding(horizontal = 2.dp).size(1.dp, 18.dp).background(c.line)) }
        }
        item(key = "usable") { FilterChip(T("可用"), null, f.usable, nbItem()) { onChange(f.copy(usable = !f.usable)) } }
        items(regions, key = { "r" + it.key }) { (code, n) ->
            FilterChip(flagOf(code) + " " + Places.name(code), n, f.region == code, nbItem()) { onChange(f.copy(region = if (f.region == code) "" else code)) }
        }
        items(types, key = { "t" + it.key }) { (type, n) ->
            FilterChip(protocolName(type), n, f.type == type, nbItem()) { onChange(f.copy(type = if (f.type == type) "" else type)) }
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(T("找到 %d 个", found), style = NbType.small, color = c.muted, modifier = Modifier.weight(1f))
        dev.efah.nextbox.ui.NbPop(f.any) {
            Text(
                T("清除筛选"), style = NbType.small, color = c.accentInk,
                // (the term looked at alone is not a filter: it stays)
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onChange(SearchFilter(allGroups = f.allGroups, term = f.term)) }.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Text(
            if (f.allGroups) T("所有分组") + " ▾" else T("本分组") + " ▾", style = NbType.small.copy(fontWeight = FontWeight.SemiBold), color = c.accentInk,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onChange(f.copy(allGroups = !f.allGroups, region = "", type = "")) }.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun FilterChip(label: String, count: Int?, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Nb.c
    val bg by animateColorAsState(if (on) c.accentSoft else c.card, Motion.base(), label = "fchip")
    val border by animateColorAsState(if (on) c.accent.copy(alpha = 0.5f) else c.line, Motion.base(), label = "fchipb")
    Row(
        modifier.clip(RoundedCornerShape(999.dp)).background(bg).border(1.dp, border, RoundedCornerShape(999.dp))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 13.sp, color = dev.efah.nextbox.ui.selColor(on, c.accentInk, c.text), fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
        if (count != null) Text(" $count", fontSize = 11.sp, color = c.muted, fontFamily = FontFamily.Monospace)
    }
}
