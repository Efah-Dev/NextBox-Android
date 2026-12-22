package dev.efah.nextbox.ui.screens

import dev.efah.nextbox.ui.NbPop
import dev.efah.nextbox.ui.NbReveal
import dev.efah.nextbox.ui.NbSwap
import dev.efah.nextbox.ui.selColor
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbField
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.Segmented
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import dev.efah.nextbox.ui.theme.parseHex
import kotlin.math.roundToInt

/** The preset accent colours, the same as NextBox for Windows. */
val accentPresets = listOf("#F472B6", "#1370F3", "#0EA5E9", "#10B981", "#8B5CF6", "#F97316", "#E5484D", "#475569")

/** The two-colour presets (main, second), the same as NextBox for Windows. */
val accentPairs = listOf(
    "#F472B6" to "#60A5FA", "#8B5CF6" to "#34D399", "#F97316" to "#6366F1",
    "#F43F5E" to "#22D3EE", "#0EA5E9" to "#A3E635", "#EC4899" to "#FACC15",
)

private fun isPreset(hex: String) = accentPresets.any { it.equals(hex, ignoreCase = true) }
private fun isPair(a: String, b: String) = accentPairs.any { it.first.equals(a, ignoreCase = true) && it.second.equals(b, ignoreCase = true) }

/** What the theme sheet sets: style "duo" = two colours (accent and accent2), "" = one. */
data class ThemePick(val theme: String, val accent: String, val style: String, val accent2: String, val recent: List<String>) {
    val duo: Boolean get() = style == "duo"
}

private fun hexOf(color: Color): String = "#%06X".format(color.toArgb() and 0xFFFFFF)

private fun hsvOf(hex: String): FloatArray = FloatArray(3).also { android.graphics.Color.colorToHSV(parseHex(hex).toArgb(), it) }

private fun colorOf(hsv: FloatArray): Color = Color(android.graphics.Color.HSVToColor(hsv))

/** Contrast of white text on the colour (buttons, badges); about 3 is needed. */
private fun whiteContrast(c: Color) = 1.05f / (c.luminance() + 0.05f)

