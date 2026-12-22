package dev.efah.nextbox.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.graphics.drawscope.clipPath
import dev.efah.nextbox.data.Profile

/** The flag emoji of a region code ("JP" → 🇯🇵); "" when the code is not a country. */
fun flagOf(region: String): String {
    val code = region.trim().uppercase().let { if (it == "UK") "GB" else it }
    if (code.length != 2 || !code.all { it in 'A'..'Z' }) return ""
    return code.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")
}

/** Whether a name already carries a flag (subscriptions often put one in front). */
private fun hasFlag(name: String): Boolean {
    var i = 0
    while (i < name.length) {
        val cp = name.codePointAt(i)
        if (cp in 0x1F1E6..0x1F1FF) return true
        i += Character.charCount(cp)
    }
    return false
}

/**
 * The first flag in a name and the name without it ("🇭🇰 HK 01" → "🇭🇰", "HK 01");
 * "" and the name when it has none.
 */
fun splitFlag(name: String): Pair<String, String> {
    var i = 0
    while (i < name.length) {
        val cp = name.codePointAt(i)
        val n = Character.charCount(cp)
        if (cp in 0x1F1E6..0x1F1FF && i + n < name.length) {
            val cp2 = name.codePointAt(i + n)
            if (cp2 in 0x1F1E6..0x1F1FF) {
                val end = i + n + Character.charCount(cp2)
                val rest = (name.substring(0, i) + " " + name.substring(end)).replace(Regex("\\s+"), " ").trim()
                return name.substring(i, end) to rest.ifEmpty { name }
            }
        }
        i += n
    }
    return "" to name
}

/** A node name with the flag of its region in front, unless the name has one already. */
fun flagged(name: String, region: String): String {
    val flag = flagOf(region)
    return if (flag.isEmpty() || hasFlag(name)) name else "$flag $name"
}

/** The node's name as lists show it: with the flag of its region. */
val Profile.label: String get() = flagged(name, region)

private const val TW_FLAG = "🇹🇼"

/** Whether the system font draws the Taiwan flag: some phones sold in mainland China leave it out (it shows blank). */
private const val EU_FLAG = "🇪🇺"

/** The flags this phone's font lacks (some ROMs drop Taiwan, older fonts the EU): drawn instead. */
private val missingFlags: List<String> by lazy {
    val paint = android.graphics.Paint()
    listOf(TW_FLAG, EU_FLAG).filter { !paint.hasGlyph(it) }
}

/**
 * Text that may hold flags: where the system font has no Taiwan flag, it is
 * drawn instead (an inline picture the size of an emoji). Otherwise plain
 * [androidx.compose.material3.Text].
 */
@androidx.compose.runtime.Composable
fun FlagText(
    text: String,
    modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier,
    color: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.Unspecified,
    fontSize: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit.Unspecified,
    fontWeight: androidx.compose.ui.text.font.FontWeight? = null,
    style: androidx.compose.ui.text.TextStyle = androidx.compose.material3.LocalTextStyle.current,
    maxLines: Int = Int.MAX_VALUE,
    overflow: androidx.compose.ui.text.style.TextOverflow = androidx.compose.ui.text.style.TextOverflow.Clip,
    textDecoration: androidx.compose.ui.text.style.TextDecoration? = null,
    /** Words to mark (the words of a search), case-insensitively. */
    highlight: List<String> = emptyList(),
) {
    val marks = if (highlight.isEmpty()) emptyList() else marksOf(text, highlight)
    if (marks.isNotEmpty()) {
        val mark = dev.efah.nextbox.ui.theme.Nb.c.accent.copy(alpha = 0.28f)
        val annotated = androidx.compose.ui.text.buildAnnotatedString {
            var at = 0
            for (m in marks) {
                append(text.substring(at, m.first))
                pushStyle(androidx.compose.ui.text.SpanStyle(background = mark))
                append(text.substring(m.first, m.last + 1))
                pop()
                at = m.last + 1
            }
            append(text.substring(at))
        }
        androidx.compose.material3.Text(text = annotated, modifier = modifier, color = color, fontSize = fontSize, fontWeight = fontWeight, textDecoration = textDecoration, style = style, maxLines = maxLines, overflow = overflow)
        return
    }
    val drawn = missingFlags.filter { it in text }
    if (drawn.isEmpty()) {
        androidx.compose.material3.Text(text = text, modifier = modifier, color = color, fontSize = fontSize, fontWeight = fontWeight, textDecoration = textDecoration, style = style, maxLines = maxLines, overflow = overflow)
        return
    }
    val annotated = androidx.compose.ui.text.buildAnnotatedString {
        var at = 0
        while (at < text.length) {
            val hit = drawn.map { it to text.indexOf(it, at) }.filter { it.second >= 0 }.minByOrNull { it.second }
            if (hit == null) {
                append(text.substring(at))
                break
            }
            append(text.substring(at, hit.second))
            appendInlineContent(hit.first, hit.first)
            at = hit.second + hit.first.length
        }
    }
    val inline = drawn.associateWith { flag ->
        androidx.compose.foundation.text.InlineTextContent(
            androidx.compose.ui.text.Placeholder(
                1.3f.em, 1f.em, androidx.compose.ui.text.PlaceholderVerticalAlign.TextCenter,
            ),
        ) { if (flag == TW_FLAG) TaiwanFlag(androidx.compose.ui.Modifier.fillMaxSize()) else EuFlag(androidx.compose.ui.Modifier.fillMaxSize()) }
    }
    androidx.compose.material3.Text(
        text = annotated, modifier = modifier, color = color, fontSize = fontSize, fontWeight = fontWeight, textDecoration = textDecoration,
        style = style, maxLines = maxLines, overflow = overflow, inlineContent = inline,
    )
}

