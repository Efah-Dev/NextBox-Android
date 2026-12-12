package dev.efah.nextbox.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.efah.nextbox.data.Keep
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.LocalToast
import dev.efah.nextbox.ui.NbAlertDialog
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbField
import dev.efah.nextbox.ui.NbSwitch
import dev.efah.nextbox.ui.Segmented
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * The backups kept for the user (2.5.0), on the backup page: the daily one on
 * the phone, WebDAV, and 局域网分享. A backup restored, downloaded or
 * received is handed to [open] (its document and a password to try), which
 * shows the usual import sheet.
 */
@Composable
fun ColumnScope.KeepCards(open: (content: String, password: String) -> Unit) {
    val c = Nb.c
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val state by Repo.state.collectAsState()
    var dialog by remember { mutableStateOf<String?>(null) } // local | remote | webdav | share | scan
    var dav by remember { mutableStateOf(Keep.WebDAV()) }
    var davState by remember { mutableStateOf(Keep.WebDAVState()) }
    var busy by remember { mutableStateOf(false) }
    var receiving by remember { mutableStateOf(false) }
    suspend fun reload() {
        dav = Keep.webdav()
        davState = Keep.webdavState()
    }
    LaunchedEffect(Unit) { reload() }

    fun receive(text: String) {
        receiving = true
        scope.launch {
            Keep.receive(text).onSuccess { open(it, "") }.onFailure { toast.error(it.message ?: T("接收失败")) }
            receiving = false
        }
    }
    // a share scanned on the node page comes here
    val pending by Keep.pendingShare.collectAsState()
    LaunchedEffect(pending) {
        val text = pending ?: return@LaunchedEffect
        Keep.pendingShare.value = null
        receive(text)
    }

    // ---- this phone ----
    NbCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(T("本机自动备份"), style = NbType.bodyBold, color = c.text)
                Text(T("每天第一次运行时保存一份，保留最近 7 份"), style = NbType.small, color = c.muted)
            }
            NbSwitch(!state.settings.noLocalBackup, { on ->
                scope.launch { Repo.updateSettings(buildJsonObject { put("noLocalBackup", JsonPrimitive(!on)) }, reload = false) }
            })
        }
        NbButton(T("从本机备份恢复…"), { dialog = "local" }, Modifier.fillMaxWidth().padding(top = 10.dp).height(44.dp), kind = BtnKind.Secondary)
    }

    // ---- WebDAV ----
    NbCard {
        Text("WebDAV", style = NbType.bodyBold, color = c.text)
        val note = when {
            dav.url.isBlank() -> T("坚果云、Nextcloud、群晖等，手机和电脑可以互相恢复")
            davState.error.isNotEmpty() -> T("上次备份失败：%s", davState.error)
            else -> {
                val auto = when (dav.auto) {
                    "change" -> T("改动后自动备份")
                    "daily" -> T("每天自动备份")
                    else -> T("手动备份")
                }
                if (davState.last > 0) auto + " · " + T("上次备份 %s", java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(davState.last * 1000))) else auto
            }
        }
        Text(note, style = NbType.small, color = if (davState.error.isNotEmpty() && dav.url.isNotBlank()) c.bad else c.muted)
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (dav.url.isNotBlank()) {
                NbButton(T("恢复…"), { dialog = "remote" }, Modifier.weight(1f).height(44.dp), kind = BtnKind.Secondary)
                NbButton(if (busy) T("正在备份…") else T("立即备份"), {
                    busy = true
                    scope.launch {
                        Keep.backupNow().onSuccess { toast.ok(T("已备份到 WebDAV")) }.onFailure { toast.error(it.message ?: T("备份失败")) }
                        reload()
                        busy = false
                    }
                }, Modifier.weight(1f).height(44.dp), enabled = !busy)
            }
            NbButton(T("设置"), { dialog = "webdav" }, Modifier.weight(1f).height(44.dp), kind = BtnKind.Secondary)
        }
    }

    // ---- 局域网分享 ----
    NbCard {
        Text(T("局域网分享"), style = NbType.bodyBold, color = c.text)
        Text(T("同一个局域网里，手机和电脑直接互传配置"), style = NbType.small, color = c.muted)
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NbButton(T("分享到电脑"), { dialog = "share" }, Modifier.weight(1f).height(44.dp), kind = BtnKind.Secondary)
            NbButton(T("从电脑接收"), { dialog = "receive" }, Modifier.weight(1f).height(44.dp), kind = BtnKind.Secondary)
        }
        NbButton(if (receiving) T("正在接收…") else T("扫码接收（另一台手机）"), { dialog = "scan" }, Modifier.fillMaxWidth().padding(top = 8.dp).height(44.dp), kind = BtnKind.Text, enabled = !receiving)
    }

    when (dialog) {
        "local" -> LocalList({ dialog = null }) { name ->
            dialog = null
            scope.launch { Keep.readLocal(name).onSuccess { open(it, "") }.onFailure { toast.error(it.message ?: T("读取失败")) } }
        }
        "remote" -> RemoteList({ dialog = null }) { name ->
            dialog = null
            scope.launch { Keep.download(name).onSuccess { open(it, dav.backupPassword) }.onFailure { toast.error(it.message ?: T("下载失败")) } }
        }
        "webdav" -> WebDAVDialog(dav, { dialog = null }) { saved ->
            dialog = null
            dav = saved
            scope.launch { reload() }
        }
        "share" -> ShareDialog { dialog = null }
        "receive" -> ReceiveDialog({ dialog = null }) { content ->
            dialog = null
            open(content, "")
        }
        "scan" -> Dialog(onDismissRequest = { dialog = null }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            Box(Modifier.fillMaxSize()) {
                ScanScreen(
                    onResult = { text ->
                        dialog = null
                        if (Keep.isShare(text)) receive(text) else toast.error(T("这不是 NextBox 的分享二维码"))
                    },
                    onClose = { dialog = null },
                )
            }
        }
    }
}