/**
 * 主题: light / dark / system and the colours: one colour (presets, the
 * custom colours used lately, as on Windows, so backups carry them both ways)
 * or two (单色 / 双色, one of the two: preset pairs, or a main and a second
 * colour of one's own). The colour panel edits the one colour, or the main or
 * the second one; it previews without saving until 完成.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColumnScope.ThemeEditor(pick: ThemePick, onChange: (ThemePick) -> Unit) {
    val c = Nb.c
    val themes = listOf("auto", "light", "dark")
    val accent = pick.accent
    val recent = pick.recent
    // the colour the panel edits: "main" or "second"; null = closed
    var editing by remember { mutableStateOf<String?>(null) }
    val custom = editing != null
    var duoCustom by remember { mutableStateOf(pick.duo && !isPair(pick.accent, pick.accent2)) }
    var hsv by remember { mutableStateOf(hsvOf(accent)) }
    var hexText by remember { mutableStateOf(accent.uppercase()) }
    val current = colorOf(hsv)

    fun choose(hex: String) {
        editing = null
        onChange(pick.copy(accent = hex.uppercase()))
    }

    fun edit(which: String) {
        val hex = if (which == "second") pick.accent2 else pick.accent
        hsv = hsvOf(hex)
        hexText = hex.uppercase()
        editing = which
    }

    fun finishCustom() {
        val hex = hexOf(current)
        when {
            editing == "second" -> onChange(pick.copy(accent2 = hex))
            pick.duo -> onChange(pick.copy(accent = hex))
            else -> {
                val next = if (isPreset(hex)) recent else (listOf(hex) + recent.filterNot { it.equals(hex, ignoreCase = true) }).take(4)
                onChange(pick.copy(accent = hex, recent = next))
            }
        }
        editing = null
    }

    // 3.0: two groups of the 主题与背景 page (this was a sheet of its own)
    SetGroup(T("明暗")) {
        SetSeg("", listOf(T("跟随系统"), T("浅色"), T("深色")), themes.indexOf(pick.theme).coerceAtLeast(0)) { onChange(pick.copy(theme = themes[it])) }
    }
    SetGroup(T("主题色")) {
      Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 14.dp)) {
        Segmented(listOf(T("单色"), T("双色")), if (pick.duo) 1 else 0, height = 36.dp, onSelect = {
            editing = null
            val duo = it == 1
            duoCustom = duo && !isPair(pick.accent, pick.accent2)
            onChange(pick.copy(style = if (duo) "duo" else ""))
        })
        Spacer(Modifier.height(14.dp))
        // 单色 ↔ 双色: one set of swatches fades into the other
        NbSwap(pick.duo) { duo -> Column {
        if (duo) {
            // the swatches in the middle of the page, whatever its width
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                accentPairs.forEach { (a, b) ->
                    PairSwatch(a, b, !duoCustom && a.equals(pick.accent, ignoreCase = true) && b.equals(pick.accent2, ignoreCase = true)) {
                        editing = null
                        duoCustom = false
                        onChange(pick.copy(accent = a, accent2 = b))
                    }
                }
                WheelChip(duoCustom) {
                    duoCustom = !duoCustom
                    if (!duoCustom) editing = null
                }
            }
            NbReveal(duoCustom) {
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ColorChip(T("主色"), pick.accent, editing == "main") { if (editing == "main") editing = null else edit("main") }
                    dev.efah.nextbox.ui.NbTextButton(T("对调"), {
                        editing = null
                        onChange(pick.copy(accent = pick.accent2, accent2 = pick.accent))
                    })
                    ColorChip(T("副色"), pick.accent2, editing == "second") { if (editing == "second") editing = null else edit("second") }
                }
            }
        } else {
            // the swatches in the middle of the page, whatever its width
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                accentPresets.forEach { Swatch(it, it.equals(accent, ignoreCase = true) && !custom) { choose(it) } }
                if (recent.isNotEmpty()) {
                    Box(Modifier.width(1.dp).height(22.dp).background(c.line))
                    recent.forEach { Swatch(it, it.equals(accent, ignoreCase = true) && !custom) { choose(it) } }
                }
                // a colour wheel chip opens the panel
                val customOn = custom || (!isPreset(accent) && recent.none { it.equals(accent, ignoreCase = true) })
                WheelChip(customOn) { if (custom) editing = null else edit("main") }
            }
        }
        } }

        NbReveal(custom) {
            Column(Modifier.padding(top = 16.dp)) {
                SaturationValue(hsv) { s, v ->
                    hsv = floatArrayOf(hsv[0], s, v)
                    hexText = hexOf(colorOf(hsv))
                }
                Spacer(Modifier.height(14.dp))
                HueBar(hsv[0]) { h ->
                    hsv = floatArrayOf(h, hsv[1], hsv[2])
                    hexText = hexOf(colorOf(hsv))
                }
                Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(current))
                    NbField(
                        hexText,
                        { t ->
                            hexText = t.uppercase().take(7)
                            Regex("^#?([0-9A-F]{6})$").find(hexText)?.let { hsv = hsvOf("#" + it.groupValues[1]) }
                        },
                        singleLine = true, label = { Text("HEX") },
                        textStyle = NbType.body.copy(fontFamily = FontFamily.Monospace),
                        modifier = Modifier.padding(start = 12.dp).weight(1f),
                    )
                }
                // how the colour looks on the app's controls
                Row(
                    Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.line.copy(alpha = 0.35f)).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        T("连接"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(current).padding(horizontal = 14.dp, vertical = 7.dp),
                    )
                    Text(
                        "VLESS", color = current, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(current.copy(alpha = 0.15f)).padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                    Spacer(Modifier.weight(1f))
                    Box(Modifier.width(40.dp).height(22.dp).clip(RoundedCornerShape(11.dp)).background(current), contentAlignment = Alignment.CenterEnd) {
                        Box(Modifier.padding(end = 3.dp).size(16.dp).clip(CircleShape).background(Color.White))
                    }
                }
                if (whiteContrast(current) < 3f) {
                    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(T("颜色偏浅，按钮上的白字会看不清"), style = NbType.small, color = c.mid, modifier = Modifier.weight(1f))
                        dev.efah.nextbox.ui.NbTextButton(T("自动加深"), {
                            // darker (and a little more saturated) until white text reads
                            var v = hsv[2]
                            val s = maxOf(hsv[1], 0.55f)
                            while (v > 0.2f && whiteContrast(colorOf(floatArrayOf(hsv[0], s, v))) < 3.2f) v -= 0.02f
                            hsv = floatArrayOf(hsv[0], s, v)
                            hexText = hexOf(colorOf(hsv))
                        })
                    }
                } else {
                    Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(NbIcons.Check, null, tint = c.good, modifier = Modifier.size(14.dp))
                        Text(T("文字清晰可读"), style = NbType.small, color = c.good, modifier = Modifier.padding(start = 4.dp))
                    }
                }
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NbButton(T("取消"), { editing = null }, Modifier.weight(1f).height(48.dp), kind = BtnKind.Secondary)
                    NbButton(T("使用这个颜色"), ::finishCustom, Modifier.weight(2f).height(48.dp))
                }
            }
        }
      }
    }
}

/** The colour wheel chip that opens the colour panel (自定义). */
@Composable
private fun WheelChip(on: Boolean, onClick: () -> Unit) {
    val c = Nb.c
    Row(
        Modifier.height(36.dp).clip(RoundedCornerShape(18.dp))
            .border(1.dp, selColor(on, c.accent, c.line), RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(start = 5.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(26.dp).clip(CircleShape).background(
                Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)),
            ),
        )
        Text(T("自定义"), color = selColor(on, c.accentInk, c.muted), fontSize = 13.sp, modifier = Modifier.padding(start = 6.dp))
    }
}

