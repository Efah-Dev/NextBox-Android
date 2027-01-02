package dev.efah.nextbox.bg

import android.net.NetworkCapabilities
import dev.efah.nextbox.App
import dev.efah.nextbox.data.Prefs
import dev.efah.nextbox.data.Profile
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.nbcore.Nbcore
import dev.efah.nextbox.ui.T
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * "Automatically select a node": before connecting (and, if asked for, now
 * and then while connected) the selected node is tested; when it does not
 * answer, the fastest working node of its group (or of all groups) takes over.
 */
object AutoSelect {
    sealed interface Outcome {
        /** The selected node works. */
        data object Kept : Outcome

        /** Another node was selected. */
        data class Switched(val from: String, val to: String, val ms: Int) : Outcome

        /** Nothing works; message says why. */
        data class NoNode(val message: String) : Outcome

        /**
         * Not checked this round: another test runs (the user's goes first), or the node
         * cannot be tested while connected. The selected node stays; it is neither known to
         * work nor a miss.
         */
        data object Unchecked : Outcome
    }

    /** At most this many other nodes are tried, fastest last result first. */
    private const val MAX_CANDIDATES = 64

    /**
     * [still] is asked right before a node is selected: a look made while connected can take
     * minutes (its turn, then the tests), and what it found must not be acted on once the core
     * it looked at has stopped or was started anew. It is then as if nothing was checked.
     */
    suspend fun check(still: () -> Boolean = { true }): Outcome = withContext(Dispatchers.IO) {
        val st = Repo.state.value
        if (st.settings.routeMode == "direct") return@withContext Outcome.Kept
        // a policy group in use picks its own nodes
        if (st.selectedPolicy != 0L) return@withContext Outcome.Kept
        if (!hasNetwork()) return@withContext Outcome.NoNode(T("手机现在没有联网，请检查 Wi-Fi 或移动数据。"))
        val all = Repo.allProfiles()
        val byId = all.associateBy { it.id }
        val current = all.firstOrNull { it.id == st.selectedId }
        if (current != null) {
            when (works(current, byId)) {
                true -> return@withContext Outcome.Kept
                // (another test runs, or the node cannot be tested now: that is no failure, it stays)
                null -> return@withContext Outcome.Unchecked
                false -> {}
            }
        }
        val pool = if (Prefs.autoSelectAll.value || current == null) all else all.filter { it.groupId == current.groupId }
        val candidates = pool.filter { it.id != current?.id && !Repo.untestable(it, byId) }
            .sortedBy { if (it.latency > 0) it.latency else Int.MAX_VALUE }
            .take(MAX_CANDIDATES)
        // A round that was not made, or not to its end (the user's test goes first), says
        // nothing about the nodes: nothing is switched and nothing is reported. With no node
        // selected there is nothing to keep, though: see byStored.
        val unanswered = suspend { if (current == null && still()) byStored(candidates) else Outcome.Unchecked }
        var results = if (candidates.isEmpty()) emptyMap() else test(candidates) ?: return@withContext unanswered()
        if (candidates.isNotEmpty() && results.values.none { it > 0 }) {
            // none answered the test address: perhaps it is the address (see works)
            results = test(candidates, fallbackUrl()) ?: return@withContext unanswered()
        }
        val best = results.filterValues { it > 0 }.minByOrNull { it.value }
        if (best != null) {
            val to = candidates.first { it.id == best.key }
            if (!still()) return@withContext Outcome.Unchecked
            Repo.select(to.id)
            return@withContext Outcome.Switched(current?.name.orEmpty(), to.name, best.value)
        }
        // nothing answered: tell a dead network from dead nodes
        if (!directReachable()) return@withContext Outcome.NoNode(T("手机网络连不上外网，请检查 Wi-Fi 或移动数据。"))
        val tested = candidates.size + if (current != null) 1 else 0
        val where = if (Prefs.autoSelectAll.value || current == null) {
            T("所有分组")
        } else {
            T("「%s」", st.groups.firstOrNull { it.id == current.groupId }?.displayName.orEmpty())
        }
        Outcome.NoNode(
            T("%s里试了 %d 个节点，都连不上。手机网络正常，可能是订阅过期或节点在维护，可以先更新订阅再试。", where, tested),
        )
    }

