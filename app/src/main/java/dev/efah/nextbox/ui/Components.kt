package dev.efah.nextbox.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType

@Composable
fun NbCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(16.dp),
    radius: Dp = 20.dp,
    color: Color = Nb.c.card,
    border: Color = Nb.c.cardBorder,
    /** A long press, drawn like the tap: inside the card's rounded corners. */
    onLongClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val tappable = onClick != null || onLongClick != null
    val m = modifier
        .let { if (tappable) it.pressScale(press, 0.98f) else it }
        .clip(shape)
        // see-through over a background picture (LocalCardAlpha), the default card colour only
        .background(if (color == Nb.c.card) color.copy(alpha = color.alpha * LocalCardAlpha.current) else color)
        // after the clip: the press shows only inside the rounded card, never as a square around it
        .let {
            when {
                onLongClick != null -> it.combinedClickable(interactionSource = press, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick ?: {}, onLongClick = onLongClick)
                onClick != null -> it.clickable(interactionSource = press, indication = androidx.compose.foundation.LocalIndication.current, onClick = onClick)
                else -> it
            }
        }
    Surface(
        modifier = m,
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, border),
    ) {
        Column(Modifier.padding(padding), content = content)
    }
}

@Composable
/** [onTitleClick]: the title opens something (a list to pick from), shown by a ▾ after it. */
fun TopBar(
    title: String,
    modifier: Modifier = Modifier,
    leading: @Composable (() -> Unit)? = null,
    onTitleClick: (() -> Unit)? = null,
    /** Something right after the title (the nodes page's group switcher). */
    titleExtra: (@Composable RowScope.() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(64.dp)
            .padding(start = if (leading == null) 20.dp else 4.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        if (onTitleClick == null && titleExtra != null) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = NbType.title, color = Nb.c.text, maxLines = 1)
                titleExtra()
            }
        } else if (onTitleClick == null) {
            Text(title, style = NbType.title, color = Nb.c.text, modifier = Modifier.weight(1f))
        } else {
            Box(Modifier.weight(1f)) {
                Row(
                    Modifier.offset(x = (-8).dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                        .clickable(onClick = onTitleClick).padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        title, style = NbType.title, color = Nb.c.text, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(NbIcons.ChevronDown, T("切换分组"), tint = Nb.c.accentInk, modifier = Modifier.padding(start = 4.dp).size(20.dp))
                }
            }
        }
        actions()
    }
}

@Composable
fun BarIcon(icon: ImageVector, label: String, onClick: () -> Unit, tint: Color = Nb.c.text) {
    IconButton(onClick = onClick) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
    }
}

/** BarIcon with the click handler last, for a trailing lambda. */
@Composable
fun BarIcon(icon: ImageVector, label: String, tint: Color = Nb.c.text, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = NbType.section, color = Nb.c.muted, modifier = modifier.padding(start = 6.dp, bottom = 6.dp))
}

/** A row of mutually exclusive options with a sliding highlight. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, height: Dp = 44.dp) {
    val c = Nb.c
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(c.card)
            .padding(4.dp),
    ) {
        val w = maxWidth / options.size
        val x by animateDpAsState(w * selected.coerceAtLeast(0), spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow), label = "seg")
        if (selected >= 0) {
            Box(
                Modifier
                    .offset(x = x)
                    .width(w)
                    .height(height)
                    .clip(RoundedCornerShape(12.dp))
                    .background(c.accentSoft),
            )
        }
        Row(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, label ->
                val sel = i == selected
                val color by animateColorAsState(if (sel) c.accentInk else c.muted, label = "segc")
                Box(
                    Modifier
                        .weight(1f)
                        .height(height)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelect(i) },
                    contentAlignment = Alignment.Center,
                ) {
                    // one line: a label that wraps breaks the pill it sits on
                    Text(
                        label, color = color, fontSize = 14.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
            }
        }
    }
}

/** A settings group: title plus a card of rows separated by hairlines. */
@Composable
fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) = Panel(title, content = content)

/** Rows inside a [Panel] are tiles of their own (no hairlines between them). */
val LocalTiles = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * A panel of settings (2.5.0): a head tinted with the group's colour and its
 * title, the rows as tiles inside. The settings page and every page under it
 * use it.
 */
