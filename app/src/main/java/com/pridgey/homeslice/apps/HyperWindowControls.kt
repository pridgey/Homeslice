package com.pridgey.homeslice.apps

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.log.EventLog.Tag
import com.pridgey.homeslice.occlusion.OcclusionState
import com.pridgey.homeslice.occlusion.WindowSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Drives HyperOS's own window controls, because HyperOS refuses the accessibility "toggle split
 * screen" action when a third-party launcher is home.
 *
 * Every app window has a small handle at the top (a SystemUI window about 60x12 px, centred over
 * the app). Tapping it opens a menu with split screen, floating window and close. We tap the
 * handle, find the menu item by its label, and click it, just as you would by hand.
 *
 * Every attempt dumps the menu's contents to the log, so if HyperOS labels things differently
 * we can see exactly what was there.
 */
object HyperWindowControls {
    private const val SYSTEMUI = "com.android.systemui"
    private val SPLIT = listOf("split", "分屏", "side by side")
    private val CLOSE = listOf("close", "exit", "关闭", "退出")

    /** Puts [pkg] into split screen with the other half free (home shows there). */
    suspend fun enterSplit(service: AccessibilityService, pkg: String) = useMenu(service, pkg, SPLIT, "split screen")

    /** Closes [pkg]'s side of a split. */
    suspend fun closeSide(service: AccessibilityService, pkg: String) = useMenu(service, pkg, CLOSE, "close")

    private suspend fun useMenu(service: AccessibilityService, pkg: String, labels: List<String>, what: String): Boolean {
        // Right after an app opens it's still animating and its handle may not exist yet; wait
        // until the window has stopped moving and the handle is there.
        var windows = OcclusionState.windows.value
        var app: WindowSnapshot? = null
        var handle: WindowSnapshot? = null
        var lastBounds: Rect? = null
        val deadline = System.currentTimeMillis() + 2_500
        while (System.currentTimeMillis() < deadline) {
            windows = OcclusionState.windows.value
            app = appWindow(windows, pkg)
            handle = app?.let { a -> windows.firstOrNull { isHandle(it, a.bounds) } }
            if (app != null && handle != null && app.bounds == lastBounds) break
            lastBounds = app?.bounds
            delay(150)
        }
        if (app == null) {
            EventLog.log(Tag.LAUNCH, "window controls: $pkg has no window on screen")
            return false
        }
        if (handle == null) {
            EventLog.log(Tag.LAUNCH, "window controls: no HyperOS handle above $pkg ${app.bounds.toShortString()}")
            return false
        }
        val before = windows.map { it.id }.toSet()
        EventLog.log(Tag.LAUNCH, "window controls: tapping handle ${handle.bounds.toShortString()} for $what on $pkg")
        if (!tap(service, handle.bounds.exactCenterX(), handle.bounds.exactCenterY())) {
            EventLog.log(Tag.LAUNCH, "window controls: tap was refused")
            return false
        }
        val menuSnapshot = withTimeoutOrNull(1_500) {
            OcclusionState.windows.first { list -> list.any { isMenu(it, before, handle) } }
        }?.firstOrNull { isMenu(it, before, handle) }
        if (menuSnapshot == null) {
            EventLog.log(Tag.LAUNCH, "window controls: no menu appeared")
            return false
        }
        delay(300) // let the menu finish expanding
        val root = service.windows.firstOrNull { it.id == menuSnapshot.id }?.root
        if (root == null) {
            EventLog.log(Tag.LAUNCH, "window controls: menu window #${menuSnapshot.id} has no readable content")
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            return false
        }
        val nodes = ArrayList<AccessibilityNodeInfo>()
        collect(root, nodes)
        EventLog.log(Tag.LAUNCH, "window controls: menu #${menuSnapshot.id} ${menuSnapshot.bounds.toShortString()}:\n" + nodes.joinToString("\n") { describe(it) })
        val target = nodes.firstOrNull { node -> labels.any { label -> label(node).contains(label) } }
        if (target == null) {
            EventLog.log(Tag.LAUNCH, "window controls: no '$what' item in the menu; closing it")
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            return false
        }
        val clickable = generateSequence(target) { it.parent }.firstOrNull { it.isClickable }
        val clicked = clickable?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true || run {
            val r = Rect().also { target.getBoundsInScreen(it) }
            tap(service, r.exactCenterX(), r.exactCenterY())
        }
        EventLog.log(Tag.LAUNCH, "window controls: pressed '${label(target)}' (${if (clicked) "ok" else "failed"})")
        return clicked
    }

