package com.pridgey.homeslice.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.view.Surface
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.log.EventLog.Tag
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * OpenGL ES 2 drawing for the live wallpaper. Everything here runs on the wallpaper's render
 * thread. Every layer is drawn as one full-screen quad; photos and videos are cropped to fill the
 * screen (like "centre crop"), scenes are fragment shaders.
 */
class GlCore {
    private var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var context: EGLContext = EGL14.EGL_NO_CONTEXT
    private var surface: EGLSurface = EGL14.EGL_NO_SURFACE
    private var config: EGLConfig? = null
    var width = 1
        private set
    var height = 1
        private set

    val ready get() = surface != EGL14.EGL_NO_SURFACE

    fun init(window: Surface): Boolean {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val version = IntArray(2)
        if (!EGL14.eglInitialize(display, version, 0, version, 1)) return fail("eglInitialize")
        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        if (!EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) || count[0] == 0) return fail("eglChooseConfig")
        config = configs[0]
        context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        )
        if (context == EGL14.EGL_NO_CONTEXT) return fail("eglCreateContext")
        surface = EGL14.eglCreateWindowSurface(display, config, window, intArrayOf(EGL14.EGL_NONE), 0)
        if (surface == EGL14.EGL_NO_SURFACE) return fail("eglCreateWindowSurface")
        if (!EGL14.eglMakeCurrent(display, surface, surface, context)) return fail("eglMakeCurrent")
        EventLog.log(Tag.WALL, "GL ready (EGL ${version[0]}.${version[1]})")
        return true
    }

    fun resize(w: Int, h: Int) {
        width = w.coerceAtLeast(1)
        height = h.coerceAtLeast(1)
        GLES20.glViewport(0, 0, width, height)
    }

    /** Matches the drawing size to the surface's real size (it can lag behind a rotation). */
    fun syncSize() {
        if (!ready) return
        val w = IntArray(1)
        val h = IntArray(1)
        EGL14.eglQuerySurface(display, surface, EGL14.EGL_WIDTH, w, 0)
        EGL14.eglQuerySurface(display, surface, EGL14.EGL_HEIGHT, h, 0)
        if (w[0] > 0 && h[0] > 0 && (w[0] != width || h[0] != height)) resize(w[0], h[0])
    }

    fun swap() {
        if (ready) EGL14.eglSwapBuffers(display, surface)
    }

    fun release() {
        if (display != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
            EGL14.eglTerminate(display)
        }
        display = EGL14.EGL_NO_DISPLAY
        context = EGL14.EGL_NO_CONTEXT
        surface = EGL14.EGL_NO_SURFACE
    }

    private fun fail(what: String): Boolean {
        EventLog.log(Tag.WALL, "GL setup failed at $what (error 0x${Integer.toHexString(EGL14.eglGetError())})")
        release()
        return false
    }
}

/** A compiled shader program with cached uniform locations. */
class Program(vertex: String, fragment: String) {
    val id: Int = link(compile(GLES20.GL_VERTEX_SHADER, vertex), compile(GLES20.GL_FRAGMENT_SHADER, fragment))
    private val uniforms = HashMap<String, Int>()
    val aPos = GLES20.glGetAttribLocation(id, "aPos")

    fun u(name: String) = uniforms.getOrPut(name) { GLES20.glGetUniformLocation(id, name) }

    fun release() = GLES20.glDeleteProgram(id)

    private fun compile(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        val ok = IntArray(1)
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0)
        if (ok[0] == 0) EventLog.log(Tag.WALL, "shader compile failed: ${GLES20.glGetShaderInfoLog(s)}")
        return s
    }

    private fun link(vs: Int, fs: Int): Int {
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        GLES20.glLinkProgram(p)
        val ok = IntArray(1)
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) EventLog.log(Tag.WALL, "shader link failed: ${GLES20.glGetProgramInfoLog(p)}")
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        return p
    }
}

