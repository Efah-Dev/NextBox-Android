package dev.efah.nextbox.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.ui.theme.Nb

/**
 * Multi-select of a list (多选), the same everywhere: nodes, policy groups,
 * DNS overrides. A long press starts it with that item ticked; then a tap
 * ticks or unticks. [picked] is null when not picking.
 */
@Stable
class Selection<K> {
    var picked by mutableStateOf<Set<K>?>(null)
    val active: Boolean get() = picked != null
    val count: Int get() = picked?.size ?: 0

    fun start(first: K? = null) {
        picked = if (first != null) setOf(first) else emptySet()
    }

    fun stop() {
        picked = null
    }

    fun has(k: K) = picked?.contains(k) == true

    fun toggle(k: K) {
        val p = picked ?: return
        picked = if (k in p) p - k else p + k
    }

    /** All of [keys], or none when they are all ticked already. */
    fun toggleAll(keys: List<K>) {
        picked = if (keys.isNotEmpty() && picked?.containsAll(keys) == true) emptySet() else keys.toSet()
    }

    fun all(keys: List<K>) = keys.isNotEmpty() && picked?.containsAll(keys) == true
}

/**
 * A selection of a page. While picking, the back gesture (or key) leaves
 * picking first; only then does it leave the page.
 */
@Composable
fun <K> rememberSelection(): Selection<K> {
    val s = remember { Selection<K>() }
    androidx.activity.compose.BackHandler(enabled = s.active) { s.stop() }
    return s
}

/** Leaves picking once the list has nothing left (all of it deleted), so the bar goes too. */
@Composable
fun <K> Selection<K>.LeaveWhenEmpty(size: Int) {
    LaunchedEffect(size) { if (size == 0) stop() }
}

/** The round tick of a picked row; it slides in on the left while picking. */
@Composable
fun SelectTick(picking: Boolean, on: Boolean, modifier: Modifier = Modifier) {
    val c = Nb.c
    AnimatedVisibility(
        picking,
        enter = fadeIn() + expandHorizontally(expandFrom = Alignment.Start),
        exit = fadeOut() + shrinkHorizontally(shrinkTowards = Alignment.Start),
    ) {
        Box(
            modifier.padding(end = 12.dp).size(22.dp).clip(CircleShape).background(if (on) c.accentStrong else Color.Transparent)
                .border(1.5.dp, if (on) c.accentStrong else c.muted, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (on) Icon(NbIcons.Check, T("已选中"), tint = Color.White, modifier = Modifier.size(14.dp))
        }
    }
}

/** The page's top bar while picking: leave, how many are ticked, the actions, all / none. */
@Composable
fun SelectionTopBar(count: Int, all: Boolean, onToggleAll: () -> Unit, onClose: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    val c = Nb.c
    TopBar(T("已选 %d 个", count), leading = { BarIcon(NbIcons.Close, T("退出多选"), onClose) }) {
        actions()
        Text(
            if (all) T("取消全选") else T("全选"), color = c.accentInk, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
            modifier = Modifier.padding(end = 8.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onToggleAll)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

/**
 * A bar above a list inside a card or a sheet while picking (where the
 * page's top bar is not the list's): how many, all / none, the actions, leave.
 */
@Composable
fun SelectionBar(count: Int, all: Boolean, onToggleAll: () -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier, actions: @Composable RowScope.() -> Unit = {}) {
    val c = Nb.c
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.accentSoft).padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(T("已选 %d 个", count), color = c.accentInk, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Spacer(Modifier.width(8.dp))
        Text(
            if (all) T("取消全选") else T("全选"), color = c.accentInk, fontSize = 13.sp,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onToggleAll).padding(horizontal = 8.dp, vertical = 6.dp),
        )
        Spacer(Modifier.weight(1f))
        actions()
        BarIcon(NbIcons.Close, T("退出多选"), onClose)
    }
}
