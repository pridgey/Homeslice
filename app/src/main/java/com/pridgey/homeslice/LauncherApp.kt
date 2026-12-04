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
import com.pridgey.homeslice.nav.NavBar
import com.pridgey.homeslice.occlusion.OcclusionState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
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
        watchNavSafety()
    }

    /**
     * If the button bar is hidden but the gesture service isn't running (HyperOS switched it
     * off, or an update left it unbound), bring the buttons back so the phone stays usable.
     */
    private fun watchNavSafety() {
        appScope.launch {
            // At boot the service can take a few seconds to come up.
            delay(8_000)
            val revivals = ArrayDeque<Long>()
            OcclusionState.serviceConnected.collectLatest { running ->
                if (running) return@collectLatest
                delay(2_000)
                if (OcclusionState.serviceConnected.value) return@collectLatest
                val enabled = NavBar.serviceEnabled(this@LauncherApp)
                EventLog.log(EventLog.Tag.A11Y, "service not running; ${if (enabled) "still enabled in settings" else "switched OFF in settings"}")
                NavBar.restoreIfStranded(this@LauncherApp, false, "gesture service not running")
                // Turn it back on, but give up if something keeps turning it off, so we never fight you.
                val now = System.currentTimeMillis()
                while (revivals.isNotEmpty() && now - revivals.first() > 10 * 60_000) revivals.removeFirst()
                if (!enabled && settings.keepServiceOn.value && revivals.size < 3) {
                    if (NavBar.enableService(this@LauncherApp, "found switched off")) revivals.addLast(now)
                } else if (!enabled && revivals.size >= 3) {
                    EventLog.logIfChanged("a11y-giveup", EventLog.Tag.A11Y, "accessibility turned off 3 times in 10 minutes; leaving it off")
                }
            }
        }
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
