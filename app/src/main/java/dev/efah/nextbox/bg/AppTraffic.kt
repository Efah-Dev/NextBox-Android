package dev.efah.nextbox.bg

import android.content.Context
import dev.efah.nextbox.libbox.ConnectionEvents
import dev.efah.nextbox.libbox.Libbox
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The traffic of each app (A10), from the connections the core reports while
 * "显示连接所属的应用" is on: for this connection, and for today (kept in
 * app_traffic.tsv, not in backups). A connection counts for the app that
 * opened it; one without an app counts as "".
 */
object AppTraffic {
    data class Use(val pkg: String, val up: Long, val down: Long, val conns: Int) {
        val total get() = up + down
    }

    private class Live(val pkg: String, var up: Long, var down: Long)

    private val live = HashMap<String, Live>()
    private val session = HashMap<String, LongArray>() // pkg -> up, down, connections (closed ones)
    private val today = HashMap<String, LongArray>()
    private var day = ""
    private var file: File? = null
    private var published = 0L
    private var saved = 0L

    private val _session = MutableStateFlow<List<Use>>(emptyList())
    private val _today = MutableStateFlow<List<Use>>(emptyList())
    val sessionUse: StateFlow<List<Use>> = _session.asStateFlow()
    val todayUse: StateFlow<List<Use>> = _today.asStateFlow()

    /** A new connection of the VPN: the session starts from zero; today's totals are read back. */
    @Synchronized
    fun start(ctx: Context) {
        file = File(ctx.filesDir, "app_traffic.tsv")
        live.clear()
        session.clear()
        load()
        publish(force = true)
    }

    /** Disconnected: what is still open counts as closed, and today's totals are saved. */
    @Synchronized
    fun stop() {
        live.values.forEach { close(it) }
        live.clear()
        publish(force = true)
        save()
    }

    /**
     * Connection events of the core's command stream (on its thread).
     *
     * What the core sends: a connection with its totals so far when it opens (and every open
     * one again when a stream starts), then every interval the bytes of that interval alone,
     * and at its end sometimes the connection once more with its final totals. Up to 3.0.4
     * the interval's bytes replaced the count instead of being added to it, and the totals
     * were read from the fields the core leaves at zero: an app's traffic came out as little
     * more than its last second.
     */
    @Synchronized
    fun onEvents(ev: ConnectionEvents) {
        rollDay()
        // a new stream sends every open connection again: the ones it leaves
        // out closed in between
        val before = if (ev.reset) HashMap(live) else null
        if (ev.reset) live.clear()
        val it = ev.iterator()
        while (it.hasNext()) {
            val e = it.next()
            val x = e.connection
            when {
                // closed: with its final totals when the core sends them (never less than what was counted)
                e.type.toLong() == Libbox.ConnectionEventClosed || (x != null && x.closedAt != 0L) -> {
                    val id = x?.id ?: e.id
                    (live.remove(id) ?: before?.remove(id))?.let { l ->
                        if (x != null) {
                            l.up = maxOf(l.up, x.uplinkTotal)
                            l.down = maxOf(l.down, x.downlinkTotal)
                        }
                        close(l)
                    }
                }
                // the bytes of one interval
                x == null -> live[e.id]?.let { l -> l.up += e.uplinkDelta; l.down += e.downlinkDelta }
                else -> {
                    before?.remove(x.id)
                    live[x.id] = Live(x.processInfo?.packageNames()?.toList()?.firstOrNull().orEmpty(), x.uplinkTotal, x.downlinkTotal)
                }
            }
        }
        before?.values?.forEach { close(it) }
        publish()
    }

    private fun close(l: Live) {
        for (m in listOf(session, today)) {
            val a = m.getOrPut(l.pkg) { LongArray(3) }
            a[0] += l.up
            a[1] += l.down
            a[2]++
        }
    }

    private fun rollDay() {
        val d = LocalDate.now().toString()
        if (d == day) return
        if (day.isNotEmpty()) today.clear()
        day = d
    }

    private fun list(closed: Map<String, LongArray>): List<Use> {
        val sum = HashMap<String, LongArray>()
        closed.forEach { (k, v) -> sum[k] = v.copyOf() }
        live.values.forEach { l ->
            val a = sum.getOrPut(l.pkg) { LongArray(3) }
            a[0] += l.up
            a[1] += l.down
            a[2]++
        }
        return sum.map { (k, v) -> Use(k, v[0], v[1], v[2].toInt()) }.filter { it.total > 0 }.sortedByDescending { it.total }
    }

    private fun publish(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - published < 2000) return
        published = now
        _session.value = list(session)
        _today.value = list(today)
        if (now - saved > 60_000) save()
    }

    private fun load() {
        day = LocalDate.now().toString()
        today.clear()
        runCatching {
            file?.takeIf { it.exists() }?.readLines()?.forEach { line ->
                val p = line.split('\t')
                if (p.size == 5 && p[0] == day) today[p[1]] = longArrayOf(p[2].toLong(), p[3].toLong(), p[4].toLong())
            }
        }
    }

    private fun save() {
        saved = System.currentTimeMillis()
        val f = file ?: return
        // today's totals with the open connections in them
        val rows = list(today).joinToString("\n") { "$day\t${it.pkg}\t${it.up}\t${it.down}\t${it.conns}" }
        runCatching { f.writeText(rows) }
    }
}
