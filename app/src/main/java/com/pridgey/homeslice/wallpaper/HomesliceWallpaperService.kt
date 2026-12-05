package com.pridgey.homeslice.wallpaper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.SurfaceHolder
import android.view.animation.DecelerateInterpolator
import com.pridgey.homeslice.LauncherApp
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.log.EventLog.Tag
import com.pridgey.homeslice.settings.LauncherSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Homeslice's live wallpaper: a playlist of photos, videos and animated scenes, changing on a
 * timer, when the screen turns on, or when you fold or unfold, with a crossfade. The launcher
 * sends it commands so it can zoom with the unfold animation and the app drawer.
 */
class HomesliceWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = HomesliceEngine()

    inner class HomesliceEngine : Engine() {
        private val settings: LauncherSettings = (applicationContext as LauncherApp).settings
        private val main = Handler(Looper.getMainLooper())
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        private val thread = HandlerThread("homeslice-wallpaper").apply { start() }
        private val gl = Handler(thread.looper)
        private val decoder = Executors.newSingleThreadExecutor()

        // ---- render-thread state ----
        private val core = GlCore()
        private var current: Layer? = null
        private var currentId = Long.MIN_VALUE
        private var next: Layer? = null
        private var nextId = Long.MIN_VALUE
        private var fadeStart = 0L
        private var zoomFrom = 1f
        private var zoomStart = 0L
        private var zoomMs = 0L
        private var drawer = 0f
        private var visible = false
        private var frameScheduled = false
        private var lastFrame = 0L
        private val t0 = SystemClock.uptimeMillis()
        private val ease = DecelerateInterpolator(2f)
        private var choreographer: Choreographer? = null

        // ---- main-thread state ----
        private var lastWidth = 0
        private var screenTurnedOn = false
        private val rotateCheck = Runnable { checkRotation() }

        private val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_SCREEN_ON) screenTurnedOn = true
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_ON))
            // Follow playlist and "show now" changes from the launcher's settings.
            scope.launch {
                combine(settings.wallpaperItems.state, settings.wallpaperIndex.state) { _, _ -> wanted() }
                    .collect { item -> gl.post { show(item) } }
            }
            scope.launch { settings.wallpaperDim.state.collect { gl.post { requestFrame() } } }
            EventLog.log(Tag.WALL, "engine created${if (isPreview) " (preview)" else ""}")
        }

        override fun onDestroy() {
            main.removeCallbacks(rotateCheck)
            runCatching { unregisterReceiver(screenReceiver) }
            scope.cancel()
            runOnGl { teardown() }
            thread.quitSafely()
            decoder.shutdownNow()
            super.onDestroy()
        }

        override fun onSurfaceCreated(holder: SurfaceHolder) {
            super.onSurfaceCreated(holder)
            val item = wanted()
            gl.post {
                if (!core.init(holder.surface)) return@post
                choreographer = Choreographer.getInstance()
                show(item)
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            // A big width change means the phone was folded or unfolded.
            if (lastWidth != 0 && abs(width - lastWidth) > lastWidth * 0.3f && settings.wallpaperRotateFold.value && !isPreview) {
                main.post { advance("fold/unfold") }
            }
            lastWidth = width
            gl.post {
                core.resize(width, height)
                requestFrame()
            }
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            // The surface must not be touched after this returns.
            runOnGl { teardown() }
            super.onSurfaceDestroyed(holder)
        }

        override fun onVisibilityChanged(visible: Boolean) {
            super.onVisibilityChanged(visible)
            gl.post {
                this.visible = visible
                if (visible && !frozen()) {
                    current?.resume()
                    next?.resume()
                } else {
                    current?.pause()
                    next?.pause()
                }
                requestFrame()
            }
            main.removeCallbacks(rotateCheck)
            if (visible) {
                if (screenTurnedOn && settings.wallpaperRotateScreenOn.value && !isPreview) {
                    screenTurnedOn = false
                    advance("screen on")
                } else {
                    checkRotation()
                }
            }
        }

        override fun onCommand(action: String?, x: Int, y: Int, z: Int, extras: Bundle?, resultRequested: Boolean): Bundle? {
            when (action) {
                WallpaperPlaylist.CMD_FOLD -> if (settings.wallpaperZoom.value) {
                    val unfolded = z == 1
                    val ms = extras?.getLong("duration", 650L) ?: 650L
                    gl.post {
                        zoomFrom = if (unfolded) 1.18f else 1.1f
                        zoomStart = SystemClock.uptimeMillis()
                        zoomMs = ms
                        requestFrame()
                    }
                }
                WallpaperPlaylist.CMD_DRAWER -> {
                    val progress = (extras?.getFloat("progress") ?: (x / 1000f)).coerceIn(0f, 1f)
                    gl.post {
                        if (abs(progress - drawer) > 0.005f) {
                            drawer = progress
                            requestFrame()
                        }
                    }
                }
                WallpaperPlaylist.CMD_NEXT -> main.post { advance("asked") }
            }
            return super.onCommand(action, x, y, z, extras, resultRequested)
        }

        // ---- playlist ----

        private fun items(): List<WallpaperItem> =
            WallpaperPlaylist.parse(settings.wallpaperItems.value).ifEmpty { listOf(WallpaperPlaylist.DEFAULT) }

        private fun wanted(): WallpaperItem {
            val list = items()
            return list[settings.wallpaperIndex.value.mod(list.size)]
        }

        /** Moves to the next wallpaper (main thread). */
        private fun advance(why: String) = WallpaperPlaylist.advance(settings, why)

        /** Changes the wallpaper if the timer is due, and schedules the next check while visible. */
        private fun checkRotation() {
            main.removeCallbacks(rotateCheck)
            val minutes = settings.wallpaperRotateMin.value
            if (minutes <= 0 || isPreview || !isVisible) return
            val changedAt = settings.wallpaperChangedAt.value.toLongOrNull() ?: 0L
            val due = changedAt + minutes * 60_000L
            val now = System.currentTimeMillis()
            if (now >= due) {
                advance("every $minutes min")
                main.postDelayed(rotateCheck, minutes * 60_000L)
            } else {
                main.postDelayed(rotateCheck, due - now)
            }
        }

        // ---- render thread ----

        private var saverCheckedAt = 0L
        private var saverOn = false

        private fun frozen(): Boolean {
            if (!settings.wallpaperBatterySaver.value) return false
            val now = SystemClock.uptimeMillis()
            if (now - saverCheckedAt > 3_000) {
                saverCheckedAt = now
                saverOn = getSystemService(PowerManager::class.java).isPowerSaveMode
            }
            return saverOn
        }

        /** Starts showing [item], fading from what's on screen once it's ready. */
        private fun show(item: WallpaperItem) {
            if (!core.ready) return
            if (item.id == currentId && current != null) {
                // Back to what's already showing: drop anything half-loaded.
                next?.release()
                next = null
                nextId = Long.MIN_VALUE
                return
            }
            if (item.id == nextId && next != null) return
            next?.release()
            next = null
            nextId = item.id
            when (item.kind) {
                WallpaperKind.SCENE -> adopt(item.id, SceneLayer(item.scene ?: Scene.AURORA, colors(item.palette)))
                WallpaperKind.VIDEO -> {
                    val uri = item.uri?.let(Uri::parse) ?: return
                    adopt(item.id, VideoLayer(this@HomesliceWallpaperService, uri, gl) { gl.post { requestFrame() } }.also {
                        if (!visible || frozen()) it.pause()
                    })
                }
                WallpaperKind.PHOTO -> {
                    val uri = item.uri?.let(Uri::parse) ?: return
                    val maxPx = maxOf(core.width, core.height, 2600)
                    decoder.execute {
                        val bitmap = decode(uri, maxPx)
                        gl.post {
                            if (bitmap == null || nextId != item.id || !core.ready) {
                                bitmap?.recycle()
                                return@post
                            }
                            adopt(item.id, PhotoLayer(bitmap))
                        }
                    }
                }
            }
            EventLog.log(Tag.WALL, "showing ${item.title} (#${item.id})")
        }

        private fun adopt(id: Long, layer: Layer) {
            if (current == null) {
                current = layer
                currentId = id
                nextId = Long.MIN_VALUE
            } else {
                next = layer
                nextId = id
                fadeStart = 0L // starts when the layer has its first frame
            }
            requestFrame()
        }

        private fun decode(uri: Uri, maxPx: Int): Bitmap? = runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { d, info, _ ->
                val scale = maxPx.toFloat() / maxOf(info.size.width, info.size.height)
                if (scale < 1f) {
                    d.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
                }
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE // GL needs a CPU-readable bitmap
            }
        }.onFailure { EventLog.log(Tag.WALL, "couldn't load photo $uri: $it") }.getOrNull()

        private fun colors(palette: Palette): IntArray = if (palette == Palette.SYSTEM) {
            intArrayOf(
                getColor(android.R.color.system_neutral1_900),
                getColor(android.R.color.system_accent1_600),
                getColor(android.R.color.system_accent3_300),
            )
        } else {
            palette.colors
        }

        private val frameCallback = Choreographer.FrameCallback { drawFrame() }

        private fun requestFrame() {
            if (frameScheduled || !core.ready) return
            frameScheduled = true
            (choreographer ?: return).postFrameCallback(frameCallback)
        }

        private fun drawFrame() {
            frameScheduled = false
            if (!core.ready) return
            val now = SystemClock.uptimeMillis()
            val fading = next?.ready == true
            val zooming = zoomMs > 0 && now - zoomStart < zoomMs
            val sceneMoving = visible && !frozen() && (current?.animated == true || next?.animated == true)
            // Scenes run at the chosen frame rate; fades and zooms always run smoothly.
            val minGap = if (fading || zooming) 0L else (1000L / settings.wallpaperFps.value.coerceIn(10, 60)) - 3
            if (now - lastFrame < minGap && sceneMoving) {
                requestFrame()
                return
            }
            lastFrame = now

            val zoomAnim = if (zooming) {
                val p = ease.getInterpolation(((now - zoomStart).toFloat() / zoomMs).coerceIn(0f, 1f))
                zoomFrom + (1f - zoomFrom) * p
            } else {
                1f
            }
            val zoom = zoomAnim.coerceAtLeast(1f) * (1f + drawer * 0.06f)
            val frame = FrameInfo(core.width, core.height, ((now - t0) / 1000f) % 3600f, zoom, settings.wallpaperDim.value.coerceIn(0f, 0.8f))

            android.opengl.GLES20.glClearColor(0f, 0f, 0f, 1f)
            android.opengl.GLES20.glClear(android.opengl.GLES20.GL_COLOR_BUFFER_BIT)
            android.opengl.GLES20.glDisable(android.opengl.GLES20.GL_BLEND)
            current?.draw(frame, 1f)
            var fadeDone = false
            next?.takeIf { it.ready }?.let { n ->
                if (fadeStart == 0L) fadeStart = now
                val p = ((now - fadeStart).toFloat() / settings.wallpaperFadeMs.value.coerceAtLeast(1)).coerceIn(0f, 1f)
                android.opengl.GLES20.glEnable(android.opengl.GLES20.GL_BLEND)
                android.opengl.GLES20.glBlendFunc(android.opengl.GLES20.GL_ONE, android.opengl.GLES20.GL_ONE_MINUS_SRC_ALPHA)
                n.draw(frame, if (current == null) 1f else p)
                fadeDone = p >= 1f
            }
            core.swap()
            if (fadeDone) {
                current?.release()
                current = next
                currentId = nextId
                next = null
                nextId = Long.MIN_VALUE
            }
            // A loading video asks for frames itself when they arrive, so nothing spins while it loads.
            if (fading || zooming || sceneMoving) requestFrame()
        }

        private fun teardown() {
            choreographer?.removeFrameCallback(frameCallback)
            frameScheduled = false
            current?.release()
            next?.release()
            current = null
            next = null
            currentId = Long.MIN_VALUE
            nextId = Long.MIN_VALUE
            core.release()
        }

        /** Runs [block] on the render thread and waits for it (up to a second). */
        private fun runOnGl(block: () -> Unit) {
            if (Looper.myLooper() == thread.looper) return block()
            val done = CountDownLatch(1)
            if (!gl.post { runCatching(block); done.countDown() }) return
            done.await(1, TimeUnit.SECONDS)
        }
    }
}
