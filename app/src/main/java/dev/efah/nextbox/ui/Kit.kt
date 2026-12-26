package dev.efah.nextbox.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.systemBars
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import dev.efah.nextbox.ui.theme.fill
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import kotlinx.coroutines.delay

// The app's own components. Pages use these instead of Material's defaults,
// so that dialogs, menus, messages, buttons and fields look the same
// everywhere.

// ---------------------------------------------------------------- messages

enum class ToastKind { Info, Ok, Error }

class ToastData(val text: String, val kind: ToastKind, val action: String?, val onAction: (() -> Unit)?)

/**
 * Shows a short message above the bottom bar. Called like a function for a
 * plain message (`toast("…")`); [ok] and [error] add an icon, and [ok] can
 * carry one action ("查看").
 */
class Toaster(private val post: (ToastData) -> Unit) : (String) -> Unit {
    override fun invoke(text: String) = post(ToastData(text, ToastKind.Info, null, null))
    /** A note with one action (a tap on it runs [onAction]). */
    operator fun invoke(text: String, action: String, onAction: () -> Unit) = post(ToastData(text, ToastKind.Info, action, onAction))
    fun ok(text: String, action: String? = null, onAction: (() -> Unit)? = null) = post(ToastData(text, ToastKind.Ok, action, onAction))
    // errors often carry a message of the core: a fault it knows is said in plain words (explained),
    // and its wording follows the phone's (wording, both in I18n.kt)
    fun error(text: String, action: String? = null, onAction: (() -> Unit)? = null) = post(ToastData(wording(explained(text)), ToastKind.Error, action, onAction))
}

val LocalToast = staticCompositionLocalOf { Toaster {} }

/** Holds the message on screen; one at a time, a new one replaces it. */
class ToastState {
    var current by mutableStateOf<ToastData?>(null)
        private set
    val toaster = Toaster { current = it }
    fun dismiss() { current = null }
}