/** What every layer needs to draw a frame. */
class FrameInfo(
    val width: Int,
    val height: Int,
    /** Seconds, wrapped so shader precision stays good. */
    val time: Float,
    /** 1 = normal; above 1 zooms in about the centre. */
    val zoom: Float,
    val dim: Float,
    /** Fold blur: 0 none to 1 full, where the hinge is (0..1 across), and which side moves (-1 left, +1 right). */
    val fold: Float = 0f,
    val hinge: Float = 0.5f,
    val side: Float = -1f,
    /** The hinge runs across the screen (landscape) rather than down it. */
    val axisY: Boolean = false,
    /** Sideways drift for home pages, in picture widths. */
    val pan: Float = 0f,
    /** Ken Burns drift and tilt: extra zoom, then x and y shifts (screen UV), inside that zoom's room. */
    val motionZoom: Float = 1f,
    val motionX: Float = 0f,
    val motionY: Float = 0f,
    /** Room-light tuning: extra dim and colour (1,1,1 = none). */
    val ambientDim: Float = 0f,
    val tint: FloatArray = floatArrayOf(1f, 1f, 1f),
)

/** One wallpaper on screen. */
abstract class Layer {
    /** How this wallpaper is shown; set by the player, changed live by the editor. */
    var look: Look = Look()
        private set
    private var colour = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private var colourOffset = FloatArray(3)

    fun setLook(l: Look, accent: Int) {
        look = l
        val m = ColourFx.matrix(l, accent)
        // ColorMatrix rows become the columns of a GL (column-major) mat4.
        colour = FloatArray(16) { i -> val col = i / 4; val row = i % 4; m[row * 5 + col] }
        colourOffset = floatArrayOf(m[4] / 255f, m[9] / 255f, m[14] / 255f)
    }

    /** The look's uniforms, and the framing for the screen's shape. */
    protected fun setLookUniforms(p: Program, f: FrameInfo) {
        GLES20.glUniformMatrix4fv(p.u("uColor"), 1, false, colour, 0)
        GLES20.glUniform3f(p.u("uColorOff"), colourOffset[0], colourOffset[1], colourOffset[2])
        val fr = look.frame(Shape.of(f.width, f.height))
        GLES20.glUniform3f(p.u("uFrame"), fr.zoom.coerceIn(1f, 4f), fr.x.coerceIn(-1f, 1f), fr.y.coerceIn(-1f, 1f))
        GLES20.glUniform3f(p.u("uMotion"), f.motionZoom, f.motionX, f.motionY)
        GLES20.glUniform1f(p.u("uBlur"), look.blur.coerceIn(0f, 1f))
        GLES20.glUniform1f(p.u("uVig"), look.vignette.coerceIn(0f, 1f))
        GLES20.glUniform1f(p.u("uGrain"), look.grain.coerceIn(0f, 1f))
        GLES20.glUniform1f(p.u("uScrim"), look.scrim.coerceIn(0f, 1f))
        GLES20.glUniform3f(p.u("uTint"), f.tint[0], f.tint[1], f.tint[2])
        // The look's own dim replaces the shared one; room light adds on top.
        val dim = (look.dim ?: f.dim).coerceIn(0f, 0.9f)
        GLES20.glUniform1f(p.u("uDim"), (1f - (1f - dim) * (1f - f.ambientDim)).coerceIn(0f, 0.95f))
    }

    /** Needs drawing every frame (scenes); videos ask for frames themselves. */
    abstract val animated: Boolean
    open val ready: Boolean get() = true
    abstract fun draw(f: FrameInfo, alpha: Float)
    open fun pause() {}
    open fun resume() {}
    abstract fun release()

