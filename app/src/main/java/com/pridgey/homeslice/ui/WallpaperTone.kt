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
data class Tone(
    val dark: Boolean,
    val text: Color,
    val shadow: Shadow?,
    val accent: Color = Color(0xFFFFB74D),
    /** How busy (textured, high-contrast) the picture is, 0 calm to 1 very busy. */
    val busy: Float = 0f,
)

/** What a wallpaper measures as: brightness, overall tint, its most vivid colour, busyness. */
private data class Reading(val luma: Float, val tint: Color, val vivid: Color?, val busy: Float)

object WallpaperTone {
    val tone = MutableStateFlow(light(Color.White))

    private fun light(tint: Color, vivid: Color? = null, busy: Float = 0f) = Tone(
        dark = false,
        // Off-white with a hint of the wallpaper's colour.
        text = lerp(Color.White, tint, 0.06f),
        // Busier pictures get a tighter, darker shadow: it outlines letters instead of glowing.
        shadow = Shadow(
            color = Color.Black.copy(alpha = 0.30f + 0.30f * busy),
            offset = Offset(0f, 1f + busy),
            blurRadius = 14f - 6f * busy,
        ),
        accent = accentFrom(vivid ?: tint, dark = false),
        busy = busy,
    )

    /** A lively version of the wallpaper's colour that reads on it. */
    private fun accentFrom(tint: Color, dark: Boolean): Color {
        val hsl = FloatArray(3)
        androidx.core.graphics.ColorUtils.colorToHSL(tint.toArgb(), hsl)
        // A grey picture with nothing vivid in it still gets a warm accent rather than more grey.
        if (hsl[1] < 0.12f) {
            hsl[0] = 36f
            hsl[1] = 0.9f
        } else {
            hsl[1] = hsl[1].coerceIn(0.6f, 0.9f)
        }
        hsl[2] = if (dark) 0.34f else 0.70f
        return Color(androidx.core.graphics.ColorUtils.HSLToColor(hsl))
    }

    private fun dark(tint: Color, vivid: Color? = null, busy: Float = 0f): Tone {
        val hsl = FloatArray(3)
        androidx.core.graphics.ColorUtils.colorToHSL(tint.toArgb(), hsl)
        hsl[1] = hsl[1].coerceAtMost(0.4f)
        hsl[2] = 0.13f
        return Tone(
            dark = true,
            text = Color(androidx.core.graphics.ColorUtils.HSLToColor(hsl)),
            // On busy light pictures a faint light halo separates dark letters from the texture.
            shadow = if (busy > 0.3f) Shadow(Color.White.copy(alpha = 0.35f * busy), Offset.Zero, 10f) else null,
            accent = accentFrom(vivid ?: tint, dark = true),
            busy = busy,
        )
    }

