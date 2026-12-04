package com.pridgey.homeslice.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp

/**
 * Dark Material You colours taken from the wallpaper (minSdk 31 guarantees dynamic colour),
 * with the larger, rounder shapes of Material 3 Expressive.
 */
@Composable
fun LauncherTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = dynamicDarkColorScheme(LocalContext.current),
        shapes = Shapes(
            extraSmall = RoundedCornerShape(10.dp),
            small = RoundedCornerShape(14.dp),
            medium = RoundedCornerShape(20.dp),
            large = RoundedCornerShape(28.dp),
            extraLarge = RoundedCornerShape(36.dp),
        ),
        content = content,
    )
}

/** Spring-based motion, in the spirit of Material 3 Expressive. One place to tune the feel. */
object Motion {
    /** Drawer open/close: quick, settles without a visible bounce. */
    val drawer = spring<Float>(dampingRatio = 0.86f, stiffness = 420f)
    /** Content sliding into the free area when another window appears. */
    val area = spring<Offset>(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)
    /** Icon press: a small, lively squish. */
    val press = spring<Float>(dampingRatio = 0.55f, stiffness = 900f)
    /** Ordinary fades and small moves. */
    val gentle = spring<Float>(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow)
}

/** Text that sits directly on the wallpaper: white with a soft shadow, readable on anything. */
val OnWallpaperText = TextStyle(
    color = Color.White,
    shadow = Shadow(color = Color.Black.copy(alpha = 0.55f), offset = Offset(0f, 1.5f), blurRadius = 6f),
)
