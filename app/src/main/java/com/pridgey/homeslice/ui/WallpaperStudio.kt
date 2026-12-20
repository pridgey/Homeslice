package com.pridgey.homeslice.ui

import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.settings.LauncherSettings
import com.pridgey.homeslice.wallpaper.ColourFx
import com.pridgey.homeslice.wallpaper.Effect
import com.pridgey.homeslice.wallpaper.Frame
import com.pridgey.homeslice.wallpaper.Look
import com.pridgey.homeslice.wallpaper.Shape
import com.pridgey.homeslice.wallpaper.WallpaperItem
import com.pridgey.homeslice.wallpaper.WallpaperKind
import com.pridgey.homeslice.wallpaper.WallpaperPlaylist
import com.pridgey.homeslice.wallpaper.WallpaperSources
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.roundToInt

/**
 * The Wallpaper Studio: edits a wallpaper's look on the real wallpaper, full screen, with the
 * home screen out of the way. [itemId] null edits the shared look.
 */
object WallpaperStudio {
    data class Target(val itemId: Long?)

    val target = MutableStateFlow<Target?>(null)

    fun open(settings: LauncherSettings, itemId: Long?) {
        if (itemId != null) WallpaperPlaylist.showNow(settings, itemId)
        target.value = Target(itemId)
    }
}

private enum class StudioTab(val label: String) { LOOKS("Looks"), ADJUST("Adjust"), FRAME("Frame") }

/** Sends a look to the wallpaper to show while editing (null goes back to the saved one). */
private fun previewOnWallpaper(id: Long, look: Look?) {
    InLauncherWallpaper.player?.command(
        WallpaperPlaylist.CMD_LOOK, 0, 0,
        Bundle().apply {
            putLong("id", id)
            look?.let { putString("look", it.toJson().toString()) }
        },
    )
}

@Composable
fun WallpaperStudioHost(onClosed: () -> Unit) {
    val target by WallpaperStudio.target.collectAsStateWithLifecycle()
    AnimatedVisibility(
        visible = target != null,
        enter = fadeIn(tween(220)),
        exit = fadeOut(tween(180)),
    ) {
        val t = target ?: return@AnimatedVisibility
        StudioScreen(t, onClose = {
            WallpaperStudio.target.value = null
            onClosed()
        })
    }
}

