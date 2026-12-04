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
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.settings.LauncherSettings
import com.pridgey.homeslice.log.EventLog.Tag
import kotlinx.coroutines.CoroutineScope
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
class AppRepository(private val context: Context, private val settings: LauncherSettings) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val loadMutex = Mutex()

    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val apps: StateFlow<List<AppEntry>> = _apps

    @Volatile
    private var infos: Map<String, LauncherActivityInfo> = emptyMap()

    private val iconSizePx = (ICON_SIZE_DP * context.resources.displayMetrics.density).roundToInt()
    private val iconDensity = context.resources.displayMetrics.densityDpi
    private val icons = LruCache<String, ImageBitmap>(500)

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

    fun start() {
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        refresh("start")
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
                    label = info.label.toString(),
                    component = info.componentName,
                    user = user,
                    isWorkProfile = user != primary,
                )
            }
        }
        entries.sortWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
        infos = newInfos
        _apps.value = entries
        EventLog.log(Tag.APPS, "app list loaded ($reason): ${entries.size} activities across ${profiles.size} profile(s)")
    }

    // ---- Icons ----

    fun cachedIcon(key: String): ImageBitmap? = icons.get(key)

    suspend fun icon(entry: AppEntry): ImageBitmap? {
        icons.get(entry.key)?.let { return it }
        val info = infos[entry.key] ?: return null
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                // Badged: work-profile apps get the briefcase.
                info.getBadgedIcon(iconDensity).toBitmap(iconSizePx, iconSizePx).asImageBitmap()
            }.onFailure { EventLog.log(Tag.ERR, "icon load failed for ${entry.key}: $it") }
                .getOrNull()
        }
        bitmap?.let { icons.put(entry.key, it) }
        return bitmap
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
     * @param freeArea the uncovered part of the screen (screen pixels) when another window
     *   covers the launcher, or null when nothing does. Only then does the launch strategy apply.
     * @param source the view the tap came from (and the icon's bounds in its window). Launches
     *   that call startActivity use the home activity behind this view as the caller, the way a
     *   typical launcher does, rather than the application context.
     */
    fun launch(entry: AppEntry, sourceBounds: Rect?, from: String, freeArea: Rect?, source: LaunchSource?) {
        val strategy = if (freeArea == null) LaunchStrategy.NORMAL else settings.launchStrategy.value
        val caller: Context = source?.view?.context ?: context
        EventLog.log(
            Tag.LAUNCH,
            "launch ${entry.component.flattenToShortString()} (user ${serial(entry.user)}) from $from" +
                " · strategy ${strategy.name}" +
                (freeArea?.let { " · free area ${it.toShortString()}" } ?: " · nothing covering") +
                (sourceBounds?.let { " · icon at ${it.toShortString()}" } ?: "") +
                " · caller ${caller.javaClass.simpleName}",
        )
        val usesStartActivity = strategy in setOf(LaunchStrategy.ADJACENT, LaunchStrategy.DIRECT, LaunchStrategy.DIRECT_ANIMATED)
        val result = if (usesStartActivity && !entry.isWorkProfile) {
            // The same intent LauncherApps would build, sent from the home activity itself.
            var flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            if (strategy == LaunchStrategy.ADJACENT) flags = flags or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT
            val intent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(entry.component)
                .addFlags(flags)
            intent.sourceBounds = sourceBounds
            val options = if (strategy == LaunchStrategy.DIRECT_ANIMATED) LaunchOptions.scaleUp(source) else null
            runCatching { caller.startActivity(intent, options) }
        } else {
            if (usesStartActivity) {
                EventLog.log(Tag.LAUNCH, "${strategy.name} can't start work-profile apps; using LauncherApps")
            }
            val options = freeArea?.let { LaunchOptions.build(strategy, it) }
            runCatching { launcherApps.startMainActivity(entry.component, entry.user, sourceBounds, options) }
        }
        result
            .onSuccess { LaunchOptions.checkOutcome(entry.packageName, strategy, freeArea) }
            .onFailure { EventLog.log(Tag.ERR, "launch failed for ${entry.key} [${strategy.name}]: $it") }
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
            .onFailure { EventLog.log(Tag.ERR, "shortcut failed: $it") }
    }

    private fun serial(user: UserHandle): Long = userManager.getSerialNumberForUser(user)

    companion object {
        const val ICON_SIZE_DP = 52
        private const val MAX_SHORTCUTS = 4
    }
}