    companion object {
        private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply {
            put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
            position(0)
        }

        fun drawQuad(p: Program) {
            GLES20.glEnableVertexAttribArray(p.aPos)
            GLES20.glVertexAttribPointer(p.aPos, 2, GLES20.GL_FLOAT, false, 0, quad)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(p.aPos)
        }

        /** Maps screen UV (0..1) to the part of a [cw]x[ch] picture that fills a [sw]x[sh] screen. */
        fun cropMatrix(cw: Int, ch: Int, sw: Int, sh: Int): FloatArray {
            val content = cw.toFloat() / ch.coerceAtLeast(1)
            val screen = sw.toFloat() / sh.coerceAtLeast(1)
            val fx = if (content > screen) screen / content else 1f
            val fy = if (content > screen) 1f else content / screen
            return FloatArray(16).also {
                Matrix.setIdentityM(it, 0)
                Matrix.translateM(it, 0, 0.5f, 0.5f, 0f)
                Matrix.scaleM(it, 0, fx, fy, 1f)
                Matrix.translateM(it, 0, -0.5f, -0.5f, 0f)
            }
        }

        fun multiply(a: FloatArray, b: FloatArray) = FloatArray(16).also { Matrix.multiplyMM(it, 0, a, 0, b, 0) }

        /** Bitmaps are stored top row first; screen UV has y going up. */
        val FLIP_Y = FloatArray(16).also {
            Matrix.setIdentityM(it, 0)
            Matrix.translateM(it, 0, 0f, 1f, 0f)
            Matrix.scaleM(it, 0, 1f, -1f, 1f)
        }

        val IDENTITY = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

        fun setCommon(p: Program, f: FrameInfo, alpha: Float, tex: FloatArray) {
            GLES20.glUniformMatrix4fv(p.u("uTex"), 1, false, tex, 0)
            GLES20.glUniform1f(p.u("uZoom"), f.zoom)
            GLES20.glUniform1f(p.u("uAlpha"), alpha)
            GLES20.glUniform1f(p.u("uDim"), f.dim)
            GLES20.glUniform1f(p.u("uFold"), f.fold)
            GLES20.glUniform1f(p.u("uHinge"), f.hinge)
            GLES20.glUniform1f(p.u("uSide"), f.side)
            GLES20.glUniform1f(p.u("uAxisY"), if (f.axisY) 1f else 0f)
            GLES20.glUniform1f(p.u("uPan"), f.pan)
            GLES20.glUniform1f(p.u("uAspect"), f.width.toFloat() / f.height.coerceAtLeast(1))
        }
    }
}

class PhotoLayer(private val bitmap: Bitmap) : Layer() {
    override val animated = false
    private val program = Program(Shaders.VERTEX, Shaders.PHOTO)
    private val texture = IntArray(1).also { t ->
        GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
    }[0]
    private val bw = bitmap.width
    private val bh = bitmap.height

    init {
        bitmap.recycle() // it's on the GPU now
    }

    override fun draw(f: FrameInfo, alpha: Float) {
        GLES20.glUseProgram(program.id)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glUniform1i(program.u("uImage"), 0)
        setCommon(program, f, alpha, multiply(FLIP_Y, cropMatrix(bw, bh, f.width, f.height)))
        setLookUniforms(program, f)
        drawQuad(program)
    }

    override fun release() {
        GLES20.glDeleteTextures(1, intArrayOf(texture), 0)
        program.release()
    }
}

/**
 * A looping, silent video decoded straight into a GPU texture, cropped to fill the screen.
 * [onFrame] asks the renderer to draw whenever a new video frame arrives.
 */
class VideoLayer(context: Context, uri: Uri, handler: Handler, private val onFrame: () -> Unit) : Layer() {
    override val animated = false
    override val ready get() = firstFrame
    private val program = Program(Shaders.VERTEX, Shaders.VIDEO)
    private val texture = IntArray(1).also { t ->
        GLES20.glGenTextures(1, t, 0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, t[0])
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }[0]
    private val surfaceTexture = SurfaceTexture(texture)
    private val surface = Surface(surfaceTexture)
    private val stMatrix = FloatArray(16)
    @Volatile private var frameWaiting = false
    private var firstFrame = false
    private var videoW = 16
    private var videoH = 9
    private var playing = false
    private var wantPlaying = true
    private var prepared = false
    private val player = MediaPlayer()

    init {
        surfaceTexture.setOnFrameAvailableListener({
            frameWaiting = true
            onFrame()
        }, handler)
        runCatching {
            player.setDataSource(context, uri)
            player.setSurface(surface)
            player.isLooping = true
            player.setVolume(0f, 0f)
            player.setOnVideoSizeChangedListener { _, w, h ->
                if (w > 0 && h > 0) {
                    videoW = w
                    videoH = h
                }
            }
            player.setOnPreparedListener {
                prepared = true
                EventLog.log(Tag.WALL, "video ready: ${player.videoWidth}x${player.videoHeight}, ${player.duration / 1000}s")
                if (wantPlaying) start()
            }
            player.setOnErrorListener { _, what, extra ->
                EventLog.log(Tag.WALL, "video error $what/$extra for $uri")
                true
            }
            player.prepareAsync()
        }.onFailure { EventLog.log(Tag.WALL, "couldn't open video $uri: $it") }
    }

