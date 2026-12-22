package dev.efah.nextbox.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.data.UnlockResult
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.Motion
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.fmtAgo
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType

/** What an unlock result says: a short text and its colour. */
@Composable
fun unlockLabel(r: UnlockResult): Pair<String, Color> {
    val c = Nb.c
    val region = if (r.region.isNotEmpty()) " · " + r.region else ""
    return when (r.status) {
        "yes" -> T("可用") + region to c.good
        "partial" -> (if (r.note == "originals") T("仅自制剧") else T("部分可用")) + region to c.mid
        "no" -> T("不可用") to c.bad
        // the service answered, but not in a way that tells (Gemini and others at times)
        "unknown" -> T("未知") to c.muted
        else -> T("检测失败") to c.muted
    }
}

/** The unlock results of one node (B9): one row per service, and a button to check again. */
@Composable
fun UnlockSheet(nodeId: Long, onDismiss: () -> Unit) {
    val c = Nb.c
    val all by Repo.allNodes.collectAsState()
    val running by Repo.unlockRun.collectAsState()
    val node = all.firstOrNull { it.id == nodeId } ?: return
    val checking = nodeId in running
    val sheet = dev.efah.nextbox.ui.rememberCloser()
    NbSheet(onDismiss, closer = sheet) {
        Text(T("%s · 解锁检测", node.name), style = NbType.big, color = c.text, maxLines = 2)
        Text(
            if (node.unlockAt != 0L) T("%s检测 · 结果仅供参考，服务会调整检测方式", fmtAgo(node.unlockAt)) else T("还没有检测过"),
            style = NbType.small, color = c.muted, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
        )
        Repo.unlockServices.forEachIndexed { i, (id, name) ->
            if (i > 0) HorizontalDivider(color = c.line, thickness = 0.5.dp)
            Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = NbType.bodyBold, color = c.text, modifier = Modifier.weight(1f))
                val r = node.unlock?.firstOrNull { it.service == id }
                AnimatedContent(if (checking) "wait" else r?.let { it.status + it.region + it.note } ?: "-", transitionSpec = { Motion.fadeIn() togetherWith Motion.fadeOut() }, label = "unlock") { key ->
                    if (key == "wait") {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = c.accent)
                    } else if (r == null) {
                        Text("—", color = c.muted)
                    } else {
                        val (text, color) = unlockLabel(r)
                        Text(
                            text, color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NbButton(if (checking) T("检测中…") else T("重新检测"), { Repo.checkUnlock(listOf(nodeId)) }, Modifier.weight(1f), kind = BtnKind.Secondary, enabled = running.isEmpty())
            NbButton(T("好的"), { sheet.dismiss() }, Modifier.weight(1f))
        }
    }
}