@Composable
fun ToastHost(state: ToastState, modifier: Modifier = Modifier) {
    val c = Nb.c
    val data = state.current
    // what is drawn: the message, kept while it leaves (set here and not in an effect, so the
    // first frame of a message never shows the one before it)
    val last = remember { arrayOfNulls<ToastData>(1) }
    if (data != null) last[0] = data
    LaunchedEffect(data) {
        if (data != null) {
            // a long message (two lines: what to do next) stays long enough to be read
            val more = ((data.text.length - 20).coerceAtLeast(0) * 90L).coerceAtMost(3000L)
            delay((if (data.action != null) 4000L else 2600L) + more)
            if (state.current === data) state.dismiss()
        }
    }
    AnimatedVisibility(
        visible = data != null,
        enter = Motion.riseIn(), exit = Motion.sinkOut(),
        modifier = modifier,
    ) {
        // a message that replaces another one fades over it
        NbSwap(data ?: last[0], contentAlignment = Alignment.Center) { d ->
        if (d == null) return@NbSwap
        val bg = if (c.dark) Color(0xF2323B4E) else Color(0xEB1D2A3B)
        Row(
            Modifier.padding(horizontal = 24.dp).widthIn(max = 520.dp).clip(RoundedCornerShape(50))
                .background(bg).padding(start = if (d.kind == ToastKind.Info) 18.dp else 8.dp, end = if (d.action != null) 6.dp else 18.dp)
                .heightIn(min = 40.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (d.kind != ToastKind.Info) {
                Box(
                    Modifier.size(24.dp).clip(CircleShape).background(if (d.kind == ToastKind.Ok) Color(0xFF34D399) else Color(0xFFF87171)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (d.kind == ToastKind.Ok) NbIcons.Check else NbIcons.Close, null, tint = Color.White, modifier = Modifier.size(14.dp))
                }
                Spacer(Modifier.width(10.dp))
            }
            Text(
                d.text, color = Color.White, fontSize = 13.5.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(vertical = 10.dp).weight(1f, fill = false),
            )
            if (d.action != null) {
                Text(
                    d.action, color = lerpInk(c.accent), fontSize = 13.5.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 6.dp).clip(RoundedCornerShape(50))
                        .clickable { state.dismiss(); d.onAction?.invoke() }.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
        }
    }
}

/** A light shade of the accent, readable on the dark message. */
private fun lerpInk(accent: Color) = androidx.compose.ui.graphics.lerp(accent, Color.White, 0.45f)

// ---------------------------------------------------------------- buttons

enum class BtnKind { Primary, Secondary, Danger, Text }

/** The app's button: 44dp high, rounded, filled by [kind]. */
@Composable
fun NbButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: BtnKind = BtnKind.Primary,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) {
    val c = Nb.c
    val (bg, fg) = when (kind) {
        BtnKind.Primary -> c.accentStrong to Color.White
        BtnKind.Secondary -> c.accentSoft to c.accentInk
        BtnKind.Danger -> c.bad.copy(alpha = if (c.dark) 0.2f else 0.1f) to c.bad
        BtnKind.Text -> Color.Transparent to c.muted
    }
    // the main button takes the theme's fill: both colours of a two-colour theme
    val brush = if (kind == BtnKind.Primary) c.fill else androidx.compose.ui.graphics.SolidColor(bg)
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    // 1 enabled, 0 not: the button fades between the two
    val live by androidx.compose.animation.core.animateFloatAsState(if (enabled) 1f else 0f, Motion.fast(), label = "btn")
    Row(
        modifier.pressScale(press).heightIn(min = 44.dp).clip(RoundedCornerShape(14.dp))
            .background(brush, alpha = 0.45f + 0.55f * live)
            .clickable(interactionSource = press, indication = androidx.compose.foundation.LocalIndication.current, enabled = enabled, onClick = onClick).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tint = fg.copy(alpha = fg.alpha * (0.5f + 0.5f * live))
        if (icon != null) {
            Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = tint, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** A text-only button for toolbars and lines of text: "全部断开", "编辑", "全选". */
@Composable
fun NbTextButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Nb.c.accentInk, bold: Boolean = false, enabled: Boolean = true) {
    TextButton(onClick = onClick, modifier = modifier, enabled = enabled) {
        Text(
            text, color = if (enabled) color else color.copy(alpha = 0.45f), maxLines = 1,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

/** The app's switch; [scale] below 1 for switches inside dense rows. */
@Composable
fun NbSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, modifier: Modifier = Modifier, enabled: Boolean = true, scale: Float = 1f) {
    val c = Nb.c
    val fill = c.fill
    // two colours: how far the gradient track is in (it fades with the thumb's slide)
    val on = androidx.compose.animation.core.animateFloatAsState(if (checked) 1f else 0f, Motion.base(), label = "track")
    Switch(
        checked = checked, onCheckedChange = onCheckedChange, enabled = enabled,
        modifier = (if (scale == 1f) modifier else modifier.graphicsLayer { scaleX = scale; scaleY = scale })
            // two colours: the track is drawn here, the plain one and over it the gradient of the
            // one that is on (the switch's own track is see-through then)
            .drawBehind {
                if (c.duo) {
                    val w = 52.dp.toPx()
                    val h = 32.dp.toPx()
                    val at = androidx.compose.ui.geometry.Offset((size.width - w) / 2, (size.height - h) / 2)
                    val track = androidx.compose.ui.geometry.Size(w, h)
                    val round = androidx.compose.ui.geometry.CornerRadius(h / 2)
                    val v = on.value
                    if (enabled && v < 1f) drawRoundRect(c.card, topLeft = at, size = track, cornerRadius = round)
                    if (v > 0f) drawRoundRect(fill, topLeft = at, size = track, cornerRadius = round, alpha = v * if (enabled) 1f else 0.38f)
                }
            },
        colors = SwitchDefaults.colors(
            checkedTrackColor = if (c.duo) Color.Transparent else c.accentStrong,
            checkedBorderColor = Color.Transparent,
            checkedThumbColor = Color.White,
            uncheckedTrackColor = if (c.duo) Color.Transparent else c.card,
            uncheckedBorderColor = c.muted,
            uncheckedThumbColor = c.muted,
        ),
    )
}

// ---------------------------------------------------------------- dialogs

/**
 * A dialog: title, content, and its buttons side by side at the bottom
 * (each as wide as the other; pass [NbButton]s). With glass effects on, the
 * background is blurred.
 *
 * The keyboard never covers it: the dialog's window spans the screen and
 * the card is centred in the space above the keyboard (some systems do not
 * move a dialog's window up for the keyboard by themselves).
 *
 * It pops in, and out again when it is closed through its [NbCloser], which
 * every slot has as its receiver: a button that closes the dialog calls
 * `close { … }` with what it did before (dropping the state that shows the
 * dialog, and its work), or `dismiss()` for [onDismissRequest]. Back and a
 * tap beside the card do the latter by themselves. A button that drops the
 * state directly still works; the dialog is then gone without its exit.
 * [locked]: back and a tap beside the card do nothing (it is left by its
 * buttons only).
 */
@Composable
fun NbAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable NbCloser.() -> Unit,
    dismissButton: @Composable (NbCloser.() -> Unit)? = null,
    title: @Composable (NbCloser.() -> Unit)? = null,
    text: @Composable (NbCloser.() -> Unit)? = null,
    closer: NbCloser = rememberCloser(),
    locked: Boolean = false,
) {
    val c = Nb.c
    val maxH = (LocalConfiguration.current.screenHeightDp * 0.86f).dp
    val exit = rememberOverlayExit(closer, onDismissRequest)
    Dialog(onDismissRequest = { if (!locked) closer.dismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        WindowBlurBehind(shown = !exit.leaving)
        KeyboardResizesWindow()
        val outside = remember { MutableInteractionSource() }
        Box(
            Modifier.fillMaxSize()
                .inert(exit.leaving)
                // a tap beside the card closes the dialog, as before
                .clickable(outside, indication = null) { if (!locked) closer.dismiss() }
                .systemBarsPadding().imePadding().padding(horizontal = 24.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
        AnimatedVisibility(exit.visible, enter = Motion.popIn(), exit = Motion.popOut(), label = "dialog") {
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = if (LocalGlass.current) c.card.copy(alpha = if (c.dark) 0.9f else 0.94f) else c.card,
            border = BorderStroke(1.dp, c.cardBorder),
            modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().heightIn(max = maxH)
                // taps on the card stay on it
                .clickable(remember { MutableInteractionSource() }, indication = null) {},
        ) {
            Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 18.dp)) {
                if (title != null) {
                    ProvideTextStyle(NbType.big.copy(color = c.text)) { closer.title() }
                    Spacer(Modifier.height(10.dp))
                }
                if (text != null) {
                    Box(Modifier.weight(1f, fill = false)) {
                        ProvideTextStyle(NbType.body.copy(color = c.text)) { closer.text() }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (dismissButton != null) Box(Modifier.weight(1f), propagateMinConstraints = true) { closer.dismissButton() }
                    Box(Modifier.weight(1f), propagateMinConstraints = true) { closer.confirmButton() }
                }
            }
        }
        }
        }
    }
}

// ---------------------------------------------------------------- menus

/** A pop-up menu: rounded, with icons; [NbMenuItem]s and [NbMenuDivider]s inside. */
@Composable
fun NbMenu(
    expanded: Boolean, onDismiss: () -> Unit, offset: DpOffset = DpOffset(0.dp, 0.dp),
    /** the least width; 0 for a menu that is as wide as its rows (the sort menu of the nodes page) */
    minWidth: androidx.compose.ui.unit.Dp = 196.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = Nb.c
    DropdownMenu(
        expanded = expanded, onDismissRequest = onDismiss, offset = offset,
        shape = RoundedCornerShape(18.dp), containerColor = c.card, tonalElevation = 0.dp, shadowElevation = 4.dp,
        border = BorderStroke(1.dp, c.cardBorder),
    ) {
        Column(Modifier.padding(horizontal = 6.dp).widthIn(min = minWidth), content = content)
    }
}

@Composable
fun NbMenuItem(text: String, icon: ImageVector?, onClick: () -> Unit, sub: String? = null, danger: Boolean = false, enabled: Boolean = true) {
    val c = Nb.c
    val fg = if (danger) c.bad else c.text
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(11.dp)).clickable(enabled = enabled, onClick = onClick)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (danger) c.bad else c.accentInk, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(12.dp))
        }
        Column {
            Text(text, color = fg, fontSize = 14.5.sp, maxLines = 1)
            if (sub != null) Text(sub, style = NbType.small.copy(fontSize = 11.5.sp), color = c.muted, maxLines = 1)
        }
    }
}

/**
 * Tells where each press on this element starts (in its own coordinates),
 * without taking the press: menus that open at the finger use it.
 */
fun Modifier.pressPosition(onDown: (androidx.compose.ui.geometry.Offset) -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        onDown(awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position)
    }
}

