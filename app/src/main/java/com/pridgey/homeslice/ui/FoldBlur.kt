package com.pridgey.homeslice.ui

import android.content.Context
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.wallpaper.WallpaperPlaylist

/** The hinge angle (0 shut, 180 flat), from the phone's hinge sensor, while Homeslice is open. */
object HingeAngle {
    @Volatile var angle = -1f
        private set
    @Volatile var updatedAt = 0L
        private set
    private var logged = false

    /** A reading from the last [ms] milliseconds, or null. */
    fun fresh(ms: Long = 400): Float? = angle.takeIf { it >= 0f && SystemClock.uptimeMillis() - updatedAt < ms }

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            angle = e.values[0]
            updatedAt = SystemClock.uptimeMillis()
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    fun start(context: Context) {
        val sm = context.getSystemService(SensorManager::class.java) ?: return
        val sensor = sm.getDefaultSensor(Sensor.TYPE_HINGE_ANGLE)
        if (!logged) {
            logged = true
            EventLog.log(EventLog.Tag.FOLD, if (sensor == null) "no hinge angle sensor: fold blur runs on a timer" else "hinge angle sensor: ${sensor.name}")
        }
        if (sensor != null) sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop(context: Context) {
        context.getSystemService(SensorManager::class.java)?.unregisterListener(listener)
    }
}

/** Follows the hinge while the launcher is in front and the fold blur is on. */
@Composable
fun TrackHinge(enabled: Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(enabled, lifecycle) {
        if (!enabled) return@DisposableEffect onDispose {}
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> HingeAngle.start(context)
                Lifecycle.Event.ON_STOP -> HingeAngle.stop(context)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            HingeAngle.stop(context)
        }
    }
}

/**
 * The fold blur in progress: how strong (0..1), and where the hinge is on screen. [axisY] means
 * the hinge runs across the screen (landscape); [hinge] is 0..1 along the axis (y counted down),
 * and [side] is which way the moving panel lies from it (+1 toward larger values).
 */
object FoldBlur {
    val strength = mutableFloatStateOf(0f)
    @Volatile var axisY = false
    @Volatile var hinge = 0.5f
    @Volatile var side = -1f

    /**
     * Where the hinge and moving panel are, for the screen now showing. Unfolded, the hinge is
     * down the middle and the left half swings; folded, the hinge is the cover screen's left
     * edge and its right edge leads. Both are then turned with the screen.
     */
    fun place(folded: Boolean, rotation: Int) {
        // Edges of the panel in its natural orientation, clockwise: 0 left, 1 top, 2 right, 3 bottom.
        // The inner screen's natural orientation is turned from how it's held open: its swinging
        // panel (the left half, held normally) is its natural bottom half. On the cover screen
        // the hinge is the natural left edge and the right edge leads.
        val naturalEdge = if (folded) 2 else 3
        val shift = when (rotation) {
            Surface.ROTATION_90 -> 3
            Surface.ROTATION_180 -> 2
            Surface.ROTATION_270 -> 1
            else -> 0
        }
        val edge = (naturalEdge + shift) % 4 // the moving edge on screen now
        axisY = edge == 1 || edge == 3
        side = if (edge == 2 || edge == 3) 1f else -1f
        hinge = if (folded) (if (side > 0f) 0f else 1f) else 0.5f
        EventLog.log(EventLog.Tag.FOLD, "fold blur placed: rotation $rotation, moving edge ${listOf("left", "top", "right", "bottom")[edge]}")
    }

    fun set(value: Float) {
        strength.floatValue = value
        InLauncherWallpaper.player?.command(
            WallpaperPlaylist.CMD_FOLD_BLUR, 0, 0,
            Bundle().apply {
                putFloat("strength", value)
                putBoolean("axisY", axisY)
                // The wallpaper counts y upward.
                putFloat("hinge", if (axisY) 1f - hinge else hinge)
                putFloat("side", if (axisY) -side else side)
            },
        )
    }
}

private const val FOLD_SHADER = """
uniform shader content;
uniform float2 size;
uniform float fold;
uniform float hinge;
uniform float side;
uniform float axisY;

float along(float2 p) { return mix(p.x / size.x, p.y / size.y, axisY); }

float foldD(float2 p) {
    float span = side > 0.0 ? 1.0 - hinge : hinge;
    return clamp((along(p) - hinge) * side / max(span, 0.001), 0.0, 1.0);
}

float2 warp(float2 p) {
    float d = foldD(p);
    float2 h = mix(float2(hinge * size.x, size.y * 0.5), float2(size.x * 0.5, hinge * size.y), axisY);
    // Stretch outward from the hinge along the fold, and a touch across it.
    float2 k = mix(float2(1.0 - fold * 0.16 * d, 1.0 - fold * 0.07 * d), float2(1.0 - fold * 0.07 * d, 1.0 - fold * 0.16 * d), axisY);
    return h + (p - h) * k;
}

half4 main(float2 p) {
    float d = foldD(p);
    float r = fold * d * d * d * 0.09 * mix(size.x, size.y, axisY);
    half4 c;
    if (r < 0.5) {
        c = content.eval(warp(p));
    } else {
        c = half4(0.0);
        for (int i = 0; i < 16; i++) {
            float a = float(i) * 2.39996;
            float rr = r * sqrt((float(i) + 0.5) / 16.0);
            c += content.eval(warp(p + float2(cos(a), sin(a)) * rr));
        }
        c /= 16.0;
    }
    float shade = 1.0 - fold * 0.55 * pow(d, 1.4);
    return half4(c.rgb * shade, c.a);
}
"""

/**
 * Applies the fold blur to everything inside: sharp at the hinge, softer, darker and slightly
 * stretched toward the moving edge. Needs Android 13 for the shader; older phones skip it.
 */
fun Modifier.foldBlur(): Modifier = composed {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@composed this
    val shader = remember { RuntimeShader(FOLD_SHADER) }
    val view = LocalView.current
    val offset = remember { FloatArray(2) }
    this
        .onGloballyPositioned { c ->
            val b = c.boundsInWindow()
            offset[0] = b.left
            offset[1] = b.top
        }
        .graphicsLayer {
            val s = FoldBlur.strength.floatValue
            if (s < 0.002f) {
                renderEffect = null
                return@graphicsLayer
            }
            // The hinge is placed on the whole window; convert it to this box.
            val winW = view.width.coerceAtLeast(1).toFloat()
            val winH = view.height.coerceAtLeast(1).toFloat()
            val local = if (FoldBlur.axisY) {
                (FoldBlur.hinge * winH - offset[1]) / size.height.coerceAtLeast(1f)
            } else {
                (FoldBlur.hinge * winW - offset[0]) / size.width.coerceAtLeast(1f)
            }
            shader.setFloatUniform("size", size.width, size.height)
            shader.setFloatUniform("fold", s)
            shader.setFloatUniform("hinge", local)
            shader.setFloatUniform("side", FoldBlur.side)
            shader.setFloatUniform("axisY", if (FoldBlur.axisY) 1f else 0f)
            renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
        }
}