/** Where the [words] are in [text] (the case does not matter): ranges in their order, none touching the next. */
private fun marksOf(text: String, words: List<String>): List<IntRange> {
    val found = ArrayList<IntRange>()
    for (w in words) {
        if (w.isEmpty()) continue
        var at = text.indexOf(w, 0, ignoreCase = true)
        while (at >= 0) {
            found.add(at until at + w.length)
            at = text.indexOf(w, at + w.length, ignoreCase = true)
        }
    }
    if (found.size < 2) return found
    // two words may be found in the same place, or one inside the other
    found.sortBy { it.first }
    val joined = ArrayList<IntRange>()
    for (r in found) {
        val last = joined.lastOrNull()
        if (last != null && r.first <= last.last + 1) joined[joined.lastIndex] = last.first..maxOf(last.last, r.last) else joined.add(r)
    }
    return joined
}

private val Float.em get() = androidx.compose.ui.unit.TextUnit(this, androidx.compose.ui.unit.TextUnitType.Em)

/** The Taiwan flag (3:2, rounded like an emoji flag): red, a blue canton, a white sun of twelve rays. */
@androidx.compose.runtime.Composable
private fun TaiwanFlag(modifier: androidx.compose.ui.Modifier) = androidx.compose.foundation.Canvas(modifier) {
    val w = minOf(size.width, size.height * 1.5f) * 0.94f
    val h = w / 1.5f
    val left = (size.width - w) / 2
    val top = (size.height - h) / 2
    val blue = androidx.compose.ui.graphics.Color(0xFF000095)
    val white = androidx.compose.ui.graphics.Color.White
    val outline = androidx.compose.ui.graphics.Path().apply {
        addRoundRect(androidx.compose.ui.geometry.RoundRect(left, top, left + w, top + h, androidx.compose.ui.geometry.CornerRadius(h * 0.1f)))
    }
    clipPath(outline) {
        drawRect(androidx.compose.ui.graphics.Color(0xFFFE0000), androidx.compose.ui.geometry.Offset(left, top), androidx.compose.ui.geometry.Size(w, h))
        drawRect(blue, androidx.compose.ui.geometry.Offset(left, top), androidx.compose.ui.geometry.Size(w / 2, h / 2))
        val cx = left + w / 4
        val cy = top + h / 4
        val r = h / 2 * 0.38f
        val sun = androidx.compose.ui.graphics.Path()
        for (k in 0 until 24) {
            val a = Math.PI * k / 12 - Math.PI / 2
            val rr = if (k % 2 == 0) r else r * 0.56f
            val x = cx + (rr * kotlin.math.cos(a)).toFloat()
            val y = cy + (rr * kotlin.math.sin(a)).toFloat()
            if (k == 0) sun.moveTo(x, y) else sun.lineTo(x, y)
        }
        sun.close()
        drawPath(sun, white)
        drawCircle(blue, r * 0.53f, androidx.compose.ui.geometry.Offset(cx, cy))
        drawCircle(white, r * 0.45f, androidx.compose.ui.geometry.Offset(cx, cy))
    }
}

/** The EU flag (3:2, rounded): twelve gold stars in a circle on blue. */
@androidx.compose.runtime.Composable
private fun EuFlag(modifier: androidx.compose.ui.Modifier) = androidx.compose.foundation.Canvas(modifier) {
    val w = minOf(size.width, size.height * 1.5f) * 0.94f
    val h = w / 1.5f
    val left = (size.width - w) / 2
    val top = (size.height - h) / 2
    val outline = androidx.compose.ui.graphics.Path().apply {
        addRoundRect(androidx.compose.ui.geometry.RoundRect(left, top, left + w, top + h, androidx.compose.ui.geometry.CornerRadius(h * 0.1f)))
    }
    clipPath(outline) {
        drawRect(androidx.compose.ui.graphics.Color(0xFF003399), androidx.compose.ui.geometry.Offset(left, top), androidx.compose.ui.geometry.Size(w, h))
        val gold = androidx.compose.ui.graphics.Color(0xFFFFCC00)
        val cx = left + w / 2
        val cy = top + h / 2
        val ring = h / 3
        val star = h / 18
        for (k in 0 until 12) {
            val a = Math.PI * k / 6
            val sx = cx + (ring * kotlin.math.cos(a)).toFloat()
            val sy = cy + (ring * kotlin.math.sin(a)).toFloat()
            val p = androidx.compose.ui.graphics.Path()
            for (j in 0 until 10) {
                val b = Math.PI * j / 5 - Math.PI / 2
                val rr = if (j % 2 == 0) star else star * 0.4f
                val x = sx + (rr * kotlin.math.cos(b)).toFloat()
                val y = sy + (rr * kotlin.math.sin(b)).toFloat()
                if (j == 0) p.moveTo(x, y) else p.lineTo(x, y)
            }
            p.close()
            drawPath(p, gold)
        }
    }
}
