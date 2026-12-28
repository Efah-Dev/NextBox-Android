package dev.efah.nextbox.ui.screens

import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.efah.nextbox.data.Prefs
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.ui.BtnKind
import dev.efah.nextbox.ui.GlassScreen
import dev.efah.nextbox.ui.Lang
import dev.efah.nextbox.ui.LocalToast
import dev.efah.nextbox.ui.NbAlertDialog
import dev.efah.nextbox.ui.NbButton
import dev.efah.nextbox.ui.NbCard
import dev.efah.nextbox.ui.NbField
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.SectionTitle
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import dev.efah.nextbox.ui.TopBar
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Settings sub-pages, opened with SettingsScreen's onOpen. */
object SettingsPages {
    const val AUTO_SELECT = "autoselect"
    const val TEST = "test"
    const val NOTIFY = "notify"
    const val NOTIFY_STYLE = "notifystyle"
    const val LOOK = "look"
    const val ADVANCED = "advanced"
    const val SELF = "self"
    const val ABOUT = "about"
    const val CREDITS = "credits"
    /** The privacy notice (Privacy.kt), to read again. */
    const val PRIVACY = "privacy"
    const val BACKUP = "backup"
    /** The stall monitor: its switches and the records kept; one record is the page stallPage(id) (StallUi.kt). */
    const val STALL = "stall"
}

/**
 * The settings, grouped by task: connection, nodes, notification and
 * appearance, data and the rest. Everything else is on the pages behind
 * (SettingsPagesScreen.kt); this tab and those pages are built from the same
 * rows (SettingsKit.kt).
 */