/** The daily backups on the phone, newest first; a tap restores one. */
@Composable
private fun LocalList(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val c = Nb.c
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<Keep.Local>?>(null) }
    // a backup (or "" for all of them) about to be deleted, asked first
    var drop by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { list = Keep.locals() }
    NbAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(T("从本机备份恢复")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(T("每天第一次运行时自动保存一份，保留最近 7 份。选一份后可以挑要恢复的内容。"), style = NbType.small, color = c.muted)
                val l = list
                when {
                    l == null -> Text(T("正在读取…"), style = NbType.small, color = c.muted)
                    l.isEmpty() -> Text(T("还没有本机备份"), style = NbType.small, color = c.muted, modifier = Modifier.padding(vertical = 12.dp))
                    else -> {
                        l.forEach { b ->
                            PickRow(java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(b.time * 1000)), fmtSize(b.size), onDelete = { drop = b.name }) { onPick(b.name) }
                        }
                        NbButton(T("全部删除"), { drop = "" }, Modifier.fillMaxWidth(), kind = BtnKind.Danger)
                    }
                }
            }
        },
        confirmButton = { NbButton(T("关闭"), onDismiss, kind = BtnKind.Text) },
    )
    drop?.let { name ->
        NbAlertDialog(
            onDismissRequest = { drop = null },
            title = { Text(if (name.isEmpty()) T("删除全部本机备份") else T("删除这份备份")) },
            text = { Text(if (name.isEmpty()) T("删除全部 %d 份本机备份？删除后无法恢复。", list.orEmpty().size) else T("删除后无法恢复。")) },
            dismissButton = { NbButton(T("取消"), { drop = null }, kind = BtnKind.Text) },
            confirmButton = {
                NbButton(T("删除"), {
                    drop = null
                    scope.launch {
                        Keep.deleteLocal(name)
                        list = Keep.locals()
                    }
                }, kind = BtnKind.Danger)
            },
        )
    }
}

/** The backups on the WebDAV server, newest first; a tap downloads one. */
@Composable
private fun RemoteList(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val c = Nb.c
    var list by remember { mutableStateOf<List<Keep.RemoteFile>?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { Keep.remoteFiles().onSuccess { list = it }.onFailure { error = it.message.orEmpty(); list = emptyList() } }
    NbAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(T("从 WebDAV 恢复")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val l = list
                when {
                    l == null -> Text(T("正在读取…"), style = NbType.small, color = c.muted)
                    error.isNotEmpty() -> Text(error, style = NbType.small, color = c.bad)
                    l.isEmpty() -> Text(T("服务器上还没有备份"), style = NbType.small, color = c.muted, modifier = Modifier.padding(vertical = 12.dp))
                    else -> LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(l, key = { it.name }) { f ->
                            val at = runCatching { java.time.OffsetDateTime.parse(f.modified).toLocalDateTime().toString().replace('T', ' ').take(16) }.getOrDefault(f.name)
                            PickRow(at, f.device.replace('_', ' ') + " · " + fmtSize(f.size)) { onPick(f.name) }
                        }
                    }
                }
            }
        },
        confirmButton = { NbButton(T("关闭"), onDismiss, kind = BtnKind.Text) },
    )
}