    private fun start() {
        if (!playing && prepared) runCatching { player.start() }.onSuccess { playing = true }
    }

    override fun pause() {
        wantPlaying = false
        if (playing) runCatching { player.pause() }
        playing = false
    }

    override fun resume() {
        wantPlaying = true
        start()
    }

    override fun draw(f: FrameInfo, alpha: Float) {
        if (frameWaiting) {
            frameWaiting = false
            runCatching {
                surfaceTexture.updateTexImage()
                surfaceTexture.getTransformMatrix(stMatrix)
                if (!firstFrame) EventLog.log(Tag.WALL, "video: first frame on screen")
                firstFrame = true
            }
        }
        if (!firstFrame) return
        GLES20.glUseProgram(program.id)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        GLES20.glUniform1i(program.u("uImage"), 0)
        setCommon(program, f, alpha, multiply(stMatrix, cropMatrix(videoW, videoH, f.width, f.height)))
        setLookUniforms(program, f)
        drawQuad(program)
    }

    override fun release() {
        runCatching { player.release() }
        surface.release()
        surfaceTexture.release()
        GLES20.glDeleteTextures(1, intArrayOf(texture), 0)
        program.release()
    }
}

/** An animated scene drawn entirely by a shader, in three colours. */
class SceneLayer(scene: Scene, private val colors: IntArray) : Layer() {
    override val animated = true
    private val program = Program(Shaders.VERTEX, Shaders.scene(scene))

    override fun draw(f: FrameInfo, alpha: Float) {
        GLES20.glUseProgram(program.id)
        setCommon(program, f, alpha, IDENTITY)
        setLookUniforms(program, f)
        GLES20.glUniform1f(program.u("uTime"), f.time)
        GLES20.glUniform2f(program.u("uRes"), f.width.toFloat(), f.height.toFloat())
        listOf("uC0", "uC1", "uC2").forEachIndexed { i, name ->
            val c = colors.getOrElse(i) { 0xFF000000.toInt() }
            GLES20.glUniform3f(program.u(name), ((c shr 16) and 0xFF) / 255f, ((c shr 8) and 0xFF) / 255f, (c and 0xFF) / 255f)
        }
        drawQuad(program)
    }

    override fun release() = program.release()
}

/** GLSL. The scenes are original: noise, waves, metaballs, a warped gradient, and stars. */
object Shaders {
    val VERTEX = """
        attribute vec2 aPos;
        uniform highp mat4 uTex;
        uniform highp float uZoom;
        varying vec2 vUv;
        varying vec2 vTex;
        void main() {
            vUv = aPos * 0.5 + 0.5;
            vec2 uv = (vUv - 0.5) / uZoom + 0.5;
            vTex = (uTex * vec4(uv, 0.0, 1.0)).xy;
            gl_Position = vec4(aPos, 0.0, 1.0);
        }
    """.trimIndent()

    private const val PRECISION = """
        #ifdef GL_FRAGMENT_PRECISION_HIGH
        precision highp float;
        #else
        precision mediump float;
        #endif
    """