@Composable
fun SettingsScreen(onPerApp: () -> Unit, onOpen: (String) -> Unit) {
    val state by Repo.state.collectAsState()
    val s = state.settings
    val scope = rememberCoroutineScope()
    // subscriptions are downloaded with it unless one has its own (节点 → 编辑订阅)
    val defaultUa = remember { dev.efah.nextbox.nbcore.Nbcore.defaultSubUserAgent() }
    val routeScope by Prefs.routeScope.collectAsState()
    val perApp by Prefs.perAppList.collectAsState()
    val appMode by Prefs.perAppMode.collectAsState()
    val autoConnect by Prefs.autoConnect.collectAsState()
    val autoSelect by Prefs.autoSelect.collectAsState()
    val subAuto by Prefs.subAutoHours.collectAsState()
    val notifyStyle by Prefs.notifyStyle.collectAsState()
    val hideRecents by Prefs.hideRecents.collectAsState()
    val language by Prefs.language.collectAsState()
    var dialog by remember { mutableStateOf<String?>(null) }

    GlassScreen(header = { TopBar(T("设置")) }) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(SettingsScroll.state)
                .padding(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // 3.0: Android always runs as a VPN; the choice of 连接方式 (VPN / proxy only) is gone
            SetGroup(T("连接")) {
                SetNav(
                    T("代理范围"),
                    when {
                        routeScope != Prefs.SCOPE_APPS -> T("所有应用")
                        appMode == Prefs.APPS_EXCLUDE -> T("排除 %d 个", perApp.size)
                        else -> T("代理 %d 个", perApp.size)
                    },
                    icon = NbIcons.Apps, onClick = onPerApp,
                )
                SetLine()
                SetSwitch(T("打开 App 时自动连接"), autoConnect, icon = NbIcons.Power) { Prefs.setAutoConnect(it) }
                SetLine()
                SetNav(T("自动选择节点"), if (autoSelect) T("已开启") else T("关闭"), icon = NbIcons.Swap) { onOpen(SettingsPages.AUTO_SELECT) }
            }
            SetGroup(T("节点与订阅")) {
                SetNav(T("自动更新订阅"), autoLabel(subAuto), icon = NbIcons.Refresh) { dialog = "subAuto" }
                SetLine()
                SetNav(
                    T("订阅 User-Agent"),
                    if (s.subUserAgent.isBlank() || s.subUserAgent == defaultUa) T("默认") else s.subUserAgent.let { if (it.length > 18) it.take(17) + "…" else it },
                    icon = NbIcons.Globe,
                ) { dialog = "subUa" }
                SetLine()
                // (the setting says the opposite: keepDuplicates)
                SetSwitch(T("更新订阅时去掉重复节点"), !s.keepDuplicates, icon = NbIcons.Copy, sub = T("协议和连接参数完全相同的只留第一个，名称不同也算重复")) { on ->
                    scope.launch { Repo.updateSettings(buildJsonObject { put("keepDuplicates", !on) }, reload = false) }
                }
                SetLine()
                SetNav(T("测速"), (if (s.testMode == "url") "URL" else "TCP") + " · " + T("%d 秒", s.testTimeout / 1000), icon = NbIcons.Bolt) { onOpen(SettingsPages.TEST) }
            }
            SetGroup(T("通知与外观")) {
                SetNav(T("通知栏"), if (notifyStyle == Prefs.NOTIFY_CARD) T("双行卡片") else T("标准"), icon = NbIcons.Bell) { onOpen(SettingsPages.NOTIFY) }
                SetLine()
                SetNav(T("主题与背景"), themeLabel(s.theme), icon = NbIcons.Sun) { onOpen(SettingsPages.LOOK) }
                SetLine()
                SetNav(T("语言"), languages.firstOrNull { it.first == language }?.second?.let { if (language == "auto") T(it) else it }.orEmpty(), icon = NbIcons.Globe) { dialog = "language" }
                SetLine()
                SetSwitch(T("在最近任务中隐藏"), hideRecents, icon = NbIcons.Lock) { Prefs.setHideRecents(it) }
            }
            SetGroup(T("数据与其他")) {
                SetNav(T("备份与恢复"), icon = NbIcons.Archive) { onOpen(SettingsPages.BACKUP) }
                SetLine()
                SetNav(T("高级"), T("DNS、端口、IPv6"), icon = NbIcons.Settings) { onOpen(SettingsPages.ADVANCED) }
                SetLine()
                SetNav(T("断流监控"), if (s.stallMonitorOff) T("关闭") else T("已开启"), icon = NbIcons.Activity) { onOpen(SettingsPages.STALL) }
                SetLine()
                val newer by dev.efah.nextbox.data.Updater.latest.collectAsState()
                val pending = dev.efah.nextbox.data.Updater.pending(newer)
                SetNav(
                    T("关于 NextBox"),
                    if (pending) T("有新版本 %s", newer!!.version.removePrefix("v")) else dev.efah.nextbox.BuildConfig.VERSION_NAME,
                    icon = NbIcons.Info, dot = pending,
                ) { onOpen(SettingsPages.ABOUT) }
            }
        }
    }

    when (dialog) {
        // left empty it goes back to the default (the store fills it in)
        "subUa" -> TextDialog(T("订阅 User-Agent"), if (s.subUserAgent == defaultUa) "" else s.subUserAgent, defaultUa, { dialog = null }) { v ->
            dialog = null
            scope.launch { Repo.updateSettings(buildJsonObject { put("subUserAgent", v) }, reload = false) }
        }
        "subAuto" -> ChoiceDialog(T("自动更新订阅"), autoChoices.map { it to autoLabel(it) }, subAuto, { dialog = null }) { v ->
            dialog = null
            Prefs.setSubAutoHours(v)
        }
        "language" -> ChoiceDialog(T("语言"), languages.map { (k, v) -> k to if (k == "auto") T(v) else v }, language, { dialog = null }) { v ->
            dialog = null
            Prefs.setLanguage(v)
            Lang.apply(v)
            // (what the core names itself, as the first routing scheme, follows)
            scope.launch { Repo.call { } }
        }
    }
}

/**
 * Where the settings page was scrolled to: it leaves the screen while one of
 * its pages is open, and comes back at the same place (not at the top).
 */
object SettingsScroll {
    val state = androidx.compose.foundation.ScrollState(0)
}

