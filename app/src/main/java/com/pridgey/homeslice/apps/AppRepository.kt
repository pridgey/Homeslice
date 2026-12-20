package com.pridgey.homeslice.apps

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import android.graphics.drawable.BitmapDrawable
import com.pridgey.homeslice.icons.IconPacks
import com.pridgey.homeslice.icons.IconRenderer
import com.pridgey.homeslice.icons.IconShape
import com.pridgey.homeslice.icons.IconStyle
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.settings.LauncherSettings
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import com.pridgey.homeslice.log.EventLog.Tag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class AppEntry(
    /** "package/activity#userSerial": stable across restarts, unique across profiles. */
    val key: String,
    val label: String,
    val component: ComponentName,
    val user: UserHandle,
    val isWorkProfile: Boolean,
) {
    val packageName: String get() = component.packageName
}

/**
 * Every launchable activity across all profiles (personal, work, private space),
 * kept current through LauncherApps callbacks, plus icons, launching and shortcuts.
 */
class AppRepository(
    private val context: Context,
    private val settings: LauncherSettings,
    val pairs: PairStore,
) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    /** Launch counts for "Frequently used". */
    val usage = UsageStore(context)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val loadMutex = Mutex()

    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val apps: StateFlow<List<AppEntry>> = _apps
    /** Names you've given apps, by key. */
    private val labels = context.getSharedPreferences("labels", android.content.Context.MODE_PRIVATE)

    /** The app's own name (before any rename). */
    fun originalLabel(entry: AppEntry): String = infos[entry.key]?.label?.toString() ?: entry.label

    /** Gives an app a name of your own (blank goes back to its own name). */
    fun rename(entry: AppEntry, name: String?) {
        val clean = name?.trim()?.takeIf { it.isNotEmpty() && it != originalLabel(entry) }
        labels.edit().apply { if (clean == null) remove(entry.key) else putString(entry.key, clean) }.apply()
        val label = clean ?: originalLabel(entry)
        _apps.value = _apps.value.map { if (it.key == entry.key) it.copy(label = label) else it }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        EventLog.log(Tag.APPS, "renamed ${entry.key} to ${clean ?: "(own name)"}")
    }

    @Volatile
    private var infos: Map<String, LauncherActivityInfo> = emptyMap()

    private val iconSizePx = (ICON_SIZE_DP * MAX_ICON_SCALE * context.resources.displayMetrics.density).roundToInt()
    private val iconDensity = context.resources.displayMetrics.densityDpi
    private val icons = object : LruCache<String, ImageBitmap>(ICON_CACHE_KB) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4 / 1024
    }
    private var prewarm: Job? = null

    private val _iconGeneration = MutableStateFlow(0)
    /** Bumps when cached icons were dropped, so visible tiles reload theirs. */
    val iconGeneration: StateFlow<Int> = _iconGeneration

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) =
            onChange("removed", listOf(packageName), user)

        override fun onPackageAdded(packageName: String, user: UserHandle) =
            onChange("added", listOf(packageName), user)

        override fun onPackageChanged(packageName: String, user: UserHandle) =
            onChange("changed", listOf(packageName), user)

        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) =
            onChange("available", packageNames.toList(), user)

        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) =
            onChange("unavailable", packageNames.toList(), user)
    }

    val iconPacks = IconPacks(context)
    private val renderer = IconRenderer(context)

    fun start() {
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        scope.launch(Dispatchers.IO) {
            iconPacks.select(settings.iconPack.value)
            refresh("start")
        }
        // Any icon setting change redraws every icon.
        scope.launch {
            combine(
                settings.iconPack.state,
                settings.iconShape.state,
                settings.themedIcons.state,
                settings.wrapLegacyIcons.state,
            ) { pack, shape, themed, wrap -> "pack=$pack shape=$shape themed=$themed wrap=$wrap" }
                .drop(1)
                .collect { restyleIcons(it) }
        }
    }

    fun refresh(reason: String) {
        scope.launch { loadMutex.withLock { load(reason) } }
    }

    private fun onChange(what: String, packages: List<String>, user: UserHandle) {
        EventLog.log(Tag.APPS, "package $what: ${packages.joinToString()} (user ${serial(user)})")
        evictIcons(packages)
        refresh("package $what")
    }

    private fun load(reason: String) {
        val primary = Process.myUserHandle()
        val newInfos = HashMap<String, LauncherActivityInfo>()
        val entries = ArrayList<AppEntry>()
        val profiles = launcherApps.profiles
        for (user in profiles) {
            val serial = serial(user)
            val activities = runCatching { launcherApps.getActivityList(null, user) }
                .onFailure { EventLog.log(Tag.ERR, "getActivityList failed for user $serial: $it") }
                .getOrDefault(emptyList())
            for (info in activities) {
                if (info.componentName.packageName == context.packageName) continue
                val key = "${info.componentName.flattenToString()}#$serial"
                newInfos[key] = info
                entries += AppEntry(
                    key = key,
                    label = labels.getString(key, null) ?: info.label.toString(),
                    component = info.componentName,
                    user = user,
                    isWorkProfile = user != primary,
                )
            }
        }
        entries.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        infos = newInfos
        _apps.value = entries
        // Decode every icon off the main thread now, so opening the drawer never shows blanks.
        prewarmIcons(entries)
        EventLog.log(Tag.APPS, "app list loaded ($reason): ${entries.size} activities across ${profiles.size} profile(s)")
    }

    // ---- Icons ----

    fun cachedIcon(key: String): ImageBitmap? = icons.get(key)

    suspend fun icon(entry: AppEntry): ImageBitmap? {
        icons.get(entry.key)?.let { return it }
        val info = infos[entry.key] ?: return null
        val bitmap = withContext(Dispatchers.IO) {
            runCatching { renderIcon(entry, info).asImageBitmap() }
                .onFailure { EventLog.log(Tag.ERR, "icon load failed for ${entry.key}: $it") }
                .getOrNull()
        }
        bitmap?.let { icons.put(entry.key, it) }
        return bitmap
    }

    private fun renderIcon(entry: AppEntry, info: LauncherActivityInfo): android.graphics.Bitmap {
        val style = IconStyle(
            shape = IconShape.fromName(settings.iconShape.value),
            themed = settings.themedIcons.value,
            wrapLegacy = settings.wrapLegacyIcons.value,
        )
        val fromPack = if (settings.iconPack.value.isNotEmpty()) iconPacks.drawableFor(entry.component, iconDensity) else null
        val styled = if (fromPack != null) {
            renderer.renderAsIs(fromPack, iconSizePx)
        } else {
            renderer.render(info.getIcon(iconDensity), iconSizePx, style)
        }
        if (!entry.isWorkProfile) return styled
        // Work-profile apps keep the briefcase badge on top of whatever style is chosen.
        return context.packageManager
            .getUserBadgedIcon(BitmapDrawable(context.resources, styled), entry.user)
            .toBitmap(iconSizePx, iconSizePx)
    }

    /** Drop every cached icon and redraw them all in the current style. */
    private fun restyleIcons(reason: String) {
        scope.launch(Dispatchers.IO) {
            iconPacks.select(settings.iconPack.value)
            icons.evictAll()
            _iconGeneration.value += 1
            EventLog.log(Tag.APPS, "restyling icons: $reason")
            prewarmIcons(_apps.value)
        }
    }

    private fun prewarmIcons(entries: List<AppEntry>) {
        prewarm?.cancel()
        prewarm = scope.launch(Dispatchers.IO) {
            val started = System.currentTimeMillis()
            entries.forEach { icon(it) }
            _iconGeneration.value += 1
            EventLog.log(Tag.APPS, "icons ready: ${entries.size} in ${System.currentTimeMillis() - started} ms")
        }
    }

    private fun evictIcons(packages: List<String>) {
        val prefixes = packages.map { "$it/" }
        icons.snapshot().keys
            .filter { key -> prefixes.any { key.startsWith(it) } }
            .forEach { icons.remove(it) }
        _iconGeneration.value += 1
    }

    // ---- Actions ----

    /**
     * Opens an app from the home screen.
     *
     * Personal-profile apps are started with startActivity from the home activity itself (the
     * view's context), not through LauncherApps. On HyperOS that's what makes a tap on home fill
     * the second half of a pending split screen; through LauncherApps the split was dismissed
     * and the app opened full screen. Other profiles still need LauncherApps.
     *
     * @param freeArea the uncovered part of the screen when another window covers the launcher,
     *   or null. Only used for the outcome log line.
     * @param source the view the tap came from, for the caller and the zoom-from-icon animation.
     */
    fun launch(entry: AppEntry, sourceBounds: Rect?, from: String, freeArea: Rect?, source: LaunchSource?) {
        val caller: Context = source?.view?.context ?: context
        EventLog.log(
            Tag.LAUNCH,
            "launch ${entry.component.flattenToShortString()} (user ${serial(entry.user)}) from $from" +
                (freeArea?.let { " · free area ${it.toShortString()}" } ?: ""),
        )
        val options = LaunchOptions.scaleUp(source)
        val result = if (!entry.isWorkProfile) {
            val intent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(entry.component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            intent.sourceBounds = sourceBounds
            runCatching { caller.startActivity(intent, options) }
        } else {
            runCatching { launcherApps.startMainActivity(entry.component, entry.user, sourceBounds, options) }
        }
        result
            .onSuccess {
                pairs.recordLaunch(entry.packageName)
                usage.record(entry.key)
                LaunchOptions.checkOutcome(entry.packageName, freeArea)
            }
            .onFailure {
                EventLog.log(Tag.ERR, "launch failed for ${entry.key}: $it")
                com.pridgey.homeslice.ui.Undo.notice(
                    when {
                        entry.isWorkProfile && runCatching { userManager.isQuietModeEnabled(entry.user) }.getOrDefault(false) ->
                            "Work apps are paused. Turn them on to open ${entry.label}."
                        it is android.content.ActivityNotFoundException -> "${entry.label} can't be opened. It may be disabled or updating."
                        else -> "Couldn't open ${entry.label}"
                    },
                )
            }
    }

    fun openAppInfo(entry: AppEntry) {
        EventLog.log(Tag.LAUNCH, "app info for ${entry.packageName}")
        runCatching { launcherApps.startAppDetailsActivity(entry.component, entry.user, null, null) }
            .onFailure { EventLog.log(Tag.ERR, "app info failed for ${entry.key}: $it") }
    }

    fun uninstall(entry: AppEntry) {
        // The plain delete intent only targets the personal profile; send work apps to App info.
        if (entry.isWorkProfile) {
            openAppInfo(entry)
            return
        }
        EventLog.log(Tag.LAUNCH, "uninstall requested for ${entry.packageName}")
        val intent = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", entry.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
            .onFailure { EventLog.log(Tag.ERR, "uninstall failed for ${entry.key}: $it") }
    }

    /** App shortcuts ("New note"). Only works while this launcher is the default home app. */
    /** A shortcut's icon, as the app drew it. */
    fun shortcutIcon(shortcut: ShortcutInfo): android.graphics.Bitmap? = runCatching {
        val d = launcherApps.getShortcutIconDrawable(shortcut, context.resources.displayMetrics.densityDpi) ?: return@runCatching null
        val px = (24 * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
        android.graphics.Bitmap.createBitmap(px, px, android.graphics.Bitmap.Config.ARGB_8888).also { b ->
            val c = android.graphics.Canvas(b)
            d.setBounds(0, 0, px, px)
            d.draw(c)
        }
    }.getOrNull()

    fun shortcuts(entry: AppEntry): List<ShortcutInfo> {
        val allowed = runCatching { launcherApps.hasShortcutHostPermission() }.getOrDefault(false)
        if (!allowed) return emptyList()
        val query = LauncherApps.ShortcutQuery()
            .setPackage(entry.packageName)
            .setActivity(entry.component)
            .setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST,
            )
        return runCatching { launcherApps.getShortcuts(query, entry.user).orEmpty() }
            .onFailure { EventLog.log(Tag.ERR, "shortcut query failed for ${entry.packageName}: $it") }
            .getOrDefault(emptyList())
            .sortedBy { it.rank }
            .take(MAX_SHORTCUTS)
    }

    fun startShortcut(shortcut: ShortcutInfo) {
        EventLog.log(Tag.LAUNCH, "shortcut ${shortcut.`package`}/${shortcut.id}")
        runCatching { launcherApps.startShortcut(shortcut, null, null) }
            .onFailure {
                EventLog.log(Tag.ERR, "shortcut failed: $it")
                com.pridgey.homeslice.ui.Undo.notice("Couldn't open “${shortcut.shortLabel}”")
            }
    }

    private fun serial(user: UserHandle): Long = userManager.getSerialNumberForUser(user)

    companion object {
        const val ICON_SIZE_DP = 56
        const val MAX_ICON_SCALE = 1.25f
        /** About 300 icons at 56 dp on this screen. */
        private const val ICON_CACHE_KB = 48 * 1024
        private const val MAX_SHORTCUTS = 4
    }
}
