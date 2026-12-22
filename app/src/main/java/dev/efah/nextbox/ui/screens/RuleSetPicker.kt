package dev.efah.nextbox.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.data.NbJson
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.nbcore.Nbcore
import dev.efah.nextbox.ui.Chip
import dev.efah.nextbox.ui.FlagText
import dev.efah.nextbox.ui.Lang
import dev.efah.nextbox.ui.NbField
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.NbReveal
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.flagged
import dev.efah.nextbox.ui.nbItem
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/**
 * The site categories (网站分类, sing-geosite) and IP regions (IP 归属地, sing-geoip) there
 * are, as the core knows them (nbcore RuleSetCatalog): what a rule may name. A name outside
 * these lists is refused when rules are saved, so the app offers the lists to pick from and
 * marks a typed name that is in neither. Read once, off the main thread, and kept.
 */
object RuleSets {
    @Serializable
    private class Json(
        val geosite: List<String> = emptyList(),
        val geoip: List<String> = emptyList(),
        val bundled: List<String> = emptyList(),
        val common: List<String> = emptyList(),
        val hints: Map<String, String> = emptyMap(),
    )

    /**
     * [bundled]: the rule-sets that come with the app, as tags ("geosite-cn"); [common]: the
     * site categories to offer first; [hints]: what a category is, in a few words of Simplified
     * Chinese or a name (shown through T, the English is in the shared dictionary).
     */
    class Catalog(val geosite: List<String>, val geoip: List<String>, val bundled: Set<String>, val common: List<String>, val hints: Map<String, String>) {
        private val sites = geosite.toHashSet()
        val regions: Set<String> = geoip.toHashSet()

        /** A site category that is not in the list (never so while the list could not be read). */
        fun unknownSite(name: String): Boolean = sites.isNotEmpty() && name !in sites
    }

    /** The catalogue once it is read; null before. */
    @Volatile
    var now: Catalog? = null
        private set

    private val loading by lazy {
        Repo.scope.async(Dispatchers.Default) {
            val j = runCatching { NbJson.decodeFromString(Json.serializer(), Nbcore.ruleSetCatalog()) }.getOrDefault(Json())
            Catalog(j.geosite, j.geoip, j.bundled.toSet(), j.common, j.hints).also { now = it }
        }
    }

    suspend fun get(): Catalog = loading.await()

    /** One row of the picker. [kind]: "geosite" or "geoip"; [hint]: what it is, in the app's language ("" for most). */
    class Entry(val kind: String, val name: String, val hint: String, val bundled: Boolean, private val find: String, private val region: Regions.Region?) {
        val key = "$kind:$name"

        /** [q] in lower case: in the name or the hint; a region as the region picker finds it (its names, code, initials). */
        fun matches(q: String): Boolean = region?.matches(q) ?: find.contains(q)
    }

    /** What the picker lists: everything, and the two short lists it begins with. */
    class Listing(val all: List<Entry>, val bundled: List<Entry>, val common: List<Entry>)

    /** The listing in the app's language (the hints and the names of the regions are translated). */
    suspend fun listing(): Listing = withContext(Dispatchers.Default) {
        val c = get()
        val sites = c.geosite.map { n ->
            val zh = c.hints[n].orEmpty()
            val hint = if (zh.isEmpty()) "" else T(zh)
            Entry("geosite", n, hint, "geosite-$n" in c.bundled, "$n $zh $hint".lowercase(), null)
        }
        // (Regions.list: the regions the catalogue has, the usual ones first, with their flags' codes)
        val ips = Regions.list().map { r -> Entry("geoip", r.code, flagged(r.name, r.code.uppercase()), "geoip-${r.code}" in c.bundled, "", r) }
        val all = sites + ips
        val byName = sites.associateBy { it.name }
        // the ones that come with the app have their own section above: not twice
        Listing(all, all.filter { it.bundled }, c.common.mapNotNull { byName[it] }.filter { !it.bundled })
    }
}

/** The catalogue for a composable: null until it is read (a moment, once). */
@Composable
fun rememberRuleSetCatalog(): RuleSets.Catalog? {
    val c by produceState(RuleSets.now) { value = RuleSets.get() }
    return c
}

/**
 * 选择规则集: picking site categories and IP regions from the catalogue, on a page of its own
 * (over two thousand rows). A search finds by name, by what a category is (Netflix, 游戏) and
 * a region by its country (荷兰, nl). With nothing typed the list begins with the ones that
 * come with the app (no download) and the common ones. What is ticked shows as chips above
 * the list, where a tap takes it out again. [only]: "geosite" or "geoip" when the caller wants
 * one kind (the filter is hidden then). Names given in that are not in the catalogue (typed by
 * hand) stay chosen, as chips.
 */
