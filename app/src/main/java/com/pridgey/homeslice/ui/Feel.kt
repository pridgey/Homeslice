package com.pridgey.homeslice.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View

/**
 * The few kinds of touch feedback Homeslice uses, so the same moment always feels the same:
 * a [tick] for passing a detent, [confirm] when something lands or is done, [reject] when it
 * can't, and [threshold] when a gesture commits.
 */
object Feel {
    fun tick(view: View) {
        view.performHapticFeedback(if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_TICK else HapticFeedbackConstants.CLOCK_TICK)
    }

    fun confirm(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }

    fun reject(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.REJECT)
    }

    fun threshold(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE.takeIf { Build.VERSION.SDK_INT >= 34 } ?: HapticFeedbackConstants.VIRTUAL_KEY)
    }
}
