package dev.efah.nextbox.bg

import android.util.Log
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.libbox.CommandClientOptions
import dev.efah.nextbox.libbox.Libbox
import dev.efah.nextbox.nbcore.Nbcore
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * A download-speed policy group (下载最快), as NextBox for Windows: the
 * latency of every member is tested, then the download speed of the few
 * with the lowest latency (and of the member in use, to compare), and the
 * group moves to the fastest when it is clearly faster (nbcore
 * SpeedCandidates / ChooseMember). After a network change only the latency
 * is tested. The tests are the node page's own (their progress and results
 * show there), one at a time with the user's.
 */
object SpeedPick {
    private const val TAG = "NextBox"
    private const val WAIT = 10 * 60_000L

    /** Runs on the clock's thread (nbcore autotest) and blocks until done. */
    suspend fun run(policy: Long, tag: String, membersJson: String, current: Long, top: Int, latencyOnly: Boolean) {
        val members = runCatching {
            Json.parseToJsonElement(membersJson).jsonObject.mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v.jsonPrimitive.content } }.toMap()
        }.getOrDefault(emptyMap())
        if (members.isEmpty()) return
        // a test of the user's first
        val give = System.currentTimeMillis() + WAIT
        while (Repo.testing.value.isNotEmpty() || Repo.speedRun.value != null || Repo.unlockRun.value.isNotEmpty()) {
            if (System.currentTimeMillis() > give || Box.status.value != Status.Started) return
            delay(5000)
        }
        val latency = ConcurrentHashMap<Long, Int>()
        Repo.testLatency(members.keys.toList(), mode = "url", onEach = { id, ms -> latency[id] = ms })?.join() ?: return
        if (Box.status.value != Status.Started) return
        val speed = ConcurrentHashMap<Long, Long>()
        if (!latencyOnly) {
            val cand = Nbcore.speedCandidates(json(latency), current, top).split(',').mapNotNull { it.toLongOrNull() }
            Repo.testSpeed(cand, onEach = { id, v -> speed[id] = v })?.join()
            if (Box.status.value != Status.Started) return
        }
        val pick = Nbcore.choosePolicyMember(policy, current, json(latency), json(speed))
        // a member the user fixed that failed twice in a row: the group picks again
        runCatching { Nbcore.takePinNotice() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let {
            Box._notice.value = it
            Repo.loadPolicies()
        }
        val out = members[pick] ?: return
        if (pick == current) return
        val c = Libbox.newCommandClient(BoxRunner.QuietHandler(), CommandClientOptions())
        val moved = runCatching {
            c.connect()
            c.selectOutbound(tag, out)
        }.onFailure { Log.w(TAG, "speed pick $tag", it) }.isSuccess
        runCatching { c.disconnect() }
        if (!moved) return
        // the next connection starts with it (the core keeps running: no reload)
        runCatching { Nbcore.selectPolicyNode(policy, pick) }
        Repo.loadPolicies()
    }

    private fun json(m: Map<Long, Number>) = m.entries.joinToString(",", "{", "}") { "\"${it.key}\":${it.value}" }
}