    /**
     * The fold blur, shared by every wallpaper. The hinge stays sharp; toward the moving edge the
     * picture softens (blur rising with the square of the distance), darkens and stretches a
     * little, as if the panel were swinging toward you. uFold takes it from 0 (off) to 1.
     */
    private const val FOLD_HEAD = """
        varying vec2 vUv;
        uniform highp mat4 uTex;
        uniform highp float uZoom;
        uniform float uFold;
        uniform float uHinge;
        uniform float uSide;
        uniform float uAspect;
        uniform float uAxisY;
        uniform float uPan;
        uniform mat4 uColor;
        uniform vec3 uColorOff;
        uniform vec3 uFrame;
        uniform vec3 uMotion;
        uniform float uBlur;
        uniform float uVig;
        uniform float uGrain;
        uniform float uScrim;
        uniform vec3 uTint;
        float foldD(vec2 uv) {
            float span = uSide > 0.0 ? 1.0 - uHinge : uHinge;
            float t = mix(uv.x, uv.y, uAxisY);
            return clamp((t - uHinge) * uSide / max(span, 0.001), 0.0, 1.0);
        }
        vec2 foldUv(vec2 uv) {
            float d = foldD(uv);
            vec2 h = mix(vec2(uHinge, 0.5), vec2(0.5, uHinge), uAxisY);
            vec2 k = mix(vec2(1.0 - uFold * 0.16 * d, 1.0 - uFold * 0.07 * d), vec2(1.0 - uFold * 0.07 * d, 1.0 - uFold * 0.16 * d), uAxisY);
            uv = h + (uv - h) * k;
            vec2 z = (uv - 0.5) / uZoom + 0.5 + vec2(uPan, 0.0);
            // The look's framing for this screen, then drift and tilt, each inside the room its zoom leaves.
            float fz = max(uFrame.x, 1.0);
            z = (z - 0.5) / fz + 0.5 + vec2(uFrame.y, -uFrame.z) * (0.5 - 0.5 / fz);
            z = (z - 0.5) / max(uMotion.x, 1.0) + 0.5 + uMotion.yz;
            return (uTex * vec4(z, 0.0, 1.0)).xy;
        }
        float foldShade(vec2 uv) {
            float d = foldD(uv);
            return 1.0 - uFold * 0.55 * pow(d, 1.4);
        }
        float foldRadius(vec2 uv) {
            float d = foldD(uv);
            return max(uFold * d * d * d * 0.09, uBlur * 0.03);
        }
        /** The look's colour, then vignette, edge fade, room-light tint and grain. */
        vec3 finish(vec3 c) {
            c = clamp((uColor * vec4(c, 1.0)).rgb + uColorOff, 0.0, 1.0);
            vec2 q = (vUv - 0.5) * vec2(max(uAspect, 1.0), max(1.0 / max(uAspect, 0.001), 1.0));
            float v = smoothstep(0.32, 0.95, length(q) * 1.15);
            c *= 1.0 - uVig * 0.8 * v;
            float edge = smoothstep(0.72, 1.0, vUv.y) * 0.8 + smoothstep(0.28, 0.0, vUv.y);
            c *= 1.0 - uScrim * 0.6 * clamp(edge, 0.0, 1.0);
            c *= uTint;
            if (uGrain > 0.0) {
                highp vec2 g = floor(gl_FragCoord.xy);
                float n = fract(sin(dot(g, vec2(12.9898, 78.233))) * 43758.5453) - 0.5;
                c += n * uGrain * 0.14;
            }
            return clamp(c, 0.0, 1.0);
        }
    """

    /** 16 samples on a golden-angle spiral: a smooth disc blur in one pass. */
    private fun sampled(sampler: String) = """
        vec3 sampleFold(vec2 uv) {
            float r = foldRadius(uv);
            if (r < 0.0006) return texture2D($sampler, foldUv(uv)).rgb;
            vec3 c = vec3(0.0);
            for (int i = 0; i < 16; i++) {
                float a = float(i) * 2.39996;
                float rr = r * sqrt((float(i) + 0.5) / 16.0);
                vec2 o = vec2(cos(a), sin(a) * uAspect) * rr;
                c += texture2D($sampler, foldUv(uv + o)).rgb;
            }
            return c / 16.0;
        }
    """

    val PHOTO = """
        $PRECISION
        $FOLD_HEAD
        uniform sampler2D uImage;
        uniform float uAlpha;
        uniform float uDim;
        ${sampled("uImage")}
        void main() {
            vec3 c = finish(sampleFold(vUv)) * foldShade(vUv) * (1.0 - uDim);
            gl_FragColor = vec4(c, 1.0) * uAlpha;
        }
    """.trimIndent()

    val VIDEO = """
        #extension GL_OES_EGL_image_external : require
        $PRECISION
        $FOLD_HEAD
        uniform samplerExternalOES uImage;
        uniform float uAlpha;
        uniform float uDim;
        ${sampled("uImage")}
        void main() {
            vec3 c = finish(sampleFold(vUv)) * foldShade(vUv) * (1.0 - uDim);
            gl_FragColor = vec4(c, 1.0) * uAlpha;
        }
    """.trimIndent()

