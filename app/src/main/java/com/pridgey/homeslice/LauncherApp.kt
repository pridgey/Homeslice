package com.pridgey.homeslice

import android.app.Application
import com.pridgey.homeslice.apps.AppRepository
import com.pridgey.homeslice.apps.PairStore
import com.pridgey.homeslice.apps.SplitLauncher
import com.pridgey.homeslice.home.HomeLayoutStore
import com.pridgey.homeslice.widgets.WidgetHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.settings.LauncherSettings

class LauncherApp : Application() {
    lateinit var apps: AppRepository
        private set
    lateinit var home: HomeLayoutStore
        private set
    lateinit var pairs: PairStore
        private set
    lateinit var split: SplitLauncher
        private set
    lateinit var widgetHost: WidgetHost
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var settings: LauncherSettings
        private set

    override fun onCreate() {
        super.onCreate()
        EventLog.init(this)
        installCrashLogger()
        settings = LauncherSettings(this)
        home = HomeLayoutStore(this, settings)
        pairs = PairStore(this).also { it.track(appScope, packageName) }
        apps = AppRepository(this, settings, pairs).also { it.start() }
        split = SplitLauncher(this, apps)
        widgetHost = WidgetHost(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        EventLog.log(EventLog.Tag.LIFE, "onTrimMemory level=$level")
    }

    /** Crashes land in the session file before the process dies. */
    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            EventLog.logNow(EventLog.Tag.ERR, "CRASH on ${thread.name}: ${error.stackTraceToString()}")
            previous?.uncaughtException(thread, error)
        }
    }
}
