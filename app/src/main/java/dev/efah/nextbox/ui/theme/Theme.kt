package dev.efah.nextbox.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

/** Design tokens of the NextBox screens (see the design canvas). */
@Immutable
data class NbColors(
    val dark: Boolean,
    val bg: Color,
    val card: Color,
    val cardBorder: Color,
    val line: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val accentSoft: Color,
    val accentInk: Color,
    val accentStrong: Color,
    /** The second theme colour (two-colour themes); with one colour, a lighter version of the first (as NextBox for Windows). */
    val accent2: Color,
    val duo: Boolean,
    val good: Color,
    val mid: Color,
    val slow: Color,
    val bad: Color,
)

private fun tokens(dark: Boolean, accent: Color, second: Color?): NbColors = if (!dark) {
    NbColors(
        dark = false,
        bg = Color(0xFFF6F3F8),
        card = Color.White,
        cardBorder = Color(0x12133C82),
        line = Color(0xFFEFE8F2),
        text = Color(0xFF1D2A3B),
        muted = Color(0xFF5B6678),
        accent = accent,
        accentSoft = lerp(accent, Color.White, 0.84f),
        accentInk = lerp(accent, Color.Black, 0.45f),
        accentStrong = lerp(accent, Color.Black, 0.3f),
        accent2 = second ?: lerp(accent, Color.White, 0.3f),
        duo = second != null,
        good = Color(0xFF0F7A43),
        mid = Color(0xFF8A6100),
        slow = Color(0xFFB3470A),
        bad = Color(0xFFC2333A),
    )
} else {
    NbColors(
        dark = true,
        bg = Color(0xFF121722),
        card = Color(0xFF1B2230),
        cardBorder = Color(0x0FFFFFFF),
        line = Color(0xFF2A3344),
        text = Color(0xFFE3E9F3),
        muted = Color(0xFF9AA6B8),
        accent = accent,
        accentSoft = lerp(accent, Color(0xFF1B2230), 0.78f),
        accentInk = lerp(accent, Color.White, 0.45f),
        accentStrong = lerp(accent, Color.Black, 0.2f),
        accent2 = second ?: lerp(accent, Color.White, 0.3f),
        duo = second != null,
        good = Color(0xFF4ADE80),
        mid = Color(0xFFF5C451),
        slow = Color(0xFFFB923C),
        bad = Color(0xFFF87171),
    )
}

/**
 * The fill of the main controls (primary buttons, switches that are on, the
 * add button's ring): the theme colour, or with two colours a gradient from
 * the first to the second, as the title bar and buttons of NextBox for Windows.
 */
val NbColors.fill: androidx.compose.ui.graphics.Brush
    get() = if (duo) {
        androidx.compose.ui.graphics.Brush.linearGradient(listOf(accentStrong, lerp(accent2, Color.Black, if (dark) 0.15f else 0.25f)))
    } else {
        androidx.compose.ui.graphics.SolidColor(accentStrong)
    }

/** The soft fill of a selection (the bottom bar's highlight): one colour, or both. */
val NbColors.softFill: androidx.compose.ui.graphics.Brush
    get() = if (duo) {
        androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(accentSoft, lerp(accent2, if (dark) card else Color.White, if (dark) 0.78f else 0.84f)))
    } else {
        androidx.compose.ui.graphics.SolidColor(accentSoft)
    }

val LocalNb = staticCompositionLocalOf { tokens(false, Color(0xFFF472B6), null) }

object Nb {
    val c: NbColors
        @Composable get() = LocalNb.current
}

fun parseHex(hex: String?, fallback: Color = Color(0xFFF472B6)): Color = try {
    val h = hex.orEmpty().removePrefix("#")
    if (h.length == 6) Color(0xFF000000 or h.toLong(16)) else fallback
} catch (_: NumberFormatException) {
    fallback
}

/** theme: "auto" | "light" | "dark" (shared with the Windows settings). */
@Composable
fun NextBoxTheme(theme: String, accentHex: String, accent2Hex: String? = null, content: @Composable () -> Unit) {
    val dark = when (theme) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val accent by animateColorAsState(parseHex(accentHex), dev.efah.nextbox.ui.Motion.slow(), label = "accent")
    val second by animateColorAsState(accent2Hex?.let { parseHex(it) } ?: lerp(accent, Color.White, 0.3f), dev.efah.nextbox.ui.Motion.slow(), label = "accent2")
    val nb = tokens(dark, accent, if (accent2Hex != null) second else null)
    val scheme = if (dark) {
        darkColorScheme(
            primary = nb.accent,
            onPrimary = Color(0xFF2A1020),
            primaryContainer = nb.accentSoft,
            onPrimaryContainer = nb.accentInk,
            secondaryContainer = nb.accentSoft,
            onSecondaryContainer = nb.accentInk,
            background = nb.bg,
            surface = nb.card,
            surfaceContainer = nb.card,
            surfaceContainerHigh = nb.card,
            surfaceContainerLow = nb.card,
            onSurface = nb.text,
            onSurfaceVariant = nb.muted,
            outline = Color(0xFF3A4458),
            outlineVariant = nb.line,
        )
    } else {
        lightColorScheme(
            primary = nb.accentStrong,
            onPrimary = Color.White,
            primaryContainer = nb.accentSoft,
            onPrimaryContainer = nb.accentInk,
            secondaryContainer = nb.accentSoft,
            onSecondaryContainer = nb.accentInk,
            background = nb.bg,
            surface = nb.card,
            surfaceContainer = nb.card,
            surfaceContainerHigh = nb.card,
            surfaceContainerLow = nb.card,
            onSurface = nb.text,
            onSurfaceVariant = nb.muted,
            outline = Color(0xFF8D97A8),
            outlineVariant = nb.line,
        )
    }
    CompositionLocalProvider(LocalNb provides nb) {
        MaterialTheme(colorScheme = scheme, typography = phraseTypography, content = content)
    }
}

/**
 * Line breaks between words and phrases, not inside them: Chinese text broke
 * between any two characters ("当前节 / 点"). Android 13 and later break
 * Chinese by phrase; older versions keep breaking by character.
 */
private val phraseBreak = LineBreak(
    strategy = LineBreak.Strategy.HighQuality,
    strictness = LineBreak.Strictness.Strict,
    wordBreak = LineBreak.WordBreak.Phrase,
)

private val phraseTypography = Typography().run {
    fun TextStyle.p() = copy(lineBreak = phraseBreak)
    copy(
        displayLarge = displayLarge.p(), displayMedium = displayMedium.p(), displaySmall = displaySmall.p(),
        headlineLarge = headlineLarge.p(), headlineMedium = headlineMedium.p(), headlineSmall = headlineSmall.p(),
        titleLarge = titleLarge.p(), titleMedium = titleMedium.p(), titleSmall = titleSmall.p(),
        bodyLarge = bodyLarge.p(), bodyMedium = bodyMedium.p(), bodySmall = bodySmall.p(),
        labelLarge = labelLarge.p(), labelMedium = labelMedium.p(), labelSmall = labelSmall.p(),
    )
}

object NbType {
    val title = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, lineBreak = phraseBreak)
    val section = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, lineBreak = phraseBreak)
    val body = TextStyle(fontSize = 15.sp, lineBreak = phraseBreak)
    val bodyBold = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold, lineBreak = phraseBreak)
    val small = TextStyle(fontSize = 12.sp, lineBreak = phraseBreak)
    val big = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, lineBreak = phraseBreak)
}
