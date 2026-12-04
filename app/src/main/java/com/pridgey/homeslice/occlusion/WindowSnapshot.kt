package com.pridgey.homeslice.occlusion

import android.graphics.Rect
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** One on-screen window as the accessibility service saw it. Bounds are in screen pixels. */
data class WindowSnapshot(
    val id: Int,
    val type: Int,
    val layer: Int,
    val bounds: Rect,
    val title: String?,
    val packageName: String?,
    val active: Boolean,
    val focused: Boolean,
    val pictureInPicture: Boolean,
    val displayId: Int,
) {
    val typeName: String
        get() = when (type) {
            AccessibilityWindowInfo.TYPE_APPLICATION -> "APP"
            AccessibilityWindowInfo.TYPE_INPUT_METHOD -> "IME"
            AccessibilityWindowInfo.TYPE_SYSTEM -> "SYSTEM"
            AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY -> "A11Y_OVERLAY"
            AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER -> "DIVIDER"
            AccessibilityWindowInfo.TYPE_MAGNIFICATION_OVERLAY -> "MAGNIFIER"
            else -> "TYPE_$type"
        }

    fun describe(): String = buildString {
        append("#$id $typeName L$layer ${bounds.toShortString()} ${bounds.width()}x${bounds.height()}")
        append(" pkg=${packageName ?: "?"} title='${title.orEmpty()}' display=$displayId")
        if (active) append(" active")
        if (focused) append(" focused")
        if (pictureInPicture) append(" pip")
    }
}

/** Shared between the accessibility service and the launcher UI (same process). */
object OcclusionState {
    internal val _serviceConnected = MutableStateFlow(false)
    val serviceConnected: StateFlow<Boolean> = _serviceConnected

    internal val _windows = MutableStateFlow<List<WindowSnapshot>>(emptyList())
    /** Top-most first. */
    val windows: StateFlow<List<WindowSnapshot>> = _windows
}
