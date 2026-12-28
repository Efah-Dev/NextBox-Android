package dev.efah.nextbox.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.NbAlertDialog
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbField
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType

// A DNS server by its parts (3.1): how it is asked, where it is, and the common ones to pick
// from. What is saved stays one line, the address as it always was ("1.1.1.1", "tls://…",
// "https://…/dns-query"), so a whole address can still be pasted into the server box.

private class DnsProto(val value: String, val label: String, val scheme: String)

private val dnsProtos = listOf(
    DnsProto("udp", "UDP", ""), DnsProto("tcp", "TCP", "tcp://"), DnsProto("tls", "DoT", "tls://"),
    DnsProto("quic", "DoQ", "quic://"), DnsProto("https", "DoH", "https://"), DnsProto("h3", "DoH3", "h3://"),
)

/** A common server: its address, the name or address its encrypted forms are asked by, and how it answers. */
private class DnsCommon(val name: String, val ip: String, val secure: String?, val has: Set<String>)

private val dnsCommon
    get() = listOf(
        DnsCommon("Cloudflare", "1.1.1.1", null, setOf("udp", "tcp", "tls", "https", "h3")),
        DnsCommon("Google", "8.8.8.8", null, setOf("udp", "tcp", "tls", "https", "h3")),
        DnsCommon(T("阿里"), "223.5.5.5", null, setOf("udp", "tcp", "tls", "quic", "https", "h3")),
        DnsCommon(T("腾讯"), "119.29.29.29", "1.12.12.12", setOf("udp", "tcp", "tls", "https")),
        DnsCommon("Quad9", "9.9.9.9", null, setOf("udp", "tcp", "tls", "https")),
        DnsCommon("AdGuard", "94.140.14.14", "dns.adguard-dns.com", setOf("udp", "tcp", "tls", "quic", "https", "h3")),
    )

/** An address in its parts: the protocol it names and the rest as written. */
private fun splitDns(addr: String): Pair<String, String> {
    val a = addr.trim()
    val at = a.indexOf("://")
    if (at < 0) return "udp" to a
    val p = dnsProtos.firstOrNull { it.scheme == a.substring(0, at + 3).lowercase() } ?: return "udp" to a // rcode://…: kept as written
    return p.value to a.substring(at + 3)
}

private fun joinDns(proto: String, server: String): String {
    var s = server.trim()
    if (s.isEmpty() || s.contains("://") || s == "local") return s // a whole address pasted in
    if ((proto == "https" || proto == "h3") && !s.contains('/')) s += "/dns-query"
    return dnsProtos.first { it.value == proto }.scheme + s
}

@Composable
private fun DnsChip(label: String, selected: Boolean, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(38.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Nb.c.accentSoft else Nb.c.line.copy(alpha = 0.5f))
            .alpha(if (enabled) 1f else 0.4f)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = NbType.small, color = if (selected) Nb.c.accentInk else Nb.c.text, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
    }
}

/** Edits a DNS address; [allowEmpty]: an empty one may be saved (the backup, which is then chosen by the app). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DnsAddressDialog(title: String, initial: String, hint: String, onDismiss: () -> Unit, allowEmpty: Boolean = false, onConfirm: (String) -> Unit) {
    val start = remember { splitDns(initial) }
    var proto by remember { mutableStateOf(start.first) }
    var server by remember { mutableStateOf(start.second) }
    val address = joinDns(proto, server)
    NbAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(T("协议"), style = NbType.small, color = Nb.c.muted)
                dnsProtos.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { p ->
                            DnsChip(p.label, proto == p.value, true, Modifier.weight(1f)) {
                                // a path belongs to DoH: it goes with it
                                if (p.value != "https" && p.value != "h3") server = server.substringBefore('/')
                                proto = p.value
                            }
                        }
                    }
                }
                Text(T("服务器"), style = NbType.small, color = Nb.c.muted, modifier = Modifier.padding(top = 4.dp))
                NbField(server, { server = it }, singleLine = true, placeholder = { Text(hint) }, modifier = Modifier.fillMaxWidth())
                Text(T("常用"), style = NbType.small, color = Nb.c.muted, modifier = Modifier.padding(top = 4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    dnsCommon.forEach { c ->
                        DnsChip(c.name, false, proto in c.has) { server = if (proto == "udp" || proto == "tcp") c.ip else c.secure ?: c.ip }
                    }
                }
                if (address.isNotEmpty()) Text(T("保存为：") + address, style = NbType.small, color = Nb.c.muted)
            }
        },
        confirmButton = { NbButton(T("保存"), { close { onConfirm(address) } }, enabled = allowEmpty || address.isNotEmpty()) },
        dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
    )
}