    /** Measures the wallpaper behind Homeslice now and picks the tone. */
    suspend fun refresh(context: Context, s: LauncherSettings) {
        val next = withContext(Dispatchers.IO) {
            runCatching {
                if (s.wallpaperMode.value == "OFF") return@runCatching systemTone(context)
                val items = WallpaperPlaylist.parse(s.wallpaperItems.value)
                val item = items.getOrNull(s.wallpaperIndex.value.mod(items.size.coerceAtLeast(1))) ?: WallpaperPlaylist.DEFAULT
                // Measure the wallpaper as it's shown: with its look's colours and dim.
                val look = item.look ?: com.pridgey.homeslice.wallpaper.Look.parse(s.wallpaperLook.value)
                val dim = look.dim ?: s.wallpaperDim.value
                val accent = runCatching { context.getColor(android.R.color.system_accent1_300) }.getOrDefault(0xFFFFB74D.toInt())
                fun styled(b: android.graphics.Bitmap): android.graphics.Bitmap {
                    if (look.colourOnly() == com.pridgey.homeslice.wallpaper.Look()) return b
                    val soft = if (b.config == android.graphics.Bitmap.Config.HARDWARE) b.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else b
                    val out = android.graphics.Bitmap.createBitmap(soft.width, soft.height, android.graphics.Bitmap.Config.ARGB_8888)
                    android.graphics.Canvas(out).drawBitmap(soft, 0f, 0f, android.graphics.Paint().apply {
                        colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix(com.pridgey.homeslice.wallpaper.ColourFx.matrix(look, accent)))
                    })
                    return out
                }
                val r = when (item.kind) {
                    WallpaperKind.SCENE -> {
                        val colors = if (item.palette == Palette.SYSTEM) {
                            intArrayOf(
                                context.getColor(android.R.color.system_neutral1_900),
                                context.getColor(android.R.color.system_accent1_600),
                                context.getColor(android.R.color.system_accent3_300),
                            )
                        } else item.palette.colors
                        Reading(colors.map { luma(it) }.average().toFloat(), Color(colors[1]), Color(colors[1]), 0.15f)
                    }
                    else -> com.pridgey.homeslice.wallpaper.WallpaperSources.displayUri(context, item)
                        ?.let { MediaThumbs.load(context, Uri.parse(it), 128) }?.let { measure(styled(it.asAndroidBitmap())) }
                        ?: Reading(0.3f, Color.White, null, 0.3f)
                }
                // Dimming calms a picture down as well as darkening it.
                pick(r.luma * (1f - dim), r.tint, r.vivid, r.busy * (1f - dim))
            }.onFailure { EventLog.log(EventLog.Tag.WALL, "couldn't measure the wallpaper: $it") }.getOrNull()
        }
        if (next != null) tone.value = next
    }

    /** Dark text only on clearly bright wallpapers; in-between ones keep light text. */
    private fun pick(luma: Float, tint: Color, vivid: Color?, busy: Float) =
        if (luma > 0.6f) dark(tint, vivid, busy) else light(tint, vivid, busy)

    /**
     * Brightness, colour, most vivid colour and busyness of a picture. Busyness is how much
     * neighbouring pixels differ (rock, foliage, crowds score high; sky and gradients low).
     */
    private fun measure(bitmap: Bitmap): Reading {
        val soft = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
        val n0 = 48
        val grid = Bitmap.createScaledBitmap(soft, n0, n0, true)
        val all = IntArray(n0 * n0).also { grid.getPixels(it, 0, n0, 0, 0, n0, n0) }
        var diff = 0f
        for (y in 0 until n0) for (x in 0 until n0) {
            val c = luma(all[y * n0 + x])
            if (x + 1 < n0) diff += abs(c - luma(all[y * n0 + x + 1]))
            if (y + 1 < n0) diff += abs(c - luma(all[(y + 1) * n0 + x]))
        }
        val texture = diff / (2f * n0 * (n0 - 1))
        val busy = ((texture - 0.03f) / 0.07f).coerceIn(0f, 1f)
        val vivid = vividColor(all)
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
        return Reading(l / n, Color(r / n / 255f, g / n / 255f, b / n / 255f), vivid, busy)
    }

    /**
     * The picture's standout colour: the hue with the most saturated weight, if enough of the
     * picture has it (a yellow shirt in a grey canyon counts; a few stray pixels don't).
     */
    private fun vividColor(px: IntArray): Color? {
        val buckets = 18
        val weight = FloatArray(buckets)
        val sumR = FloatArray(buckets)
        val sumG = FloatArray(buckets)
        val sumB = FloatArray(buckets)
        val hsl = FloatArray(3)
        for (c in px) {
            androidx.core.graphics.ColorUtils.colorToHSL(c, hsl)
            if (hsl[1] < 0.28f || hsl[2] < 0.15f || hsl[2] > 0.9f) continue
            val i = ((hsl[0] / 360f) * buckets).toInt().coerceIn(0, buckets - 1)
            val w = hsl[1] * hsl[1]
            weight[i] += w
            sumR[i] += w * ((c shr 16) and 0xFF)
            sumG[i] += w * ((c shr 8) and 0xFF)
            sumB[i] += w * (c and 0xFF)
        }
        // Neighbouring buckets count together, so a hue on a boundary isn't split in half.
        var best = -1
        var bestW = 0f
        for (i in 0 until buckets) {
            val w = weight[i] + 0.5f * (weight[(i + 1) % buckets] + weight[(i + buckets - 1) % buckets])
            if (w > bestW) { bestW = w; best = i }
        }
        if (best < 0 || bestW < px.size * 0.012f) return null
        val w = weight[best]
        return Color(sumR[best] / w / 255f, sumG[best] / w / 255f, sumB[best] / w / 255f)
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
