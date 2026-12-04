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
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.lang.reflect.Method

/**
 * How to open an app when another window already covers part of the screen.
 * There is no public API for "open in this rectangle", so these are experiments:
 * switch between them in the debug panel and the log records what HyperOS did with each.
 * When nothing covers the launcher, apps always open normally.
 */
enum class LaunchStrategy(val label: String, val description: String) {
    NORMAL(
        "Normal",
        "Plain launch. Android decides; usually full screen.",
    ),
    BOUNDS(
        "Launch bounds",
        "Public API: ask for the free area's bounds. Only honoured if the window is already freeform.",
    ),
    FREEFORM(
        "Bounds + freeform",
        "Launch bounds plus freeform (floating window) mode, set through a hidden Android method.",
    ),
    ADJACENT(
        "Split-screen flag",
        "Public flag that asks for split screen next to the current app, sent from the home screen. Personal-profile apps only.",
    ),
    DIRECT(
        "Plain startActivity",
        "Skip LauncherApps and start the app from the home screen directly, as many launchers do. Personal-profile apps only.",
    ),
    DIRECT_ANIMATED(
        "Plain + opening animation",
        "Same, plus the usual zoom-from-icon animation launchers attach. Personal-profile apps only.",
    ),
    ;

    companion object {
        val DEFAULT = DIRECT_ANIMATED
        fun fromName(name: String?): LaunchStrategy = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/** Where a tap came from: the view it landed in, and the icon's bounds in that view's window. */
data class LaunchSource(val view: View, val iconInWindow: Rect?)

internal object LaunchOptions {

    /** The standard "zoom out of the icon" launch animation, when the icon's position is known. */
    fun scaleUp(source: LaunchSource?): Bundle? {
        val icon = source?.iconInWindow ?: return null
        val origin = IntArray(2).also(source.view::getLocationInWindow)
        return ActivityOptions.makeScaleUpAnimation(
            source.view, icon.left - origin[0], icon.top - origin[1], icon.width(), icon.height(),
        ).toBundle()
    }

    /** Android's internal WindowConfiguration.WINDOWING_MODE_FREEFORM. */
    private const val WINDOWING_MODE_FREEFORM = 5

    private val setWindowingMode: Method? by lazy { findHiddenMethod() }

    /** Builds the ActivityOptions bundle for [strategy], logging anything that didn't apply. */
    fun build(strategy: LaunchStrategy, target: Rect): Bundle? {
        if (strategy == LaunchStrategy.NORMAL) return null
        val options = ActivityOptions.makeBasic()
        if (strategy == LaunchStrategy.BOUNDS || strategy == LaunchStrategy.FREEFORM) {
            options.setLaunchBounds(Rect(target))
        }
        if (strategy == LaunchStrategy.FREEFORM) {
            val method = setWindowingMode
            if (method == null) {
                EventLog.log(Tag.LAUNCH, "freeform mode unavailable: hidden method blocked; using bounds only")
            } else {
                runCatching { method.invoke(options, WINDOWING_MODE_FREEFORM) }
                    .onFailure { EventLog.log(Tag.ERR, "setLaunchWindowingMode failed: $it") }
            }
        }
        return options.toBundle()
    }

    /**
     * ActivityOptions.setLaunchWindowingMode is hidden, and on SDK 37 plain reflection is
     * blocked (seen in the first test log). HiddenApiBypass exempts ActivityOptions from
     * the hidden-API check so the method can be looked up normally.
     */
    private fun findHiddenMethod(): Method? {
        val name = "setLaunchWindowingMode"
        val intType = Int::class.javaPrimitiveType
        val direct = runCatching { ActivityOptions::class.java.getMethod(name, intType) }
        direct.getOrNull()?.let {
            EventLog.log(Tag.LAUNCH, "found $name by plain reflection")
            return it
        }
        val bypass = runCatching {
            HiddenApiBypass.addHiddenApiExemptions("Landroid/app/ActivityOptions;")
            ActivityOptions::class.java.getMethod(name, intType)
        }
        bypass.getOrNull()?.let {
            EventLog.log(Tag.LAUNCH, "found $name through HiddenApiBypass")
            return it
        }
        EventLog.log(
            Tag.LAUNCH,
            "$name not reachable: direct=${direct.exceptionOrNull()} bypass=${bypass.exceptionOrNull()}",
        )
        return null
    }

    /**
     * A moment after launching, look at where the app's window actually landed and log it
     * next to what was asked for. This is the line to read when comparing strategies.
     */
    fun checkOutcome(packageName: String, strategy: LaunchStrategy, target: Rect?) {
        Handler(Looper.getMainLooper()).postDelayed({
            if (!OcclusionState.serviceConnected.value) {
                EventLog.log(Tag.LAUNCH, "outcome for $packageName: unknown (window tracking off)")
                return@postDelayed
            }
            val window = OcclusionState.windows.value.firstOrNull {
                it.packageName == packageName && it.type == AccessibilityWindowInfo.TYPE_APPLICATION
            }
            val verdict = when {
                window == null -> "no window found"
                target == null -> "opened at ${window.bounds.toShortString()}"
                window.bounds == target -> "MATCHED the free area"
                Rect(window.bounds).let { it.intersect(target) && it == window.bounds } ->
                    "inside the free area but smaller"
                else -> "did NOT match"
            }
            EventLog.log(
                Tag.LAUNCH,
                "outcome for $packageName [${strategy.name}]: $verdict" +
                    (window?.let { " · window #${it.id} L${it.layer} ${it.bounds.toShortString()}" } ?: "") +
                    (target?.let { " · asked for ${it.toShortString()}" } ?: ""),
            )
        }, OUTCOME_DELAY_MS)
    }

    private const val OUTCOME_DELAY_MS = 1500L
}