@Composable
fun Panel(title: String? = null, tint: Color = Nb.c.accent, content: @Composable ColumnScope.() -> Unit) {
    NbCard(padding = PaddingValues(0.dp), border = tint.copy(alpha = 0.24f)) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to tint.copy(alpha = if (title != null) 0.16f else 0.08f), 1f to Color.Transparent, endY = 150f))
                .padding(6.dp),
        ) {
            if (title != null) {
                Row(Modifier.padding(start = 8.dp, top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.layout.Box(Modifier.size(16.dp).clip(RoundedCornerShape(5.dp)).background(tint))
                    Spacer(Modifier.width(8.dp))
                    Text(title, style = NbType.body.copy(fontWeight = FontWeight.Black, fontSize = 14.sp), color = Nb.c.text)
                }
            }
            androidx.compose.runtime.CompositionLocalProvider(LocalTiles provides true) { content() }
        }
    }
}

/** A row as a tile inside a [Panel], plain elsewhere. */
@Composable
fun Modifier.tile(): Modifier = if (LocalTiles.current) this.clip(RoundedCornerShape(13.dp)).background(Nb.c.text.copy(alpha = 0.045f)) else this

@Composable
fun RowDivider() {
    if (LocalTiles.current) Spacer(Modifier.height(5.dp))
    else HorizontalDivider(color = Nb.c.line, thickness = 1.dp, modifier = Modifier.padding(start = 16.dp))
}

@Composable
fun SwitchRow(label: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true, info: String? = null) {
    val c = Nb.c
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .tile()
            .clickable(enabled = enabled) { onChange(!checked) }
            .padding(horizontal = if (LocalTiles.current) 12.dp else 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            RowLabel(label, info, if (enabled) c.text else c.muted)
            if (!sub.isNullOrEmpty()) Text(sub, style = NbType.small, color = c.muted)
        }
        Spacer(Modifier.width(12.dp))
        NbSwitch(checked, onChange, enabled = enabled)
    }
}

/**
 * A row that opens something. In a list that can be picked from (多选,
 * Selection.kt): a long press starts picking, and while [picking] the row
 * shows its tick ([picked]) instead of the arrow, and a tap ticks it.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun NavRow(
    label: String, sub: String? = null, value: String = "", info: String? = null,
    picking: Boolean = false, picked: Boolean = false, onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val c = Nb.c
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .tile()
            .background(if (picked) c.accentSoft else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = if (LocalTiles.current) 12.dp else 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SelectTick(picking, picked)
        // A5: a long value (an address, a file) goes under the title, the title keeps its width;
        // a short one sits on the right, never wider than about a third of the row
        val long = value.length > 18 || "://" in value
        Column(Modifier.weight(1f)) {
            RowLabel(label, info, c.text)
            if (!sub.isNullOrEmpty()) Text(sub, style = NbType.small, color = c.muted)
            if (long) {
                Text(
                    value, style = NbType.small.copy(fontSize = 12.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace), color = c.accentInk,
                    maxLines = 1, overflow = TextOverflow.MiddleEllipsis, modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (value.isNotEmpty() && !long) {
            Text(value, style = NbType.small.copy(fontSize = 13.sp), color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp).widthIn(max = 140.dp))
        }
        if (!picking) Icon(NbIcons.Chevron, null, tint = c.muted, modifier = Modifier.padding(start = 4.dp).size(18.dp))
    }
}

/**
 * A row's title, with a "?" after it when there is more to say than its one
 * line under the title holds.
 */
@Composable
private fun RowLabel(label: String, info: String?, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = NbType.body, color = color)
        if (info != null) InfoIcon(label, info)
    }
}

/** A thin horizontal bar, e.g. subscription usage or a node's share of traffic. */
@Composable
fun UsageBar(fraction: Float, modifier: Modifier = Modifier, color: Color = Nb.c.accent, height: Dp = 6.dp) {
    val f by androidx.compose.animation.core.animateFloatAsState(fraction.coerceIn(0f, 1f), label = "bar")
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(height / 2))
            .background(Nb.c.line),
    ) {
        Box(
            Modifier
                .fillMaxWidth(f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(height / 2))
                .background(color),
        )
    }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    val c = Nb.c
    val bg by animateColorAsState(if (selected) c.accentSoft else Color.Transparent, label = "chip")
    val fg by animateColorAsState(if (selected) c.accentInk else c.muted, label = "chipf")
    val borderColor by animateColorAsState(if (selected) Color.Transparent else c.line, label = "chipb")
    Box(
        Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .border(1.dp, borderColor, RoundedCornerShape(18.dp))
            .let {
                if (onLongClick != null) {
                    it.combinedClickableCompat(onClick, onLongClick)
                } else {
                    it.clickable(onClick = onClick)
                }
            }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun Modifier.combinedClickableCompat(onClick: () -> Unit, onLongClick: () -> Unit): Modifier =
    this.then(Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick))

@Composable
fun EmptyHint(title: String, sub: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = NbType.bodyBold, color = Nb.c.text)
        Text(sub, style = NbType.small, color = Nb.c.muted)
    }
}
