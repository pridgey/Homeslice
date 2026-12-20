package com.pridgey.homeslice.ui

import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.material.icons.filled.MoreVert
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
    TipOnce(Tips.STUDIO, "Pinch and drag to frame. Double-tap to reset. Tap the photo to hide the controls")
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
            val doneView = androidx.compose.ui.platform.LocalView.current
            GlassButton("Done", { Feel.confirm(doneView); save() }, primary = true)
        }

        // ---- The editing panel: compact and floating, so the wallpaper stays the star ----
        AnimatedVisibility(
            visible = !sheetHidden,
            enter = Motion.sheetIn,
            exit = Motion.sheetOut,
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.9f),
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .widthIn(max = 560.dp)
                    .fillMaxWidth(),
            ) {
                Column(Modifier.padding(top = 6.dp, bottom = 10.dp)) {
                    // Tabs on the left, the rarer actions tucked in a menu on the right.
                    Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        StudioTab.entries.filter { !(editingShared && it == StudioTab.FRAME) }.forEach { t ->
                            val on = tab == t
                            Text(
                                t.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                    .clickable { tab = t }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        var more by remember { mutableStateOf(false) }
                        Box {
                            androidx.compose.material3.IconButton(onClick = { more = true }) {
                                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.MoreVert, "More")
                            }
                            androidx.compose.material3.DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                                androidx.compose.material3.DropdownMenuItem(text = { Text("Reset look") }, onClick = {
                                    more = false
                                    look = if (editingShared) Look() else Look(frames = look.frames)
                                })
                                if (!editingShared) {
                                    androidx.compose.material3.DropdownMenuItem(text = { Text("Use this look for all") }, onClick = {
                                        more = false
                                        WallpaperPlaylist.applyLookToAll(s, look)
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onClose()
                                    })
                                    if (ownLook) {
                                        androidx.compose.material3.DropdownMenuItem(text = { Text("Use the shared look") }, onClick = {
                                            more = false
                                            look = shared.copy(frames = look.frames)
                                            ownLook = false
                                        })
                                    }
                                }
                            }
                        }
                    }
                    when {
                        editingShared && showing?.look != null -> Note("The wallpaper on screen has its own look, so it won't change here.")
                        editingShared -> Note("For every wallpaper without its own look.")
                        else -> Unit
                    }
                    androidx.compose.animation.AnimatedContent(
                        targetState = tab,
                        transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(100)) },
                        label = "studio-tab",
                    ) { t ->
                        when (t) {
                            StudioTab.LOOKS -> LooksTab(previewTarget ?: item ?: showing, look, ::change)
                            StudioTab.ADJUST -> AdjustTab(look, s, ::change)
                            StudioTab.FRAME -> FrameTab(look, shape, ::change)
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
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(Effect.entries) { e ->
                val selected = look.effect == e
                val preview = remember(e, look.brightness, look.contrast, look.saturation, look.warmth, accent) {
                    ColorFilter.colorMatrix(ColorMatrix(ColourFx.matrix(look.copy(effect = e, amount = 1f), accent)))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(
                        Modifier
                            .size(54.dp, 72.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .border(if (selected) 2.5.dp else 0.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, RoundedCornerShape(12.dp))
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
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        if (look.effect != Effect.NONE) {
            CompactSlider("Strength", look.amount, 0f..1f, { "${(it * 100).roundToInt()}%" }) { v -> change { it.copy(amount = v) } }
        }
    }
}

private data class Adjustment(
    val label: String,
    val range: ClosedFloatingPointRange<Float>,
    val neutral: Float,
    val get: (Look) -> Float,
    val set: (Look, Float) -> Look,
    val text: (Float) -> String,
)

private fun pct(v: Float) = "${(v * 100).roundToInt()}%"
private fun signed(v: Float) = (if (v > 0.005f) "+" else "") + (v * 100).roundToInt()

private val adjustments = listOf(
    Adjustment("Brightness", -0.3f..0.3f, 0f, { it.brightness }, { l, v -> l.copy(brightness = v) }, ::signed),
    Adjustment("Contrast", 0.6f..1.6f, 1f, { it.contrast }, { l, v -> l.copy(contrast = v) }, { signed(it - 1f) }),
    Adjustment("Saturation", 0f..2f, 1f, { it.saturation }, { l, v -> l.copy(saturation = v) }, { signed(it - 1f) }),
    Adjustment("Warmth", -1f..1f, 0f, { it.warmth }, { l, v -> l.copy(warmth = v) }, ::signed),
    Adjustment("Soften", 0f..1f, 0f, { it.blur }, { l, v -> l.copy(blur = v) }, ::pct),
    Adjustment("Vignette", 0f..1f, 0f, { it.vignette }, { l, v -> l.copy(vignette = v) }, ::pct),
    Adjustment("Grain", 0f..1f, 0f, { it.grain }, { l, v -> l.copy(grain = v) }, ::pct),
    Adjustment("Edge fade", 0f..1f, 0f, { it.scrim }, { l, v -> l.copy(scrim = v) }, ::pct),
)

/**
 * One adjustment at a time: a row of chips (changed ones show their value) and a single slider
 * for the chosen one, so the panel stays small. Dim sits at the end.
 */
@Composable
private fun AdjustTab(look: Look, s: LauncherSettings, change: ((Look) -> Look) -> Unit) {
    val sharedDim by s.wallpaperDim.state.collectAsStateWithLifecycle()
    var pick by remember { mutableIntStateOf(0) }
    val dimIndex = adjustments.size
    Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(adjustments.size + 1) { i ->
                val label: String
                val changed: String?
                if (i == dimIndex) {
                    label = "Dim"
                    changed = look.dim?.let(::pct)
                } else {
                    val a = adjustments[i]
                    label = a.label
                    val v = a.get(look)
                    changed = if (kotlin.math.abs(v - a.neutral) > 0.005f) a.text(v) else null
                }
                FilterChip(
                    selected = pick == i,
                    onClick = { pick = i },
                    label = { Text(if (changed != null) "$label $changed" else label) },
                )
            }
        }
        if (pick == dimIndex) {
            val d = look.dim
            Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (d == null) "Using the shared dim (${pct(sharedDim)})" else "Its own dim",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = d != null, onCheckedChange = { on -> change { it.copy(dim = if (on) sharedDim else null) } })
            }
            d?.let { CompactSlider("Dim", it, 0f..0.8f, ::pct) { v -> change { l -> l.copy(dim = v) } } }
        } else {
            val a = adjustments[pick]
            CompactSlider(a.label, a.get(look), a.range, a.text, onReset = { change { l -> a.set(l, a.neutral) } }) { v -> change { l -> a.set(l, v) } }
        }
    }
}

