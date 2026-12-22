package dev.efah.nextbox.ui.screens

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import dev.efah.nextbox.ui.Chip
import dev.efah.nextbox.ui.LocalBottomInset
import dev.efah.nextbox.ui.nbItem
import dev.efah.nextbox.ui.NbField
import dev.efah.nextbox.ui.NbIcons
import dev.efah.nextbox.ui.T
import dev.efah.nextbox.ui.theme.Nb
import dev.efah.nextbox.ui.theme.NbType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppItem(val pkg: String, val label: String, val system: Boolean, val icon: Bitmap?)

/**
 * The installed apps (A24). Reading every label and icon is slow, so:
 * labels come from a copy kept on disk (shown at once) while a fresh list is
 * read in the background, and icons are read one by one as rows show them
 * (icon) and kept in memory. The list is warmed when the app starts.
 *
 * The list in memory does not stay as it was read: an app installed or
 * removed while NextBox runs (it usually runs for days) marks it out of date,
 * and it is read again, at once and by whoever asks for it next. The app
 * chooser reads it again every time it opens as well, and shows the new list
 * when it is there.
 */
object InstalledApps {
    private val mutex = Mutex()
    private val _apps = kotlinx.coroutines.flow.MutableStateFlow<List<AppItem>?>(null)
    /** The list as last read (null until the first read); it changes when apps are installed or removed. */
    val apps: kotlinx.coroutines.flow.StateFlow<List<AppItem>?> = _apps
    private val cache: List<AppItem>? get() = _apps.value
    private val icons = android.util.LruCache<String, Bitmap>(400)