/**
 * A menu that opens where the finger is (a long press), in one go: the
 * position is worked out from the finger and the menu's measured size
 * before the first frame, so it never shows somewhere else first. It opens
 * to the lower right of the finger; on the right half of the screen to the
 * left, and above the finger when there is no room below. It keeps 12 dp
 * from the screen's edges and clear of the status and navigation bars, and
 * grows out of the corner next to the finger.
 *
 * [at] is the finger in the coordinates of the composable this is placed
 * in (see [pressPosition]).
 */
@Composable
fun NbContextMenu(expanded: Boolean, at: androidx.compose.ui.geometry.Offset, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    // The popup stays until the menu has faded out: closing it (a tap on a row, beside it,
    // back) is not a cut. A menu that is not open keeps this one flag and nothing else (every
    // row of the node list has a menu).
    var alive by remember { mutableStateOf(false) }
    if (expanded && !alive) alive = true
    if (!alive) return
    // 0 hidden, 1 open
    val shown = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(expanded) {
        if (expanded) {
            shown.animateTo(1f, Motion.base())
        } else {
            shown.animateTo(0f, Motion.fast())
            alive = false
        }
    }
    val c = Nb.c
    val density = androidx.compose.ui.platform.LocalDensity.current
    val insets = androidx.compose.foundation.layout.WindowInsets.systemBars
    val top = insets.getTop(density)
    val bottom = insets.getBottom(density)
    val margin = with(density) { 12.dp.roundToPx() }
    // where the menu grows from (fractions of its size), set when it is placed
    val origin = remember { floatArrayOf(0f, 0f) }
    val provider = remember(at, top, bottom, margin) {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: androidx.compose.ui.unit.IntRect,
                windowSize: androidx.compose.ui.unit.IntSize,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                popupContentSize: androidx.compose.ui.unit.IntSize,
            ): androidx.compose.ui.unit.IntOffset {
                val w = popupContentSize.width
                val h = popupContentSize.height
                val fx = anchorBounds.left + at.x.toInt()
                val fy = anchorBounds.top + at.y.toInt()
                val minY = top + margin
                val maxY = windowSize.height - bottom - margin
                // to the left on the right half of the screen, or where the right has no room
                var x = if (fx > windowSize.width / 2 || fx + w + margin > windowSize.width) fx - w else fx
                x = x.coerceIn(margin, (windowSize.width - w - margin).coerceAtLeast(margin))
                var y = if (fy + h <= maxY) fy else if (fy - h >= minY) fy - h else maxY - h
                y = y.coerceIn(minY, (maxY - h).coerceAtLeast(minY))
                origin[0] = ((fx - x).toFloat() / w.coerceAtLeast(1)).coerceIn(0f, 1f)
                origin[1] = ((fy - y).toFloat() / h.coerceAtLeast(1)).coerceIn(0f, 1f)
                return androidx.compose.ui.unit.IntOffset(x, y)
            }
        }
    }
    androidx.compose.ui.window.Popup(
        popupPositionProvider = provider,
        onDismissRequest = { if (expanded) onDismiss() },
        // leaving: it no longer takes the focus (back, taps beside it) nor answers taps
        properties = androidx.compose.ui.window.PopupProperties(focusable = expanded, clippingEnabled = false),
    ) {
        Column(
            Modifier
                .inert(!expanded)
                .graphicsLayer {
                    val v = shown.value
                    alpha = v
                    scaleX = 0.92f + 0.08f * v
                    scaleY = 0.92f + 0.08f * v
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(origin[0], origin[1])
                }
                .shadow(4.dp, RoundedCornerShape(18.dp))
                .clip(RoundedCornerShape(18.dp))
                .background(c.card)
                .border(1.dp, c.cardBorder, RoundedCornerShape(18.dp))
                .padding(6.dp)
                .widthIn(min = 196.dp)
                .width(androidx.compose.foundation.layout.IntrinsicSize.Max),
            content = content,
        )
    }
}


