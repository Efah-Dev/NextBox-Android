package dev.efah.nextbox.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.TwoWayConverter
import androidx.compose.animation.core.VectorizedFiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

// The shared pieces of motion (3.0.3). Motion.kt holds the durations and curves; here are the
// few components every screen builds its transitions from, so that the same thing moves the same
// way everywhere:
//
//  - NbCloser: a dialog, sheet or full page that is closed plays its exit first;
//  - TabPage: a full-screen page inside a tab slides like the pages over the tabs;
//  - NbReveal / NbPop / NbSwap: a line or block that comes and goes, or is replaced by another
//    (rememberLast keeps what it showed while it goes; fadeInOnChange is the light form for rows);
//  - nbItem: rows of a lazy list that are added, removed or moved (ItemMotion: or just replaced);
//  - selColor / selWidth / animColor: a colour or a line that follows a selection;
//  - spinning: something that turns while work is under way.

// ---------------------------------------------------------------- closing

/**
 * Closes the dialog, sheet or full page it is given to, with that one's exit animation.
 *
 * Those are shown by the caller's own state (`if (open) NbSheet(...)`), and dropping the state
 * removes them from one frame to the next. So what closes one goes through here: [close] plays
 * the exit and only then runs the caller's code, which drops the state and does what the tap
 * was for (`close { dialog = null; save() }`); [dismiss] is [close] with the overlay's own
 * onDismiss. A second call while the exit runs does nothing, and so does every other tap on
 * what is leaving.
 *
 * A dialog hands it to its slots as their receiver. Where it is needed outside (a sheet's
 * buttons, a page left from a dialog), make one with [rememberCloser] and pass it as `closer`.
 * Not given to anything on screen, [close] just runs its block.
 */
@Stable
class NbCloser internal constructor() {
    private var start: ((() -> Unit) -> Unit)? = null
    private var onDismiss: (() -> Unit)? = null

    fun close(then: () -> Unit) {
        val s = start
        if (s != null) s(then) else then()
    }

    fun dismiss() {
        onDismiss?.let { close(it) }
    }

    internal fun bind(start: (() -> Unit) -> Unit, onDismiss: () -> Unit) {
        this.start = start
        this.onDismiss = onDismiss
    }

    internal fun unbind(start: (() -> Unit) -> Unit) {
        if (this.start === start) {
            this.start = null
            this.onDismiss = null
        }
    }
}

@Composable
fun rememberCloser(): NbCloser = remember { NbCloser() }

/** An exit that has not ended after this long is not waited for (the app went to the background). */
internal const val EXIT_LIMIT = 1000L

/**
 * The enter and exit of an overlay drawn in a window of its own (a dialog, a full page): its
 * content sits in an AnimatedVisibility on [visible], and [leaving] is true from the tap that
 * closes it.
 */
@Stable
internal class OverlayExit {
    val visible = MutableTransitionState(false).apply { targetState = true }
    var pending by mutableStateOf<(() -> Unit)?>(null)
    val leaving: Boolean get() = pending != null

    fun start(then: () -> Unit) {
        if (pending != null) return
        pending = then
        visible.targetState = false
    }
}

@Composable
internal fun rememberOverlayExit(closer: NbCloser, onDismiss: () -> Unit): OverlayExit {
    val exit = remember { OverlayExit() }
    val dismiss by rememberUpdatedState(onDismiss)
    DisposableEffect(closer, exit) {
        val start: (() -> Unit) -> Unit = { exit.start(it) }
        closer.bind(start) { dismiss() }
        onDispose { closer.unbind(start) }
    }
    val pending = exit.pending
    LaunchedEffect(pending) {
        if (pending == null) return@LaunchedEffect
        withTimeoutOrNull(EXIT_LIMIT) { snapshotFlow { exit.visible.isIdle && !exit.visible.currentState }.first { it } }
        pending()
        // The caller drops the overlay now, which ends this effect. Still here two frames
        // later: it kept the overlay (it did not close after all), so it is shown again
        // rather than left open and invisible.
        repeat(2) { withFrameNanos { } }
        exit.pending = null
        exit.visible.targetState = true
    }
    return exit
}