@Composable
private fun PickRow(title: String, sub: String, onDelete: (() -> Unit)? = null, onClick: () -> Unit) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(c.text.copy(alpha = 0.05f)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = NbType.body, color = c.text)
            Text(sub, style = NbType.small, color = c.muted)
        }
        Text(T("恢复"), style = NbType.small.copy(fontWeight = FontWeight.SemiBold), color = c.accentInk)
        if (onDelete != null) {
            Box(
                Modifier.padding(start = 6.dp).size(32.dp).clip(RoundedCornerShape(9.dp)).clickable(onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) { androidx.compose.material3.Icon(dev.efah.nextbox.ui.NbIcons.Trash, T("删除"), tint = c.bad, modifier = Modifier.size(17.dp)) }
        }
    }
}

private fun fmtSize(b: Long) = if (b >= 1024 * 1024) String.format("%.1f MB", b / 1048576.0) else String.format("%.0f KB", b / 1024.0)

/** The WebDAV server, automatic backups and the backups' password; saving checks the server first. */
@Composable
private fun WebDAVDialog(start: Keep.WebDAV, onDismiss: () -> Unit, onSaved: (Keep.WebDAV) -> Unit) {
    val c = Nb.c
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    var d by remember { mutableStateOf(start) }
    var busy by remember { mutableStateOf(false) }
    val pw = androidx.compose.ui.text.input.PasswordVisualTransformation()
    NbAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(T("WebDAV 备份")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                NbField(d.url, { d = d.copy(url = it) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(T("服务器地址")) }, placeholder = { Text("https://dav.jianguoyun.com/dav/") })
                NbField(d.user, { d = d.copy(user = it) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(T("用户名")) })
                NbField(d.password, { d = d.copy(password = it) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(T("密码")) }, visualTransformation = pw, supportingText = { Text(T("坚果云等请用「应用密码」")) })
                NbField(d.dir, { d = d.copy(dir = it) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(T("目录")) })
                Text(T("自动备份"), style = NbType.small, color = c.muted, modifier = Modifier.padding(top = 4.dp))
                val autos = listOf("", "change", "daily")
                Segmented(listOf(T("关闭"), T("改动后"), T("每天")), autos.indexOf(d.auto).takeIf { it >= 0 } ?: 0, { d = d.copy(auto = autos[it]) })
                NbField(d.backupPassword, { d = d.copy(backupPassword = it) }, Modifier.fillMaxWidth().padding(top = 4.dp), singleLine = true, label = { Text(T("备份密码（可选）")) }, visualTransformation = pw, supportingText = { Text(T("备份里有订阅链接，建议加密。恢复时需要这个密码，Windows 版也能打开。")) })
            }
        },
        dismissButton = { NbButton(T("取消"), onDismiss, kind = BtnKind.Text) },
        confirmButton = {
            NbButton(if (busy) T("正在连接…") else T("保存"), {
                busy = true
                scope.launch {
                    Keep.saveWebDAV(d).onSuccess { toast.ok(T("连接成功")); onSaved(d) }.onFailure { toast.error(it.message ?: T("连接失败")) }
                    busy = false
                }
            }, enabled = !busy && d.url.isNotBlank())
        },
    )
}

/**
 * 分享到电脑: the code (and address) a computer types in, and a QR code for
 * another phone. It lasts five minutes and ends after one transfer.
 */
