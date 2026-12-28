package dev.efah.nextbox

import android.app.Application
import android.app.NotificationManager
import android.content.ClipboardManager
import android.net.ConnectivityManager
import android.util.Log
import dev.efah.nextbox.bg.Notifier
import dev.efah.nextbox.data.Prefs
import dev.efah.nextbox.data.Repo
import dev.efah.nextbox.libbox.Libbox
import dev.efah.nextbox.libbox.SetupOptions
import dev.efah.nextbox.ui.Lang
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        app = this
        CrashLog.install()
        Prefs.init(this)
        // the language first: what the core names itself (the first routing scheme) is read with the state
        Lang.apply(Prefs.language.value)
        Repo.init(this)
        // subscriptions that are due get updated shortly after the app starts
        Repo.scope.launch {
            delay(4000)
            Repo.autoUpdateSubscriptions()
        }
        // the installed apps, for 代理范围 and the rule editors (A24)
        runCatching { dev.efah.nextbox.ui.screens.InstalledApps.watch(this) }
        Repo.scope.launch {
            delay(8000)
            runCatching { dev.efah.nextbox.ui.screens.InstalledApps.load(this@App) }
        }
        Repo.scope.launch {
            delay(6000)
            dev.efah.nextbox.data.Updater.autoCheck()
        }
        dev.efah.nextbox.data.Updater.watch()
        // the daily backup on the phone and the automatic WebDAV backup
        dev.efah.nextbox.data.Keep.startLoop()
        runCatching { setupLibbox() }.onFailure { Log.e("NextBox", "setup libbox", it) }
        Notifier.createChannel(this)
    }

    private fun setupLibbox() {
        val work = File(filesDir, "work").apply { mkdirs() }
        Libbox.setup(
            SetupOptions().also {
                it.basePath = filesDir.path
                it.workingPath = work.path
                it.tempPath = cacheDir.path
                it.fixAndroidStack = BuildConfig.DEBUG
                it.logMaxLines = 1000
                it.debug = false
                it.crashReportSource = "NextBox"
                it.appVersion = BuildConfig.VERSION_CODE.toString()
                it.appMarketingVersion = BuildConfig.VERSION_NAME
            },
        )
        runCatching { Libbox.setLocale("zh-CN") }
    }

    companion object {
        lateinit var app: App
            private set
        val connectivity: ConnectivityManager by lazy { app.getSystemService(ConnectivityManager::class.java) }
        val notifications: NotificationManager by lazy { app.getSystemService(NotificationManager::class.java) }
        val clipboard: ClipboardManager by lazy { app.getSystemService(ClipboardManager::class.java) }
    }
}
