package com.pridgey.homeslice.ui

import android.app.WallpaperManager
import android.os.Bundle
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
        if (previous == null || previous == folded || style == "OFF" || positions.rects.isEmpty()) {
            null
        } else {
            val ms = when (settings.unfoldSpeed.value) {
                "FAST" -> 420
                "SLOW" -> 1000
                else -> 650
            }
            UnfoldTransition(unfolding = !folded, from = HashMap(positions.rects), fromW = positions.windowW, fromH = positions.windowH, durationMs = ms)
        }
    }
    LaunchedEffect(transition) {
        val t = transition ?: return@LaunchedEffect
        EventLog.log(EventLog.Tag.LAYOUT, "unfold animation: ${if (t.unfolding) "unfolding" else "folding"}, ${t.durationMs} ms")
        val extras = Bundle().apply { putLong("duration", t.durationMs + 200L) }
        InLauncherWallpaper.player?.command(WallpaperPlaylist.CMD_FOLD, 0, if (t.unfolding) 1 else 0, extras)
        runCatching {
            WallpaperManager.getInstance(view.context).sendWallpaperCommand(
                view.windowToken, WallpaperPlaylist.CMD_FOLD, 0, 0, if (t.unfolding) 1 else 0, extras,
            )
        }
        delay(60) // let the new screen draw its first frame
        t.progress.animateTo(1f, androidx.compose.animation.core.tween(t.durationMs, easing = androidx.compose.animation.core.LinearEasing))
    }
    return transition
}

/** Tells the Homeslice wallpaper how far the app drawer is open, so it can zoom with it. */
fun sendDrawerToWallpaper(view: View, progress: Float) {
    InLauncherWallpaper.player?.command(WallpaperPlaylist.CMD_DRAWER, (progress * 1000).toInt(), 0, Bundle().apply { putFloat("progress", progress) })
    if (InLauncherWallpaper.player != null) return
    runCatching {
        WallpaperManager.getInstance(view.context).sendWallpaperCommand(
            view.windowToken, WallpaperPlaylist.CMD_DRAWER, (progress * 1000).toInt(), 0, 0,
            Bundle().apply { putFloat("progress", progress) },
        )
    }
}
