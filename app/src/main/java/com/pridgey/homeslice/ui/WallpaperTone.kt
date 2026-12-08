package com.pridgey.homeslice.ui

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.settings.LauncherSettings
import com.pridgey.homeslice.wallpaper.Palette
import com.pridgey.homeslice.wallpaper.WallpaperKind
import com.pridgey.homeslice.wallpaper.WallpaperPlaylist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * The colour text should be on the current wallpaper: one choice per wallpaper (light or dark),
 * tinted by the wallpaper's own colour so it sits in the picture instead of on top of it.
 */
data class Tone(val dark: Boolean, val text: Color, val shadow: Shadow?, val accent: Color = Color(0xFFFFB74D))

object WallpaperTone {
    val tone = MutableStateFlow(light(Color.White))

    private fun light(tint: Color) = Tone(
        dark = false,
        // Off-white with a hint of the wallpaper's colour.
        text = lerp(Color.White, tint, 0.08f),
        shadow = Shadow(color = Color.Black.copy(alpha = 0.32f), offset = Offset(0f, 1f), blurRadius = 14f),
        accent = accentFrom(tint, dark = false),
    )

    /** A lively version of the wallpaper's colour that reads on it. */
    private fun accentFrom(tint: Color, dark: Boolean): Color {
        val hsl = FloatArray(3)
        androidx.core.graphics.ColorUtils.colorToHSL(tint.toArgb(), hsl)
        hsl[1] = if (hsl[1] < 0.12f) 0.0f else hsl[1].coerceIn(0.55f, 0.85f) // greys stay neutral
        hsl[2] = if (dark) 0.32f else 0.72f
        return Color(androidx.core.graphics.ColorUtils.HSLToColor(hsl))
    }

    private fun dark(tint: Color): Tone {
        val hsl = FloatArray(3)
        androidx.core.graphics.ColorUtils.colorToHSL(tint.toArgb(), hsl)
        hsl[1] = hsl[1].coerceAtMost(0.4f)
        hsl[2] = 0.13f
        return Tone(dark = true, text = Color(androidx.core.graphics.ColorUtils.HSLToColor(hsl)), shadow = null, accent = accentFrom(tint, dark = true))
    }

    /** Measures the wallpaper behind Homeslice now and picks the tone. */
    suspend fun refresh(context: Context, s: LauncherSettings) {
        val next = withContext(Dispatchers.IO) {
            runCatching {
                if (s.wallpaperMode.value == "OFF") return@runCatching systemTone(context)
                val items = WallpaperPlaylist.parse(s.wallpaperItems.value)
                val item = items.getOrNull(s.wallpaperIndex.value.mod(items.size.coerceAtLeast(1))) ?: WallpaperPlaylist.DEFAULT
                val dim = s.wallpaperDim.value
                val (luma, tint) = when (item.kind) {
                    WallpaperKind.SCENE -> {
                        val colors = if (item.palette == Palette.SYSTEM) {
                            intArrayOf(
                                context.getColor(android.R.color.system_neutral1_900),
                                context.getColor(android.R.color.system_accent1_600),
                                context.getColor(android.R.color.system_accent3_300),
                            )
                        } else item.palette.colors
                        colors.map { luma(it) }.average().toFloat() to Color(colors[1])
                    }
                    else -> item.uri?.let { MediaThumbs.load(context, Uri.parse(it), 128) }?.let { measure(it.asAndroidBitmap()) }
                        ?: (0.3f to Color.White)
                }
                pick(luma * (1f - dim), tint)
            }.onFailure { EventLog.log(EventLog.Tag.WALL, "couldn't measure the wallpaper: $it") }.getOrNull()
        }
        if (next != null) tone.value = next
    }

    /** Dark text only on clearly bright wallpapers; in-between ones keep light text. */
    private fun pick(luma: Float, tint: Color) = if (luma > 0.6f) dark(tint) else light(tint)

    /** Average brightness and colour of a picture. */
    private fun measure(bitmap: Bitmap): Pair<Float, Color> {
        val soft = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
        val small = Bitmap.createScaledBitmap(soft, 24, 24, true)
        val px = IntArray(24 * 24).also { small.getPixels(it, 0, 24, 0, 0, 24, 24) }
        var l = 0f
        var r = 0f
        var g = 0f
        var b = 0f
        for (c in px) {
            l += luma(c)
            r += (c shr 16) and 0xFF
            g += (c shr 8) and 0xFF
            b += c and 0xFF
        }
        val n = px.size.toFloat()
        return l / n to Color(r / n / 255f, g / n / 255f, b / n / 255f)
    }

    private fun luma(c: Int): Float {
        val r = ((c shr 16) and 0xFF) / 255f
        val g = ((c shr 8) and 0xFF) / 255f
        val b = (c and 0xFF) / 255f
        return 0.2126f * r + 0.7152f * g + 0.0722f * b
    }

    private fun systemTone(context: Context): Tone {
        val colors = WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        val tint = colors?.primaryColor?.toArgb()?.let { Color(it) } ?: Color.White
        val darkText = colors != null && (colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0
        return if (darkText) dark(tint) else light(tint)
    }
}

/**
 * Text drawn straight on the wallpaper, in the wallpaper's tone (or the one chosen in settings).
 * Labels get a medium weight, which reads better on photos than a heavier shadow.
 */
@Composable
fun WText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    textAlign: TextAlign? = null,
) {
    val s = LocalActions.current.app.settings
    val mode by s.wallpaperTextMode.state.collectAsStateWithLifecycle()
    val auto by WallpaperTone.tone.collectAsStateWithLifecycle()
    val tone = when (mode) {
        "LIGHT" -> if (auto.dark) Tone(false, Color(0xFFF7F7F9), Shadow(Color.Black.copy(alpha = 0.32f), Offset(0f, 1f), 14f)) else auto
        "DARK" -> if (!auto.dark) Tone(true, Color(0xFF17181C), null) else auto
        else -> auto
    }
    val animated by animateColorAsState(tone.text, tween(500), label = "wallpaper-text")
    Text(
        text,
        style = style.copy(
            color = if (color != Color.Unspecified) color else animated,
            shadow = if (color == Color.Unspecified) tone.shadow else shadowFor(color),
        ),
        fontWeight = fontWeight ?: style.fontWeight ?: FontWeight.Medium,
        maxLines = maxLines,
        overflow = overflow,
        textAlign = textAlign,
        modifier = modifier,
    )
}

/** A shadow that suits text of [color]: soft and dark under light text, none under dark text. */
fun shadowFor(color: Color): Shadow? =
    if (color.luminance() > 0.45f) Shadow(Color.Black.copy(alpha = 0.32f), Offset(0f, 1f), 14f) else null

/** Counts presses of Home, so parts of the home screen can reset themselves. */
object HomeSignals {
    val presses = MutableStateFlow(0)
}