    /**
     * No node is selected and the nodes could not be tested now (a test of the user's runs,
     * and it goes first): the node is picked by what the earlier tests left, the lowest
     * latency, else the first node ([candidates] come in that order). Left with nothing
     * selected, the connect that asked would fail with 请先选择一个节点.
     */
    private suspend fun byStored(candidates: List<Profile>): Outcome {
        val to = candidates.firstOrNull { !it.info } ?: return Outcome.Unchecked
        Repo.select(to.id)
        // (a node never tested has no figure to show: it is selected without a word)
        return if (to.latency > 0) Outcome.Switched("", to.name, to.latency) else Outcome.Unchecked
    }

    /**
     * Whether the selected node answers a URL test right now; null when it was not checked
     * this round: another test runs (the user's, or a policy group's round that held the turn
     * too long), or the node cannot be tested while connected (Repo.untestable). That is
     * neither a miss nor an answer: whoever counts misses leaves the count as it is. True
     * without a test in direct mode and while a policy group is in use (check would keep the
     * node anyway).
     */
    suspend fun selectedWorks(): Boolean? = withContext(Dispatchers.IO) {
        val st = Repo.state.value
        if (st.settings.routeMode == "direct" || st.selectedPolicy != 0L) return@withContext true
        val all = Repo.allProfiles()
        val p = all.firstOrNull { it.id == st.selectedId } ?: return@withContext false
        works(p, all.associateBy { it.id })
    }

    /**
     * Whether the node answers: the test address, or when that fails the
     * fallback one. A test address can fail where the node works (a node
     * relayed by Cloudflare cannot reach cp.cloudflare.com), and such a node
     * must not be switched away from or count as down. Null: not checked (it
     * cannot be tested now, or the test gave way to another one); the node is
     * neither down nor known to work.
     */
    private suspend fun works(p: Profile, byId: Map<Long, Profile>): Boolean? {
        if (Repo.untestable(p, byId)) return null
        val first = test(listOf(p)) ?: return null
        if ((first[p.id] ?: -1) > 0) return true
        val second = test(listOf(p), fallbackUrl()) ?: return null
        val ok = (second[p.id] ?: -1) > 0
        DebugLog.note("auto select: ${p.name} failed the test address, fallback ${if (ok) "answered" else "failed too"}")
        return ok
    }

    private fun fallbackUrl(): String = Nbcore.fallbackTestURL(Repo.state.value.settings.testUrl)

    /**
     * URL-tests the nodes; id -> ms (-1 failed). The timeout is the auto
     * select one, never shorter than the latency test's: a node that shows a
     * latency in the list must not fail here only for a shorter wait. Null
     * when the test was not made, or not to its end: it never takes the place
     * of a test that runs. Behind a policy group's own round it waits its
     * turn for a while; to a test of the user's it gives way at once
     * (Repo.urlTestQuietly).
     */
    private suspend fun test(nodes: List<Profile>, url: String = Repo.state.value.settings.testUrl): Map<Long, Int>? {
        val s = Repo.state.value.settings
        return Repo.urlTestQuietly(nodes.map { it.id }, url, maxOf(Prefs.autoSelectTimeout.value, s.testTimeout), s.testConcurrency.coerceAtLeast(4))
    }

    private fun hasNetwork(): Boolean {
        val cm = App.connectivity
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** A TCP handshake with public DNS servers in and outside mainland China. */
    private fun directReachable(): Boolean = listOf("223.5.5.5" to 53, "1.1.1.1" to 53, "119.29.29.29" to 53).any { (host, port) ->
        runCatching { Socket().use { it.connect(InetSocketAddress(host, port), 2000) } }.isSuccess
    }
}
