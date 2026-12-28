package dev.efah.nextbox.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.data.BackupInfo
import dev.efah.nextbox.data.BackupParts
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.LocalToast
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbField
import dev.efah.nextbox.ui.Segmented
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import kotlinx.coroutines.launch

// Backups move between NextBox for Android and for Windows, with the same parts as the desktop
// app (nodes, routing rules, the look, other settings), sealed with a password. An import shows
// what the file holds and takes the parts the user ticks.

/** A backup to import: its document, and a password to try first (a WebDAV backup has one saved). */
data class BackupDoc(val content: String, val password: String = "")

/**
 * The import of [doc], from wherever it came (a file, WebDAV, the other device): it is read,
 * its password asked for when it has one, then what it holds is shown with the parts to take.
 * [onDone] when it is over, imported or not. A document that is no backup goes to [onNotBackup]
 * when that is given (添加 → 文件: it may be nodes), else it is an error.
 */
@Composable
fun BackupImportFlow(doc: BackupDoc?, onDone: () -> Unit, onNotBackup: ((String) -> Unit)? = null) {
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    var password by remember(doc) { mutableStateOf(doc?.password.orEmpty()) }
    var askPassword by remember(doc) { mutableStateOf(false) }
    var info by remember(doc) { mutableStateOf<BackupInfo?>(null) }
    if (doc == null) return

    // typed: the password came from the dialog — a wrong one asks again instead of giving up
    fun inspect(pw: String, typed: Boolean = false) {
        scope.launch {
            Repo.inspectBackup(doc.content, pw).onSuccess { i ->
                if (i.needPassword) {
                    askPassword = true
                } else {
                    password = pw
                    info = i
                }
            }.onFailure {
                when {
                    typed -> {
                        toast.error(it.message ?: T("不是有效的备份文件"))
                        askPassword = true
                    }
                    onNotBackup != null && pw.isEmpty() -> {
                        onNotBackup(doc.content)
                        onDone()
                    }
                    // a saved password (WebDAV) that does not fit: ask for the right one
                    pw.isNotEmpty() -> askPassword = true
                    else -> {
                        toast.error(it.message ?: T("不是有效的备份文件"))
                        onDone()
                    }
                }
            }
        }
    }
    LaunchedEffect(doc) { inspect(doc.password) }

    if (askPassword) {
        PasswordDialog(T("输入备份密码"), T("这个备份文件是加密的。"), T("确定"), { askPassword = false; onDone() }) { pw ->
            askPassword = false
            inspect(pw, typed = true)
        }
    }
    info?.let { i ->
        ImportSheet(i, onDismiss = { info = null; onDone() }) { parts ->
            info = null
            scope.launch {
                Repo.importBackup(doc.content, parts.copy(password = password))
                    .onSuccess { toast.ok(it) }.onFailure { toast.error(it.message ?: T("恢复失败")) }
                onDone()
            }
        }
    }
}

