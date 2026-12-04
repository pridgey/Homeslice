package com.pridgey.homeslice.occlusion

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import com.pridgey.homeslice.LauncherApp
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.nav.GestureNav
import com.pridgey.homeslice.log.EventLog.Tag

/**
 * Watches the window list so the launcher knows which parts of the screen other apps
 * cover. It reads window bounds, types, layers and package names only.
 *
 * Every distinct window list is logged in full, along with what triggered it. Those
 * entries are the main record of how HyperOS arranges side, split and floating windows.
 */
class OcclusionService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private val pendingReasons = LinkedHashSet<String>()
    private val snapshotRunnable = Runnable { takeSnapshot() }
    /** Window id -> package name. Reading a window's root node is an IPC, so do it once per window. */
    private val packageById = HashMap<Int, String?>()

    private var gestures: GestureNav? = null
    /** Apps recently in front, newest first, for the "previous app" gesture. */
    private val recentApps = ArrayDeque<String>()
    private val launchable = HashMap<String, Boolean>()
    private var currentForeground: String? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        gestures = GestureNav(this, (application as LauncherApp).settings) { previousApp() }.also { it.start() }
        OcclusionState._serviceConnected.value = true
        EventLog.log(Tag.A11Y, "service connected")
        schedule("service connected")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val reason = when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> "windows changed [${describeChanges(event.windowChanges)}]"
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                event.packageName?.toString()?.let(::noteForeground)
                "window state changed (${event.packageName})"
            }
            else -> return
        }
        schedule(reason)
    }

    override fun onInterrupt() {
        EventLog.log(Tag.A11Y, "service interrupted")
    }

    override fun onUnbind(intent: Intent?): Boolean {
        EventLog.log(Tag.A11Y, "service unbound: window tracking is now off")
        markDisconnected()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        EventLog.log(Tag.A11Y, "service destroyed")
        markDisconnected()
        handler.removeCallbacks(snapshotRunnable)
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        gestures?.onConfigurationChanged()
    }

    /** Remembers which real app (one with a launcher icon) or home screen came to the front. */
    private fun noteForeground(pkg: String) {
        val home = pkg in homePackages()
        val isApp = launchable.getOrPut(pkg) { packageManager.getLaunchIntentForPackage(pkg) != null }
        if (!home && !isApp) return
        currentForeground = pkg
        if (home) return
        recentApps.remove(pkg)
        recentApps.addFirst(pkg)
        while (recentApps.size > 10) recentApps.removeLast()
    }

    /** The most recent app other than the one in front (from home, that's the last app used). */
    private fun previousApp(): String? = recentApps.firstOrNull { it != currentForeground }

    private var homes: Set<String>? = null
    private fun homePackages(): Set<String> = homes ?: run {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        (packageManager.queryIntentActivities(intent, 0).map { it.activityInfo.packageName }.toSet() + packageName).also { homes = it }
    }

    private fun markDisconnected() {
        gestures?.stop()
        gestures = null
        if (instance === this) instance = null
        OcclusionState._serviceConnected.value = false
        OcclusionState._windows.value = emptyList()
    }

    /** Events arrive in bursts; wait for a short quiet gap, then read the window list once. */
    private fun schedule(reason: String) {
        pendingReasons += reason
        handler.removeCallbacks(snapshotRunnable)
        handler.postDelayed(snapshotRunnable, DEBOUNCE_MS)
    }

    private fun takeSnapshot() {
        val reasons = pendingReasons.joinToString("; ")
        pendingReasons.clear()

        val windowList = try {
            windows
        } catch (e: Exception) {
            EventLog.log(Tag.ERR, "getWindows failed: $e")
            return
        }

        val seenIds = HashSet<Int>()
        val snapshots = windowList.map { w ->
            seenIds += w.id
            val bounds = Rect()
            w.getBoundsInScreen(bounds)
            val pkg = packageById.getOrPut(w.id) {
                runCatching { w.root?.packageName?.toString() }.getOrNull()
            }
            WindowSnapshot(
                id = w.id,
                type = w.type,
                layer = w.layer,
                bounds = bounds,
                title = w.title?.toString(),
                packageName = pkg,
                active = w.isActive,
                focused = w.isFocused,
                pictureInPicture = w.isInPictureInPictureMode,
                displayId = w.displayId,
            )
        }.sortedByDescending { it.layer }
        packageById.keys.retainAll(seenIds)

        OcclusionState._windows.value = snapshots

        val body = buildString {
            append("${snapshots.size} windows")
            snapshots.forEach { append("\n    ").append(it.describe()) }
        }
        if (EventLog.changed("a11y-windows", body)) {
            EventLog.log(Tag.WIN, "$body\n    cause: $reasons")
        }
    }

    private fun describeChanges(bits: Int): String {
        val names = listOf(
            AccessibilityEvent.WINDOWS_CHANGE_ADDED to "added",
            AccessibilityEvent.WINDOWS_CHANGE_REMOVED to "removed",
            AccessibilityEvent.WINDOWS_CHANGE_TITLE to "title",
            AccessibilityEvent.WINDOWS_CHANGE_BOUNDS to "bounds",
            AccessibilityEvent.WINDOWS_CHANGE_LAYER to "layer",
            AccessibilityEvent.WINDOWS_CHANGE_ACTIVE to "active",
            AccessibilityEvent.WINDOWS_CHANGE_FOCUSED to "focused",
            AccessibilityEvent.WINDOWS_CHANGE_ACCESSIBILITY_FOCUSED to "a11y-focused",
            AccessibilityEvent.WINDOWS_CHANGE_PARENT to "parent",
            AccessibilityEvent.WINDOWS_CHANGE_CHILDREN to "children",
            AccessibilityEvent.WINDOWS_CHANGE_PIP to "pip",
        )
        return names.filter { (bit, _) -> bits and bit != 0 }.joinToString(",") { it.second }
            .ifEmpty { "0x${Integer.toHexString(bits)}" }
    }

    companion object {
        private const val DEBOUNCE_MS = 60L

        /** The running service, for actions like starting split screen. Null when it's off. */
        @Volatile
        var instance: OcclusionService? = null
            private set
    }
}
