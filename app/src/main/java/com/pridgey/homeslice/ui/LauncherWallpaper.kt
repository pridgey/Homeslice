package com.pridgey.homeslice.ui

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.wallpaper.WallpaperPlayer

/** The in-launcher wallpaper while it's on screen, so the launcher can send it zoom commands. */
object InLauncherWallpaper {
    @Volatile var player: WallpaperPlayer? = null
}

/**
 * Plays the Homeslice wallpaper inside the launcher, behind the home screen, for phones whose
 * system won't let you pick a third-party live wallpaper. It covers the system wallpaper while
 * Homeslice is showing and pauses when an app covers Homeslice.
 */
@Composable
fun LauncherWallpaperSurface(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val player = remember { WallpaperPlayer(context.applicationContext, isPreview = false) }
    DisposableEffect(player) {
        InLauncherWallpaper.player = player
        EventLog.log(EventLog.Tag.WALL, "in-launcher wallpaper on")
        onDispose {
            if (InLauncherWallpaper.player === player) InLauncherWallpaper.player = null
            player.destroy()
            EventLog.log(EventLog.Tag.WALL, "in-launcher wallpaper off")
        }
    }
    DisposableEffect(lifecycle, player) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> player.visibilityChanged(true)
                Lifecycle.Event.ON_STOP -> player.visibilityChanged(false)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        player.visibilityChanged(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        onDispose { lifecycle.removeObserver(observer) }
    }
    AndroidView(
        factory = { ctx ->
            // A TextureView is drawn as part of Homeslice's own window, so it always shows,
            // unlike a SurfaceView which sits in a separate layer behind the window.
            TextureView(ctx).apply {
                isOpaque = true
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    private var surface: Surface? = null

                    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                        val s = Surface(texture).also { surface = it }
                        EventLog.log(EventLog.Tag.WALL, "in-launcher surface ready ${width}x$height")
                        player.surfaceCreated(s)
                        player.surfaceChanged(width, height)
                    }

                    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) =
                        player.surfaceChanged(width, height)

                    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                        player.surfaceDestroyed()
                        surface?.release()
                        surface = null
                        return true
                    }

                    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                }
            }
        },
        modifier = modifier.fillMaxSize(),
    )
}
