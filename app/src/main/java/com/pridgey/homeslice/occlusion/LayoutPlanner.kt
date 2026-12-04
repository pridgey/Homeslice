package com.pridgey.homeslice.occlusion

import android.graphics.Rect
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Where the launcher puts its content. All rects are in screen pixels.
 *
 * @param launcherBounds the launcher's usable area (its window minus system bars and cutouts).
 * @param area the part of [launcherBounds] the home grid and drawer actually use.
 * @param originX screen x of the launcher window's top-left, for converting to window coordinates.
 */
data class LayoutPlan(
    val launcherBounds: Rect,
    val area: Rect,
    val mode: String,
    val occluders: List<WindowSnapshot> = emptyList(),
    val ignored: List<Pair<WindowSnapshot, String>> = emptyList(),
    val originX: Int = 0,
    val originY: Int = 0,
) {
    fun describe(): String = buildString {
        append("plan: $mode · launcher ${launcherBounds.toShortString()} · area ${area.toShortString()} ")
        append("(${area.width()}x${area.height()})")
        if (occluders.isNotEmpty()) {
            append(" · covered by ")
            append(occluders.joinToString { "#${it.id} ${it.packageName ?: "?"} ${it.bounds.toShortString()}" })
        }
        if (ignored.isNotEmpty()) {
            append(" · ignored ")
            append(ignored.joinToString { (w, why) -> "#${w.id} ${w.packageName ?: "?"} ($why)" })
        }
    }
}

object LayoutPlanner {

    /** A window covering at least this share of the launcher is taken to mean the launcher isn't really visible. */
    private const val COVERS_LAUNCHER = 0.95
    /** With "ignore small windows" on, windows under this share (PiP, bubbles) are not avoided. */
    private const val SMALL_WINDOW = 0.06

    fun plan(
        launcherBounds: Rect,
        originX: Int,
        originY: Int,
        windows: List<WindowSnapshot>,
        ownPackage: String,
        ownDisplayId: Int,
        serviceConnected: Boolean,
        reflowEnabled: Boolean,
        ignoreSmallWindows: Boolean,
        minWidthPx: Int,
        minHeightPx: Int,
    ): LayoutPlan {
        fun full(mode: String, occluders: List<WindowSnapshot> = emptyList(), ignored: List<Pair<WindowSnapshot, String>> = emptyList()) =
            LayoutPlan(Rect(launcherBounds), Rect(launcherBounds), mode, occluders, ignored, originX, originY)

        if (launcherBounds.isEmpty) return full("waiting for layout")
        if (!reflowEnabled) return full("full: reflow switched off")
        if (!serviceConnected) return full("full: window tracking off")

        val launcherArea = launcherBounds.area()
        // Layer of our own app window, if the service lists it. Windows below it can't cover us.
        val ownLayer = windows
            .filter { it.packageName == ownPackage && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
            .maxOfOrNull { it.layer }

        val occluders = mutableListOf<WindowSnapshot>()
        val ignored = mutableListOf<Pair<WindowSnapshot, String>>()
        for (w in windows) {
            if (w.packageName == ownPackage) continue
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION &&
                w.type != AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER
            ) continue
            val overlap = Rect(w.bounds)
            if (!overlap.intersect(launcherBounds)) continue

            val reason = when {
                w.displayId != ownDisplayId -> "other display"
                ownLayer != null && w.layer < ownLayer -> "below launcher"
                overlap.area() >= launcherArea * COVERS_LAUNCHER -> "covers launcher"
                ignoreSmallWindows && overlap.area() < launcherArea * SMALL_WINDOW -> "small window"
                else -> null
            }
            if (reason == null) occluders += w else ignored += w to reason
        }

        if (occluders.isEmpty()) return full("full: nothing covering", ignored = ignored)

        val free = largestFreeRect(launcherBounds, occluders.map { it.bounds })
        if (free.width() < minWidthPx || free.height() < minHeightPx) {
            return full("full: free area ${free.width()}x${free.height()} too small", occluders, ignored)
        }
        return LayoutPlan(Rect(launcherBounds), free, "reflowed", occluders, ignored, originX, originY)
    }

    /**
     * Largest axis-aligned rectangle inside [container] that overlaps none of [obstacles].
     * The best rectangle always has each edge on a container edge or an obstacle edge, so it
     * is enough to try every pair of candidate x and y coordinates. With a handful of windows
     * that is a few thousand checks.
     */
    fun largestFreeRect(container: Rect, obstacles: List<Rect>): Rect {
        val clipped = obstacles.mapNotNull { o -> Rect(o).takeIf { it.intersect(container) } }
        if (clipped.isEmpty()) return Rect(container)

        val xs = (listOf(container.left, container.right) + clipped.flatMap { listOf(it.left, it.right) })
            .distinct().sorted()
        val ys = (listOf(container.top, container.bottom) + clipped.flatMap { listOf(it.top, it.bottom) })
            .distinct().sorted()

        var best = Rect()
        var bestArea = 0L
        for (i in xs.indices) for (j in i + 1 until xs.size) {
            val width = (xs[j] - xs[i]).toLong()
            for (k in ys.indices) for (l in k + 1 until ys.size) {
                val area = width * (ys[l] - ys[k])
                if (area <= bestArea) continue
                val candidate = Rect(xs[i], ys[k], xs[j], ys[l])
                if (clipped.none { Rect.intersects(it, candidate) }) {
                    best = candidate
                    bestArea = area
                }
            }
        }
        return best
    }

    private fun Rect.area(): Long = width().toLong() * height().toLong()
}