@Composable
fun NbMenuDivider() = HorizontalDivider(color = Nb.c.line, thickness = 1.dp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))

// ---------------------------------------------------------------- choices

/**
 * The radio circle in one line with the title, centred on it, and the
 * description below, starting where the title starts. [extra] follows the
 * title.
 */
@Composable
fun RadioTitle(selected: Boolean, title: String, desc: String, extra: @Composable () -> Unit = {}) {
    val c = Nb.c
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // without the 48dp touch area: the whole card is the touch target
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
                RadioButton(selected, null, Modifier.size(20.dp), colors = RadioButtonDefaults.colors(selectedColor = c.accentStrong))
            }
            Text(title, style = NbType.bodyBold, color = c.text, modifier = Modifier.padding(start = 10.dp))
            extra()
        }
        if (desc.isNotEmpty()) Text(desc, style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 30.dp, top = 2.dp))
    }
}

/** One option as a card: highlighted when chosen. */
@Composable
fun ChoiceCard(selected: Boolean, title: String, desc: String, onClick: () -> Unit, extra: @Composable () -> Unit = {}) {
    val c = Nb.c
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .border(1.dp, selColor(selected, c.accentStrong, c.line), RoundedCornerShape(14.dp))
            .background(selColor(selected, c.accentSoft, c.accentSoft.copy(alpha = 0f)))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        RadioTitle(selected, title, desc, extra)
    }
}

