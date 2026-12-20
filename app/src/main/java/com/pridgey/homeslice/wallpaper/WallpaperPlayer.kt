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
import android.view.Surface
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
 * Plays the Homeslice wallpaper onto a surface: a playlist of photos, videos and animated scenes,
 * changing on a timer, when the screen turns on, or when you fold or unfold, with a crossfade.
 * Used both by the system live wallpaper and by the in-launcher wallpaper (for phones whose
 * system won't let you pick a third-party live wallpaper).
 */
class WallpaperPlayer(private val context: Context, private val isPreview: Boolean) {
    private val settings: LauncherSettings = (context.applicationContext as LauncherApp).settings
    private var isVisible = false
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
    private var foldBlur = 0f
    private var foldHinge = 0.5f
    private var foldSide = -1f
    private var foldAxisY = false
    /** Home page position, -1..1; NaN when there's only one page. */
    private var pan = Float.NaN
    private var zoomFrom = 1f
    private var zoomStart = 0L
    private var zoomMs = 0L
    private var drawer = 0f
    private var visible = false
    private var frameScheduled = false
    private var lastFrame = 0L
    private var frames = 0L
    private val t0 = SystemClock.uptimeMillis()
    private val ease = DecelerateInterpolator(2f)
    private var choreographer: Choreographer? = null

    /** A look being edited, shown on the matching item instead of its saved one. */
    private var previewLook: Look? = null
    private var previewId = Long.MIN_VALUE
    // Tilt and room light, from sensors (written on the main thread, read on the render thread).
    @Volatile private var tiltX = 0f
    @Volatile private var tiltY = 0f
    @Volatile private var ambientDim = 0f
    @Volatile private var ambientWarm = 0f
    private val motion = MotionSensors()

    // ---- main-thread state ----
    private var lastArea = 0L
    private var screenTurnedOn = false
    private val rotateCheck = Runnable { checkRotation() }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_ON) screenTurnedOn = true
        }
    }

    init {
        context.registerReceiver(screenReceiver, IntentFilter(Intent.ACTION_SCREEN_ON))
        // Follow playlist and "show now" changes from the launcher's settings.
        scope.launch {
            combine(settings.wallpaperItems.state, settings.wallpaperIndex.state) { _, _ -> wanted() }
                .collect { item -> gl.post { show(item) } }
        }
        scope.launch { settings.wallpaperDim.state.collect { gl.post { requestFrame() } } }
        // The shared look, and the motion settings.
        scope.launch { settings.wallpaperLook.state.collect { gl.post { refreshLooks() } } }
        scope.launch {
            combine(settings.wallpaperTilt.state, settings.wallpaperAmbient.state, settings.wallpaperKenBurns.state) { a, b, c -> Triple(a, b, c) }
                .collect { updateSensors(); gl.post { requestFrame() } }
        }
        // A photo source fetched a new picture: show it if that source is on screen.
        scope.launch {
            WallpaperSources.updated.collect { id ->
                if (id == null) return@collect
                gl.post {
                    if (id == currentId) {
                        currentId = Long.MIN_VALUE + 1 // let show() load it again, crossfading
                        show(wanted())
                    }
                }
            }
        }
        EventLog.log(Tag.WALL, "engine created${if (isPreview) " (preview)" else ""}")
    }

    fun destroy() {
        main.removeCallbacks(rotateCheck)
        main.post { motion.stop(context) }
        runCatching { context.unregisterReceiver(screenReceiver) }
        scope.cancel()
        runOnGl { teardown() }
        thread.quitSafely()
        decoder.shutdownNow()
    }

    fun surfaceCreated(surface: Surface) {
        val item = wanted()
        gl.post {
            if (!core.init(surface)) return@post
            choreographer = Choreographer.getInstance()
            show(item)
        }
    }

    fun surfaceChanged(width: Int, height: Int) {
        // A big change in area means the phone was folded or unfolded (rotating keeps the area).
        val area = width.toLong() * height
        if (lastArea != 0L && maxOf(area, lastArea).toFloat() / minOf(area, lastArea).coerceAtLeast(1) > 1.5f &&
            settings.wallpaperRotateFold.value && !isPreview
        ) {
            main.post { advance("fold/unfold") }
        }
        lastArea = area
        gl.post {
            core.resize(width, height)
            requestFrame()
        }
        // The surface can finish resizing a little after this, e.g. when rotating; draw again so
        // a still photo doesn't stay stretched.
        for (delayMs in longArrayOf(80, 250, 600)) gl.postDelayed({ requestFrame() }, delayMs)
    }

    /** The surface must not be touched after this returns. */
    fun surfaceDestroyed() {
        runOnGl { teardown() }
    }

    fun visibilityChanged(visible: Boolean) {
        isVisible = visible
        updateSensors()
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

    fun command(action: String?, x: Int, z: Int, extras: Bundle?) {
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
            WallpaperPlaylist.CMD_PAN -> {
                val p = extras?.getFloat("pan", Float.NaN) ?: Float.NaN
                gl.post {
                    if (!(p.isNaN() && pan.isNaN()) && p != pan) {
                        pan = p
                        requestFrame()
                    }
                }
            }
            WallpaperPlaylist.CMD_FOLD_BLUR -> {
                val strength = (extras?.getFloat("strength") ?: 0f).coerceIn(0f, 1f)
                val hinge = extras?.getFloat("hinge", 0.5f) ?: 0.5f
                val side = extras?.getFloat("side", -1f) ?: -1f
                val axisY = extras?.getBoolean("axisY", false) ?: false
                gl.post {
                    if (strength != foldBlur || hinge != foldHinge || side != foldSide || axisY != foldAxisY) {
                        foldAxisY = axisY
                        foldBlur = strength
                        foldHinge = hinge
                        foldSide = side
                        requestFrame()
                    }
                }
            }
            WallpaperPlaylist.CMD_NEXT -> main.post { advance("asked") }
            WallpaperPlaylist.CMD_LOOK -> {
                val id = extras?.getLong("id", Long.MIN_VALUE) ?: Long.MIN_VALUE
                val look = extras?.getString("look")?.let { Look.parse(it) }
                gl.post {
                    previewId = if (look == null) Long.MIN_VALUE else id
                    previewLook = look
                    refreshLooks()
                }
            }
        }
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
            saverOn = context.getSystemService(PowerManager::class.java).isPowerSaveMode
        }
        return saverOn
    }

    /** Starts showing [item], fading from what's on screen once it's ready. */
    private fun show(item: WallpaperItem) {
        if (!core.ready) return
        if (item.id == currentId && current != null) {
            // Same wallpaper: its look may have changed.
            current?.setLook(lookFor(item), accent())
            requestFrame()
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
            WallpaperKind.SCENE -> adopt(item.id, SceneLayer(item.scene ?: Scene.AURORA, colors(item.palette)).also { it.setLook(lookFor(item), accent()) })
            WallpaperKind.VIDEO -> {
                val uri = item.uri?.let(Uri::parse) ?: return
                adopt(item.id, VideoLayer(context, uri, gl) { gl.post { requestFrame() } }.also {
                    it.setLook(lookFor(item), accent())
                    if (!visible || frozen()) it.pause()
                })
            }
            WallpaperKind.SOURCE -> {
                val maxPx = maxOf(core.width, core.height, 2600)
                decoder.execute {
                    // The source's latest picture; fetch one first if it has none yet.
                    var shot = WallpaperSources.current(context, item)
                    if (shot == null) shot = kotlinx.coroutines.runBlocking { WallpaperSources.refresh(context, item, notify = false) }
                    else if (WallpaperSources.due(item, shot)) scope.launch(Dispatchers.IO) { WallpaperSources.refresh(context, item) }
                    val bitmap = shot?.let { decode(Uri.fromFile(java.io.File(it.path)), maxPx) }
                    gl.post {
                        if (bitmap == null || nextId != item.id || !core.ready) {
                            bitmap?.recycle()
                            if (bitmap == null && nextId == item.id) nextId = Long.MIN_VALUE
                            return@post
                        }
                        adopt(item.id, PhotoLayer(bitmap).also { it.setLook(lookFor(item), accent()) })
                    }
                }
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
                        adopt(item.id, PhotoLayer(bitmap).also { it.setLook(lookFor(item), accent()) })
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

    /** The look an item shows with: one being edited, its own, or the shared one. */
    private fun lookFor(item: WallpaperItem): Look =
        previewLook?.takeIf { previewId == item.id } ?: item.look ?: Look.parse(settings.wallpaperLook.value)

    private fun accent(): Int = runCatching { context.getColor(android.R.color.system_accent1_300) }.getOrDefault(0xFFFFB74D.toInt())

    /** Re-applies looks to what's on screen (after an edit or a change to the shared look). */
    private fun refreshLooks() {
        val list = items()
        list.firstOrNull { it.id == currentId }?.let { current?.setLook(lookFor(it), accent()) }
        list.firstOrNull { it.id == nextId }?.let { next?.setLook(lookFor(it), accent()) }
        requestFrame()
    }

    /** Starts or stops the tilt and light sensors to match the settings and visibility. */
    private fun updateSensors() {
        main.post {
            motion.update(
                context,
                tilt = isVisible && settings.wallpaperTilt.value && !isPreview,
                light = isVisible && settings.wallpaperAmbient.value && !isPreview,
                onTilt = { x, y ->
                    tiltX = x
                    tiltY = y
                    gl.post { requestFrame() }
                },
                onLight = { dim, warm ->
                    ambientDim = dim
                    ambientWarm = warm
                    gl.post { requestFrame() }
                },
            )
        }
    }

    private fun decode(uri: Uri, maxPx: Int): Bitmap? = runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
            val scale = maxPx.toFloat() / maxOf(info.size.width, info.size.height)
            if (scale < 1f) {
                d.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1), (info.size.height * scale).roundToInt().coerceAtLeast(1))
            }
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE // GL needs a CPU-readable bitmap
        }
    }.onFailure { EventLog.log(Tag.WALL, "couldn't load photo $uri: $it") }.getOrNull()

    private fun colors(palette: Palette): IntArray = if (palette == Palette.SYSTEM) {
        intArrayOf(
            context.getColor(android.R.color.system_neutral1_900),
            context.getColor(android.R.color.system_accent1_600),
            context.getColor(android.R.color.system_accent3_300),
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
        core.syncSize()
        val now = SystemClock.uptimeMillis()
        val fading = next?.ready == true
        val zooming = zoomMs > 0 && now - zoomStart < zoomMs
        val kenBurns = settings.wallpaperKenBurns.value && visible && !frozen() &&
            (current is PhotoLayer || current is VideoLayer || next is PhotoLayer || next is VideoLayer)
        val sceneMoving = visible && !frozen() && (current?.animated == true || next?.animated == true || kenBurns)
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
        // With several pages the picture is drawn a little larger so it can drift between them.
        val drift = if (pan.isNaN()) 0f else pan.coerceIn(-1f, 1f)
        val zoom = zoomAnim.coerceAtLeast(1f) * (1f + drawer * 0.06f) * (if (pan.isNaN()) 1f else 1.06f)
        // Ken Burns: a slow loop of zoom and drift. Tilt: a small shift against the phone's tilt.
        var mz = 1f
        var mx = 0f
        var my = 0f
        if (settings.wallpaperKenBurns.value) {
            val t = (now - t0) / 1000f * settings.wallpaperKenBurnsSpeed.value.coerceIn(0.25f, 3f)
            val tau = (2 * Math.PI).toFloat()
            mz *= 1.1f + 0.04f * kotlin.math.sin(t * tau / 47f)
            mx += 0.026f * kotlin.math.sin(t * tau / 61f)
            my += 0.018f * kotlin.math.cos(t * tau / 53f)
        }
        if (settings.wallpaperTilt.value) {
            val amt = settings.wallpaperTiltAmount.value.coerceIn(0.25f, 2f)
            mz *= 1f + 0.045f * amt
            mx += tiltX * 0.02f * amt
            my += tiltY * 0.02f * amt
        }
        val room = 0.5f - 0.5f / mz
        val frame = FrameInfo(
            core.width, core.height, ((now - t0) / 1000f) % 3600f, zoom, settings.wallpaperDim.value.coerceIn(0f, 0.8f),
            fold = foldBlur, hinge = foldHinge, side = foldSide, axisY = foldAxisY, pan = drift * 0.024f,
            motionZoom = mz, motionX = mx.coerceIn(-room, room), motionY = my.coerceIn(-room, room),
            ambientDim = ambientDim,
            tint = floatArrayOf(1f + 0.02f * ambientWarm, 1f - 0.04f * ambientWarm, 1f - 0.16f * ambientWarm),
        )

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
        frames++
        if (frames == 1L) {
            val err = android.opengl.GLES20.glGetError()
            EventLog.log(Tag.WALL, "first frame drawn ${core.width}x${core.height}" + if (err != 0) " (GL error 0x${Integer.toHexString(err)})" else "")
        }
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