/** 导出备份: what goes into the file, its password, and where to save it. */
@Composable
fun ExportSheet(onDismiss: () -> Unit) {
    val c = Nb.c
    val ctx = LocalContext.current
    val toast = LocalToast.current
    val scope = rememberCoroutineScope()
    val state by Repo.state.collectAsState()
    var nodes by remember { mutableStateOf(true) }
    var rules by remember { mutableStateOf(true) }
    var look by remember { mutableStateOf(true) }
    var other by remember { mutableStateOf(true) }
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val sheet = dev.efah.nextbox.ui.rememberCloser()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            Repo.exportBackup(BackupParts(nodes = nodes, rules = rules, settings = other, appearance = look, password = password)).onSuccess { out ->
                runCatching { ctx.contentResolver.openOutputStream(uri)?.use { it.write(out.toByteArray()) } }
                    .onSuccess { toast.ok(T("已导出备份")); sheet.dismiss() }.onFailure { toast.error(it.message ?: T("导出失败")) }
            }.onFailure { toast.error(it.message ?: T("导出失败")) }
            busy = false
        }
    }
    val nothing = !nodes && !rules && !look && !other
    NbSheet(onDismiss, closer = sheet) {
        Text(T("导出备份"), style = NbType.big, color = c.text)
        Text(T("用密码加密备份文件。Android 版与 Windows 版的备份可以互相导入。"), style = NbType.small, color = c.muted, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
        PartRow(nodes, T("节点与订阅"), T("含链式代理和分组代理")) { nodes = it }
        val schemes = Repo.schemes.collectAsState().value.list
        PartRow(
            rules, T("分流规则"),
            if (schemes.size > 1) T("%d 个方案 · %d 条规则", schemes.size, schemes.sumOf { it.rules }) else T("%d 条规则", RuleUi.count(state.settings.rules) { true }),
        ) { rules = it }
        PartRow(look, T("外观"), T("主题、主题色、语言")) { look = it }
        PartRow(other, T("其他设置"), T("DNS、代理范围、通知等")) { other = it }
        val pw = androidx.compose.ui.text.input.PasswordVisualTransformation()
        NbField(
            password, { password = it }, singleLine = true, label = { Text(T("密码")) },
            visualTransformation = pw, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        NbField(
            again, { again = it }, singleLine = true, label = { Text(T("再输一次")) },
            isError = again.isNotEmpty() && again != password,
            supportingText = { Text(if (again.isNotEmpty() && again != password) T("两次输入的密码不一样") else T("密码遗失后无法恢复，请妥善保存。")) },
            visualTransformation = pw, modifier = Modifier.fillMaxWidth(),
        )
        NbButton(
            when {
                busy -> T("正在导出…")
                nothing -> T("请至少选择一项内容")
                else -> T("保存备份文件…")
            },
            { launcher.launch("NextBox-" + T("备份") + "-" + java.time.LocalDate.now() + ".json") },
            Modifier.fillMaxWidth().padding(top = 6.dp).height(48.dp), enabled = !busy && !nothing && password.isNotEmpty() && password == again,
        )
    }
}

/** A part of a backup to tick: a title, what it holds, a checkbox. */
@Composable
internal fun PartRow(checked: Boolean, title: String, sub: String, onChange: (Boolean) -> Unit) {
    val c = Nb.c
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked, onChange, colors = CheckboxDefaults.colors(checkedColor = c.accentStrong))
        // the name stays whole; what is said about it takes the rest and wraps
        Text(title, style = NbType.body, color = c.text, maxLines = 1, softWrap = false)
        Text(
            sub, style = NbType.small.copy(fontSize = 12.5.sp, lineBreak = androidx.compose.ui.text.style.LineBreak.Heading), color = c.muted,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = Modifier.weight(1f).padding(start = 12.dp, end = 4.dp),
        )
    }
}