class ChoiceOption<V>(val value: V, val title: String, val desc: String = "")

/**
 * Picks one of [options] in a bottom sheet; a tap chooses and closes it: the
 * sheet slides away first, then [onPick] runs (where the caller drops the
 * state that shows the sheet).
 */
@Composable
fun <V> ChoiceSheet(title: String, options: List<ChoiceOption<V>>, current: V, onDismiss: () -> Unit, sub: String? = null, onPick: (V) -> Unit) {
    val c = Nb.c
    val sheet = rememberCloser()
    // the tapped option is marked while the sheet leaves
    var chosen by remember(current) { mutableStateOf(current) }
    dev.efah.nextbox.ui.screens.NbSheet(onDismiss = onDismiss, closer = sheet) {
        Text(title, style = NbType.big, color = c.text)
        if (sub != null) Text(sub, style = NbType.small, color = c.muted, modifier = Modifier.padding(top = 2.dp))
        Spacer(Modifier.height(14.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { o ->
                ChoiceCard(o.value == chosen, o.title, o.desc, onClick = {
                    chosen = o.value
                    sheet.close { onPick(o.value) }
                })
            }
        }
    }
}

// ---------------------------------------------------------------- fields

/** A text field: light, rounded, outlined in the accent while focused. */
@Composable
fun NbField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    textStyle: TextStyle = NbType.body,
    label: @Composable (() -> Unit)? = null,
    placeholder: @Composable (() -> Unit)? = null,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    supportingText: @Composable (() -> Unit)? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    minLines: Int = 1,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(14.dp),
) {
    val c = Nb.c
    OutlinedTextField(
        value = value, onValueChange = onValueChange, modifier = modifier, enabled = enabled, readOnly = readOnly,
        textStyle = textStyle.copy(color = c.text), label = label, placeholder = placeholder, leadingIcon = leadingIcon,
        trailingIcon = trailingIcon, supportingText = supportingText, isError = isError,
        visualTransformation = visualTransformation, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions,
        singleLine = singleLine, maxLines = maxLines, minLines = minLines,
        shape = shape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = c.accentStrong,
            unfocusedBorderColor = c.line,
            disabledBorderColor = c.line,
            focusedContainerColor = c.card,
            unfocusedContainerColor = if (c.dark) c.bg.copy(alpha = 0.5f) else Color(0xFFFCFBFD),
            focusedLabelColor = c.accentInk,
            unfocusedLabelColor = c.muted,
            unfocusedPlaceholderColor = c.muted.copy(alpha = 0.7f),
            focusedPlaceholderColor = c.muted.copy(alpha = 0.7f),
            cursorColor = c.accentStrong,
        ),
    )
}

/**
 * A field with its label above it (not inside the box) and one line below:
 * [error] in red when set, else the [hint].
 */
