package com.pridgey.homeslice.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import org.json.JSONObject

/** The container drawn behind a widget. */
enum class WidgetBackground(val label: String) {
    NONE("None"),
    GLASS("Glass"),
    SURFACE("Surface"),
    ACCENT("Accent"),
    TINT("Tint"),
    DARK("Dark"),
    LIGHT("Light"),
}

/**
 * How a widget is framed on the home screen. Applies to other apps' widgets and to
 * Homeslice's own, so a mixed home screen can share one consistent look.
 */
data class WidgetStyle(
    val background: WidgetBackground = WidgetBackground.NONE,
    /** 0..1, for the background only. */
    val backgroundAlpha: Float = 0.55f,
    /** Corner radius in dp; also clips the widget's own content, forcing round corners. */
    val corner: Int = 24,
    /** Space between the frame and the content, in dp. */
    val padding: Int = 8,
    /** Space around the frame inside its cells, in dp. */
    val margin: Int = 4,
    val outline: Boolean = false,
    val shadow: Boolean = false,
    /** 0.3..1, for the whole widget. */
    val opacity: Float = 1f,
    /** Content zoom for other apps' widgets, 0.5..1.5: below 1 fits more in, above 1 enlarges. */
    val scale: Float = 1f,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("bg", background.name)
        put("bgA", backgroundAlpha.toDouble())
        put("corner", corner)
        put("pad", padding)
        put("margin", margin)
        put("outline", outline)
        put("shadow", shadow)
        put("opacity", opacity.toDouble())
        put("scale", scale.toDouble())
    }

    companion object {
        val DEFAULT = WidgetStyle()

        fun fromJson(o: JSONObject?): WidgetStyle? = o?.let {
            runCatching {
                WidgetStyle(
                    background = WidgetBackground.valueOf(it.optString("bg", "NONE")),
                    backgroundAlpha = it.optDouble("bgA", 0.55).toFloat(),
                    corner = it.optInt("corner", 24),
                    padding = it.optInt("pad", 8),
                    margin = it.optInt("margin", 4),
                    outline = it.optBoolean("outline", false),
                    shadow = it.optBoolean("shadow", false),
                    opacity = it.optDouble("opacity", 1.0).toFloat(),
                    scale = it.optDouble("scale", 1.0).toFloat(),
                )
            }.getOrNull()
        }

        fun fromString(s: String): WidgetStyle? = if (s.isBlank()) null else runCatching { fromJson(JSONObject(s)) }.getOrNull()
    }
}

/** Draws [style]'s container around [content]. */
@Composable
fun WidgetFrame(style: WidgetStyle, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val shape = RoundedCornerShape(style.corner.dp)
    val scheme = MaterialTheme.colorScheme
    val base: Color? = when (style.background) {
        WidgetBackground.NONE -> null
        WidgetBackground.GLASS -> scheme.surfaceContainerHigh
        WidgetBackground.SURFACE -> scheme.surfaceContainer
        WidgetBackground.ACCENT -> scheme.primaryContainer
        WidgetBackground.TINT -> scheme.secondaryContainer
        WidgetBackground.DARK -> Color.Black
        WidgetBackground.LIGHT -> Color.White
    }
    Box(
        modifier
            .fillMaxSize()
            .padding(style.margin.dp)
            .graphicsLayer { alpha = style.opacity }
            .then(if (style.shadow && base != null) Modifier.shadow(10.dp, shape, clip = false) else Modifier)
            .clip(shape)
            .then(if (base != null) Modifier.background(base.copy(alpha = style.backgroundAlpha)) else Modifier)
            .then(
                when {
                    style.outline -> Modifier.border(1.dp, scheme.outline.copy(alpha = 0.6f), shape)
                    style.background == WidgetBackground.GLASS -> Modifier.border(1.dp, Color.White.copy(alpha = 0.12f), shape)
                    else -> Modifier
                },
            )
            .padding(style.padding.dp),
        content = content,
    )
}
