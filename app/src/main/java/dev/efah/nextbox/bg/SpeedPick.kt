package dev.efah.nextbox.bg

import android.util.Log
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.libbox.CommandClientOptions
import dev.efah.nextbox.libbox.Libbox
import dev.efah.nextbox.nbcore.Nbcore
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock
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
 * show there), one at a time with the user's, which go first: this one waits
 * for a test that runs, and gives way when the user starts one.
 */
object SpeedPick {
    private const val TAG = "NextBox"
    private const val WAIT = 10 * 60_000L

    /**
     * Runs on the clock's thread (nbcore autotest) and blocks until done. The groups take
     * turns (Repo.backgroundTurn): the clock starts all that are due at the same moment, each
     * on its own thread, and of those only the first used to get its round.
     */
    suspend fun run(policy: Long, tag: String, membersJson: String, current: Long, top: Int, latencyOnly: Boolean) {
        val members = runCatching {
            Json.parseToJsonElement(membersJson).jsonObject.mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v.jsonPrimitive.content } }.toMap()
        }.getOrDefault(emptyMap())
        if (members.isEmpty()) return
        Repo.backgroundTurn.withLock { round(policy, tag, members, current, top, latencyOnly) }
    }

    private suspend fun round(policy: Long, tag: String, members: Map<Long, String>, current: Long, top: Int, latencyOnly: Boolean) {
        // a test that runs first, the user's above all: this one waits for it, and never stops it
        val give = System.currentTimeMillis() + WAIT
        while (Repo.testBusy) {
            if (System.currentTimeMillis() > give || Box.status.value != Status.Started) return
            delay(5000)
        }
        if (Box.status.value != Status.Started) return // (it may have waited for the groups before it)
        // A round that did not run to its end (the user stopped it, or started a test of their
        // own) is no answer: the group stays where it is. Chosen from half a round, it moved
        // off a member that was never measured, and a fixed member counted as failed.
        val latency = Repo.latencyRound(members.keys.toList()) ?: return
        if (Box.status.value != Status.Started) return
        // (a pick that is no longer a member is none: the chooser keeps a member in use that was
        // not measured, and must not keep that one)
        val current = if (current in members) current else 0L
        // The member in use was not measured (an OpenVPN node while connected, or a node reached
        // through one: the tests leave it out, Repo.untestable). There is nothing to judge it by,
        // so a download round would be spent for nothing: the chooser keeps such a member. A
        // group that takes the first working member still asks the chooser, which goes back to a
        // member before it that answered (autotest.ChooseFirst).
        if (!latencyOnly && current != 0L && current !in latency) return
        var speed = emptyMap<Long, Long>()
        if (!latencyOnly) {
            val cand = Nbcore.speedCandidates(json(latency), current, top).split(',').mapNotNull { it.toLongOrNull() }
            // (nobody to download through, every member failed: chosen by the latency alone, as before)
            if (cand.isNotEmpty()) speed = Repo.speedRound(cand) ?: return
            if (Box.status.value != Status.Started) return
        }
        // Both rounds ran to their end, and the member in use has its latency. In the speeds a
        // member has an entry when its download was measured (0: failed); the chooser keeps a
        // working member in use that has none.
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