/** What a backup holds, the parts to take, and whether its nodes are added or replace the list. */
@Composable
internal fun ImportSheet(i: BackupInfo, onDismiss: () -> Unit, onImport: (BackupParts) -> Unit) {
    val c = Nb.c
    var nodes by remember { mutableStateOf(i.hasNodes) }
    var rules by remember { mutableStateOf(i.hasRules) }
    // as in the desktop app, the look is taken by default, the other
    // settings only when ticked
    var look by remember { mutableStateOf(i.hasAppearance) }
    var other by remember { mutableStateOf(false) }
    var replace by remember { mutableStateOf(false) }
    val fromOther = i.platform != "android"
    val any = (nodes && i.hasNodes) || (rules && i.hasRules) || (look && i.hasAppearance) || (other && i.hasSettings)
    val sheet = dev.efah.nextbox.ui.rememberCloser()
    NbSheet(onDismiss, closer = sheet) {
        Text(T("导入这份备份？"), style = NbType.big, color = c.text)
        Text(
            when (i.platform) {
                "windows" -> T("来自 NextBox for Windows")
                "android" -> T("来自 NextBox for Android")
                else -> T("来源未知")
            } + if (i.encrypted) " · " + T("已解密") else "",
            color = c.accentInk, fontSize = 12.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 6.dp, bottom = 14.dp).clip(RoundedCornerShape(8.dp)).background(c.accentSoft).padding(horizontal = 8.dp, vertical = 3.dp),
        )
        NbCard(padding = PaddingValues(start = 4.dp, end = 10.dp, top = 4.dp, bottom = 4.dp)) {
            if (i.hasNodes) {
                val s = i.summary
                PartRow(
                    nodes, T("节点与订阅"),
                    T("%d 个节点", s.nodes + s.chains) + (if (s.subscriptions > 0) T("，%d 个订阅", s.subscriptions) else "") +
                        (if (s.policies > 0) T("，%d 个分组代理", s.policies) else ""),
                ) { nodes = it }
            }
            if (i.hasRules) PartRow(rules, T("分流规则"), if (i.schemes > 1) T("%d 个方案，%d 条，会替换现有规则", i.schemes, i.rules) else T("%d 条，会替换现有规则", i.rules)) { rules = it }
            if (i.hasAppearance) PartRow(look, T("外观"), T("主题、主题色、语言")) { look = it }
            if (i.hasSettings) PartRow(other, T("其他设置"), if (fromOther) T("DNS、测速") else T("全部，包括代理范围")) { other = it }
        }
        val notes = buildList {
            if (rules && i.desktopRules > 0) add(T("其中 %d 条按电脑程序分流，只在 Windows 版生效，会原样保留，再导出给电脑时不会丢。", i.desktopRules))
            if (rules && i.scenes.isNotEmpty()) add(T("电脑上打开的「%s」会变成同名规则集，放在原来的位置。", i.scenes.joinToString(T("、")) { sceneName(it) }))
            if (fromOther && ((rules && i.hasRules) || (other && i.hasSettings))) add(T("全部直连的选择、端口、TUN 等这台手机的设置不会被覆盖。"))
        }
        if (notes.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            NbCard(color = c.line.copy(alpha = 0.35f), border = androidx.compose.ui.graphics.Color.Transparent) {
                notes.forEachIndexed { n, t ->
                    Text(t, style = NbType.small, color = c.muted, modifier = Modifier.padding(top = if (n > 0) 6.dp else 0.dp))
                }
            }
        }
        // how the nodes come in: only asked while they are ticked
        dev.efah.nextbox.ui.NbReveal(i.hasNodes && nodes) { androidx.compose.foundation.layout.Column {
            Spacer(Modifier.height(14.dp))
            Text(T("节点怎么导入"), style = NbType.bodyBold.copy(fontSize = 14.sp), color = c.text)
            Spacer(Modifier.height(8.dp))
            Segmented(listOf(T("合并到现有节点"), T("替换现有节点")), if (replace) 1 else 0, onSelect = { replace = it == 1 }, height = 40.dp)
            Text(
                if (replace) T("现有的分组、节点和分组代理会被替换。") else T("已有的订阅不会重复添加。"),
                style = NbType.small, color = c.muted, modifier = Modifier.padding(top = 6.dp),
            )
        } }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NbButton(T("取消"), { sheet.dismiss() }, Modifier.weight(1f).height(48.dp), kind = BtnKind.Secondary)
            // the sheet slides away, then the import starts
            NbButton(T("导入"), { sheet.close { onImport(BackupParts(nodes = nodes && i.hasNodes, rules = rules && i.hasRules, settings = other && i.hasSettings, appearance = look && i.hasAppearance, replace = replace)) } }, Modifier.weight(2f).height(48.dp), enabled = any)
        }
    }
}

/** The names of the desktop app's scenes that become rule sets here (see foldScenes in the core). */
private fun sceneName(id: String): String = when (id) {
    "ai" -> T("AI 服务")
    "media" -> T("流媒体")
    else -> id
}