@Composable
fun RuleSetPicker(
    sites: Collection<String>, regions: Collection<String>, only: String? = null,
    onDone: (sites: List<String>, regions: List<String>) -> Unit, onDismiss: () -> Unit,
) {
    val c = Nb.c
    val listing by produceState<RuleSets.Listing?>(null, Lang.current) { value = RuleSets.listing() }
    // the keys ("geosite:netflix") in the order they were ticked
    var picked by remember { mutableStateOf(sites.map { "geosite:$it" } + regions.map { "geoip:$it" }) }
    var query by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(only.orEmpty()) }
    val q = query.trim().lowercase()
    fun of(list: List<RuleSets.Entry>) = if (kind.isEmpty()) list else list.filter { it.kind == kind }
    val all = remember(listing, kind) { of(listing?.all.orEmpty()) }
    // one pass over the list for every letter typed: cheap enough not to wait for the typing to stop
    val found = remember(all, q) { if (q.isEmpty()) all else all.filter { it.matches(q) } }
    val bundled = remember(listing, kind) { of(listing?.bundled.orEmpty()) }
    val common = remember(listing, kind) { of(listing?.common.orEmpty()) }
    val ticked = remember(picked) { picked.toHashSet() }
    val toggle = { key: String -> picked = if (key in ticked) picked - key else picked + key }

    PickerPage(
        T("选择规则集"), picked.size, onDismiss = onDismiss,
        onDone = { onDone(picked.filter { it.startsWith("geosite:") }.map { it.removePrefix("geosite:") }, picked.filter { it.startsWith("geoip:") }.map { it.removePrefix("geoip:") }) },
    ) {
        NbField(
            query, { query = it }, singleLine = true,
            placeholder = {
                val n = "%,d".format(java.util.Locale.US, if (only == null) listing?.all?.size ?: 0 else all.size)
                Text(
                    if (only == "geosite") T("搜索 %s 个网站分类，例如 netflix、游戏", n) else T("搜索 %s 个规则集，例如 netflix、游戏、荷兰", n),
                    fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            },
            leadingIcon = { Icon(NbIcons.Search, null, tint = c.muted) },
            shape = RoundedCornerShape(22.dp), modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
        )
        if (only == null) {
            Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(T("全部"), kind.isEmpty(), onClick = { kind = "" })
                Chip(T("网站"), kind == "geosite", onClick = { kind = "geosite" })
                Chip("IP", kind == "geoip", onClick = { kind = "geoip" })
            }
        }
        // what is chosen: a tap takes one out
        NbReveal(picked.isNotEmpty()) {
            LazyRow(Modifier.fillMaxWidth().padding(top = 10.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(picked, key = { it }) { key ->
                    val name = key.substringAfter(':')
                    Box(nbItem()) { Chip((if (key.startsWith("geoip:")) Regions.name(name) else name) + "  ✕", true, onClick = { toggle(key) }) }
                }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)) {
            // the same row can be in a short list and in the long one: [section] keeps their keys apart
            fun rows(section: String, list: List<RuleSets.Entry>) =
                items(list.size, key = { section + list[it].key }, contentType = { "row" }) { i -> RuleSetRow(list[i], list[i].key in ticked) { toggle(list[i].key) } }
            if (q.isEmpty()) {
                if (bundled.isNotEmpty()) {
                    header("hb", T("随程序自带，不用下载"))
                    rows("b:", bundled)
                }
                if (common.isNotEmpty()) {
                    header("hc", T("常用"))
                    rows("c:", common)
                }
                if (all.isNotEmpty()) header("ha", T("全部 · %s 个", "%,d".format(java.util.Locale.US, all.size)))
            }
            rows("a:", found)
            if (found.isEmpty() && listing != null) {
                item(key = "none") { Text(T("没有找到"), style = NbType.small, color = c.muted, modifier = Modifier.padding(horizontal = 8.dp, vertical = 20.dp)) }
            }
        }
    }
}

private fun LazyListScope.header(key: String, text: String) = item(key = key, contentType = "header") {
    Text(text, style = NbType.section.copy(fontWeight = FontWeight.Bold), color = Nb.c.muted, modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 6.dp))
}

/**
 * One rule-set of the picker: the tick, its name and (when it has one) what it is, and the
 * tags that say what kind it is and whether it comes with the app. Nothing in it moves or is
 * remembered: the list has thousands of them.
 */
@Composable
private fun RuleSetRow(e: RuleSets.Entry, on: Boolean, onClick: () -> Unit) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(12.dp))
            .background(if (on) c.accentSoft.copy(alpha = 0.55f) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(20.dp).clip(RoundedCornerShape(6.dp)).background(if (on) c.accentStrong else Color.Transparent)
                .border(1.5.dp, if (on) c.accentStrong else c.muted.copy(alpha = 0.6f), RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center,
        ) { if (on) Icon(NbIcons.Check, null, tint = Color.White, modifier = Modifier.size(13.dp)) }
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
            Text(
                e.name, fontFamily = FontFamily.Monospace, fontSize = 14.sp, lineHeight = 19.sp, color = c.text,
                fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
            )
            if (e.hint.isNotEmpty()) FlagText(e.hint, style = NbType.small, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (e.bundled) RuleSetTag(T("内置"), RuleUi.targetColors("direct", c))
        if (e.kind == "geoip") RuleSetTag("IP", RuleUi.targetColors("policy:", c)) else RuleSetTag(T("网站"), c.accentSoft to c.accentInk)
    }
}

@Composable
private fun RuleSetTag(text: String, colors: Pair<Color, Color>) {
    Text(
        text, color = colors.second, fontSize = 10.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = Modifier.padding(start = 4.dp).clip(RoundedCornerShape(6.dp)).background(colors.first).padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
