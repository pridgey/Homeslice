package com.pridgey.homeslice.ui

import android.os.Bundle
import android.view.Surface
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.settings.LauncherSettings
import com.pridgey.homeslice.wallpaper.WallpaperPlaylist
import kotlinx.coroutines.delay
import kotlin.math.hypot
import kotlin.math.min

/**
 * Remembers where each home item was last drawn, so when the phone folds or unfolds the items
 * can travel from where they were on the old screen to where they belong on the new one.
 */
class ItemPositions {
    val rects = HashMap<Long, Rect>()
    var windowW = 1f
    var windowH = 1f
    var lastFolded: Boolean? = null
}

/**
 * One fold/unfold animation. Items that exist on both homes glide from their old place (the old
 * screen mapped onto the middle of the new one) to their new place; items only on the new home
 * grow in. Everything is staggered outward from the centre, so it opens like a bloom.
 */
class UnfoldTransition(
    val unfolding: Boolean,
    private val from: Map<Long, Rect>,
    private val fromW: Float,
    private val fromH: Float,
    val durationMs: Int,
    /** BLOOM moves the items; DUO blurs the screen in place. */
    val style: String = "BLOOM",
) {
    val progress = Animatable(0f)

    /** Where [id] was, mapped into a [w]x[h] window, or null if it wasn't on the old home. */
    fun startRect(id: Long, w: Float, h: Float): Rect? {
        val old = from[id] ?: return null
        val s = min(1f, min(w / fromW, h / fromH))
        val oc = Offset(fromW / 2, fromH / 2)
        val nc = Offset(w / 2, h / 2)
        val tl = nc + (old.topLeft - oc) * s
        return Rect(tl, old.size * s)
    }

    companion object {
        /** Ease out with a small overshoot, so items settle like they've landed. */
        fun ease(t: Float): Float {
            val c1 = 1.2f
            val c3 = c1 + 1f
            val x = t - 1f
            return 1f + c3 * x * x * x + c1 * x * x
        }
    }
}

val LocalItemPositions = staticCompositionLocalOf { ItemPositions() }
val LocalUnfold = compositionLocalOf<UnfoldTransition?> { null }

/** Records this item's place and plays the fold/unfold animation on it. */
fun Modifier.unfoldItem(id: Long): Modifier = composed {
    val positions = LocalItemPositions.current
    val transition = LocalUnfold.current
    val here = remember { arrayOfNulls<Rect>(1) }
    // Forget items that leave the screen, so a later animation never starts from a stale place.
    DisposableEffect(id) { onDispose { positions.rects.remove(id) } }
    this
        .onGloballyPositioned { c ->
            val r = c.boundsInRoot()
            here[0] = r
            positions.rects[id] = r
        }
        .graphicsLayer {
            val t = transition ?: return@graphicsLayer
            if (t.style == "DUO") return@graphicsLayer
            val p = t.progress.value
            val now = here[0] ?: return@graphicsLayer
            if (p >= 1f) return@graphicsLayer
            val w = positions.windowW
            val h = positions.windowH
            // Stagger: items further from the centre start a little later.
            val maxDist = hypot(w / 2, h / 2).coerceAtLeast(1f)
            val delay = 0.3f * (hypot(now.center.x - w / 2, now.center.y - h / 2) / maxDist).coerceIn(0f, 1f)
            val local = ((p - delay) / (1f - 0.3f)).coerceIn(0f, 1f)
            val e = UnfoldTransition.ease(local)
            val start = t.startRect(id, w, h)
            if (start != null) {
                val dx = start.center.x - now.center.x
                val dy = start.center.y - now.center.y
                val s0 = (start.width / now.width.coerceAtLeast(1f)).coerceIn(0.3f, 3f)
                translationX = dx * (1f - e)
                translationY = dy * (1f - e)
                val sc = s0 + (1f - s0) * e
                scaleX = sc
                scaleY = sc
            } else {
                alpha = local.coerceIn(0f, 1f)
                val sc = 0.6f + 0.4f * e
                scaleX = sc
                scaleY = sc
            }
        }
}

/**
 * Starts an animation whenever [folded] changes (not on first launch), and tells the Homeslice
 * wallpaper to zoom along with it.
 */
