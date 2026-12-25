package dev.efah.nextbox.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.efah.nextbox.bg.Status
import dev.efah.nextbox.data.Prefs

/**
 * Android's Private DNS set to a provider (3.0.5). The apps then resolve by
 * DNS over TLS straight to that provider and never ask NextBox: no FakeIP, no
 * split DNS, and what the rules decide by a site's address may be off. The
 * core sends that connection through the node in rule mode (the core side:
 * privateDNSViaProxy), so sites open; this says what is going on when the VPN
 * comes up, with the way to the system's setting.
 */
object PrivateDns {
    /** The provider it is set to, or null: off, automatic, or not to be told on this phone. */
    fun provider(ctx: Context): String? = runCatching {
        val r = ctx.contentResolver
        if (Settings.Global.getString(r, "private_dns_mode") != "hostname") null
        else Settings.Global.getString(r, "private_dns_specifier")?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /** The system's page with the setting: its own where the phone has one, else the network settings. */
    fun openSettings(ctx: Context) {
        for (action in listOf("android.settings.PRIVATE_DNS_SETTINGS", Settings.ACTION_WIRELESS_SETTINGS, Settings.ACTION_SETTINGS)) {
            if (runCatching { ctx.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
        }
    }
}

/** Said already since the app was started: connecting again does not bring it back. */
private var saidThisRun = false

/** Said when the VPN is up while Private DNS is set to a provider: once a run of the app; 不再提示 keeps it away for good. */
@Composable
fun PrivateDnsNotice(status: Status) {
    val ctx = LocalContext.current
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(status) {
        if (status == Status.Started && !saidThisRun && !Prefs.shown("private_dns") && PrivateDns.provider(ctx) != null) {
            saidThisRun = true
            shown = true
        }
    }
    if (!shown) return
    NbAlertDialog(
        onDismissRequest = { shown = false },
        title = { Text(T("系统开启了私人 DNS")) },
        text = { Text(T("域名解析不经过 NextBox，分流可能不准。建议改为「自动」或关闭。")) },
        confirmButton = { NbButton(T("去设置"), { shown = false; PrivateDns.openSettings(ctx) }) },
        dismissButton = { NbButton(T("不再提示"), { Prefs.markShown("private_dns"); shown = false }, kind = BtnKind.Secondary) },
    )
}