    /** The list in memory is older than the last install or removal. */
    @Volatile private var stale = false
    private val _reading = kotlinx.coroutines.flow.MutableStateFlow(false)
    /** A read is going on (the chooser says so). */
    val reading: kotlinx.coroutines.flow.StateFlow<Boolean> = _reading
    private val _fresh = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())
    /** Apps that appeared since NextBox started: marked as new in the chooser. */
    val fresh: kotlinx.coroutines.flow.StateFlow<Set<String>> = _fresh

    private fun diskFile(ctx: Context) = java.io.File(ctx.filesDir, "apps.tsv")

    /** The apps without icons: the memory copy, else the disk copy (refreshed in the background), else read now. */
    suspend fun load(ctx: Context, refresh: Boolean = false): List<AppItem> {
        cache?.takeIf { !refresh && !stale }?.let { return it }
        if (!refresh && !stale) {
            val disk = withContext(Dispatchers.IO) { readDisk(ctx) }
            if (disk.isNotEmpty()) {
                _apps.value = disk
                dev.efah.nextbox.data.Repo.scope.launch { read(ctx, fromDisk = true) }
                return disk
            }
        }
        return read(ctx)
    }

    /** Reads the list again in the background; whoever watches [apps] gets it. */
    fun refresh(ctx: Context) {
        val app = ctx.applicationContext
        dev.efah.nextbox.data.Repo.scope.launch { runCatching { read(app) } }
    }

    /**
     * Listens for apps being installed, updated and removed: the list is
     * read again then. Called once, when the app starts.
     */
    fun watch(app: Context) {
        val filter = android.content.IntentFilter().apply {
            addAction(android.content.Intent.ACTION_PACKAGE_ADDED)
            addAction(android.content.Intent.ACTION_PACKAGE_REMOVED)
            addAction(android.content.Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(c: Context, intent: android.content.Intent) {
                stale = true
                // a removed app's icon must not stay for a new app of the same name
                intent.data?.schemeSpecificPart?.let { icons.remove(it) }
                refresh(app)
            }
        }
        androidx.core.content.ContextCompat.registerReceiver(app, receiver, filter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    /** Reads the list (labels only) and keeps it in memory and on disk. */
    suspend fun read(ctx: Context, fromDisk: Boolean = false): List<AppItem> = mutex.withLock {
        _reading.value = true
        try {
            withContext(Dispatchers.IO) {
                stale = false
                val before = cache
                val pm = ctx.packageManager
                val list = installed(pm)
                    .filter { it.packageName != ctx.packageName }
                    .map { AppItem(pkg = it.packageName, label = pm.getApplicationLabel(it).toString(), system = it.flags and ApplicationInfo.FLAG_SYSTEM != 0, icon = null) }
                    .sortedBy { it.label.lowercase() }
                // what was not there before is new, unless "before" is the copy from
                // disk of an earlier run (everything installed since would be "new")
                if (before != null && !fromDisk) {
                    val had = before.mapTo(HashSet()) { it.pkg }
                    val added = list.filter { it.pkg !in had }.map { it.pkg }
                    if (added.isNotEmpty()) _fresh.value = _fresh.value + added
                }
                val now = list.mapTo(HashSet()) { it.pkg }
                if (_fresh.value.any { it !in now }) _fresh.value = _fresh.value.filterTo(HashSet()) { it in now }
                _apps.value = list
                runCatching {
                    diskFile(ctx).writeText(list.joinToString("\n") { "${it.pkg}\t${if (it.system) 1 else 0}\t${it.label.replace('\t', ' ').replace('\n', ' ')}" })
                }
                list
            }
        } finally {
            _reading.value = false
        }
    }

    private fun readDisk(ctx: Context): List<AppItem> = runCatching {
        diskFile(ctx).readLines().mapNotNull { line ->
            val p = line.split('\t')
            if (p.size < 3) null else AppItem(p[0], p[2], p[1] == "1", null)
        }
    }.getOrDefault(emptyList())

    /** The icon if it was read already (for the first frame of a row). */
    fun iconNow(pkg: String): Bitmap? = icons.get(pkg)

    /** An app's icon, read once and kept (null while it cannot be read). */
    suspend fun icon(ctx: Context, pkg: String): Bitmap? {
        icons.get(pkg)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching { ctx.packageManager.getApplicationIcon(pkg).toBitmap(72, 72) }.getOrNull()?.also { icons.put(pkg, it) }
        }
    }

    /** The label of an app if the list was read already. */
    fun labelNow(pkg: String): String? = cache?.firstOrNull { it.pkg == pkg }?.label

    /** The label of an app, or null when it is not installed. */
    fun label(ctx: Context, pkg: String): String? = cache?.firstOrNull { it.pkg == pkg }?.label
        ?: runCatching { ctx.packageManager.let { pm -> pm.getApplicationLabel(info(pm, pkg)).toString() } }.getOrNull()

    // PackageManager.ApplicationInfoFlags only exists from Android 13; calling it
    // on Android 10-12 throws NoClassDefFoundError (the 1.0 crash on "selected apps").
    fun installed(pm: PackageManager): List<ApplicationInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledApplications(PackageManager.ApplicationInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledApplications(0)
        }

    fun info(pm: PackageManager, pkg: String): ApplicationInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getApplicationInfo(pkg, 0)
        }
}

/** An app's name for a row: the known label at once, else read; "未识别应用" for none. */
@Composable
fun rememberAppLabel(pkg: String): String {
    val ctx = LocalContext.current
    val label by androidx.compose.runtime.produceState(InstalledApps.labelNow(pkg), pkg) {
        if (value == null && pkg.isNotEmpty()) value = withContext(Dispatchers.IO) { InstalledApps.label(ctx, pkg) }
    }
    return label ?: pkg.ifEmpty { T("未识别应用") }
}

/**
 * A searchable list of installed apps with check boxes. header goes above the
 * list (inside it, so it scrolls along); selected packages that are not
 * installed are listed too, so they can be unchecked.
 */