@Composable
fun rememberUnfoldTransition(folded: Boolean, positions: ItemPositions, settings: LauncherSettings, view: View): UnfoldTransition? {
    val transition = remember(folded) {
        val previous = positions.lastFolded
        positions.lastFolded = folded
        val style = settings.unfoldAnimation.value
        if (previous == null || previous == folded || style == "OFF" || (style != "DUO" && positions.rects.isEmpty())) {
            null
        } else {
            val ms = when (settings.unfoldSpeed.value) {
                "FAST" -> 420
                "SLOW" -> 1000
                else -> 650
            }
            if (style == "DUO") {
                // Blurred from the very first frame on the new screen.
                FoldBlur.place(folded, view.display?.rotation ?: Surface.ROTATION_0)
                FoldBlur.set(1f)
                // Keep the old screen in place if we have a picture of it.
                FoldReveal.unfolding = !folded
                FoldReveal.active = FoldSnapshot.usableFor(folded) != null
            }
            UnfoldTransition(unfolding = !folded, from = HashMap(positions.rects), fromW = positions.windowW, fromH = positions.windowH, durationMs = ms, style = style)
        }
    }
    LaunchedEffect(transition) {
        val t = transition ?: return@LaunchedEffect
        EventLog.log(EventLog.Tag.LAYOUT, "unfold animation (${t.style}): ${if (t.unfolding) "unfolding" else "folding"}, ${t.durationMs} ms")
        if (t.style == "DUO") {
            runFoldBlur(t)
            return@LaunchedEffect
        }
        val extras = Bundle().apply { putLong("duration", t.durationMs + 200L) }
        InLauncherWallpaper.player?.command(WallpaperPlaylist.CMD_FOLD, 0, if (t.unfolding) 1 else 0, extras)
        delay(60) // let the new screen draw its first frame
        t.progress.animateTo(1f, androidx.compose.animation.core.tween(t.durationMs, easing = androidx.compose.animation.core.LinearEasing))
    }
    return transition
}

/**
 * Runs the fold blur. With a hinge reading it is tied straight to the hinge: full blur at the
 * angle the screens switched, none when the phone is flat (or shut), following it both ways, so
 * opening slowly, pausing or easing back all show. If the hinge stops moving part-way, it eases
 * off after a moment so a half-open phone doesn't stay blurred. Without a hinge sensor, or if the
 * switch happened with the phone already flat, it plays on a timer.
 */
private suspend fun runFoldBlur(t: UnfoldTransition) {
    val start = android.os.SystemClock.uptimeMillis()
    val timedMs = t.durationMs * 1.6f
    val end = if (t.unfolding) 180f else 0f
    // The hinge sensor only reports changes, so its last reading is still the angle now.
    val startAngle = HingeAngle.fresh(60_000)
    // How far the hinge still has to travel; too little left and the timer looks better.
    val travel = startAngle?.let { kotlin.math.abs(end - it) } ?: 0f
    val tied = startAngle != null && travel >= 12f
    EventLog.log(
        EventLog.Tag.FOLD,
        "fold blur: hinge ${startAngle?.let { "%.0f°".format(it) } ?: "unknown"}, " + if (tied) "following the hinge" else "on a timer",
    )
    var current = 1f
    var stallFrom = -1f // strength when the hinge stopped moving
    var stallAt = 0L
    try {
        while (true) {
            androidx.compose.runtime.withFrameNanos { }
            val now = android.os.SystemClock.uptimeMillis()
            val elapsed = (now - start).toFloat()
            if (tied) {
                val angle = HingeAngle.angle
                val sinceMove = now - HingeAngle.updatedAt
                val byHinge = (kotlin.math.abs(end - angle) / travel).coerceIn(0f, 1f)
                current = if (sinceMove < 700) {
                    stallFrom = -1f
                    // A little easing so sensor steps don't show.
                    current + (byHinge - current) * 0.5f
                } else {
                    // Held still part-way: settle into focus.
                    if (stallFrom < 0f) { stallFrom = current; stallAt = now }
                    stallFrom * (1f - easeOutCubic(((now - stallAt) / 500f).coerceIn(0f, 1f)))
                }
                if (byHinge <= 0.002f && current <= 0.01f) current = 0f
                // Never stuck: give up following after a long while.
                if (elapsed > 8000f) current = minOf(current, 1f - easeOutCubic(((elapsed - 8000f) / 500f).coerceIn(0f, 1f)))
            } else {
                val x = ((elapsed - 90f) / timedMs).coerceIn(0f, 1f)
                current = 1f - x * x * (3f - 2f * x)
            }
            FoldBlur.set(current)
            if (current <= 0.001f) break
        }
    } finally {
        FoldBlur.set(0f)
        FoldReveal.active = false
    }
}

private fun easeOutCubic(x: Float): Float = 1f - (1f - x) * (1f - x) * (1f - x)

/** Tells the Homeslice wallpaper how far the app drawer is open, so it can zoom with it. */
fun sendDrawerToWallpaper(progress: Float) {
    InLauncherWallpaper.player?.command(WallpaperPlaylist.CMD_DRAWER, (progress * 1000).toInt(), 0, Bundle().apply { putFloat("progress", progress) })
}
