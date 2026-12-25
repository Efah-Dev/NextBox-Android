package dev.efah.nextbox.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.ui.Alignment
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.unit.IntOffset
import androidx.compose.runtime.getValue
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer

/**
 * The one set of durations and curves of every animation in the app, the
 * same as NextBox for Windows (frontend/src/motion/motion.css): things that
 * come in decelerate, things that go accelerate and are quicker, a pressed
 * control springs back. Screens take their transitions from here instead of
 * writing numbers of their own.
 */
object Motion {
    const val PRESS = 80 // a control pressed: it sinks in at once
    const val FAST = 120 // colours, things leaving
    const val BASE = 200
    const val SLOW = 300 // pages and steps coming in

    val decel = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val accel = CubicBezierEasing(0.4f, 0f, 1f, 1f)

    fun <T> fast(): FiniteAnimationSpec<T> = tween(FAST, easing = accel)
    fun <T> base(): FiniteAnimationSpec<T> = tween(BASE, easing = decel)
    fun <T> slow(): FiniteAnimationSpec<T> = tween(SLOW, easing = decel)

    /** Let go, sliders, thumbs: back with a little overshoot. */
    fun <T> bounce(): FiniteAnimationSpec<T> = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow)

    /** Things that move to a new place (list rows, cards): no overshoot. */
    fun <T> settle(): FiniteAnimationSpec<T> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

    fun fadeIn(): EnterTransition = fadeIn(tween(BASE, easing = decel))
    fun fadeOut(): ExitTransition = fadeOut(tween(FAST, easing = accel))

    /** A block that opens and closes in place (the Windows Reveal). */
    fun reveal(): EnterTransition = expandVertically(tween(SLOW, easing = decel)) + fadeIn(tween(BASE, delayMillis = 60))
    fun conceal(): ExitTransition = shrinkVertically(tween(BASE, easing = accel)) + fadeOut(tween(FAST))

    /** The same sideways, from the start of a row (the tick of a row being picked). */
    fun revealAcross(): EnterTransition = expandHorizontally(tween(BASE, easing = decel), expandFrom = Alignment.Start) + fadeIn(tween(BASE, easing = decel))
    fun concealAcross(): ExitTransition = shrinkHorizontally(tween(BASE, easing = accel), shrinkTowards = Alignment.Start) + fadeOut(tween(FAST))

    /** Popups and sheets' contents: scale up a little from where they open. */
    fun popIn(): EnterTransition = scaleIn(spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium), initialScale = 0.94f) + fadeIn(tween(FAST))
    fun popOut(): ExitTransition = scaleOut(tween(FAST, easing = accel), targetScale = 0.97f) + fadeOut(tween(FAST))

    /** What comes up from the bottom edge and goes back there (a message, a bar of buttons, a pill). */
    fun riseIn(): EnterTransition = slideInVertically(tween(SLOW, easing = decel)) { it / 2 } + fadeIn(tween(BASE, easing = decel))
    fun sinkOut(): ExitTransition = slideOutVertically(tween(FAST, easing = accel)) { it / 2 } + fadeOut(tween(FAST, easing = accel))

    /**
     * Shared axis: the new content comes in from the side it lies on ([dir]
     * 1 = right, -1 = left) while the old one leaves the other way, both at
     * once, so there is no blank moment between them.
     */
    fun slideIn(dir: Int): EnterTransition =
        slideInHorizontally(tween(SLOW, easing = decel)) { it * dir / 5 } + fadeIn(tween(BASE, delayMillis = 40, easing = decel))

    fun slideOut(dir: Int): ExitTransition =
        slideOutHorizontally(tween(FAST + 60, easing = accel)) { -it * dir / 6 } + fadeOut(tween(FAST, easing = accel))

    /**
     * A whole page that covers the one it belongs to (the page of a tab that is opened over that
     * tab): it comes in from the right edge and leaves there, solid all the way. Unlike the
     * shared axis above, the page under it stays where it is, so a fade would show the two
     * through each other.
     */
    fun pageIn(): EnterTransition = slideInHorizontally(tween(SLOW, easing = decel)) { it }
    fun pageOut(): ExitTransition = slideOutHorizontally(tween(BASE, easing = accel)) { it }

    /** The same for a page that was pulled down: it comes from the top and leaves that way. */
    fun pageDown(): EnterTransition = androidx.compose.animation.slideInVertically(tween(SLOW, easing = decel)) { -it }
    fun pageUp(): ExitTransition = androidx.compose.animation.slideOutVertically(tween(BASE, easing = accel)) { -it }

    /** Rows of a lazy list that move (sorting, results arriving, clearing). */
    val itemPlacement: FiniteAnimationSpec<IntOffset> = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
}

/**
 * A control or card that is pressed sinks in a little at once and springs
 * back when let go (the buttons of NextBox for Windows): pass the same
 * [interaction] to its clickable.
 */
@androidx.compose.runtime.Composable
fun androidx.compose.ui.Modifier.pressScale(
    interaction: androidx.compose.foundation.interaction.InteractionSource,
    scale: Float = 0.96f,
): androidx.compose.ui.Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val s by androidx.compose.animation.core.animateFloatAsState(
        if (pressed) scale else 1f,
        if (pressed) tween(Motion.PRESS) else Motion.bounce(),
        label = "press",
    )
    return this.then(androidx.compose.ui.Modifier.graphicsLayer { scaleX = s; scaleY = s })
}