    private fun appWindow(list: List<WindowSnapshot>, pkg: String) = list
        .filter { it.packageName == pkg && it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.bounds.width() > 200 }
        .maxByOrNull { it.bounds.width() * it.bounds.height() }

    /** Swaps the two sides of a split by double-tapping the divider, as you would by hand. */
    suspend fun swapSides(service: AccessibilityService): Boolean {
        val divider = OcclusionState.windows.value.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER }
            ?: return false.also { EventLog.log(Tag.LAUNCH, "window controls: no divider to swap") }
        val x = divider.bounds.exactCenterX()
        val y = divider.bounds.exactCenterY()
        val ok = tap(service, x, y) && run { delay(90); tap(service, x, y) }
        EventLog.log(Tag.LAUNCH, "window controls: double-tapped divider ${divider.bounds.toShortString()} to swap (${if (ok) "sent" else "refused"})")
        return ok
    }

    /** The small SystemUI handle centred near the top of an app window. */
    private fun isHandle(w: WindowSnapshot, app: Rect) =
        w.packageName == SYSTEMUI && w.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
            w.bounds.width() in 20..240 && w.bounds.height() in 4..80 &&
            w.bounds.centerX() in app.left..app.right && w.bounds.top in (app.top - 40)..(app.top + 260)

    /** A new SystemUI window bigger than the handle: the menu it opened. */
    private fun isMenu(w: WindowSnapshot, before: Set<Int>, handle: WindowSnapshot) =
        w.packageName == SYSTEMUI && w.id !in before && w.type != AccessibilityWindowInfo.TYPE_SYSTEM &&
            w.bounds.width() * w.bounds.height() > handle.bounds.width() * handle.bounds.height() * 3

    private fun collect(node: AccessibilityNodeInfo, out: MutableList<AccessibilityNodeInfo>) {
        out += node
        for (i in 0 until node.childCount) node.getChild(i)?.let { collect(it, out) }
    }

    private fun label(n: AccessibilityNodeInfo) =
        listOfNotNull(n.text, n.contentDescription, n.viewIdResourceName, n.tooltipText).joinToString(" ").lowercase()

    private fun describe(n: AccessibilityNodeInfo): String {
        val r = Rect().also { n.getBoundsInScreen(it) }
        return "  ${n.className?.toString()?.substringAfterLast('.')} ${r.toShortString()}" +
            (n.text?.let { " text='$it'" } ?: "") +
            (n.contentDescription?.let { " desc='$it'" } ?: "") +
            (n.viewIdResourceName?.let { " id=$it" } ?: "") +
            (if (n.isClickable) " clickable" else "")
    }

    private suspend fun tap(service: AccessibilityService, x: Float, y: Float): Boolean =
        suspendCancellableCoroutine { cont ->
            val stroke = GestureDescription.StrokeDescription(Path().apply { moveTo(x, y) }, 0, 50)
            val sent = service.dispatchGesture(
                GestureDescription.Builder().addStroke(stroke).build(),
                object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) { if (cont.isActive) cont.resume(true) }
                    override fun onCancelled(gestureDescription: GestureDescription?) { if (cont.isActive) cont.resume(false) }
                },
                null,
            )
            if (!sent && cont.isActive) cont.resume(false)
        }
}