@Composable
private fun FrameTab(look: Look, shape: Shape, change: ((Look) -> Look) -> Unit) {
    val f = look.frame(shape)
    Column(Modifier.padding(top = 4.dp)) {
        Text(
            "Pinch and drag the wallpaper. ${shape.label} keeps its own framing; double-tap to reset.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 18.dp),
        )
        CompactSlider("Zoom", f.zoom, 1f..4f, { "${(it * 100).roundToInt()}%" }) { v ->
            change { it.withFrame(shape, f.copy(zoom = v, x = if (v <= 1.001f) 0f else f.x, y = if (v <= 1.001f) 0f else f.y)) }
        }
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { change { it.withFrame(shape, f.copy(x = 0f, y = 0f)) } }) { Text("Centre") }
            TextButton(onClick = { change { it.withFrame(shape, Frame()) } }) { Text("Fill screen") }
            Spacer(Modifier.weight(1f))
            // Which screens have a framing of their own (fold or turn the phone to edit the others).
            val framed = Shape.entries.filter { sh -> look.frames[sh]?.let { it != Frame() } == true }
            Text(
                if (framed.isEmpty()) "Not framed yet" else "Framed: " + framed.joinToString(" · ") { sh -> sh.label.removeSuffix(" screen") + " ✓" },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 12.dp),
            )
        }
    }
}

/** A one-line slider: name, track, value (tap the value to reset when there's a reset). */
@Composable
private fun CompactSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    label: (Float) -> String,
    onReset: (() -> Unit)? = null,
    onChange: (Float) -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(84.dp))
        Slider(value = value.coerceIn(range), onValueChange = onChange, valueRange = range, modifier = Modifier.weight(1f))
        Text(
            label(value),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier
                .width(52.dp)
                .clip(CircleShape)
                .then(if (onReset != null) Modifier.clickable(onClick = onReset) else Modifier)
                .padding(vertical = 6.dp),
        )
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
