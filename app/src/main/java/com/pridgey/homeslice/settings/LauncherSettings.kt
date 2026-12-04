package com.pridgey.homeslice.settings

import android.content.Context
import android.content.SharedPreferences
import com.pridgey.homeslice.log.EventLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Every user setting, each one a persisted, observable value. */
class LauncherSettings(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    inner class Pref<T>(
        private val key: String,
        initial: T,
        private val write: SharedPreferences.Editor.(String, T) -> Unit,
    ) {
        private val flow = MutableStateFlow(initial)
        val state: StateFlow<T> = flow
        val value: T get() = flow.value

        fun set(newValue: T) {
            if (newValue == flow.value) return
            prefs.edit().apply { write(key, newValue) }.apply()
            flow.value = newValue
            EventLog.log(EventLog.Tag.SETTING, "$key = $newValue")
        }
    }

    private fun bool(key: String, default: Boolean) =
        Pref(key, prefs.getBoolean(key, default)) { k, v -> putBoolean(k, v) }

    private fun int(key: String, default: Int) =
        Pref(key, prefs.getInt(key, default)) { k, v -> putInt(k, v) }

    private fun float(key: String, default: Float) =
        Pref(key, prefs.getFloat(key, default)) { k, v -> putFloat(k, v) }

    private fun string(key: String, default: String) =
        Pref(key, prefs.getString(key, default) ?: default) { k, v -> putString(k, v) }

    private fun stringSet(key: String) =
        Pref(key, prefs.getStringSet(key, emptySet())?.toSet() ?: emptySet()) { k, v -> putStringSet(k, v) }

    // ---- Window tracking (debug panel) ----
    val reflow = bool("reflow_around_windows", true)
    val ignoreSmall = bool("ignore_small_windows", true)
    val overlay = bool("debug_overlay", false)

    // ---- Icons ----
    /** Icon pack package name, or "" for none. */
    val iconPack = string("icon_pack", "")
    /** An [com.pridgey.homeslice.icons.IconShape] name. */
    val iconShape = string("icon_shape", "SQUIRCLE")
    val themedIcons = bool("themed_icons", false)
    /** Put legacy (non-adaptive) icons on a shaped background so every icon matches. */
    val wrapLegacyIcons = bool("wrap_legacy_icons", true)
    /** Icon size multiplier, 0.8 to 1.25. */
    val iconScale = float("icon_scale", 1f)
    val homeLabels = bool("home_labels", true)
    val drawerLabels = bool("drawer_labels", true)

    // ---- Home screen ----
    val searchBar = bool("search_bar", true)
    val lockLayout = bool("lock_layout", false)
    /** Grid for the wide layout: the unfolded inner screen. */
    val wideColumns = int("wide_columns", 8)
    val wideRows = int("wide_rows", 4)
    /** Grid for the narrow layout: the cover screen and a half-width launcher next to a side app. */
    val narrowColumns = int("narrow_columns", 4)
    val narrowRows = int("narrow_rows", 6)

    // ---- App drawer ----
    val hiddenApps = stringSet("hidden_apps")
    val hiddenInSearch = bool("hidden_in_search", true)

    // Names the debug panel already uses.
    val reflowEnabled: StateFlow<Boolean> get() = reflow.state
    val ignoreSmallWindows: StateFlow<Boolean> get() = ignoreSmall.state
    val debugOverlay: StateFlow<Boolean> get() = overlay.state
    fun setReflowEnabled(value: Boolean) = reflow.set(value)
    fun setIgnoreSmallWindows(value: Boolean) = ignoreSmall.set(value)
    fun setDebugOverlay(value: Boolean) = overlay.set(value)

    fun hide(appKey: String) = hiddenApps.set(hiddenApps.value + appKey)
    fun unhide(appKey: String) = hiddenApps.set(hiddenApps.value - appKey)
}