/** Takes every touch while [on]: what is leaving the screen no longer answers taps. */
fun Modifier.inert(on: Boolean): Modifier = if (!on) this else pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}

// ---------------------------------------------------------------- pages inside a tab

/**
 * A full-screen page that belongs to one tab (the group picker, the WARP page): it slides in
 * from the right edge over the tab and leaves the same way (Motion.pageIn / pageOut).
 * It stays in the composition while it leaves, so the caller only flips [visible].
 */
@Composable
fun TabPage(visible: Boolean, modifier: Modifier = Modifier, content: @Composable AnimatedVisibilityScope.() -> Unit) =
    // leaving, it takes no more taps (a second tap on a row would pick again)
    AnimatedVisibility(visible, modifier.inert(!visible), enter = Motion.pageIn(), exit = Motion.pageOut(), label = "tabPage", content = content)

/**
 * [TabPage] on a state the caller keeps, to know when the page is gone: `state.targetState` is
 * whether it is asked for, `state.currentState` stays true until it has left the screen.
 */
@Composable
fun TabPage(
    state: MutableTransitionState<Boolean>, modifier: Modifier = Modifier,
    /** It was pulled down: it comes from the top and leaves that way (the list of subscriptions). */
    fromTop: Boolean = false,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) = AnimatedVisibility(
    state, modifier.inert(!state.targetState),
    enter = if (fromTop) Motion.pageDown() else Motion.pageIn(), exit = if (fromTop) Motion.pageUp() else Motion.pageOut(),
    label = "tabPage", content = content,
)

// ---------------------------------------------------------------- lines and blocks

/** A line or block that comes and goes in place (a hint, an error, a section): it opens and closes. */
@Composable
fun NbReveal(visible: Boolean, modifier: Modifier = Modifier, content: @Composable AnimatedVisibilityScope.() -> Unit) =
    AnimatedVisibility(visible, modifier, enter = Motion.reveal(), exit = Motion.conceal(), label = "reveal", content = content)

/** A small thing that pops in and out where it is (a badge, a tick, a button). */
@Composable
fun NbPop(visible: Boolean, modifier: Modifier = Modifier, content: @Composable AnimatedVisibilityScope.() -> Unit) =
    AnimatedVisibility(visible, modifier, enter = Motion.popIn(), exit = Motion.popOut(), label = "pop", content = content)

/**
 * What is shown for [state] takes the place of what was shown before: one fades out, the
 * other in, and the space they take follows. [contentKey] tells which states show the same
 * thing (no transition between those). [resize] false takes the new size at once: for a
 * screen's header, whose height the list under it is laid out by (animated, the whole list
 * would be built again every frame).
 */
@Composable
fun <S> NbSwap(
    state: S,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    resize: Boolean = true,
    contentKey: (S) -> Any? = { it },
    content: @Composable AnimatedContentScope.(S) -> Unit,
) = AnimatedContent(
    state, modifier,
    transitionSpec = {
        // never clipped (what leaves may be larger than what comes); not resizing, the size is the new one at once
        (Motion.fadeIn() togetherWith Motion.fadeOut()) using SizeTransform(clip = false) { _, _ -> if (resize) Motion.settle() else snap() }
    },
    contentAlignment = contentAlignment, label = "swap", contentKey = contentKey, content = content,
)

/**
 * [value], or while it is null the last one it had. What leaves the screen is still drawn
 * for a moment after its state was dropped: it shows what it showed, not an empty shell.
 */
@Composable
fun <T : Any> rememberLast(value: T?): T? {
    val last = remember { arrayOfNulls<Any>(1) }
    if (value != null) last[0] = value
    @Suppress("UNCHECKED_CAST")
    return last[0] as T?
}

/**
 * For what takes the place of something else in a row of a long list (a result where the
 * spinner was): when [key] changes, it fades in. Much lighter than an AnimatedContent in every
 * row, and nothing plays when the row first shows.
 */
