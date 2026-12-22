package dev.efah.nextbox.bg

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.ui.MainActivity
import dev.efah.nextbox.ui.T
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Quick settings tile: tap to connect / disconnect, long press opens the app. */
class QuickTileService : TileService() {
    private var job: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        job?.cancel()
        job = CoroutineScope(Dispatchers.Main).launch {
            combine(Box.status, Box.nodeName, Box.via) { s, n, v -> Triple(s, n, v) }.collect { (s, n, v) -> render(s, n, v) }
        }
    }

    override fun onStopListening() {
        job?.cancel()
        job = null
        super.onStopListening()
    }

    private fun render(status: Status, node: String, via: String) {
        val tile = qsTile ?: return
        tile.state = when (status) {
            Status.Started -> Tile.STATE_ACTIVE
            Status.Stopped -> Tile.STATE_INACTIVE
            else -> Tile.STATE_UNAVAILABLE
        }
        // The label is the line every launcher shows (many hide the subtitle):
        // "NextBox 未连接" while off, the node's name while connected.
        tile.label = when (status) {
            Status.Started -> node.ifEmpty { "NextBox " + T("已连接") }
            Status.Starting -> "NextBox " + T("正在连接…")
            Status.Stopping -> "NextBox " + T("正在断开…")
            Status.Stopped -> "NextBox " + T("未连接")
        }
        // a policy group: its name on the label, the node it uses below
        tile.subtitle = when {
            status != Status.Started || node.isEmpty() -> null
            via.isNotEmpty() -> via
            else -> "NextBox " + T("已连接")
        }
        tile.updateTile()
    }

    override fun onClick() {
        when (Box.status.value) {
            Status.Started, Status.Starting -> Box.stop()
            Status.Stopping -> {}
            Status.Stopped -> {
                val needsVpnPermission = VpnService.prepare(this) != null
                if (needsVpnPermission || Repo.state.value.selectedId == 0L) {
                    // the permission dialog (or picking a node) needs the app
                    openApp()
                } else {
                    connect()
                }
            }
        }
    }

    /**
     * Connects from the tile. The tile says "正在连接…" at once (A18); when
     * the service cannot start (some systems refuse it while the app's process
     * was just killed) or does not come up, the app opens and connects (A19).
     */
    private fun connect() {
        render(Status.Starting, "", "")
        if (runCatching { Box.start(this) }.isFailure) {
            render(Status.Stopped, "", "")
            openApp()
            return
        }
        watch?.cancel()
        watch = CoroutineScope(Dispatchers.Main).launch {
            delay(5000)
            if (Box.status.value == Status.Stopped && Box.error.value == null) {
                render(Status.Stopped, "", "")
                runCatching { openApp() }
            }
        }
    }

    private var watch: Job? = null

    /**
     * Opens the app, which then connects. The request is made by MainActivity.connectIntent:
     * the app takes it from nobody else (another app's intent with the same extra only opens it).
     */
    private fun openApp() {
        val intent = MainActivity.connectIntent(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // UPDATE_CURRENT: one the system still has from an earlier process of the app holds that process's token
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