@Composable
private fun StudioScreen(target: WallpaperStudio.Target, onClose: () -> Unit) {
    val actions = LocalActions.current
    val s = actions.app.settings
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val view = LocalView.current
    val itemsJson by s.wallpaperItems.state.collectAsStateWithLifecycle()
    val index by s.wallpaperIndex.state.collectAsStateWithLifecycle()
    val sharedJson by s.wallpaperLook.state.collectAsStateWithLifecycle()
    val items = remember(itemsJson) { WallpaperPlaylist.parse(itemsJson) }
    val showing = items.getOrNull(index.mod(items.size.coerceAtLeast(1)))
    val item: WallpaperItem? = target.itemId?.let { id -> items.firstOrNull { it.id == id } } ?: if (target.itemId == null) showing else null
    val shared = remember(sharedJson) { Look.parse(sharedJson) }
    val editingShared = target.itemId == null
    // The item the preview shows on: for the shared look, only one that uses it.
    val previewTarget = if (editingShared) showing?.takeIf { it.look == null } else item

    val start = remember(target) { if (editingShared) shared else item?.look ?: shared }
    var look by remember(target) { mutableStateOf(start) }
    var ownLook by remember(target) { mutableStateOf(!editingShared && item?.look != null) }
    var tab by remember { mutableStateOf(StudioTab.LOOKS) }
    var sheetHidden by remember { mutableStateOf(false) }
    val shape = Shape.of(view.width, view.height)

    // Every change shows straight away on the wallpaper; leaving ends the preview.
    LaunchedEffect(look, previewTarget?.id) { previewTarget?.let { previewOnWallpaper(it.id, look) } }
    DisposableEffect(previewTarget?.id) { onDispose { previewTarget?.let { previewOnWallpaper(it.id, null) } } }

    fun save() {
        if (editingShared) s.wallpaperLook.set(look.colourOnly().toJson().toString())
        else item?.let { WallpaperPlaylist.setLook(s, it.id, look.takeUnless { l -> !ownLook && l == shared }) }
        onClose()
    }
    BackHandler { onClose() }

    fun change(f: (Look) -> Look) {
        look = f(look)
        if (!editingShared) ownLook = true
    }

    Box(Modifier.fillMaxSize()) {
        // ---- The wallpaper itself: pinch and drag to frame, double-tap to reset ----
        val frame = look.frame(shape)
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(shape, editingShared) {
                    if (editingShared) return@pointerInput
                    detectTransformGestures { _, pan, zoom, _ ->
                        val f0 = look.frame(shape)
                        val z = (f0.zoom * zoom).coerceIn(1f, 4f)
                        val room = (0.5f - 0.5f / z).coerceAtLeast(0.0001f)
                        val x = if (z <= 1.001f) 0f else (f0.x - (pan.x / size.width) / (z * room)).coerceIn(-1f, 1f)
                        val y = if (z <= 1.001f) 0f else (f0.y - (pan.y / size.height) / (z * room)).coerceIn(-1f, 1f)
                        change { it.withFrame(shape, Frame(z, x, y)) }
                    }
                }
                .pointerInput(shape) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (!editingShared) {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                change { it.withFrame(shape, Frame()) }
                            }
                        },
                        onTap = { sheetHidden = !sheetHidden },
                    )
                },
        )

        // ---- Top bar ----
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassButton("Cancel", onClose)
            Spacer(Modifier.weight(1f))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (editingShared) "Shared look" else "Edit wallpaper",
                    color = Color.White, style = MaterialTheme.typography.titleMedium.copy(shadow = shadowFor(Color.White)),
                )
                if (!editingShared && frame != Frame()) {
                    Text(
                        "${shape.label} · ${(frame.zoom * 100).roundToInt()}%",
                        color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium.copy(shadow = shadowFor(Color.White)),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            GlassButton("Done", { save() }, primary = true)
        }

        // ---- The editing sheet ----
        AnimatedVisibility(
            visible = !sheetHidden,
            enter = slideInVertically(tween(260)) { it / 2 } + fadeIn(tween(200)),
            exit = slideOutVertically(tween(200)) { it / 2 } + fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
                modifier = Modifier.fillMaxWidth().widthIn(max = 760.dp),
            ) {
                Column(Modifier.navigationBarsPadding().padding(top = 10.dp, bottom = 6.dp)) {
                    // Handle; tap the wallpaper to hide the sheet and see it whole.
                    Box(
                        Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)),
                    )
                    when {
                        editingShared && showing?.look != null -> Note("The wallpaper on screen has its own look, so it won't change here. The shared look is for every wallpaper without one.")
                        editingShared -> Note("For every wallpaper without its own look. Framing is set per wallpaper.")
                        else -> Unit
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StudioTab.entries.filter { !(editingShared && it == StudioTab.FRAME) }.forEach { t ->
                            FilterChip(selected = tab == t, onClick = { tab = t }, label = { Text(t.label) })
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(250.dp)) {
                        when (tab) {
                            StudioTab.LOOKS -> LooksTab(previewTarget ?: item ?: showing, look, ::change)
                            StudioTab.ADJUST -> AdjustTab(look, s, ::change)
                            StudioTab.FRAME -> FrameTab(look, shape, ::change)
                        }
                    }
                    // ---- Footer ----
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = {
                            look = if (editingShared) Look() else Look(frames = look.frames)
                        }) { Text("Reset look") }
                        if (!editingShared) {
                            TextButton(onClick = {
                                WallpaperPlaylist.applyLookToAll(s, look)
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onClose()
                            }) { Text("Use for all") }
                            Spacer(Modifier.weight(1f))
                            if (ownLook) {
                                TextButton(onClick = {
                                    look = shared.copy(frames = look.frames)
                                    ownLook = false
                                }) { Text("Use shared") }
                            }
                        }
                    }
                }
            }
        }
        if (sheetHidden) {
            Text(
                "Tap to bring the controls back",
                color = Color.White.copy(alpha = 0.8f),
                style = MaterialTheme.typography.labelLarge.copy(shadow = shadowFor(Color.White)),
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 24.dp),
            )
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
    )
}

@Composable
private fun GlassButton(label: String, onClick: () -> Unit, primary: Boolean = false) {
    Text(
        label,
        color = if (primary) Color.Black else Color.White,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (primary) Color.White else Color.Black.copy(alpha = 0.38f))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    )
}

