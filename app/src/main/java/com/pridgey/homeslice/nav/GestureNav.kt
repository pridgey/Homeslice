package com.pridgey.homeslice.nav

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.WindowManager
import com.pridgey.homeslice.apps.HyperWindowControls
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.log.EventLog.Tag
import com.pridgey.homeslice.occlusion.OcclusionService
import com.pridgey.homeslice.occlusion.OcclusionState
import com.pridgey.homeslice.occlusion.WindowSnapshot
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import com.pridgey.homeslice.settings.LauncherSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * The button bar, controlled through HyperOS's `force_fsg_nav_bar` setting. Writing it needs
 * WRITE_SECURE_SETTINGS, which only adb can grant:
 * `adb shell pm grant com.pridgey.homeslice android.permission.WRITE_SECURE_SETTINGS`
 */
object NavBar {
    const val KEY = "force_fsg_nav_bar"

    fun grantCommand(context: Context) =
        "adb shell pm grant ${context.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}"

    fun canWrite(context: Context) =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    fun buttonsHidden(context: Context) = Settings.Global.getInt(context.contentResolver, KEY, 0) == 1

    /**
     * Brings the buttons back if they're hidden but nothing is handling gestures: the
     * accessibility service is off, was switched off by the system, or never came back after an
     * update. Called by the launcher process, which runs even when the service doesn't.
     */
    fun restoreIfStranded(context: Context, serviceRunning: Boolean, why: String) {
        if (serviceRunning || !buttonsHidden(context) || !canWrite(context)) return
        setButtonsHidden(context, false, "safety: $why")
    }

    /** Whether Homeslice's accessibility service is switched on in system settings. */
    fun serviceEnabled(context: Context): Boolean {
        val own = ComponentName(context, OcclusionService::class.java)
        val list = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        return list.split(':').any { ComponentName.unflattenFromString(it) == own }
    }

    /** Switches Homeslice's accessibility service back on (needs the same adb grant). */
    fun enableService(context: Context, why: String): Boolean {
        if (!canWrite(context) || serviceEnabled(context)) return false
        val own = ComponentName(context, OcclusionService::class.java).flattenToString()
        val cr = context.contentResolver
        val ok = runCatching {
            val list = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val next = (list.split(':').filter { it.isNotBlank() } + own).joinToString(":")
            Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, next)
            Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        }
        EventLog.log(Tag.A11Y, "accessibility service re-enabled ($why): ${if (ok.isSuccess) "ok" else ok.exceptionOrNull()}")
        return ok.isSuccess
    }

    fun setButtonsHidden(context: Context, hidden: Boolean, why: String): Boolean {
        if (!canWrite(context)) return false
        val ok = runCatching { Settings.Global.putInt(context.contentResolver, KEY, if (hidden) 1 else 0) }
        EventLog.log(Tag.NAV, "button bar ${if (hidden) "hidden" else "shown"} ($why): ${if (ok.isSuccess) "ok" else ok.exceptionOrNull()}")
        return ok.getOrDefault(false)
    }
}

/**
 * Gesture navigation for when HyperOS refuses to give a third-party launcher its own: thin
 * touch zones along the bottom and side edges, drawn by the accessibility service.
 *
 * Bottom: swipe up = Home, swipe up and pause = Recents, swipe sideways = previous app.
 * Sides: swipe in = Back. A plain tap in a zone is passed through to whatever is underneath.
 */
