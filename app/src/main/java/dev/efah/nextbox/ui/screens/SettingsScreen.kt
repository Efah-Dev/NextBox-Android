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
    const val ADVANCED = "advanced"
    const val ABOUT = "about"
    const val BACKUP = "backup"
}

/**
 * The settings, grouped by task: connection, nodes, notification and
 * appearance, data and the rest. Rarely changed things live on sub-pages.
 */
@Composable
fun SettingsScreen(onPerApp: () -> Unit, onRules: () -> Unit, onOpen: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    val state by Repo.state.collectAsState()
    val s = state.settings
    val routeScope by Prefs.routeScope.collectAsState()
    val perApp by Prefs.perAppList.collectAsState()
    val appMode by Prefs.perAppMode.collectAsState()
    val autoConnect by Prefs.autoConnect.collectAsState()
    val autoSelect by Prefs.autoSelect.collectAsState()
    val subAuto by Prefs.subAutoHours.collectAsState()
    val notifySpeed by Prefs.notifySpeed.collectAsState()
    val notifyStats by Prefs.notifyStats.collectAsState()
    val glass by Prefs.glass.collectAsState()
    val hideRecents by Prefs.hideRecents.collectAsState()
    val language by Prefs.language.collectAsState()
    var dialog by remember { mutableStateOf<String?>(null) }

    fun patch(reload: Boolean = true, block: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) {
        scope.launch { Repo.updateSettings(buildJsonObject(block), reload).onFailure { toast.error(it.message ?: T("保存失败")) } }
    }

    GlassScreen(header = { TopBar(T("设置")) }) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // the four changed most, as tiles with what they are set to
            val ruleCount = RuleUi.count(s.rules) { true }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingTile(NbIcons.Shield, T("连接方式"), if (s.tunEnabled) T("VPN 模式") else T("仅代理"), Tints.blue, Modifier.weight(1f)) { dialog = "mode" }
                    SettingTile(
                        NbIcons.Route, T("分流规则"),
                        listOfNotNull(
                            when (s.routeMode) { "rule" -> T("规则分流"); "direct" -> T("全部直连"); else -> T("全局代理") },
                            if (s.routeMode == "rule" && ruleCount > 0) T("%d 条", ruleCount) else null,
                        ).joinToString(" · "),
                        Tints.green, Modifier.weight(1f), onRules,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingTile(NbIcons.Swap, T("自动选择节点"), if (autoSelect) T("已开启") else T("关闭"), Tints.orange, Modifier.weight(1f)) { onOpen(SettingsPages.AUTO_SELECT) }
                    SettingTile(NbIcons.Palette, T("主题"), themeLabel(s.theme), Tints.pink, Modifier.weight(1f)) { dialog = "theme" }
                }
            }

            IconGroup(T("连接"), Tints.teal) {
                IconSwitch(NbIcons.Power, T("打开 App 时自动连接"), T("只在你自己打开 App 时"), autoConnect, { Prefs.setAutoConnect(it) }, tint = Tints.teal)
                IconSep()
                IconNav(
                    NbIcons.Apps, T("代理范围"), T("哪些应用使用 VPN"),
                    when {
                        routeScope != Prefs.SCOPE_APPS -> T("所有应用")
                        appMode == Prefs.APPS_EXCLUDE -> T("排除 %d 个", perApp.size)
                        else -> T("代理 %d 个", perApp.size)
                    },
                    tint = Tints.indigo,
                    onClick = onPerApp,
                )
            }

            IconGroup(T("节点与订阅"), Tints.purple) {
                IconNav(NbIcons.Refresh, T("自动更新订阅"), null, autoLabel(subAuto), tint = Tints.purple) { dialog = "subAuto" }
                IconSep()
                IconNav(
                    NbIcons.Bolt, T("测速"), T("方式、测试地址、超时、并发"),
                    (if (s.testMode == "url") "URL" else "TCP") + " · " + T("%d 秒", s.testTimeout / 1000),
                    tint = Tints.amber,
                ) { onOpen(SettingsPages.TEST) }
            }

            IconGroup(T("通知与外观"), Tints.pink) {
                IconNav(
                    NbIcons.Bell, T("通知栏"), T("实时网速、流量统计、结算日"),
                    if (notifySpeed || notifyStats) T("已开启") else T("关闭"),
                    tint = Tints.red,
                ) { onOpen(SettingsPages.NOTIFY) }
                IconSep()
                val bgImage by Prefs.bgImage.collectAsState()
                IconNav(NbIcons.Sparkle, T("背景图片"), T("卡片变为半透明，透出图片"), if (bgImage.isNotEmpty()) T("已设置") else T("未设置"), tint = Tints.rose) { dialog = "background" }
                IconSep()
                IconSwitch(
                    NbIcons.Sparkle, T("玻璃效果"), T("省电模式下自动关闭"), glass, { Prefs.setGlass(it) },
                    enabled = android.os.Build.VERSION.SDK_INT >= 31, tint = Tints.sky,
                )
                IconSep()
                IconSwitch(NbIcons.EyeOff, T("在最近任务中隐藏"), T("多任务界面不显示 NextBox"), hideRecents, { Prefs.setHideRecents(it) }, tint = Tints.slate)
                IconSep()
                IconNav(NbIcons.Globe, T("语言"), null, languages.firstOrNull { it.first == language }?.second?.let { if (language == "auto") T(it) else it }.orEmpty(), tint = Tints.teal) { dialog = "language" }
            }

            IconGroup(T("数据与其他"), Tints.green) {
                IconNav(NbIcons.Archive, T("备份与恢复"), T("可以和 Windows 版互相导入"), tint = Tints.green) { onOpen(SettingsPages.BACKUP) }
                IconSep()
                IconNav(NbIcons.Settings, T("高级"), T("DNS、端口、局域网、IPv6、FakeIP"), tint = Tints.slate) { onOpen(SettingsPages.ADVANCED) }
                IconSep()
                val newer by dev.efah.nextbox.data.Updater.latest.collectAsState()
                val pending = dev.efah.nextbox.data.Updater.pending(newer)
                IconNav(
                    NbIcons.Info, T("关于 NextBox"), T("更新、官网、GitHub"),
                    if (pending) T("有新版本 %s", newer!!.version.removePrefix("v")) else dev.efah.nextbox.BuildConfig.VERSION_NAME, dot = pending,
                    tint = Tints.blue,
                ) { onOpen(SettingsPages.ABOUT) }
            }
        }
    }

    when (dialog) {
        "mode" -> ChoiceDialog(
            T("连接方式"), listOf(true to T("VPN 模式"), false to T("仅代理")), s.tunEnabled, { dialog = null },
            descs = listOf(T("所有应用经过 NextBox，按规则分流"), T("只开本地代理端口，由应用自己设置")),
        ) { v ->
            dialog = null
            patch { put("tunEnabled", v) }
            if (!v) toast(T("只开启本地代理端口 %d，需要应用自己设置代理", s.mixedPort))
        }
        "subAuto" -> ChoiceDialog(T("自动更新订阅"), autoChoices.map { it to autoLabel(it) }, subAuto, { dialog = null }) { v ->
            dialog = null
            Prefs.setSubAutoHours(v)
        }
        "language" -> ChoiceDialog(T("语言"), languages.map { (k, v) -> k to if (k == "auto") T(v) else v }, language, { dialog = null }) { v ->
            dialog = null
            Prefs.setLanguage(v)
            Lang.apply(v)
        }
        "background" -> BackgroundSheet { dialog = null }
        "theme" -> ThemeSheet(ThemePick(s.theme, s.accentColor, s.themeStyle, s.accentColor2, s.recentColors), { dialog = null }) { p ->
            patch(reload = false) {
                put("theme", p.theme)
                put("accentColor", p.accent)
                put("themeStyle", p.style)
                put("accentColor2", p.accent2)
                put("recentColors", kotlinx.serialization.json.JsonArray(p.recent.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            }
        }
    }
}

// ---------------------------------------------------------------- rows

@Composable
fun IconGroup(title: String, tint: Color = Nb.c.accent, content: @Composable ColumnScope.() -> Unit) {
    // a panel (2.5.0): the title in a head tinted with the group's colour,
    // the entries as tiles of their own inside, no hairlines between them
    NbCard(padding = PaddingValues(0.dp), border = tint.copy(alpha = 0.24f)) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to tint.copy(alpha = 0.16f), 1f to Color.Transparent, endY = 150f))
                .padding(6.dp),
        ) {
            Row(Modifier.padding(start = 8.dp, top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(16.dp).clip(RoundedCornerShape(5.dp)).background(tint))
                androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
                Text(title, style = NbType.body.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Black, fontSize = 14.sp), color = Nb.c.text)
            }
            content()
        }
    }
}

