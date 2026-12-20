package com.pridgey.homeslice.wallpaper

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs

/**
 * Tilt and room light for the wallpaper.
 *
 * Tilt reads the phone's orientation and reports how far it has turned from where it's been
 * resting (-1..1 on each axis). The resting point follows slowly, so the picture only moves
 * with the motion of your hand and settles back when you hold still at any angle.
 *
 * Room light turns lux into a gentle extra dim and warmth in the dark (0 in daylight).
 */
class MotionSensors {
    private var tiltOn = false
    private var lightOn = false
    private var onTilt: (Float, Float) -> Unit = { _, _ -> }
    private var onLight: (Float, Float) -> Unit = { _, _ -> }

    private var restPitch = Float.NaN
    private var restRoll = 0f
    private var sx = 0f
    private var sy = 0f
    private var lux = Float.NaN
    private val rot = FloatArray(9)
    private val angles = FloatArray(3)

    private val tiltListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            SensorManager.getRotationMatrixFromVector(rot, e.values)
            SensorManager.getOrientation(rot, angles)
            val pitch = angles[1]
            val roll = angles[2]
            if (restPitch.isNaN()) {
                restPitch = pitch
                restRoll = roll
            }
            // The rest point drifts toward the current angle (about a 2 s lag).
            restPitch += (pitch - restPitch) * 0.02f
            restRoll += (roll - restRoll) * 0.02f
            val x = ((roll - restRoll) / 0.35f).coerceIn(-1f, 1f)
            val y = ((pitch - restPitch) / 0.35f).coerceIn(-1f, 1f)
            // Smooth out sensor jitter.
            val nx = sx + (x - sx) * 0.25f
            val ny = sy + (y - sy) * 0.25f
            if (abs(nx - sx) > 0.002f || abs(ny - sy) > 0.002f) {
                sx = nx
                sy = ny
                onTilt(-sx, sy)
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    private val lightListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            val v = e.values[0].coerceAtLeast(0f)
            lux = if (lux.isNaN()) v else lux + (v - lux) * 0.15f
            // Pitch dark: a quarter dimmer and noticeably warmer; a dim room: a little of each.
            val dark = when {
                lux < 3f -> 1f
                lux < 40f -> 1f - (lux - 3f) / 37f
                else -> 0f
            }
            onLight(0.25f * dark, 0.9f * dark)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    fun update(context: Context, tilt: Boolean, light: Boolean, onTilt: (Float, Float) -> Unit, onLight: (Float, Float) -> Unit) {
        this.onTilt = onTilt
        this.onLight = onLight
        val sm = context.getSystemService(SensorManager::class.java) ?: return
        if (tilt != tiltOn) {
            tiltOn = tilt
            if (tilt) {
                restPitch = Float.NaN
                val s = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
                if (s != null) sm.registerListener(tiltListener, s, SensorManager.SENSOR_DELAY_GAME)
            } else {
                sm.unregisterListener(tiltListener)
                sx = 0f
                sy = 0f
                onTilt(0f, 0f)
            }
        }
        if (light != lightOn) {
            lightOn = light
            if (light) {
                sm.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { sm.registerListener(lightListener, it, SensorManager.SENSOR_DELAY_NORMAL) }
            } else {
                sm.unregisterListener(lightListener)
                lux = Float.NaN
                onLight(0f, 0f)
            }
        }
    }

    fun stop(context: Context) {
        context.getSystemService(SensorManager::class.java)?.let {
            it.unregisterListener(tiltListener)
            it.unregisterListener(lightListener)
        }
        tiltOn = false
        lightOn = false
    }
}
