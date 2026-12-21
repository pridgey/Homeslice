package com.pridgey.homeslice.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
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

    // Full-screen panels (settings, pickers, editors): a short rise on a spring, so opening and
    // closing feel the same everywhere and can be interrupted mid-way without a jump.
    private val rise = spring(dampingRatio = 0.9f, stiffness = 520f, visibilityThreshold = androidx.compose.ui.unit.IntOffset(1, 1))
    private val fade = spring<Float>(dampingRatio = 1f, stiffness = 700f)
    val tipSpring = spring(dampingRatio = 0.8f, stiffness = 420f, visibilityThreshold = androidx.compose.ui.unit.IntOffset(1, 1))
    val tipSpringSize = spring(dampingRatio = 0.85f, stiffness = 380f, visibilityThreshold = androidx.compose.ui.unit.IntSize(1, 1))
    val panelIn = androidx.compose.animation.slideInVertically(rise) { it / 14 } + androidx.compose.animation.fadeIn(fade)
    val panelOut = androidx.compose.animation.slideOutVertically(rise) { it / 14 } + androidx.compose.animation.fadeOut(fade)
    /** Sheets that come up from the bottom edge (customizing a widget). */
    val sheetIn = androidx.compose.animation.slideInVertically(rise) { it / 3 } + androidx.compose.animation.fadeIn(fade)
    val sheetOut = androidx.compose.animation.slideOutVertically(rise) { it / 3 } + androidx.compose.animation.fadeOut(fade)
}

/** Text that sits directly on the wallpaper: white with a soft shadow, readable on anything. */
val OnWallpaperText = TextStyle(
    color = Color.White,
    shadow = Shadow(color = Color.Black.copy(alpha = 0.55f), offset = Offset(0f, 1.5f), blurRadius = 6f),
)

/**
 * Tap and long-press with clear feedback on any background, including the wallpaper: a soft
 * highlight, a slight shrink that springs back, a light ripple, and a haptic tick on long-press.
 * With [tilt], it also leans toward your finger, like Windows Phone tiles.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun androidx.compose.ui.Modifier.pressable(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    shape: androidx.compose.ui.graphics.Shape = androidx.compose.ui.graphics.RectangleShape,
    highlight: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.14f),
    pressedScale: Float = 0.97f,
    tilt: Boolean = false,
): androidx.compose.ui.Modifier = composed {
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val spec = androidx.compose.animation.core.spring<Float>(dampingRatio = 0.6f, stiffness = 900f)
    val scale by androidx.compose.animation.core.animateFloatAsState(if (pressed) pressedScale else 1f, spec, label = "press-scale")
    val touch = androidx.compose.runtime.remember { floatArrayOf(0.5f, 0.5f) }
    val tiltX by androidx.compose.animation.core.animateFloatAsState(if (pressed && tilt) (touch[1] - 0.5f) * 14f else 0f, spec, label = "tilt-x")
    val tiltY by androidx.compose.animation.core.animateFloatAsState(if (pressed && tilt) (0.5f - touch[0]) * 14f else 0f, spec, label = "tilt-y")
    val glow by androidx.compose.animation.core.animateFloatAsState(if (pressed) 1f else 0f, androidx.compose.animation.core.tween(120), label = "press-glow")
    this
        .then(
            if (tilt) androidx.compose.ui.Modifier.pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    touch[0] = (down.position.x / size.width).coerceIn(0f, 1f)
                    touch[1] = (down.position.y / size.height).coerceIn(0f, 1f)
                }
            } else androidx.compose.ui.Modifier,
        )
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            rotationX = tiltX
            rotationY = tiltY
            cameraDistance = 12f * density
        }
        .clip(shape)
        .background(highlight.copy(alpha = highlight.alpha * glow), shape)
        .combinedClickable(
            interactionSource = interaction,
            indication = androidx.compose.material3.ripple(color = androidx.compose.ui.graphics.Color.White),
            onClick = onClick,
            onLongClick = onLongClick?.let { long ->
                {
                    haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    long()
                }
            },
        )
}