/** 主题与背景, the picture part: choose, change or remove it; how solid the cards are, how blurred it is; the glass. */
@Composable
internal fun BackgroundGroup() {
    val c = Nb.c
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    val path by Prefs.bgImage.collectAsState()
    val opacity by Prefs.bgOpacity.collectAsState()
    val blur by Prefs.bgBlur.collectAsState()
    val glass by Prefs.glass.collectAsState()
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { dev.efah.nextbox.ui.Wallpaper.import(ctx, uri).onFailure { toast.error(it.message ?: T("导入失败")) } }
    }
    val pick = { picker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    val bmp = dev.efah.nextbox.ui.rememberWallpaper()
    SetGroup(T("背景"), foot = T("有背景图片时卡片变为半透明，透出图片。建议竖图，会按屏幕居中裁剪。")) {
        // the picture and its rows open and close with it (the picture is kept while they close)
        val shownBmp = dev.efah.nextbox.ui.rememberLast(bmp)
        dev.efah.nextbox.ui.NbReveal(bmp != null) {
            if (shownBmp != null) androidx.compose.foundation.Image(
                shownBmp, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp).fillMaxWidth().height(140.dp).clip(RoundedCornerShape(14.dp)),
            )
        }
        SetNav(T("背景图片"), if (path.isEmpty()) T("未设置") else T("更换"), onClick = pick)
        dev.efah.nextbox.ui.NbReveal(path.isNotEmpty()) { Column {
            SetLine()
            SetAction(T("移除背景图片")) { dev.efah.nextbox.ui.Wallpaper.clear(ctx) }
            SetLine()
            Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 4.dp)) {
                Row {
                    Text(T("卡片不透明度"), style = NbType.body, color = c.text, modifier = Modifier.weight(1f))
                    Text("$opacity%", fontSize = 13.sp, color = c.muted)
                }
                androidx.compose.material3.Slider(value = opacity.toFloat(), onValueChange = { Prefs.setBgOpacity(it.toInt()) }, valueRange = 40f..100f)
            }
            SetLine()
            val blurs = listOf("none", "light", "strong")
            SetSeg(T("背景模糊"), listOf(T("不模糊"), T("轻微"), T("较强")), blurs.indexOf(blur).takeIf { it >= 0 } ?: 1) { Prefs.setBgBlur(blurs[it]) }
        } }
        SetLine()
        SetSwitch(T("玻璃效果"), glass, sub = if (android.os.Build.VERSION.SDK_INT >= 31) T("省电模式下自动关闭") else T("需要 Android 12 或更高"), enabled = android.os.Build.VERSION.SDK_INT >= 31) { Prefs.setGlass(it) }
    }
}

// ---------------------------------------------------------------- dialogs

private fun themeLabel(theme: String) = when (theme) {
    "light" -> T("浅色")
    "dark" -> T("深色")
    else -> T("跟随系统")
}

@Composable
fun TextDialog(
    title: String,
    initial: String,
    hint: String,
    onDismiss: () -> Unit,
    number: Boolean = false,
    onConfirm: (String) -> Unit,
) {
    var v by remember { mutableStateOf(initial) }
    NbAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            NbField(
                v, { v = it }, singleLine = true, placeholder = { Text(hint) },
                keyboardOptions = if (number) KeyboardOptions(keyboardType = KeyboardType.Number) else KeyboardOptions.Default,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        // the dialog pops out, then the value is taken (where the caller drops the dialog)
        confirmButton = { NbButton(T("保存"), { close { onConfirm(v.trim()) } }) },
        dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
    )
}

internal val autoChoices = listOf(0, 6, 12, 24, 72)

internal fun autoLabel(hours: Int): String = when {
    hours <= 0 -> T("关闭")
    hours < 24 -> T("每 %d 小时", hours)
    else -> T("每 %d 天", hours / 24)
}

internal val languages = listOf("auto" to "跟随系统", "zh-CN" to "简体中文", "zh-TW" to "繁體中文", "en" to "English") // i18n:skip

/** One of [options] (value to label), in a sheet; [descs] are optional lines under the labels. */
@Composable
fun <V> ChoiceDialog(title: String, options: List<Pair<V, String>>, current: V, onDismiss: () -> Unit, descs: List<String> = emptyList(), onPick: (V) -> Unit) =
    dev.efah.nextbox.ui.ChoiceSheet(
        title, options.mapIndexed { i, (v, label) -> dev.efah.nextbox.ui.ChoiceOption(v, label, descs.getOrElse(i) { "" }) },
        current, onDismiss, onPick = onPick,
    )

@Composable
fun PasswordDialog(title: String, note: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var v by remember { mutableStateOf("") }
    NbAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(note, style = NbType.small, color = Nb.c.muted)
                NbField(
                    v, { v = it }, singleLine = true, placeholder = { Text(T("密码")) },
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = { NbButton(confirm, { close { onConfirm(v) } }) },
        dismissButton = { NbButton(T("取消"), { dismiss() }, kind = BtnKind.Secondary) },
    )
}

/** Opens the system notification settings of this app. */
internal fun openNotificationSettings(ctx: android.content.Context) {
    ctx.startActivity(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, ctx.packageName))
}
