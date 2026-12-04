package com.pridgey.homeslice.settings

import android.content.Context
import com.pridgey.homeslice.apps.LaunchStrategy
import com.pridgey.homeslice.log.EventLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The few switches v1 has, all in the debug panel. */
class LauncherSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _reflowEnabled = MutableStateFlow(prefs.getBoolean(KEY_REFLOW, true))
    val reflowEnabled: StateFlow<Boolean> = _reflowEnabled

    private val _ignoreSmallWindows = MutableStateFlow(prefs.getBoolean(KEY_IGNORE_SMALL, true))
    val ignoreSmallWindows: StateFlow<Boolean> = _ignoreSmallWindows

    private val _debugOverlay = MutableStateFlow(prefs.getBoolean(KEY_OVERLAY, false))
    val debugOverlay: StateFlow<Boolean> = _debugOverlay

    private val _launchStrategy = MutableStateFlow(LaunchStrategy.fromName(prefs.getString(KEY_LAUNCH, null)))
    /** How apps open while another window covers part of the screen. */
    val launchStrategy: StateFlow<LaunchStrategy> = _launchStrategy

    fun setLaunchStrategy(value: LaunchStrategy) {
        prefs.edit().putString(KEY_LAUNCH, value.name).apply()
        _launchStrategy.value = value
        EventLog.log(EventLog.Tag.SETTING, "$KEY_LAUNCH = ${value.name}")
    }

    fun setReflowEnabled(value: Boolean) = set(KEY_REFLOW, value, _reflowEnabled)
    fun setIgnoreSmallWindows(value: Boolean) = set(KEY_IGNORE_SMALL, value, _ignoreSmallWindows)
    fun setDebugOverlay(value: Boolean) = set(KEY_OVERLAY, value, _debugOverlay)

    private fun set(key: String, value: Boolean, flow: MutableStateFlow<Boolean>) {
        prefs.edit().putBoolean(key, value).apply()
        flow.value = value
        EventLog.log(EventLog.Tag.SETTING, "$key = $value")
    }

    private companion object {
        const val KEY_REFLOW = "reflow_around_windows"
        const val KEY_IGNORE_SMALL = "ignore_small_windows"
        const val KEY_OVERLAY = "debug_overlay"
        const val KEY_LAUNCH = "launch_strategy"
    }
}
