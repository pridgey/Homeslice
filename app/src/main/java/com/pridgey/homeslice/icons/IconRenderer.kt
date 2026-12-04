package com.pridgey.homeslice.icons

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import kotlin.math.roundToInt

/** How icons should look; built from settings. */
data class IconStyle(
    val shape: IconShape,
    val themed: Boolean,
    val wrapLegacy: Boolean,
)

/**
 * Turns an app's icon into a square bitmap in the chosen style.
 *
 * Adaptive icons are two layers (background and foreground) drawn larger than the visible
 * icon, so any shape can be cut from them. Themed icons use the app's monochrome layer,
 * tinted with wallpaper colours. Legacy icons can be placed on a shaped plate so they match.
 */
class IconRenderer(private val context: Context) {

    private val plate = Paint(Paint.ANTI_ALIAS_FLAG)

    fun render(icon: Drawable, sizePx: Int, style: IconStyle): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val size = sizePx.toFloat()

        if (icon is AdaptiveIconDrawable) {
            val monochrome = if (style.themed && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) icon.monochrome else null
            val path = style.shape.path(size)
            if (path == null && monochrome == null) {
                icon.setBounds(0, 0, sizePx, sizePx)
                icon.draw(canvas)
                return bitmap
            }
            val clip = path ?: icon.apply { setBounds(0, 0, sizePx, sizePx) }.iconMask
            // Layers are 108 dp for a 72 dp visible icon: 1/4 of the size extra on each side.
            val inset = (size / 4f).roundToInt()
            canvas.save()
            canvas.clipPath(clip)
            if (monochrome != null) {
                canvas.drawColor(themedBackground())
                monochrome.mutate().setTint(themedForeground())
                monochrome.setBounds(-inset, -inset, sizePx + inset, sizePx + inset)
                monochrome.draw(canvas)
            } else {
                icon.background?.let {
                    it.setBounds(-inset, -inset, sizePx + inset, sizePx + inset)
                    it.draw(canvas)
                }
                icon.foreground?.let {
                    it.setBounds(-inset, -inset, sizePx + inset, sizePx + inset)
                    it.draw(canvas)
                }
            }
            canvas.restore()
            return bitmap
        }

        val path = style.shape.path(size) ?: IconShape.SQUIRCLE.path(size)!!
        if (style.wrapLegacy || style.themed) {
            plate.color = if (style.themed) themedBackground() else Color.WHITE
            canvas.drawPath(path, plate)
            val inner = (size * 0.18f).roundToInt()
            icon.setBounds(inner, inner, sizePx - inner, sizePx - inner)
            icon.draw(canvas)
        } else {
            icon.setBounds(0, 0, sizePx, sizePx)
            icon.draw(canvas)
        }
        return bitmap
    }

    /** Icon packs are already designed; just draw them at size. */
    fun renderAsIs(icon: Drawable, sizePx: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        icon.setBounds(0, 0, sizePx, sizePx)
        icon.draw(Canvas(bitmap))
        return bitmap
    }

    // Material You tones from the wallpaper, as Pixel's dark themed icons use them.
    private fun themedForeground() = context.getColor(android.R.color.system_accent1_200)
    private fun themedBackground() = context.getColor(android.R.color.system_neutral1_800)
}
