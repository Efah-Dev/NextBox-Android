package dev.efah.nextbox.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbColors
import dev.efah.nextbox.ui.theme.NbType

/**
 * What a node's own parameters make risky (Profile.risk, worked out by the
 * core: store.Risks), in words. The list marks such a node with a small
 * triangle; the menu of the node and its editor say why with [RiskNote].
 * Nothing is tested and the node can be used all the same.
 */
object Risk {
    /** Red for a node that encrypts nothing, amber for the rest. */
    fun color(kinds: List<String>, c: NbColors): Color = if (kinds.firstOrNull() == "plain") c.bad else c.mid

    /** [advice]: for the editor, which also says what can be done; without, for the node's menu. */
    fun title(kind: String, advice: Boolean = false): String = when (kind) {
        "plain" -> if (advice) T("流量未加密") else T("未加密")
        "insecure" -> if (advice) T("已跳过证书验证") else T("跳过证书验证")
        else -> T("加密方式过时")
    }

    fun text(kind: String, advice: Boolean): String = when (kind) {
        "plain" -> if (advice) T("内容可能被他人看到，建议只在可信网络中使用。") else T("内容可能被他人看到。")
        "insecure" -> if (advice) T("可能连到假冒的服务器。自建节点建议关闭“跳过证书验证”。") else T("可能连到假冒的服务器。")
        else -> if (advice) T("这种加密已不安全，自建节点建议换用 aes-128-gcm 等。") else T("这种加密已不安全。")
    }
}

/** One tinted card for each risk of a node: a triangle, what it is, and why (with [advice], what to do). */
@Composable
fun RiskNote(kinds: List<String>, advice: Boolean, modifier: Modifier = Modifier) {
    val c = Nb.c
    Column(modifier, verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
        for (kind in kinds) {
            val ink = if (kind == "plain") c.bad else c.mid
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(ink.copy(alpha = 0.13f)).padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Icon(NbIcons.Warning, null, tint = ink, modifier = Modifier.padding(top = 1.dp).size(18.dp))
                Column(Modifier.padding(start = 10.dp)) {
                    Text(Risk.title(kind, advice), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = c.text)
                    Text(Risk.text(kind, advice), style = NbType.small.copy(fontSize = 12.sp, lineHeight = 17.sp), color = c.text, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
    }
}