class GestureNav(
    private val service: AccessibilityService,
    private val settings: LauncherSettings,
    /** Recently used apps (not home screens), newest first. */
    private val recentApps: () -> List<String>,
    /** The app or home screen in front right now. */
    private val currentApp: () -> String?,
    /** Packages that are home screens (launchers), including Homeslice. */
    private val homePackages: () -> Set<String>,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val wm = service.getSystemService(WindowManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val zones = ArrayList<Zone>()
    private val density get() = service.resources.displayMetrics.density

    private val navObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            val hidden = NavBar.buttonsHidden(service)
            EventLog.log(Tag.NAV, "system set $NAV_KEY=${if (hidden) 1 else 0}")
            // HyperOS turns the buttons back on when the home app changes; turn them off again.
            if (!hidden && settings.gestureNav.value && settings.hideNavButtons.value) {
                handler.postDelayed({ NavBar.setButtonsHidden(service, true, "system turned them back on") }, 400)
            }
        }
    }

    fun start() {
        service.contentResolver.registerContentObserver(Settings.Global.getUriFor(NavBar.KEY), false, navObserver)
        scope.launch {
            combine(
                listOf<Flow<Any?>>(
                    settings.gestureNav.state, settings.hideNavButtons.state, settings.gestureBottomDp.state,
                    settings.gestureSideDp.state, settings.gestureHandle.state, settings.gestureBackEdges.state,
                ),
            ) { it.toList() }.collect { refresh() }
        }
    }

    fun stop() {
        handler.removeCallbacks(verifyCheck)
        runCatching { service.contentResolver.unregisterContentObserver(navObserver) }
        scope.cancel()
        removeZones()
        // Never leave the phone without any way to navigate.
        if (NavBar.buttonsHidden(service)) NavBar.setButtonsHidden(service, false, "gesture service stopped")
    }

    /** Rebuilds the zones for the current settings and screen size. */
    fun refresh() {
        removeZones()
        val on = settings.gestureNav.value
        if (on && settings.hideNavButtons.value && !NavBar.buttonsHidden(service)) {
            if (NavBar.setButtonsHidden(service, true, "gestures on") && !settings.gestureVerified.value) {
                // First time: if no gesture works within the grace period, give the buttons back.
                handler.removeCallbacks(verifyCheck)
                handler.postDelayed(verifyCheck, VERIFY_MS)
            }
        } else if ((!on || !settings.hideNavButtons.value) && NavBar.buttonsHidden(service) && NavBar.canWrite(service)) {
            NavBar.setButtonsHidden(service, false, if (!on) "gestures off" else "hide buttons off")
        }
        if (!on) return
        val screen = wm.currentWindowMetrics.bounds
        val bottomPx = (settings.gestureBottomDp.value * density).toInt()
        val sidePx = (settings.gestureSideDp.value * density).toInt()
        add(Zone(Edge.BOTTOM), screen.width(), bottomPx, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        if (settings.gestureBackEdges.value != "NONE") {
            // Leave the top fifth (notification shade) and the bottom zone alone.
            val h = (screen.height() * 0.72f).toInt()
            val y = (screen.height() * 0.06f).toInt()
            if (settings.gestureBackEdges.value != "RIGHT") add(Zone(Edge.LEFT), sidePx, h, Gravity.START or Gravity.CENTER_VERTICAL, y)
            if (settings.gestureBackEdges.value != "LEFT") add(Zone(Edge.RIGHT), sidePx, h, Gravity.END or Gravity.CENTER_VERTICAL, y)
        }
        EventLog.logIfChanged(
            "nav-zones", Tag.NAV,
            "gesture zones: bottom ${settings.gestureBottomDp.value}dp, sides ${settings.gestureSideDp.value}dp " +
                "(${settings.gestureBackEdges.value}) on ${screen.width()}x${screen.height()}",
        )
    }

    private fun add(zone: Zone, w: Int, h: Int, gravity: Int, y: Int = 0) {
        val params = WindowManager.LayoutParams(
            w, h,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            this.gravity = gravity
            this.y = y
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
            title = "Homeslice gestures ${zone.edge}"
        }
        runCatching { wm.addView(zone, params) }
            .onSuccess { zones += zone }
            .onFailure { EventLog.log(Tag.ERR, "gesture zone ${zone.edge} failed: $it") }
    }

    private fun removeZones() {
        zones.forEach { runCatching { wm.removeView(it) } }
        zones.clear()
    }

    fun onConfigurationChanged() {
        if (zones.isNotEmpty() || settings.gestureNav.value) handler.post { refresh() }
    }

    private val verifyCheck = Runnable {
        if (!settings.gestureVerified.value && NavBar.buttonsHidden(service)) {
            EventLog.log(Tag.NAV, "no gesture worked within ${VERIFY_MS / 1000}s of hiding the buttons; showing them again")
            settings.hideNavButtons.set(false)
            NavBar.setButtonsHidden(service, false, "safety: gestures not confirmed")
        }
    }

    private fun confirmGestures() {
        if (settings.gestureVerified.value) return
        settings.gestureVerified.set(true)
        handler.removeCallbacks(verifyCheck)
        EventLog.log(Tag.NAV, "gestures confirmed working")
    }

    private fun action(name: String, global: Int) {
        val ok = service.performGlobalAction(global)
        if (ok && (global == AccessibilityService.GLOBAL_ACTION_HOME || global == AccessibilityService.GLOBAL_ACTION_BACK)) {
            confirmGestures()
        }
        EventLog.log(Tag.NAV, "gesture: $name${if (ok) "" else " (refused)"}")
    }

    /**
     * Swipe up on one side of a split screen: send just that side home. HyperOS has no direct
     * way to do this, so: leave split screen, make sure the other app is the one in front, and
     * start split screen again with it. That leaves home (Homeslice) in the free half, the same
     * state as when you put an app on the side by hand. Returns false to fall back to plain Home.
     */
    private fun trySideHome(x: Float): Boolean {
        if (!settings.splitSideHome.value || splitBusy) return false
        val windows = OcclusionState.windows.value
        val divider = windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER } ?: return false
        // Only side-by-side splits; with a top/bottom split the bottom edge belongs to one app anyway.
        if (divider.bounds.width() >= divider.bounds.height()) return false
        val splitX = divider.bounds.centerX()
        val homes = homePackages()
        val apps = windows.filter {
            it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.packageName != null &&
                it.bounds.width() > 200 && it.displayId == divider.displayId
        }
        val left = apps.filter { it.bounds.centerX() < splitX }.maxByOrNull { it.bounds.width() * it.bounds.height() }
        val right = apps.filter { it.bounds.centerX() > splitX }.maxByOrNull { it.bounds.width() * it.bounds.height() }
        val swipedLeft = x < splitX
        val gone = if (swipedLeft) left else right
        val keep = if (swipedLeft) right else left
        val keepPkg = keep?.packageName
        if (gone == null || keepPkg == null || gone.packageName in homes || keepPkg in homes) {
            EventLog.log(Tag.NAV, "side home: not a two-app split (left=${left?.packageName} right=${right?.packageName}); plain home")
            return false
        }
        EventLog.log(Tag.NAV, "side home: sending ${gone.packageName} (${if (swipedLeft) "left" else "right"}) home, keeping $keepPkg")
        splitBusy = true
        scope.launch {
            try {
                sideHome(keepPkg, gone.packageName.orEmpty(), keepWasLeft = !swipedLeft)
            } finally {
                splitBusy = false
            }
        }
        return true
    }

    private var splitBusy = false

    private suspend fun sideHome(keepPkg: String, gonePkg: String, keepWasLeft: Boolean) {
        fun hasDivider(list: List<WindowSnapshot>) = list.any { it.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER }
        suspend fun waitFor(ms: Long, test: (List<WindowSnapshot>) -> Boolean) =
            withTimeoutOrNull(ms) { OcclusionState.windows.first(test) }

        fun goneShown(list: List<WindowSnapshot>) =
            list.any { it.packageName == gonePkg && it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.bounds.width() > 200 }

        // 1. Leave split screen: the accessibility request if HyperOS allows it, else close that
        //    side from its window handle.
        val exited = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
        var ended = exited && waitFor(1_500) { !hasDivider(it) } != null
        if (!ended) {
            EventLog.log(Tag.NAV, "side home: split request ${if (exited) "ignored" else "refused"}; closing $gonePkg from its window handle")
            if (HyperWindowControls.closeSide(service, gonePkg)) {
                val after = waitFor(2_000) { !hasDivider(it) || !goneShown(it) }
                if (after != null && hasDivider(after) && !goneShown(after)) {
                    // HyperOS already left the kept app on its side with home in the other half.
                    EventLog.log(Tag.NAV, "side home: done (closing the side left home in its place)")
                    confirmGestures()
                    return
                }
                ended = after != null
            }
        }
        if (!ended) {
            EventLog.log(Tag.NAV, "side home: couldn't leave split screen; going home instead")
            action("home (side home fallback)", AccessibilityService.GLOBAL_ACTION_HOME)
            return
        }
        // 2. Make sure the app we keep is the one in front.
        delay(250)
        if (currentApp() != keepPkg) {
            val intent = service.packageManager.getLaunchIntentForPackage(keepPkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val sent = intent != null && runCatching {
                service.startActivity(intent, ActivityOptions.makeCustomAnimation(service, 0, 0).toBundle())
            }.isSuccess
            EventLog.log(Tag.NAV, "side home: bringing $keepPkg to front${if (sent) "" else " (failed)"}")
            waitFor(1_500) { list -> list.any { it.packageName == keepPkg && it.type == AccessibilityWindowInfo.TYPE_APPLICATION } }
            delay(300)
        }
        // 3. Split again with it; HyperOS puts home in the other half.
        val again = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
        var result = if (again) waitFor(2_000) { hasDivider(it) } else null
        if (result == null && HyperWindowControls.enterSplit(service, keepPkg)) result = waitFor(3_000) { hasDivider(it) }
        var kept = OcclusionState.windows.value.firstOrNull { it.packageName == keepPkg && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
        // HyperOS puts a newly split app on the left; put it back where it was.
        val divider = result?.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER }
        if (kept != null && divider != null && (kept.bounds.centerX() < divider.bounds.centerX()) != keepWasLeft) {
            delay(400)
            if (HyperWindowControls.swapSides(service)) {
                delay(900)
                kept = OcclusionState.windows.value.firstOrNull { it.packageName == keepPkg && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            }
        }
        EventLog.log(
            Tag.NAV,
            "side home: ${if (result != null) "done" else "split didn't restart (request ${if (again) "accepted" else "refused"})"}; " +
                "$keepPkg at ${kept?.bounds?.toShortString() ?: "gone"}",
        )
        if (result != null) confirmGestures()
    }

    // Quick switch works like stock Android: swipe right to step back through recent apps, swipe
    // left to step forward again. The order is frozen while you're switching, so repeated swipes
    // walk the list instead of bouncing between two apps; it unfreezes after a pause.
    private var session: List<String> = emptyList()
    private var cursor = -1
    private var lastSwitch = 0L

    /** [older] = swipe right (back in time); otherwise swipe left (forward). */
    private fun switchApp(older: Boolean) {
        val now = SystemClock.uptimeMillis()
        if (now - lastSwitch > SESSION_MS || session.isEmpty()) {
            session = recentApps()
            cursor = session.indexOf(currentApp()) // -1 when on a home screen
        }
        // With nowhere to go forward yet, either direction means "previous app".
        val step = if (older || cursor <= 0) 1 else -1
        val next = cursor + step
        val pkg = session.getOrNull(next)
        if (pkg == null) {
            EventLog.log(Tag.NAV, "gesture: switch app (no ${if (step > 0) "older" else "newer"} app; known=${session.size})")
            return
        }
        cursor = next
        lastSwitch = now
        val intent = service.packageManager.getLaunchIntentForPackage(pkg)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val options = if (step > 0) {
            ActivityOptions.makeCustomAnimation(service, android.R.anim.slide_in_left, android.R.anim.slide_out_right)
        } else {
            ActivityOptions.makeCustomAnimation(service, android.R.anim.fade_in, android.R.anim.fade_out)
        }
        val sent = intent != null && runCatching { service.startActivity(intent, options.toBundle()) }.isSuccess
        EventLog.log(Tag.NAV, "gesture: switch to $pkg (${next + 1}/${session.size})${if (sent) "" else " (failed)"}")
        if (!sent) return
        // HyperOS can silently ignore the request; check that the app really came to the front.
        handler.postDelayed({
            val front = currentApp()
            if (front == pkg) {
                if (settings.quickSwitchBlocked.value) settings.quickSwitchBlocked.set(false)
            } else {
                EventLog.log(
                    Tag.NAV,
                    "switch to $pkg didn't happen (front is $front): HyperOS may be blocking " +
                        "'Open new windows while running in the background' for Homeslice",
                )
                settings.quickSwitchBlocked.set(true)
            }
        }, 1_000)
    }

    private enum class Edge { BOTTOM, LEFT, RIGHT }

    @SuppressLint("ViewConstructor")
    private inner class Zone(val edge: Edge) : View(service) {
        private val slop = 8 * density
        private val upDistance = 56 * density
        private val sideDistance = 44 * density
        private val sideFlick = 28 * density
        private val backDistance = 36 * density
        private val restSlop = 12 * density
        private var downX = 0f
        private var downY = 0f
        private var downTime = 0L
        private var mode = Mode.NONE
        private var holdArmed = false
        /** Where the finger last "settled"; small jitter around it doesn't count as moving. */
        private var anchorX = 0f
        private var anchorY = 0f
        private var backArmed = false
        private var tracker: VelocityTracker? = null
        private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt() }
        private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        /** How far along the gesture is (0..1), and where, for on-screen feedback. */
        private var progress = 0f
        private var touchY = 0f
        private val hold = Runnable {
            if (mode == Mode.UP) {
                holdArmed = true
                tick()
            }
        }

        private fun tick() {
            if (settings.gestureHaptics.value) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }

        override fun onDraw(canvas: Canvas) {
            if (edge == Edge.BOTTOM) {
                if (!settings.gestureHandle.value && progress == 0f) return
                // The handle rises and widens a little as you swipe up.
                val w = (108 + 36 * progress) * density
                val h = 4 * density
                val lift = 6 * density * progress
                val r = RectF((width - w) / 2, height - h - 8 * density - lift, (width + w) / 2, height - 8 * density - lift)
                pillPaint.alpha = (0x99 + (0x66 * progress)).toInt().coerceAtMost(0xFF)
                canvas.drawRoundRect(r, h, h, pillPaint)
                return
            }
            if (progress <= 0f) return
            // A soft bar at the edge that brightens as a Back swipe gets going, full once armed.
            val barW = 4 * density
            val barH = (56 + 40 * progress) * density
            val x = if (edge == Edge.LEFT) 2 * density else width - 2 * density - barW
            val y = (touchY - barH / 2).coerceIn(0f, (height - barH).coerceAtLeast(0f))
            glowPaint.color = android.graphics.Color.argb((60 + 195 * progress).toInt(), 255, 255, 255)
            canvas.drawRoundRect(RectF(x, y, x + barW, y + barH), barW, barW, glowPaint)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    downTime = SystemClock.uptimeMillis()
                    mode = Mode.NONE
                    holdArmed = false
                    backArmed = false
                    tracker?.recycle()
                    tracker = VelocityTracker.obtain().also { it.addMovement(e) }
                }
                MotionEvent.ACTION_MOVE -> {
                    tracker?.addMovement(e)
                    val dx = e.rawX - downX
                    val up = downY - e.rawY
                    touchY = e.y
                    if (edge == Edge.BOTTOM) {
                        progress = (up / upDistance).coerceIn(0f, 1f)
                        invalidate()
                    }
                    when (edge) {
                        Edge.BOTTOM -> bottomMove(dx, up, e.rawX, e.rawY)
                        Edge.LEFT -> sideMove(dx, up)
                        Edge.RIGHT -> sideMove(-dx, up)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    tracker?.addMovement(e)
                    tracker?.computeCurrentVelocity(1000)
                    val vy = -(tracker?.yVelocity ?: 0f) / density
                    val vx = (tracker?.xVelocity ?: 0f) / density
                    handler.removeCallbacks(hold)
                    val dx = e.rawX - downX
                    val up = downY - e.rawY
                    val moved = abs(dx) > slop || abs(up) > slop
                    when {
                        !moved && SystemClock.uptimeMillis() - downTime < 400 -> passTap(e.rawX, e.rawY)
                        edge == Edge.BOTTOM && holdArmed -> action("recents", AccessibilityService.GLOBAL_ACTION_RECENTS)
                        // Swiped up and slowed to a stop before letting go also means Recents.
                        edge == Edge.BOTTOM && mode == Mode.UP && abs(vy) < SLOW_RELEASE_DP ->
                            action("recents (slow release)", AccessibilityService.GLOBAL_ACTION_RECENTS)
                        edge == Edge.BOTTOM && mode == Mode.UP ->
                            if (!trySideHome(downX)) action("home", AccessibilityService.GLOBAL_ACTION_HOME)
                        // A quick flick counts even if it's short.
                        edge == Edge.BOTTOM && mode == Mode.NONE && up > slop * 2 && vy > 900 ->
                            if (!trySideHome(downX)) action("home (flick)", AccessibilityService.GLOBAL_ACTION_HOME)
                        edge == Edge.BOTTOM && mode == Mode.SIDEWAYS && settings.gestureQuickSwitch.value -> switchApp(older = dx > 0)
                        // A short, quick sideways flick counts too.
                        edge == Edge.BOTTOM && mode == Mode.NONE && settings.gestureQuickSwitch.value &&
                            abs(dx) > sideFlick && abs(dx) > abs(up) && abs(vx) > 400 -> switchApp(older = dx > 0)
                        edge != Edge.BOTTOM && backArmed -> action("back", AccessibilityService.GLOBAL_ACTION_BACK)
                    }
                    reset()
                }
                MotionEvent.ACTION_CANCEL -> reset()
            }
            return true
        }

        private fun bottomMove(dx: Float, up: Float, x: Float, y: Float) {
            when (mode) {
                Mode.NONE -> when {
                    abs(dx) > sideDistance && abs(dx) > up * 1.2f -> {
                        mode = Mode.SIDEWAYS
                        tick()
                    }
                    up > upDistance && up > abs(dx) -> {
                        mode = Mode.UP
                        tick()
                        anchorX = x
                        anchorY = y
                        handler.postDelayed(hold, HOLD_MS)
                    }
                }
                // Restart the pause timer only on real movement; a resting finger still jitters a little.
                Mode.UP -> if (!holdArmed && abs(x - anchorX) + abs(y - anchorY) > restSlop) {
                    anchorX = x
                    anchorY = y
                    handler.removeCallbacks(hold)
                    handler.postDelayed(hold, HOLD_MS)
                }
                Mode.SIDEWAYS -> Unit
            }
        }

        private fun sideMove(inward: Float, up: Float) {
            progress = (inward / backDistance).coerceIn(0f, 1f)
            invalidate()
            if (!backArmed && inward > backDistance && inward > abs(up)) {
                backArmed = true
                tick()
            } else if (backArmed && inward < backDistance / 2) {
                backArmed = false // pulled back: cancel
            }
        }

        private fun reset() {
            progress = 0f
            invalidate()
            handler.removeCallbacks(hold)
            tracker?.recycle()
            tracker = null
            mode = Mode.NONE
            holdArmed = false
            backArmed = false
        }

        /** Lets a tap reach what's under the zone: stop taking touches, replay the tap, take them again. */
        private fun passTap(x: Float, y: Float) {
            val params = layoutParams as? WindowManager.LayoutParams ?: return
            fun touchable(on: Boolean) {
                params.flags = if (on) params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                else params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                runCatching { wm.updateViewLayout(this, params) }
            }
            touchable(false)
            val restore = Runnable { if (isAttachedToWindow) touchable(true) }
            handler.postDelayed(restore, 600) // in case the replay never reports back
            handler.postDelayed({
                val stroke = GestureDescription.StrokeDescription(Path().apply { moveTo(x, y) }, 0, 40)
                val sent = service.dispatchGesture(
                    GestureDescription.Builder().addStroke(stroke).build(),
                    object : AccessibilityService.GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            handler.removeCallbacks(restore)
                            handler.postDelayed(restore, 50)
                        }
                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            handler.removeCallbacks(restore)
                            handler.post(restore)
                        }
                    },
                    handler,
                )
                if (!sent) EventLog.log(Tag.NAV, "tap pass-through refused (re-enable the accessibility service?)")
            }, 32)
        }
    }

    private enum class Mode { NONE, UP, SIDEWAYS }

    private companion object {
        const val HOLD_MS = 180L
        /** How long after a switch further swipes keep walking the same list. */
        const val SESSION_MS = 3_000L
        /** Release speed (dp/s) below which an upward swipe counts as "stopped". */
        const val SLOW_RELEASE_DP = 250f
        const val VERIFY_MS = 30_000L
        const val NAV_KEY = NavBar.KEY
    }
}
