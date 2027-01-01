package dev.efah.nextbox.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.data.Profile
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.ui.screens.LatencyText
import dev.efah.nextbox.ui.theme.Nb

/**
 * A node's test results on the right of its row: the latency above the
 * download speed, centred on each other; only one of them, centred, when
 * the other was never measured. While a test runs: a spinner (latency),
 * the live speed or 等待中 (download).
 */
@Composable
fun TestResults(p: Profile, latencyTesting: Boolean, modifier: Modifier = Modifier, align: Alignment.Horizontal = Alignment.End) {
    val c = Nb.c
    // a tap on the word of a failed download test says the whole reason
    val toast = dev.efah.nextbox.ui.LocalToast.current
    // read here, not by the page: only this small part follows the live figures
    val run = Repo.speedRun.collectAsState().value
    val speedLive = run != null && run.current == p.id
    val speedWaiting = run != null && p.id in run.waiting
    val hasSpeed = p.speedAt != 0L || speedLive || speedWaiting
    // the figures line up on their right edge, latency above speed
    Column(modifier, horizontalAlignment = align) {
        // the spinner and the result take each other's place with a short fade
        Box(Modifier.fadeInOnChange(latencyTesting)) {
            if (latencyTesting) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = c.accent)
            } else {
                LatencyText(p.latency, error = p.latencyError)
            }
        }
        if (hasSpeed) {
            // the words change with a short fade (not the live figure: it changes every quarter second)
            AnimatedContent(
                when {
                    speedLive -> "live"
                    speedWaiting -> "wait"
                    p.speedError.isNotEmpty() -> "bad"
                    else -> "ok"
                },
                transitionSpec = { Motion.fadeIn() togetherWith Motion.fadeOut() },
                label = "speed",
            ) { kind ->
                val (text, color) = when (kind) {
                    "live" -> "↓ " + fmtSpeed(run?.live ?: 0) to c.accent
                    "wait" -> T("等待中") to c.muted
                    "bad" -> speedWhy(p.speedReason) to c.bad
                    else -> fmtSpeed(p.speed) to c.text.copy(alpha = 0.72f)
                }
                Text(text, color = color, fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false, modifier = if (kind == "bad") Modifier.clickable { toast.error(p.speedError.ifEmpty { text }) } else Modifier)
            }
        }
    }
}

/**
 * Why a download test failed, in a word that fits where the speed would be (the row keeps
 * its height): the reason the core gives (speedtest.Reason*, "http:403").
 */
fun speedWhy(reason: String): String = when {
    reason == "timeout" -> T("超时")
    reason.startsWith("http:") -> T("被拒 %s", reason.removePrefix("http:"))
    reason == "connect" -> T("连不上")
    reason == "nodata" -> T("无数据")
    reason == "stalled" -> T("被限速")
    reason == "cut" -> T("中断")
    else -> T("失败")
}