@Composable
fun NbLabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    hint: String = "",
    error: String = "",
    singleLine: Boolean = true,
    minLines: Int = 1,
    mono: Boolean = false,
) {
    val c = Nb.c
    Column(modifier.fillMaxWidth()) {
        Text(label, style = NbType.small, color = selColor(error.isNotEmpty(), c.bad, c.muted), modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        NbField(
            value, onValueChange, Modifier.fillMaxWidth(), singleLine = singleLine, minLines = minLines, isError = error.isNotEmpty(),
            textStyle = if (mono) NbType.body.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) else NbType.body,
            placeholder = if (placeholder.isEmpty()) null else ({ Text(placeholder) }),
        )
        // the line below: the error takes the hint's place and gives it back
        NbSwap(error.ifEmpty { hint } to error.isNotEmpty()) { (below, bad) ->
            if (below.isNotEmpty()) {
                Text(below, style = NbType.small, color = if (bad) c.bad else c.muted, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- explanations

/** A small "?" that opens [text] in a sheet: for explanations too long for a row. */
@Composable
fun InfoIcon(title: String, text: String, modifier: Modifier = Modifier) {
    val c = Nb.c
    var open by remember { mutableStateOf(false) }
    // drawn, not a "?" character: a glyph sits off the centre of the circle
    Icon(
        NbIcons.Help, T("说明"), tint = c.muted,
        modifier = modifier.padding(start = 4.dp).size(22.dp).clip(CircleShape).clickable { open = true }.padding(1.dp),
    )
    if (open) InfoSheet(title, text) { open = false }
}

@Composable
fun InfoSheet(title: String, text: String, onDismiss: () -> Unit) {
    val c = Nb.c
    val sheet = rememberCloser()
    dev.efah.nextbox.ui.screens.NbSheet(onDismiss = onDismiss, closer = sheet) {
        Text(title, style = NbType.big, color = c.text)
        Spacer(Modifier.height(10.dp))
        text.split("\n\n").forEach {
            Text(it, style = NbType.body.copy(lineHeight = 23.sp), color = c.text, modifier = Modifier.padding(bottom = 10.dp))
        }
        NbButton(T("知道了"), { sheet.dismiss() }, Modifier.fillMaxWidth().padding(top = 6.dp), kind = BtnKind.Secondary)
    }
}


// ---------------------------------------------------------------- tags

/**
 * Values as removable tags, with a field to add more: Enter or "+" adds
 * what was typed, and a pasted list is split right away. [parse] turns the
 * text into values and the parts it cannot use ([onBad] tells about those,
 * which stay in the field). [splitOn] are the characters that end a value
 * while typing (none for regular expressions).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TagInput(
    values: List<String>,
    onChange: (List<String>) -> Unit,
    placeholder: String,
    parse: (String) -> Pair<List<String>, List<String>>,
    onBad: (List<String>) -> Unit,
    draft: String,
    onDraft: (String) -> Unit,
    splitOn: String = "\n,，; ",
    keyboard: androidx.compose.ui.text.input.KeyboardType = androidx.compose.ui.text.input.KeyboardType.Text,
    label: (String) -> String = { it },
    /** A value that is there but cannot stay (a name the lists do not have): its tag is red. */
    wrong: (String) -> Boolean = { false },
) {
    val c = Nb.c
    fun commit(text: String) {
        if (text.isBlank()) return
        val (ok, bad) = parse(text)
        if (ok.isNotEmpty()) onChange((values + ok).distinct())
        onDraft(bad.joinToString(" "))
        if (bad.isNotEmpty()) onBad(bad)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (values.isNotEmpty()) {
            androidx.compose.foundation.layout.FlowRow(
                Modifier.animateContentSize(Motion.settle()),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                values.forEach { v ->
                    val no = wrong(v)
                    Row(
                        Modifier.clip(RoundedCornerShape(9.dp)).background(if (no) c.bad.copy(alpha = 0.14f) else c.line).padding(start = 10.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label(v), style = NbType.small.copy(fontSize = 12.5.sp), color = if (no) c.bad else c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
                        Box(Modifier.size(28.dp).clip(CircleShape).clickable { onChange(values - v) }, contentAlignment = Alignment.Center) {
                            Icon(NbIcons.Close, T("删除"), tint = c.muted, modifier = Modifier.size(12.dp))
                        }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            NbField(
                draft,
                { t ->
                    // a separator typed or pasted ends the values before it
                    val last = t.lastOrNull()
                    if (splitOn.isNotEmpty() && t.length > draft.length && (last != null && last in splitOn || t.any { it == '\n' })) commit(t) else onDraft(t)
                },
                placeholder = { Text(placeholder, maxLines = 1) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { commit(draft) }),
                textStyle = NbType.body.copy(fontSize = 14.sp),
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier.padding(start = 8.dp).size(44.dp).clip(RoundedCornerShape(13.dp)).background(c.accentSoft)
                    .clickable(enabled = draft.isNotBlank()) { commit(draft) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(NbIcons.Plus, T("添加"), tint = c.accentInk, modifier = Modifier.size(20.dp))
            }
        }
    }
}
