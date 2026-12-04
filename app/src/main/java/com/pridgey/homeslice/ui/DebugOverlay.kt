package com.pridgey.homeslice.ui

import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import com.pridgey.homeslice.occlusion.LayoutPlan
import com.pridgey.homeslice.occlusion.WindowSnapshot

private val OCCLUDER = Color(0xFFFF8A3D)
private val OWN = Color(0xFF4ADE80)
private val OTHER = Color(0xFFC8C8C8)
private val AREA = Color(0xFF60A5FA)

/**
 * Draws what the launcher believes: orange = windows it is avoiding, green = its own
 * window, grey = everything else listed, dashed blue = the area it chose. Touches pass through.
 */
@Composable
fun DebugOverlay(plan: LayoutPlan, windows: List<WindowSnapshot>, ownPackage: String, serviceConnected: Boolean) {
    val paint = remember {
        Paint().apply {
            color = android.graphics.Color.WHITE
            textSize = 30f
            isAntiAlias = true
            setShadowLayer(4f, 0f, 0f, android.graphics.Color.BLACK)
        }
    }
    val occluderIds = remember(plan) { plan.occluders.map { it.id }.toSet() }

    Canvas(Modifier.fillMaxSize()) {
        windows.forEach { w ->
            val color = when {
                w.id in occluderIds -> OCCLUDER
                w.packageName == ownPackage -> OWN
                else -> OTHER
            }
            val (topLeft, size) = local(w.bounds, plan)
            if (w.id in occluderIds) drawRect(color.copy(alpha = 0.18f), topLeft, size)
            drawRect(color, topLeft, size, style = Stroke(width = 3f))
            label("#${w.id} ${w.typeName} L${w.layer} ${w.packageName ?: "?"}", topLeft + Offset(10f, 36f), paint)
        }
        val (areaTopLeft, areaSize) = local(plan.area, plan)
        drawRect(
            AREA,
            areaTopLeft,
            areaSize,
            style = Stroke(width = 6f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(28f, 14f))),
        )
        label(
            "tracking ${if (serviceConnected) "on" else "off"} · ${windows.size} windows · ${plan.mode}",
            Offset(areaTopLeft.x + 12f, areaTopLeft.y + areaSize.height - 20f),
            paint,
        )
    }
}

/** Screen rect -> this window's coordinates. */
private fun local(r: Rect, plan: LayoutPlan): Pair<Offset, Size> =
    Offset((r.left - plan.originX).toFloat(), (r.top - plan.originY).toFloat()) to
        Size(r.width().toFloat(), r.height().toFloat())

private fun DrawScope.label(text: String, at: Offset, paint: Paint) {
    drawContext.canvas.nativeCanvas.drawText(text, at.x, at.y, paint)
}
