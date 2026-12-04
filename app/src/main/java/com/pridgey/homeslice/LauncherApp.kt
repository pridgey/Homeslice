package com.pridgey.homeslice

import android.app.Application
import com.pridgey.homeslice.apps.AppRepository
import com.pridgey.homeslice.home.HomeStore
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.settings.LauncherSettings

class LauncherApp : Application() {
    lateinit var apps: AppRepository
        private set
    lateinit var home: HomeStore
        private set
    lateinit var settings: LauncherSettings
        private set

    override fun onCreate() {
        super.onCreate()
        EventLog.init(this)
        installCrashLogger()
        settings = LauncherSettings(this)
        home = HomeStore(this)
        apps = AppRepository(this, settings).also { it.start() }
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
