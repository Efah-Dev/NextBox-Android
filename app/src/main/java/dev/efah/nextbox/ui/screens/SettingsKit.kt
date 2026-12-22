package dev.efah.nextbox.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.ui.InfoIcon
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.NbSwitch
import dev.efah.nextbox.ui.Segmented
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType

// 3.0: the settings tab and every page behind it are made of these and nothing else — a group
// is a name over one card (and a line of explanation under it, when one is needed); a row is a
// name with, at its end, a value and an arrow, a switch, or nothing. The main tab had three
// kinds of row (tiles, plain rows, rows with coloured icons) and the pages a fourth.

/** A group: [title] over a card of rows, [foot] under it. */
@Composable
fun SetGroup(title: String? = null, foot: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = Nb.c
    Column {
        if (!title.isNullOrEmpty()) {
            Box(Modifier.height(26.dp).padding(horizontal = 4.dp), contentAlignment = Alignment.CenterStart) {
                Text(title, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, color = c.muted, maxLines = 1)
            }
        }
        NbCard(padding = PaddingValues(0.dp), content = content)
        // an explanation that changes with a choice above it (TCP / URL) fades into the new one
        if (!foot.isNullOrEmpty()) dev.efah.nextbox.ui.NbSwap(foot) { f ->
            Text(f, style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp))
        }
    }
}

/** The line between two rows of a group. */
@Composable
fun SetLine() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Nb.c.line))
}

/** What every row starts with: the icon (when it has one), the name, the line under it. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.SetLabel(label: String, icon: ImageVector?, sub: String?, info: String?, enabled: Boolean = true) {
    val c = Nb.c
    if (icon != null) Icon(icon, null, tint = c.muted, modifier = Modifier.padding(end = 12.dp).size(20.dp))
    Column(Modifier.weight(1f).padding(end = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = NbType.body, color = dev.efah.nextbox.ui.selColor(enabled, c.text, c.muted), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (info != null) InfoIcon(label, info)
        }
        if (!sub.isNullOrEmpty()) Text(sub, style = NbType.small.copy(fontSize = 12.sp, lineHeight = 16.sp), color = c.muted)
    }
}

/** A row that opens something: what it is set to at its end, then an arrow. [dot]: something new behind it. */
@Composable
fun SetNav(
    label: String, value: String = "", icon: ImageVector? = null, sub: String? = null, dot: Boolean = false, info: String? = null,
    enabled: Boolean = true, onClick: () -> Unit,
) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (sub.isNullOrEmpty()) 48.dp else 60.dp).clickable(enabled = enabled, onClick = onClick)
            .padding(start = 14.dp, end = 8.dp, top = if (sub.isNullOrEmpty()) 0.dp else 8.dp, bottom = if (sub.isNullOrEmpty()) 0.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SetLabel(label, icon, sub, info, enabled)
        if (value.isNotEmpty()) {
            Text(
                value, fontSize = 13.sp, lineHeight = 18.sp, color = if (dot) c.accentInk else c.muted, maxLines = 1,
                overflow = if ("://" in value) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 170.dp),
            )
        }
        if (dot) Box(Modifier.padding(start = 6.dp).size(8.dp).clip(CircleShape).background(c.bad))
        Icon(NbIcons.Chevron, null, tint = c.muted.copy(alpha = 0.7f), modifier = Modifier.padding(start = 2.dp).size(18.dp))
    }
}

/** A row that is a switch. */
@Composable
fun SetSwitch(
    label: String, checked: Boolean, icon: ImageVector? = null, sub: String? = null, enabled: Boolean = true, info: String? = null,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (sub.isNullOrEmpty()) 48.dp else 60.dp).clickable(enabled = enabled) { onChange(!checked) }
            .padding(start = 14.dp, end = 14.dp, top = if (sub.isNullOrEmpty()) 0.dp else 8.dp, bottom = if (sub.isNullOrEmpty()) 0.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SetLabel(label, icon, sub, info, enabled)
        NbSwitch(checked, if (enabled) onChange else null, enabled = enabled, scale = 0.85f)
    }
}

/** A row that does something at once (no page behind it): [note] at its end says what happened last. */
@Composable
fun SetAction(label: String, icon: ImageVector? = null, sub: String? = null, note: String = "", enabled: Boolean = true, onClick: () -> Unit) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (sub.isNullOrEmpty()) 48.dp else 60.dp).clickable(enabled = enabled, onClick = onClick)
            .padding(start = 14.dp, end = 14.dp, top = if (sub.isNullOrEmpty()) 0.dp else 8.dp, bottom = if (sub.isNullOrEmpty()) 0.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SetLabel(label, icon, sub, null, enabled)
        if (note.isNotEmpty()) Text(note, fontSize = 13.sp, lineHeight = 18.sp, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 170.dp))
    }
}

/** A row whose control is a choice of two or three, under its name. */
@Composable
fun SetSeg(label: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (label.isNotEmpty()) Text(label, style = NbType.body, color = Nb.c.text)
        Segmented(options, selected, onSelect = onSelect, height = 36.dp)
    }
}
