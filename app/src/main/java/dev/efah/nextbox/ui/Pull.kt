package dev.efah.nextbox.ui

import androidx.compose.animation.core.animate
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.ui.theme.Nb

/**
 * Pulling a list that is already at its top further down (3.0.5): the nodes
 * page opens the list of subscriptions that way, and that list updates every
 * subscription. A pull only begins where the list has nothing left to scroll,
 * so it never takes a scroll away; on the way back up it is given back first.
 *
 * Put [connection] on the list with `nestedScroll`, move the list by [offset]
 * in its drawing (`graphicsLayer { translationY = pull.offset }`) and show a
 * [PullHint] where the room opens.
 */
@Stable
class PullDown internal constructor(
    /** How far (px) the finger has to pull for [onPulled]; the list moves half as far as the finger. */
    val threshold: Float,
    private val limit: Float,
    private val enabled: () -> Boolean,
    private val onPulled: () -> Unit,
) {
    /** How far the list is pulled down, px. */
    var offset by mutableFloatStateOf(0f)
        private set

    /** Letting go now does it. */
    val ready: Boolean get() = offset >= threshold

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            // back up again: the pull goes first, then the list scrolls
            if (source != NestedScrollSource.UserInput || offset <= 0f || available.y >= 0f) return Offset.Zero
            val before = offset
            offset = (offset + available.y * 0.5f).coerceAtLeast(0f)
            return Offset(0f, (offset - before) * 2f)
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            // what the list could not scroll: it is at its top
            if (source != NestedScrollSource.UserInput || available.y <= 0f || !enabled()) return Offset.Zero
            offset = (offset + available.y * 0.5f).coerceAtMost(limit)
            return Offset(0f, available.y)
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (offset <= 0f) return Velocity.Zero
            if (ready) onPulled()
            animate(offset, 0f, animationSpec = Motion.settle()) { v, _ -> offset = v }
            return available // the list stays where it is
        }
    }
}

@Composable
fun rememberPullDown(enabled: Boolean = true, onPulled: () -> Unit): PullDown {
    val density = LocalDensity.current
    val on by rememberUpdatedState(enabled)
    val act by rememberUpdatedState(onPulled)
    val haptic = LocalHapticFeedback.current
    val pull = remember(density) {
        PullDown(with(density) { 64.dp.toPx() }, with(density) { 96.dp.toPx() }, { on }, { act() })
    }
    // a tick when the pull is far enough: letting go now does it
    LaunchedEffect(pull.ready) { if (pull.ready) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    return pull
}

/**
 * What a pull will do, in the room it opens above the list: [idle] while the
 * pull is not far enough, [ready] once letting go does it. As tall as the
 * pull; nothing while there is none.
 */
@Composable
fun PullHint(pull: PullDown, idle: String, ready: String, icon: ImageVector, modifier: Modifier = Modifier) {
    if (pull.offset <= 0f) return
    val c = Nb.c
    val density = LocalDensity.current
    Box(
        modifier.fillMaxWidth().height(with(density) { pull.offset.toDp() })
            .graphicsLayer { alpha = (pull.offset / (pull.threshold * 0.7f)).coerceIn(0f, 1f) },
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(30.dp).shadow(3.dp, CircleShape).clip(CircleShape).background(c.card)
                    .graphicsLayer { rotationZ = if (pull.ready) 180f else 0f },
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = c.accentInk, modifier = Modifier.size(16.dp))
            }
            Text(
                if (pull.ready) ready else idle, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                color = if (pull.ready) c.accentInk else c.muted, maxLines = 1, modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}