@Composable
fun AppChooser(
    selected: Set<String>,
    onChange: (Set<String>) -> Unit,
    modifier: Modifier = Modifier,
    topPadding: androidx.compose.ui.unit.Dp = 0.dp,
    showBulkActions: Boolean = true,
    padding: PaddingValues? = null,
    /** Off: the list is shown dimmed and cannot be changed (a scope that does not use it). */
    enabled: Boolean = true,
    /** Next to the system apps switch, e.g. a button to type a package name. */
    trailing: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
    header: LazyListScope.() -> Unit = {},
) {
    val c = Nb.c
    val ctx = LocalContext.current
    // the list as it is now, and again once it has been read anew: an app
    // installed a moment ago is there without leaving the page
    val apps by InstalledApps.apps.collectAsState()
    val reading by InstalledApps.reading.collectAsState()
    val fresh by InstalledApps.fresh.collectAsState()
    var query by remember { mutableStateOf("") }
    var showSystem by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        InstalledApps.load(ctx)
        InstalledApps.refresh(ctx)
    }

    val list = apps
    val q = query.trim().lowercase()
    val installed = list.orEmpty().associateBy { it.pkg }
    val missing = selected.filter { it !in installed }.map { AppItem(it, it, false, null) }
    val shown = (missing + list.orEmpty())
        .filter { (showSystem || !it.system || it.pkg in selected || it.pkg in fresh) && (q.isEmpty() || it.label.lowercase().contains(q) || it.pkg.contains(q)) }
        // the chosen ones first, then the ones just installed, then the rest by name
        .sortedByDescending { if (it.pkg in selected) 2 else if (it.pkg in fresh) 1 else 0 }
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = padding ?: PaddingValues(start = 16.dp, end = 16.dp, top = topPadding, bottom = LocalBottomInset.current + 24.dp),
    ) {
        header()
        item(key = "tools") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                NbField(
                    query, { query = it }, singleLine = true,
                    placeholder = { Text(T("搜索应用名或包名")) },
                    leadingIcon = { Icon(NbIcons.Search, null, tint = c.muted) },
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Chip(T("显示系统应用"), showSystem, onClick = { showSystem = !showSystem })
                    Spacer(Modifier.weight(1f))
                    trailing()
                    if (showBulkActions && list != null) {
                        // bulk actions work on what the list shows (search and system filter)
                        val visible = shown.map { it.pkg }.toSet()
                        dev.efah.nextbox.ui.NbTextButton(T("反选"), { onChange((selected - visible) + (visible - selected)) })
                        dev.efah.nextbox.ui.NbTextButton(T("全选"), { onChange(selected + visible) })
                        dev.efah.nextbox.ui.NbTextButton(T("清空"), { onChange(selected - visible) })
                    }
                }
            }
        }
        if (list != null && reading) {
            item(key = "reading") {
                Row(nbItem().padding(start = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = c.accent, strokeWidth = 2.dp, modifier = Modifier.size(12.dp))
                    Text(T("正在更新应用列表"), style = NbType.small, color = c.muted, modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
        if (list == null) {
            item(key = "loading") {
                Box(nbItem().fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = c.accent) }
            }
            return@LazyColumn
        }
        items(shown, key = { it.pkg }) { a ->
            val checked = a.pkg in selected
            val toggle = { onChange(if (checked) selected - a.pkg else selected + a.pkg) }
            Row(
                // the list fades in once it is read, and a ticked app moves to the top instead of jumping there
                nbItem()
                    .fillMaxWidth()
                    .heightIn(min = 60.dp)
                    .alpha(if (enabled) 1f else 0.45f)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(enabled = enabled, onClick = toggle)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(a.pkg, listOf(a), 36.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(a.label, style = NbType.body, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (a.pkg in fresh) {
                            Text(
                                T("新安装"), style = NbType.small, color = c.accentInk, maxLines = 1,
                                modifier = Modifier.padding(start = 6.dp).background(c.accentSoft, RoundedCornerShape(50)).padding(horizontal = 7.dp, vertical = 1.dp),
                            )
                        }
                    }
                    Text(
                        if (a.pkg !in installed) T("未安装") + " · " + a.pkg else a.pkg,
                        style = NbType.small, color = c.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                Checkbox(checked = checked, enabled = enabled, onCheckedChange = { toggle() }, colors = CheckboxDefaults.colors(checkedColor = c.accentStrong))
            }
        }
    }
}
