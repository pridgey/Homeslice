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
 * How bright the wallpaper is, region by region, so text on it can pick a colour that reads:
 * white with a shadow over dark parts, near-black with a soft glow over bright parts.
 */
class LumaMap(
    private val cols: Int,
    private val rows: Int,
    private val values: FloatArray,
    /** The picture's width / height; it's shown centre-cropped, like the wallpaper. */
    private val aspect: Float,
) {
    /** Average brightness (0 dark … 1 bright) behind [r], a rect in a [ww]x[wh] window. */
    fun luma(r: Rect, ww: Float, wh: Float): Float {
        if (cols == 1 && rows == 1) return values[0]
        val screen = ww / wh.coerceAtLeast(1f)
        val fx = if (aspect > screen) screen / aspect else 1f
        val fy = if (aspect > screen) 1f else aspect / screen
        fun col(x: Float) = ((0.5f + (x / ww - 0.5f) * fx) * cols).toInt().coerceIn(0, cols - 1)
        fun row(y: Float) = ((0.5f + (y / wh - 0.5f) * fy) * rows).toInt().coerceIn(0, rows - 1)
        var sum = 0f
        var n = 0
        for (cy in row(r.top)..row(r.bottom)) for (cx in col(r.left)..col(r.right)) {
            sum += values[cy * cols + cx]
            n++
        }
        return if (n == 0) 0.3f else sum / n
    }

    companion object {
        fun uniform(l: Float) = LumaMap(1, 1, floatArrayOf(l), 1f)

        fun of(bitmap: Bitmap, dim: Float): LumaMap {
            val soft = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
            val aspect = soft.width.toFloat() / soft.height.coerceAtLeast(1)
            val cols = 24
            val rows = (24 / aspect).toInt().coerceIn(8, 64)
            val small = Bitmap.createScaledBitmap(soft, cols, rows, true)
            val px = IntArray(cols * rows).also { small.getPixels(it, 0, cols, 0, 0, cols, rows) }
            val values = FloatArray(px.size) { i -> luma(px[i]) * (1f - dim) }
            return LumaMap(cols, rows, values, aspect)
        }

        fun luma(c: Int): Float {
            val r = ((c shr 16) and 0xFF) / 255f
            val g = ((c shr 8) and 0xFF) / 255f
            val b = (c and 0xFF) / 255f
            return 0.2126f * r + 0.7152f * g + 0.0722f * b
        }
    }
}

object WallpaperTone {
    val map = MutableStateFlow<LumaMap?>(null)

    /** Works out the brightness map for whatever wallpaper is behind Homeslice now. */
    suspend fun refresh(context: Context, s: LauncherSettings) {
        val next = withContext(Dispatchers.IO) {
            runCatching {
                if (s.wallpaperMode.value == "OFF") return@runCatching systemTone(context)
                val items = WallpaperPlaylist.parse(s.wallpaperItems.value)
                val item = items.getOrNull(s.wallpaperIndex.value.mod(items.size.coerceAtLeast(1))) ?: WallpaperPlaylist.DEFAULT
                val dim = s.wallpaperDim.value
                when (item.kind) {
                    WallpaperKind.SCENE -> {
                        val colors = if (item.palette == Palette.SYSTEM) {
                            intArrayOf(
                                context.getColor(android.R.color.system_neutral1_900),
                                context.getColor(android.R.color.system_accent1_600),
                                context.getColor(android.R.color.system_accent3_300),
                            )
                        } else item.palette.colors
                        LumaMap.uniform(colors.map { LumaMap.luma(it) }.average().toFloat() * (1f - dim))
                    }
                    else -> item.uri?.let { MediaThumbs.load(context, Uri.parse(it), 256) }
                        ?.let { LumaMap.of(it.asAndroidBitmap(), dim) }
                        ?: LumaMap.uniform(0.3f)
                }
            }.onFailure { EventLog.log(EventLog.Tag.WALL, "couldn't measure wallpaper brightness: $it") }.getOrNull()
        }
        map.value = next
    }

    private fun systemTone(context: Context): LumaMap {
        val colors = WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        val darkText = colors != null && (colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0
        return LumaMap.uniform(if (darkText) 0.8f else 0.25f)
    }
}

private val LightOnDark = Shadow(color = Color.Black.copy(alpha = 0.55f), offset = Offset(0f, 1.5f), blurRadius = 6f)
private val DarkOnLight = Shadow(color = Color.White.copy(alpha = 0.6f), offset = Offset(0f, 1f), blurRadius = 10f)

/**
 * Text drawn straight on the wallpaper. With "Text on the wallpaper: Automatic" it looks at the
 * wallpaper right behind itself and switches between light and dark, fading between them.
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
    val map by WallpaperTone.map.collectAsStateWithLifecycle()
    val window = LocalItemPositions.current
    var bounds by remember { mutableStateOf<Rect?>(null) }
    val dark = when (mode) {
        "LIGHT" -> false
        "DARK" -> true
        else -> {
            val b = bounds
            val m = map
            b != null && m != null && m.luma(b, window.windowW, window.windowH) > 0.6f
        }
    }
    val auto by animateColorAsState(if (dark) Color(0xFF16171B) else Color.White, tween(400), label = "wallpaper-text")
    Text(
        text,
        style = style.copy(color = if (color != Color.Unspecified) color else auto, shadow = if (dark) DarkOnLight else LightOnDark),
        fontWeight = fontWeight,
        maxLines = maxLines,
        overflow = overflow,
        textAlign = textAlign,
        modifier = modifier.onGloballyPositioned { c ->
            val r = c.boundsInRoot()
            val old = bounds
            // Only re-check after a real move, so scrolling doesn't churn.
            if (old == null || abs(old.top - r.top) > 24f || abs(old.left - r.left) > 24f || abs(old.width - r.width) > 24f) bounds = r
        },
    )
}