/** Every look, drawn on this wallpaper, in a row to swipe through; then how strong. */
@Composable
private fun LooksTab(item: WallpaperItem?, look: Look, change: ((Look) -> Look) -> Unit) {
    val context = LocalContext.current
    val tick by WallpaperSources.updated.collectAsStateWithLifecycle()
    val uri = remember(item, tick) { item?.let { WallpaperSources.displayUri(context, it) } }
    val thumb by produceState(uri?.let { MediaThumbs.cached(Uri.parse(it)) }, uri) {
        if (value == null) value = uri?.let { MediaThumbs.load(context, Uri.parse(it), 256) }
    }
    val accent = remember { runCatching { context.getColor(android.R.color.system_accent1_300) }.getOrDefault(0xFFFFB74D.toInt()) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(Effect.entries) { e ->
                val selected = look.effect == e
                val preview = remember(e, look.brightness, look.contrast, look.saturation, look.warmth, accent) {
                    ColorFilter.colorMatrix(ColorMatrix(ColourFx.matrix(look.copy(effect = e, amount = 1f), accent)))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        Modifier
                            .size(76.dp, 104.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(if (selected) 3.dp else 0.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(14.dp))
                            .clickable { change { it.copy(effect = e, amount = if (it.effect == e) it.amount else 1f) } },
                    ) {
                        val t = thumb
                        if (t != null) {
                            Image(t, contentDescription = e.label, contentScale = ContentScale.Crop, colorFilter = preview, modifier = Modifier.fillMaxSize())
                        } else {
                            val brush = item?.let { swatch(it) } ?: Brush.linearGradient(listOf(Color.DarkGray, Color.Black))
                            Canvas(Modifier.fillMaxSize()) { drawRect(brush, colorFilter = preview) }
                        }
                    }
                    Text(
                        e.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        if (look.effect != Effect.NONE) {
            LookSlider("Strength", look.amount, 0f..1f, { "${(it * 100).roundToInt()}%" }) { v -> change { it.copy(amount = v) } }
        } else {
            Note("Tap a look to try it on your wallpaper. Fine-tune it under Adjust.")
        }
    }
}

@Composable
private fun AdjustTab(look: Look, s: LauncherSettings, change: ((Look) -> Look) -> Unit) {
    val sharedDim by s.wallpaperDim.state.collectAsStateWithLifecycle()
    fun pct(v: Float) = "${(v * 100).roundToInt()}%"
    fun signed(v: Float) = (if (v > 0.005f) "+" else "") + (v * 100).roundToInt()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        LookSlider("Brightness", look.brightness, -0.3f..0.3f, ::signed) { v -> change { it.copy(brightness = v) } }
        LookSlider("Contrast", look.contrast, 0.6f..1.6f, { signed(it - 1f) }) { v -> change { it.copy(contrast = v) } }
        LookSlider("Saturation", look.saturation, 0f..2f, { signed(it - 1f) }) { v -> change { it.copy(saturation = v) } }
        LookSlider("Warmth", look.warmth, -1f..1f, ::signed) { v -> change { it.copy(warmth = v) } }
        LookSlider("Soften", look.blur, 0f..1f, ::pct) { v -> change { it.copy(blur = v) } }
        LookSlider("Vignette", look.vignette, 0f..1f, ::pct) { v -> change { it.copy(vignette = v) } }
        LookSlider("Grain", look.grain, 0f..1f, ::pct) { v -> change { it.copy(grain = v) } }
        LookSlider("Edge fade", look.scrim, 0f..1f, ::pct, hint = "Darkens the top and bottom, behind the clock") { v -> change { it.copy(scrim = v) } }
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Own dim", style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (look.dim == null) "Using the shared dim (${pct(sharedDim)})" else "Just for this look",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = look.dim != null, onCheckedChange = { on -> change { it.copy(dim = if (on) sharedDim else null) } })
        }
        look.dim?.let { d -> LookSlider("Dim", d, 0f..0.8f, ::pct) { v -> change { it.copy(dim = v) } } }
    }
}

@Composable
private fun FrameTab(look: Look, shape: Shape, change: ((Look) -> Look) -> Unit) {
    val f = look.frame(shape)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Note("Pinch and drag the wallpaper to frame it. Each screen shape remembers its own framing, so the cover screen and the inner screen can show different parts of the photo. Double-tap the wallpaper to reset.")
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Shape.entries.forEach { sh ->
                val set = look.frames[sh]?.let { it != Frame() } == true
                FilterChip(
                    selected = sh == shape,
                    onClick = {},
                    enabled = sh == shape,
                    label = { Text(sh.label + if (set && sh != shape) " ✓" else "") },
                )
            }
        }
        LookSlider("Zoom", f.zoom, 1f..4f, { "${(it * 100).roundToInt()}%" }) { v ->
            change { it.withFrame(shape, f.copy(zoom = v, x = if (v <= 1.001f) 0f else f.x, y = if (v <= 1.001f) 0f else f.y)) }
        }
        LookSlider("Left – right", f.x, -1f..1f, { "${(it * 100).roundToInt()}" }) { v -> change { it.withFrame(shape, f.copy(x = v)) } }
        LookSlider("Up – down", f.y, -1f..1f, { "${(it * 100).roundToInt()}" }) { v -> change { it.withFrame(shape, f.copy(y = v)) } }
        Row(Modifier.padding(horizontal = 8.dp)) {
            TextButton(onClick = { change { it.withFrame(shape, f.copy(x = 0f, y = 0f)) } }) { Text("Centre") }
            TextButton(onClick = { change { it.withFrame(shape, Frame()) } }) { Text("Fill screen") }
        }
    }
}

@Composable
private fun LookSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    label: (Float) -> String,
    hint: String? = null,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(label(value), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        hint?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Slider(value = value.coerceIn(range), onValueChange = onChange, valueRange = range)
    }
}