    private const val SCENE_HEAD = """
        varying vec2 vTex;
        uniform float uTime;
        uniform vec2 uRes;
        uniform vec3 uC0;
        uniform vec3 uC1;
        uniform vec3 uC2;
        uniform float uAlpha;
        uniform float uDim;
        float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
        float noise(vec2 p) {
            vec2 i = floor(p);
            vec2 f = fract(p);
            vec2 u = f * f * (3.0 - 2.0 * f);
            return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), u.x),
                       mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), u.x), u.y);
        }
        float fbm(vec2 p) {
            float v = 0.0;
            float a = 0.5;
            for (int i = 0; i < 4; i++) { v += a * noise(p); p *= 2.0; a *= 0.5; }
            return v;
        }
        vec2 coords() { return (foldUv(vUv) - 0.5) * vec2(uRes.x / uRes.y, 1.0); }
    """

    private fun wrap(body: String) = """
        $PRECISION
        $FOLD_HEAD
        $SCENE_HEAD
        void main() {
            vec2 p = coords();
            vec3 col = vec3(0.0);
            $body
            gl_FragColor = vec4(finish(col) * foldShade(vUv) * (1.0 - uDim), 1.0) * uAlpha;
        }
    """.trimIndent()

    fun scene(scene: Scene): String = when (scene) {
        Scene.AURORA -> wrap(
            """
            float t = uTime * 0.05;
            float n = fbm(vec2(p.x * 1.5 + t, p.y * 0.6 - t * 0.5));
            float band = smoothstep(0.0, 0.6, sin((p.y + n * 0.8) * 3.0 + t * 2.0) * 0.5 + 0.5);
            col = mix(uC0, uC1, clamp(vTex.y * 0.7 + n * 0.3, 0.0, 1.0));
            col = mix(col, uC2, band * 0.55 * smoothstep(-0.2, 0.6, p.y + 0.3));
            """,
        )
        Scene.WAVES -> wrap(
            """
            col = mix(uC0, uC1, clamp(vTex.y, 0.0, 1.0) * 0.6);
            for (int i = 0; i < 4; i++) {
                float fi = float(i);
                float y = 0.12 * sin(p.x * (1.5 + fi * 0.4) + uTime * (0.2 + fi * 0.07) + fi * 1.7) - 0.35 + fi * 0.14;
                float under = 1.0 - smoothstep(0.0, 0.012, p.y - y);
                col = mix(col, mix(uC1, uC2, fi / 3.0), under * 0.28);
            }
            """,
        )
        Scene.BLOBS -> wrap(
            """
            float f = 0.0;
            for (int i = 0; i < 5; i++) {
                float fi = float(i);
                vec2 c = vec2(sin(uTime * 0.13 * (fi + 1.0) + fi * 2.1) * 0.6,
                              cos(uTime * 0.11 * (fi + 1.3) + fi) * 0.45);
                f += 0.06 / (dot(p - c, p - c) + 0.02);
            }
            float m = smoothstep(0.9, 1.4, f);
            col = mix(uC0, uC1, clamp(vTex.y * 0.8 + 0.1, 0.0, 1.0));
            col = mix(col, uC2, m);
            """,
        )
        Scene.MESH -> wrap(
            """
            vec2 q = vec2(fbm(p * 1.2 + uTime * 0.03), fbm(p * 1.2 - uTime * 0.025 + 5.2));
            float a = fbm(p * 0.9 + q * 1.5 + uTime * 0.02);
            col = mix(uC0, uC1, smoothstep(0.2, 0.8, a));
            col = mix(col, uC2, smoothstep(0.55, 0.95, q.x));
            col += (hash(vTex * uRes + fract(uTime)) - 0.5) * 0.03;
            """,
        )
        Scene.STARS -> wrap(
            """
            col = mix(uC0, uC0 * 0.6 + uC1 * 0.4, clamp(vTex.y, 0.0, 1.0));
            for (int l = 0; l < 3; l++) {
                float fl = float(l);
                vec2 q = p * (8.0 + fl * 6.0) + vec2(uTime * (0.02 + fl * 0.015), 0.0);
                vec2 id = floor(q);
                vec2 g = fract(q) - 0.5;
                float h = hash(id + fl * 13.0);
                vec2 o = vec2(hash(id + 3.1), hash(id + 7.7)) - 0.5;
                float d = length(g - o * 0.7);
                float r = 0.05 * (1.0 - fl * 0.2);
                float tw = 0.6 + 0.4 * sin(uTime * (1.0 + h * 3.0) + h * 6.28);
                col += mix(uC2, vec3(1.0), 0.6) * (1.0 - smoothstep(0.0, r, d)) * step(0.75, h) * tw;
            }
            """,
        )
    }
}