@Composable
fun Modifier.fadeInOnChange(key: Any?): Modifier {
    val seen = remember { arrayOf(key) }
    // Nothing until the key first changes (most rows never change). Each change gets a fade of
    // its own, made see-through while composing: the frame of the change already draws that way.
    // What is drawn follows this one value and nothing else, and the fade always runs to the
    // end. (Up to 3.0.3 a plain counter beside the value decided; drawn before the fade had
    // begun, a result stayed see-through until its row was made anew.)
    val fade = remember { mutableStateOf<Animatable<Float, androidx.compose.animation.core.AnimationVector1D>?>(null) }
    if (seen[0] != key) {
        seen[0] = key
        fade.value = Animatable(0f)
    }
    val alpha = fade.value ?: return this
    LaunchedEffect(alpha) {
        try {
            alpha.animateTo(1f, Motion.base())
        } finally {
            // cut short (the row left, a newer change took over): never left half shown
            if (alpha.value < 1f) kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { alpha.snapTo(1f) }
        }
    }
    return graphicsLayer { this.alpha = alpha.value }
}

/**
 * Turns while [on] (a refresh under way). Stopped, it finishes the turn it is in instead of
 * jumping back to upright. It stands still while its page is not the one on screen.
 */
@Composable
fun Modifier.spinning(on: Boolean): Modifier {
    val angle = remember { Animatable(0f) }
    val active = LocalPageActive.current
    LaunchedEffect(on, active) {
        fun rest() = ((360f - angle.value) / 360f * 900).toInt().coerceAtLeast(1)
        if (on && active) {
            while (true) {
                angle.animateTo(360f, tween(rest(), easing = LinearEasing))
                angle.snapTo(0f)
            }
        } else if (angle.value != 0f) {
            angle.animateTo(360f, tween(rest(), easing = Motion.decel))
            angle.snapTo(0f)
        }
    }
    return graphicsLayer { rotationZ = angle.value }
}

// ---------------------------------------------------------------- lists

/**
 * For an item of a lazy list: it fades in and out when it is added or removed and moves to its
 * new place. [fade] false keeps the move only (a list whose whole content was just replaced).
 */
fun LazyItemScope.nbItem(fade: Boolean = true): Modifier =
    Modifier.animateItem(if (fade) Motion.base() else null, Motion.itemPlacement, if (fade) Motion.fast() else null)

/**
 * The same motion for a list that is sometimes replaced as a whole (another group of nodes):
 * while [still] says so, its items neither fade nor move, they are just there. [still] is asked
 * when an item's animation starts, not while composing, so switching it costs no recomposition.
 */
@Stable
class ItemMotion(still: () -> Boolean) {
    val fadeIn: FiniteAnimationSpec<Float> = Gated(Motion.base(), still)
    val placement: FiniteAnimationSpec<IntOffset> = Gated(Motion.itemPlacement, still)
    val fadeOut: FiniteAnimationSpec<Float> = Gated(Motion.fast(), still)
}

/** [nbItem] with an [ItemMotion]; [place] false while a row of the list is dragged. */
fun LazyItemScope.nbItem(motion: ItemMotion, place: Boolean = true): Modifier =
    Modifier.animateItem(motion.fadeIn, if (place) motion.placement else null, motion.fadeOut)

private class Gated<T>(private val spec: FiniteAnimationSpec<T>, private val still: () -> Boolean) : FiniteAnimationSpec<T> {
    override fun <V : AnimationVector> vectorize(converter: TwoWayConverter<T, V>): VectorizedFiniteAnimationSpec<V> =
        if (still()) snap<T>().vectorize(converter) else spec.vectorize(converter)
}

// ---------------------------------------------------------------- colours

/** A colour that follows a selection ([on]), changing over the app's usual time. */
@Composable
fun selColor(on: Boolean, selected: Color, normal: Color): Color = animColor(if (on) selected else normal)

/** A width that follows a selection (the ring of a radio mark, of a card in use). */
@Composable
fun selWidth(on: Boolean, selected: Dp, normal: Dp): Dp {
    val v by animateDpAsState(if (on) selected else normal, Motion.base(), label = "width")
    return v
}

/** [target], reached over the app's usual time when it changes. */
@Composable
fun animColor(target: Color): Color {
    val v by animateColorAsState(target, Motion.base(), label = "color")
    return v
}
