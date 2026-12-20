package com.pridgey.homeslice.widgets

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.SizeF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlin.math.hypot

/** Hosts other apps' widgets. Listening starts and stops with the home activity. */
class WidgetHost(context: Context) : AppWidgetHost(context, HOST_ID) {

    override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView =
        HomesliceWidgetView(context)

    companion object {
        const val HOST_ID = 0x4f1d
    }
}

/**
 * Whether the finger now down is on a part of a widget that scrolls (a list, a grid, a stack of
 * cards), and which ways. The home screen leaves those swipes to the widget instead of opening
 * the app drawer or turning the page.
 */
object WidgetTouch {
    @Volatile var vertical = false
    @Volatile var horizontal = false
    /** The same as [horizontal], as Compose state, so pagers can stop taking sideways swipes. */
    val holdingSideways = androidx.compose.runtime.mutableStateOf(false)

    fun clear() {
        vertical = false
        horizontal = false
        holdingSideways.value = false
    }
}

/**
 * A widget view that notices a long press anywhere on it, even over the widget's own buttons
 * and lists, and hands it to the launcher (to show the move/resize/remove options) instead.
 */
class HomesliceWidgetView(context: Context) : AppWidgetHostView(context) {
    var onLongPress: (() -> Unit)? = null
    private var lastSize: SizeF? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val handler = Handler(Looper.getMainLooper())
    private var downX = 0f
    private var downY = 0f
    private var longPressed = false
    private val longPress = Runnable {
        longPressed = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onLongPress?.invoke()
    }

    /** A calm, on-brand placeholder instead of the system's grey "Problem loading widget". */
    override fun getErrorView(): android.view.View {
        val d = resources.displayMetrics.density
        return android.widget.TextView(context).apply {
            text = "Couldn't load this widget.\nLong-press to remove it or add it again."
            gravity = android.view.Gravity.CENTER
            setTextColor(0xE6FFFFFF.toInt())
            textSize = 13f
            setPadding((16 * d).toInt(), (12 * d).toInt(), (16 * d).toInt(), (12 * d).toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 24 * d
                setColor(0x66000000)
            }
        }
    }

    /** Tell the widget its size in dp so it can pick the right layout. Only when it changes. */
    fun setSizeDp(widthDp: Float, heightDp: Float) {
        val size = SizeF(widthDp, heightDp)
        if (size == lastSize) return
        lastSize = size
        updateAppWidgetSize(Bundle(), listOf(size))
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                longPressed = false
                downX = ev.x
                downY = ev.y
                markScrollables(ev.x, ev.y)
                handler.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (hypot(ev.x - downX, ev.y - downY) > touchSlop) handler.removeCallbacks(longPress)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPress)
                // Cleared a moment later, after the home screen has seen the end of the gesture.
                handler.post { WidgetTouch.clear() }
            }
        }
        // Once the long press fires, take the rest of the gesture so the widget gets a cancel.
        return longPressed
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (longPressed) {
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                longPressed = false
            }
            return true
        }
        return super.onTouchEvent(event)
    }

    /**
     * Looks under the finger for anything that can scroll: lists and grids (which say whether
     * they can move), and card stacks and flippers (which swipe whatever their content).
     */
    private fun markScrollables(x: Float, y: Float) {
        var v = false
        var h = false
        fun visit(view: android.view.View, px: Float, py: Float) {
            if (view.visibility != VISIBLE || px < 0 || py < 0 || px > view.width || py > view.height) return
            if (view.canScrollVertically(1) || view.canScrollVertically(-1)) v = true
            if (view.canScrollHorizontally(1) || view.canScrollHorizontally(-1)) h = true
            if (view is android.widget.StackView || view is android.widget.AdapterViewFlipper) {
                v = true
                h = true
            }
            if (view is android.view.ViewGroup) {
                for (i in view.childCount - 1 downTo 0) {
                    val c = view.getChildAt(i)
                    visit(c, px + view.scrollX - c.left, py + view.scrollY - c.top)
                }
            }
        }
        visit(this, x, y)
        WidgetTouch.vertical = v
        WidgetTouch.horizontal = h
        WidgetTouch.holdingSideways.value = h
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(longPress)
        super.onDetachedFromWindow()
    }
}
