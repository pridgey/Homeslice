package com.pridgey.homeslice.icons

import android.graphics.Path
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin

/** Shapes adaptive icons are cut to. SYSTEM keeps the phone's own mask. */
enum class IconShape(val label: String) {
    SYSTEM("System"),
    CIRCLE("Circle"),
    SQUIRCLE("Squircle"),
    ROUNDED("Rounded"),
    SQUARE("Square"),
    TEARDROP("Teardrop"),
    PEBBLE("Pebble"),
    ;

    /** The shape filling a [size] x [size] square, or null for SYSTEM. */
    fun path(size: Float): Path? {
        val rect = RectF(0f, 0f, size, size)
        return when (this) {
            SYSTEM -> null
            CIRCLE -> Path().apply { addOval(rect, Path.Direction.CW) }
            SQUIRCLE -> superellipse(size, 4.0)
            ROUNDED -> Path().apply { addRoundRect(rect, size * 0.24f, size * 0.24f, Path.Direction.CW) }
            SQUARE -> Path().apply { addRoundRect(rect, size * 0.08f, size * 0.08f, Path.Direction.CW) }
            TEARDROP -> {
                val r = size * 0.5f
                val small = size * 0.14f
                // Corner radii: top-left, top-right, bottom-right, bottom-left (x, y each).
                Path().apply { addRoundRect(rect, floatArrayOf(r, r, r, r, small, small, r, r), Path.Direction.CW) }
            }
            PEBBLE -> superellipse(size, 2.6)
        }
    }

    private fun superellipse(size: Float, n: Double): Path {
        val half = size / 2f
        val exponent = 2.0 / n
        val path = Path()
        val steps = 96
        for (i in 0..steps) {
            val t = 2 * Math.PI * i / steps
            val c = cos(t)
            val s = sin(t)
            val x = half + half * (sign(c) * Math.pow(abs(c), exponent)).toFloat()
            val y = half + half * (sign(s) * Math.pow(abs(s), exponent)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return path
    }

    companion object {
        fun fromName(name: String): IconShape = entries.firstOrNull { it.name == name } ?: SQUIRCLE
    }
}
