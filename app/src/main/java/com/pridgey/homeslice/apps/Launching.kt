package com.pridgey.homeslice.apps

import android.app.ActivityOptions
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.accessibility.AccessibilityWindowInfo
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.log.EventLog.Tag
import com.pridgey.homeslice.occlusion.OcclusionState

/** Where a tap came from: the view it landed in, and the icon's bounds in that view's window. */
data class LaunchSource(val view: View, val iconInWindow: Rect?)

internal object LaunchOptions {

    private const val OUTCOME_DELAY_MS = 1500L

    /** The standard "zoom out of the icon" launch animation, when the icon's position is known. */
    fun scaleUp(source: LaunchSource?): Bundle? {
        val icon = source?.iconInWindow ?: return null
        val origin = IntArray(2).also(source.view::getLocationInWindow)
        return ActivityOptions.makeScaleUpAnimation(
            source.view, icon.left - origin[0], icon.top - origin[1], icon.width(), icon.height(),
        ).toBundle()
    }

    /**
     * A moment after launching, log where the app's window actually landed next to the free
     * area (when another window covered the launcher). Catches regressions in the split-screen
     * behaviour if HyperOS changes how it treats launches from home.
     */
    fun checkOutcome(packageName: String, freeArea: Rect?) {
        Handler(Looper.getMainLooper()).postDelayed({
            if (!OcclusionState.serviceConnected.value) return@postDelayed
            val window = OcclusionState.windows.value.firstOrNull {
                it.packageName == packageName && it.type == AccessibilityWindowInfo.TYPE_APPLICATION
            }
            val verdict = when {
                window == null -> "no window found"
                freeArea == null -> "opened at ${window.bounds.toShortString()}"
                Rect(window.bounds).let { it.intersect(freeArea) && it.width() * it.height() >= freeArea.width() * freeArea.height() * 0.8 } ->
                    "filled the free area"
                else -> "did NOT fill the free area"
            }
            EventLog.log(
                Tag.LAUNCH,
                "outcome for $packageName: $verdict" +
                    (window?.let { " · window #${it.id} ${it.bounds.toShortString()}" } ?: "") +
                    (freeArea?.let { " · free area ${it.toShortString()}" } ?: ""),
            )
        }, OUTCOME_DELAY_MS)
    }
}