@Composable
private fun ShareDialog(onDismiss: () -> Unit) {
    val c = Nb.c
    val toast = LocalToast.current
    var all by remember { mutableStateOf(true) }
    var share by remember { mutableStateOf<Keep.Share?>(null) }
    var status by remember { mutableStateOf("waiting") }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // broadcasts reach the app only with a multicast lock on some phones (the computer finds the phone by one)
    androidx.compose.runtime.DisposableEffect(Unit) {
        val wifi = ctx.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
        val lock = runCatching { wifi?.createMulticastLock("NextBox share")?.apply { setReferenceCounted(false); acquire() } }.getOrNull()
        onDispose {
            runCatching { lock?.release() }
            Keep.stopShare()
        }
    }
    LaunchedEffect(all) {
        status = "waiting"
        Keep.startShare(all).onSuccess { share = it }.onFailure { toast.error(it.message ?: T("分享失败")); onDismiss() }
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
            val st = Keep.shareStatus().status
            if (st.isNotEmpty()) status = st
            if (st.isNotEmpty() && st != "waiting") break
        }
    }
    NbAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(T("分享到电脑")) },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Segmented(listOf(T("全部配置"), T("只要订阅和节点")), if (all) 0 else 1, { all = it == 0 })
                val s = share
                if (s == null) {
                    Text(T("正在准备…"), style = NbType.small, color = c.muted)
                } else if (status != "waiting") {
                    Text(
                        when (status) {
                            "done" -> T("已发送到电脑")
                            "failed" -> T("配对码输错太多次，这次分享已作废")
                            else -> T("分享已结束")
                        },
                        style = NbType.bodyBold, color = if (status == "done") c.good else c.muted, modifier = Modifier.padding(vertical = 24.dp),
                    )
                } else {
                    Text(T("在电脑 NextBox 里点「从手机接收」，输入配对码"), style = NbType.small, color = c.muted, textAlign = TextAlign.Center)
                    Text(s.code.chunked(3).joinToString(" "), fontSize = 34.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp, color = c.accentInk)
                    Text("${s.addrs.orEmpty().firstOrNull() ?: T("未连接 Wi-Fi")}:${s.port}", style = NbType.small.copy(fontFamily = FontFamily.Monospace), color = c.muted)
                    qrMatrix(s.uri)?.let { QrImage(it, Modifier.size(168.dp)) }
                    val left = ((s.expires * 1000 - now) / 1000).coerceAtLeast(0)
                    Text(T("%s 后失效 · 另一台手机也可以扫码", "%d:%02d".format(left / 60, left % 60)), style = NbType.small, color = c.muted)
                    Text(T("只在同一个局域网可用，传完一次就关闭。"), style = NbType.small, color = c.muted, textAlign = TextAlign.Center)
                }
            }
        },
        confirmButton = { NbButton(if (status == "waiting") T("停止分享") else T("关闭"), onDismiss, kind = BtnKind.Text) },
    )
}

/**
 * 从电脑接收: the phone waits and shows a code; the computer finds it on the
 * network, the code is typed there, and it sends (the computer connects
 * out, its firewall never stands in the way).
 */
@Composable
private fun ReceiveDialog(onDismiss: () -> Unit, onReceived: (String) -> Unit) {
    val c = Nb.c
    val toast = LocalToast.current
    var share by remember { mutableStateOf<Keep.Share?>(null) }
    var status by remember { mutableStateOf("waiting") }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.DisposableEffect(Unit) {
        val wifi = ctx.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
        val lock = runCatching { wifi?.createMulticastLock("NextBox receive")?.apply { setReferenceCounted(false); acquire() } }.getOrNull()
        onDispose {
            runCatching { lock?.release() }
            Keep.stopShare()
        }
    }
    LaunchedEffect(Unit) {
        Keep.startReceive().onSuccess { share = it }.onFailure { toast.error(it.message ?: T("接收失败")); onDismiss() }
        while (true) {
            delay(1000)
            now = System.currentTimeMillis()
            val st = Keep.shareStatus().status
            if (st.isNotEmpty()) status = st
            if (st == "done") {
                val got = Keep.takeReceived()
                if (got.isNotEmpty()) onReceived(got)
                break
            }
            if (st.isNotEmpty() && st != "waiting") break
        }
    }
    NbAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(T("从电脑接收")) },
        text = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val s = share
                when {
                    s == null -> Text(T("正在准备…"), style = NbType.small, color = c.muted)
                    status != "waiting" -> Text(
                        if (status == "failed") T("配对码输错太多次，这次分享已作废") else T("分享已结束"),
                        style = NbType.bodyBold, color = c.muted, modifier = Modifier.padding(vertical = 24.dp),
                    )
                    else -> {
                        Text(T("在电脑 NextBox 里点「发送到手机」，选中这台手机，输入配对码"), style = NbType.small, color = c.muted, textAlign = TextAlign.Center)
                        Text(s.code.chunked(3).joinToString(" "), fontSize = 34.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp, color = c.accentInk)
                        Text(Keep.device + " · " + (s.addrs.orEmpty().firstOrNull() ?: T("未连接 Wi-Fi")), style = NbType.small.copy(fontFamily = FontFamily.Monospace), color = c.muted)
                        val left = ((s.expires * 1000 - now) / 1000).coerceAtLeast(0)
                        Text(T("%s 后失效 · 等待电脑…", "%d:%02d".format(left / 60, left % 60)), style = NbType.small, color = c.muted)
                        Text(T("收到后先显示内容，再选合并或替换。"), style = NbType.small, color = c.muted, textAlign = TextAlign.Center)
                    }
                }
            }
        },
        confirmButton = { NbButton(if (status == "waiting") T("停止") else T("关闭"), onDismiss, kind = BtnKind.Text) },
    )
}