/** The colours of the settings icons: one per entry, the same in both themes. */
private object Tints {
    val blue = Color(0xFF2F6FD6)
    val green = Color(0xFF2FA36B)
    val orange = Color(0xFFE0773A)
    val pink = Color(0xFFE0559A)
    val rose = Color(0xFFD9467A)
    val teal = Color(0xFF1C9AA0)
    val indigo = Color(0xFF5468D4)
    val purple = Color(0xFF8A5CF0)
    val amber = Color(0xFFD39A16)
    val red = Color(0xFFD9534F)
    val sky = Color(0xFF2E9BD8)
    val slate = Color(0xFF5B6B82)
}

/** An entry's icon: on a soft accent, or white on its own colour (tint). */
@Composable
private fun RowIcon(icon: ImageVector, tint: Color? = null) {
    val c = Nb.c
    Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(tint ?: c.accentSoft), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = if (tint != null) Color.White else c.accentInk, modifier = Modifier.size(19.dp))
    }
}

/** One of the four tiles at the top: the icon, what it is, what it is set to. */
@Composable
private fun SettingTile(icon: ImageVector, label: String, value: String, tint: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = Nb.c
    NbCard(modifier, onClick = onClick, padding = PaddingValues(14.dp), radius = 18.dp) {
        RowIcon(icon, tint)
        androidx.compose.foundation.layout.Spacer(Modifier.size(10.dp))
        Text(label, style = NbType.body, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = NbType.small, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 背景图片: choose, change or remove the picture; how solid the cards are, how blurred it is. */
@Composable
private fun BackgroundSheet(onDismiss: () -> Unit) {
    val c = Nb.c
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val toast = LocalToast.current
    val path by Prefs.bgImage.collectAsState()
    val opacity by Prefs.bgOpacity.collectAsState()
    val blur by Prefs.bgBlur.collectAsState()
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { dev.efah.nextbox.ui.Wallpaper.import(ctx, uri).onFailure { toast.error(it.message ?: T("导入失败")) } }
    }
    val bmp = dev.efah.nextbox.ui.rememberWallpaper()
    NbSheet(onDismiss) {
        Text(T("背景图片"), style = NbType.big, color = c.text)
        Text(T("卡片变为半透明，透出图片。建议竖图，会按屏幕居中裁剪。"), style = NbType.small, color = c.muted, modifier = Modifier.padding(top = 2.dp, bottom = 14.dp))
        if (bmp != null) {
            androidx.compose.foundation.Image(
                bmp, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().heightIn(max = 160.dp).size(160.dp).clip(RoundedCornerShape(14.dp)),
            )
            androidx.compose.foundation.layout.Spacer(Modifier.size(12.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NbButton(
                if (path.isEmpty()) T("选择图片") else T("更换"),
                { picker.launch(androidx.activity.result.PickVisualMediaRequest(androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                Modifier.weight(1f),
            )
            if (path.isNotEmpty()) NbButton(T("移除"), { dev.efah.nextbox.ui.Wallpaper.clear(ctx) }, kind = BtnKind.Secondary)
        }
        if (path.isNotEmpty()) {
            Text(T("卡片不透明度 %d%%", opacity), style = NbType.body, color = c.text, modifier = Modifier.padding(top = 18.dp))
            androidx.compose.material3.Slider(
                value = opacity.toFloat(), onValueChange = { Prefs.setBgOpacity(it.toInt()) }, valueRange = 40f..100f,
            )
            Text(T("背景模糊"), style = NbType.body, color = c.text, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
            val blurs = listOf("none", "light", "strong")
            dev.efah.nextbox.ui.Segmented(listOf(T("不模糊"), T("轻微"), T("较强")), blurs.indexOf(blur).takeIf { it >= 0 } ?: 1, onSelect = { Prefs.setBgBlur(blurs[it]) })
        }
    }
}

@Composable
fun IconNav(icon: ImageVector, label: String, sub: String? = null, value: String = "", dot: Boolean = false, tint: Color? = null, onClick: () -> Unit) {
    val c = Nb.c
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 58.dp).clip(RoundedCornerShape(13.dp)).background(c.text.copy(alpha = 0.045f)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RowIcon(icon, tint)
            Column(Modifier.weight(1f)) {
                Text(label, style = NbType.body, color = c.text)
                if (!sub.isNullOrEmpty()) Text(sub, style = NbType.small, color = c.muted)
            }
            if (value.isNotEmpty()) {
                Text(value, style = NbType.small.copy(fontSize = 13.sp), color = if (dot) c.accentInk else c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
            }
            // something new behind it (a newer version under 关于 NextBox)
            if (dot) androidx.compose.foundation.layout.Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(c.bad))
            Icon(NbIcons.Chevron, null, tint = c.muted, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
fun IconSwitch(icon: ImageVector, label: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true, tint: Color? = null) {
    val c = Nb.c
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 58.dp).clip(RoundedCornerShape(13.dp)).background(c.text.copy(alpha = 0.045f)).clickable(enabled = enabled) { onChange(!checked) }.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RowIcon(icon, tint)
            Column(Modifier.weight(1f)) {
                Text(label, style = NbType.body, color = if (enabled) c.text else c.muted)
                if (!sub.isNullOrEmpty()) Text(sub, style = NbType.small, color = c.muted)
            }
            dev.efah.nextbox.ui.NbSwitch(checked, onChange, enabled = enabled)
        }
    }
}

/** The gap between two entries of an IconGroup (tiles, no hairline). */
@Composable
fun IconSep() {
    androidx.compose.foundation.layout.Spacer(Modifier.size(5.dp))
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
        confirmButton = { NbButton(T("保存"), { onConfirm(v.trim()) }) },
        dismissButton = { NbButton(T("取消"), onDismiss, kind = BtnKind.Secondary) },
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
        confirmButton = { NbButton(confirm, { onConfirm(v) }) },
        dismissButton = { NbButton(T("取消"), onDismiss, kind = BtnKind.Secondary) },
    )
}

/** Opens the system notification settings of this app. */
internal fun openNotificationSettings(ctx: android.content.Context) {
    ctx.startActivity(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(AndroidSettings.EXTRA_APP_PACKAGE, ctx.packageName))
}
