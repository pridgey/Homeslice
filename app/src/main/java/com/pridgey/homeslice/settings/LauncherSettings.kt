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

    // ---- Folded and unfolded homes ----
    /** "SEPARATE": each screen keeps its own home. "MIRRORED": one home (the folded one) everywhere. */
    val homeMode = string("home_mode", "SEPARATE")
    /** With separate homes, put newly added apps and widgets on both. */
    val syncAdds = bool("sync_adds", true)
    /** What the half-width launcher next to a side app shows: "FOLDED" home, or a "MINI" unfolded home. */
    val sideLayout = string("side_layout", "FOLDED")
    /** Last seen size of each home's area in dp, used to preview one home while on the other screen. */
    val foldedAreaW = int("folded_area_w", 400)
    val foldedAreaH = int("folded_area_h", 640)
    val unfoldedAreaW = int("unfolded_area_w", 860)
    val unfoldedAreaH = int("unfolded_area_h", 500)

    // ---- Placement ----
    /** Half-cell positioning and sizing, like Nova's subgrid. */
    val subgrid = bool("subgrid", false)
    /** Let items overlap; the menu then offers bring to front / send to back. */
    val allowOverlap = bool("allow_overlap", false)

    // ---- Widgets ----
    /** The shared look every widget uses unless it has its own (a serialized WidgetStyle). */
    val globalWidgetStyle = string("global_widget_style", "")

    // Gesture navigation (HyperOS forces buttons with a third-party launcher)
    val gestureNav = bool("gesture_nav", false)
    val hideNavButtons = bool("hide_nav_buttons", true)
    val gestureBottomDp = int("gesture_bottom_dp", 20)
    val gestureSideDp = int("gesture_side_dp", 16)
    val gestureHandle = bool("gesture_handle", true)
    val gestureHaptics = bool("gesture_haptics", true)
    val gestureQuickSwitch = bool("gesture_quick_switch", true)
    val gestureBackEdges = string("gesture_back_edges", "BOTH") // BOTH | LEFT | RIGHT | NONE
    /** Set once a gesture has actually worked; until then hidden buttons come back after 30 s. */
    val gestureVerified = bool("gesture_verified", false)
    /** Turn the accessibility service back on when HyperOS switches it off (needs the adb grant). */
    val keepServiceOn = bool("keep_service_on", true)
    /** Set when a quick switch was silently ignored (HyperOS background-start permission). */
    val quickSwitchBlocked = bool("quick_switch_blocked", false)
    /** In a side-by-side split, swiping up on one side sends only that side home. */
    val splitSideHome = bool("split_side_home", true)

    // Wallpaper (Homeslice live wallpaper)
    /** OFF = the phone's own wallpaper shows; anything else = Homeslice plays its wallpaper behind home. */
    val wallpaperMode = string("wallpaper_mode", "LAUNCHER")
    val wallpaperItems = string("wallpaper_items", "[]")
    val wallpaperIndex = int("wallpaper_index", 0)
    /** Minutes between changes; 0 = never on a timer. */
    val wallpaperRotateMin = int("wallpaper_rotate_min", 0)
    val wallpaperRotateScreenOn = bool("wallpaper_rotate_screen_on", false)
    val wallpaperRotateFold = bool("wallpaper_rotate_fold", false)
    val wallpaperShuffle = bool("wallpaper_shuffle", false)
    val wallpaperFadeMs = int("wallpaper_fade_ms", 1200)
    val wallpaperDim = float("wallpaper_dim", 0f)
    val wallpaperBatterySaver = bool("wallpaper_battery_saver", true)
    val wallpaperFps = int("wallpaper_fps", 30)
    val wallpaperZoom = bool("wallpaper_zoom", true)
    /** Colour of text drawn on the wallpaper: AUTO (by brightness behind it) | LIGHT | DARK. */
    val wallpaperTextMode = string("wallpaper_text_mode", "AUTO")
    /** When the wallpaper last changed (epoch ms, as text). */
    val wallpaperChangedAt = string("wallpaper_changed_at", "0")

    // Home styles: GRID | LIST | TILES, per home
    val homeStyleWide = string("home_style_wide", "GRID")
    val homeStyleNarrow = string("home_style_narrow", "GRID")
    /** Order of favourite apps in the list and tile styles (JSON array of app keys). */
    /** Each home's pages: names and schedules (JSON), and where Home goes (SMART | FIRST | STAY). */
    /** The shared wallpaper look (JSON), used by items without their own. */
    val wallpaperLook = string("wallpaper_look", "")
    val wallpaperKenBurns = bool("wallpaper_ken_burns", false)
    val wallpaperKenBurnsSpeed = float("wallpaper_ken_burns_speed", 1f)
    val wallpaperTilt = bool("wallpaper_tilt", false)
    val wallpaperTiltAmount = float("wallpaper_tilt_amount", 1f)
    val wallpaperAmbient = bool("wallpaper_ambient", false)
    val pagesWide = string("pages_wide", "[]")
    val pagesNarrow = string("pages_narrow", "[]")
    val pageHome = string("page_home", "SMART")
    /** Gestures on empty home space. */
    val homeSwipeDown = string("home_swipe_down", "NOTIFICATIONS") // NOTIFICATIONS | QUICK_SETTINGS | SEARCH | NONE
    val homeDoubleTap = string("home_double_tap", "LOCK") // LOCK | SEARCH | NONE
    val pageParallax = bool("page_parallax", true)
    val favOrderWide = string("fav_order_wide", "[]")
    val favOrderNarrow = string("fav_order_narrow", "[]")
    val listIcons = bool("list_icons", true)
    val listTextSize = string("list_text_size", "L") // M | L | XL
    /** Overall size of the list home: text, icons and spacing (pinch the list to change it too). */
    val listScale = float("list_scale", 1f)
    // List home: layout
    val listRowGap = int("list_row_gap", 20)          // dp between apps
    val listWidgetGap = int("list_widget_gap", 18)    // dp above and below widgets
    val listMargin = int("list_margin", 24)           // dp from the screen edge
    val listAlign = string("list_align", "START")     // START | CENTER | END
    val listVPos = string("list_vpos", "CENTER")      // TOP | CENTER | BOTTOM
    // List home: icons
    val listIconScale = float("list_icon_scale", 1f)
    val listIconSide = string("list_icon_side", "START") // START | END
    // List home: text
    val listWeight = string("list_weight", "MEDIUM")  // LIGHT | REGULAR | MEDIUM | BOLD
    val listFont = string("list_font", "DEFAULT")     // DEFAULT | SERIF | MONO | ROUNDED
    val listCase = string("list_case", "NONE")        // NONE | UPPER | LOWER
    val listTextColor = string("list_text_color", "AUTO") // AUTO | LIGHT | DARK | ACCENT | CUSTOM
    val listTextCustom = int("list_text_custom", 0xFFFFFFFF.toInt())
    // List home: accent (letter strip highlight, A-Z headings)
    val listAccent = string("list_accent", "WALLPAPER") // WALLPAPER | SYSTEM | CUSTOM
    val listAccentCustom = int("list_accent_custom", 0xFFFFB74D.toInt())
    // List home: clock and letter strip
    val listClockSize = string("list_clock_size", "L") // S | M | L
    val listClockDate = bool("list_clock_date", true)
    val listRailSide = string("list_rail_side", "END") // START | END
    val listRailFaint = bool("list_rail_faint", false)
    /** Move the letter strip to the side away from an app window sharing the screen. */
    val listRailAuto = bool("list_rail_auto", true)
    val listHaptics = bool("list_haptics", true)

    /** Puts every List home option back to how it started. */
    val listScrim = string("list_scrim", "AUTO") // AUTO | OFF | ON: a soft shade behind the list on busy pictures
    fun resetListHome() {
        listScale.set(1f); listRowGap.set(20); listWidgetGap.set(18); listMargin.set(24)
        listAlign.set("START"); listVPos.set("CENTER"); listIcons.set(true); listIconScale.set(1f)
        listIconSide.set("START"); listWeight.set("MEDIUM"); listFont.set("DEFAULT"); listCase.set("NONE")
        listTextColor.set("AUTO"); listAccent.set("WALLPAPER"); listClock.set(true); listClockSize.set("L")
        listClockDate.set(true); listRailSide.set("END"); listRailFaint.set(false); listRailAuto.set(true); listHaptics.set(true); listScrim.set("AUTO")
        listNowPlaying.set(true); listEdgeBrowse.set(true); listPageIndicator.set("NAMES")
    }
    val listClock = bool("list_clock", true)
    /** What's playing, under the clock, with play/pause and skip. Needs notification access. */
    val listNowPlaying = bool("list_now_playing", true)
    /** Slide along the edge without the letters to browse A–Z there too. */
    val listEdgeBrowse = bool("list_edge_browse", true)
    /** How List home shows its pages: NAMES (the sliding names), MINIMAL (tiny marks) or HIDDEN. */
    val listPageIndicator = string("list_page_indicator", "NAMES")
    /** Tile sizes by app key (JSON object: key -> S | M | W). */
    val tileSizes = string("tile_sizes", "{}")
    val tileColor = string("tile_color", "ACCENT") // ACCENT | GLASS
    val tileLabels = bool("tile_labels", true)
    val tileLive = bool("tile_live", true)

    // Unfold animation
    val unfoldAnimation = string("unfold_animation", "BLOOM") // BLOOM | OFF

    // App drawer extras
    val drawerFrequent = bool("drawer_frequent", true)
    val drawerWebSearch = bool("drawer_web_search", true)
    val drawerWebEngine = string("drawer_web_engine", "DUCKDUCKGO")
    val unfoldSpeed = string("unfold_speed", "NORMAL")       // FAST | NORMAL | SLOW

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