/** A two-colour preset: the main colour top left, the second bottom right. */
@Composable
private fun PairSwatch(main: String, second: String, selected: Boolean, onClick: () -> Unit) {
    val c = Nb.c
    val a = parseHex(main)
    val b = parseHex(second)
    Box(
        Modifier.size(36.dp).border(2.dp, selColor(selected, c.text, c.text.copy(alpha = 0f)), CircleShape).padding(4.dp)
            .clip(CircleShape).background(Brush.linearGradient(0f to a, 0.5f to a, 0.5f to b, 1f to b)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        NbPop(selected) { Icon(NbIcons.Check, T("已选中"), tint = Color.White, modifier = Modifier.size(14.dp)) }
    }
}

/** One colour of a two-colour theme, to edit in the colour panel. */
@Composable
private fun ColorChip(label: String, hex: String, on: Boolean, onClick: () -> Unit) {
    val c = Nb.c
    Row(
        Modifier.height(36.dp).clip(RoundedCornerShape(12.dp))
            .border(1.dp, selColor(on, c.accent, c.line), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(start = 6.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(parseHex(hex)))
        Text(label, color = c.text, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun Swatch(hex: String, selected: Boolean, onClick: () -> Unit) {
    val c = Nb.c
    Box(
        Modifier.size(36.dp).border(2.dp, selColor(selected, c.text, c.text.copy(alpha = 0f)), CircleShape).padding(4.dp)
            .clip(CircleShape).background(parseHex(hex)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        NbPop(selected) { Icon(NbIcons.Check, T("已选中"), tint = Color.White, modifier = Modifier.size(14.dp)) }
    }
}

/** The saturation (across) / brightness (down) square of the current hue. */
@Composable
private fun SaturationValue(hsv: FloatArray, onChange: (Float, Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val hue = colorOf(floatArrayOf(hsv[0], 1f, 1f))
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(14.dp))
            .background(Brush.horizontalGradient(listOf(Color.White, hue)))
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black))),
    ) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        fun at(x: Float, y: Float) = change((x / w).coerceIn(0f, 1f), 1f - (y / h).coerceIn(0f, 1f))
        Box(
            Modifier.matchParentSize()
                .pointerInput(Unit) { detectTapGestures { at(it.x, it.y) } }
                .pointerInput(Unit) { detectDragGestures(onDragStart = { at(it.x, it.y) }) { change, _ -> change.consume(); at(change.position.x, change.position.y) } },
        )
        Knob(colorOf(hsv), IntOffset((hsv[1] * w).roundToInt(), ((1 - hsv[2]) * h).roundToInt()))
    }
}

/** The hue bar. */
@Composable
private fun HueBar(hue: Float, onChange: (Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val hues = (0..6).map { colorOf(floatArrayOf(it * 60f % 360f, 1f, 1f)) }.let { it.dropLast(1) + Color.Red }
    BoxWithConstraints(
        Modifier.fillMaxWidth().height(28.dp).clip(RoundedCornerShape(14.dp)).background(Brush.horizontalGradient(hues)),
    ) {
        val w = constraints.maxWidth.toFloat()
        fun at(x: Float) = change((x / w).coerceIn(0f, 0.9999f) * 360f)
        Box(
            Modifier.matchParentSize()
                .pointerInput(Unit) { detectTapGestures { at(it.x) } }
                .pointerInput(Unit) { detectDragGestures(onDragStart = { at(it.x) }) { change, _ -> change.consume(); at(change.position.x) } },
        )
        Knob(colorOf(floatArrayOf(hue, 1f, 1f)), IntOffset((hue / 360f * w).roundToInt(), constraints.maxHeight / 2))
    }
}

/** A white-ringed dot centred on center (px). */
@Composable
private fun Knob(color: Color, center: IntOffset) {
    val r = with(LocalDensity.current) { 11.dp.roundToPx() }
    Box(
        Modifier.offset { IntOffset(center.x - r, center.y - r) }.size(22.dp)
            .border(3.dp, Color.White, CircleShape).padding(3.dp).clip(CircleShape).background(color),
    )
}
