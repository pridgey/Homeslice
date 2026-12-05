package com.pridgey.homeslice.ui

import android.content.Intent
import android.net.Uri
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.settings.LauncherSettings
import com.pridgey.homeslice.wallpaper.Palette
import com.pridgey.homeslice.wallpaper.Scene
import com.pridgey.homeslice.wallpaper.WallpaperItem
import com.pridgey.homeslice.wallpaper.WallpaperKind
import com.pridgey.homeslice.wallpaper.WallpaperPlaylist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Settings for the Homeslice live wallpaper: turning it on, the playlist (photos, videos,
 * scenes), how and when it changes, and how it looks behind the home screen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WallpaperSettings(s: LauncherSettings) {
    val context = LocalContext.current
    var active by remember { mutableStateOf(WallpaperPlaylist.isActive(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            active = WallpaperPlaylist.isActive(context)
            delay(2_000)
        }
    }
    val json by s.wallpaperItems.state.collectAsStateWithLifecycle()
    val index by s.wallpaperIndex.state.collectAsStateWithLifecycle()
    val items = remember(json) { WallpaperPlaylist.parse(json) }
    val showing = if (items.isEmpty()) -1 else index.mod(items.size)

    fun save(list: List<WallpaperItem>) = s.wallpaperItems.set(WallpaperPlaylist.encode(list))
    fun newId() = (items.maxOfOrNull { it.id } ?: 0L) + 1 + (System.nanoTime() and 0xFFF)
    fun add(new: List<WallpaperItem>) {
        if (new.isEmpty()) return
        val wasEmpty = items.isEmpty()
        save(items + new)
        if (wasEmpty) s.wallpaperIndex.set(0)
    }

    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris ->
        add(uris.mapIndexed { i, uri -> keep(context, uri); WallpaperItem(newId() + i, WallpaperKind.PHOTO, uri = uri.toString()) })
    }
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            keep(context, uri)
            add(listOf(WallpaperItem(newId(), WallpaperKind.VIDEO, uri = uri.toString())))
        }
    }

    val mode by s.wallpaperMode.state.collectAsStateWithLifecycle()
    var pickerMissing by remember { mutableStateOf(false) }
    // HyperOS opens the picker and closes it again at once when it won't allow other apps'
    // live wallpapers; notice coming straight back.
    val openedAt = remember { longArrayOf(0L) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && openedAt[0] != 0L) {
                val away = android.os.SystemClock.uptimeMillis() - openedAt[0]
                openedAt[0] = 0L
                if (away < 1_500 && !WallpaperPlaylist.isActive(context)) {
                    pickerMissing = true
                    com.pridgey.homeslice.log.EventLog.log(com.pridgey.homeslice.log.EventLog.Tag.WALL, "the system closed the wallpaper picker after ${away} ms; it won't allow it")
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    Label2("Where it plays")
    Chips(listOf("LAUNCHER" to "Behind Homeslice", "SYSTEM" to "As the phone's wallpaper"), mode) { s.wallpaperMode.set(it) }
    Text(
        if (mode == "LAUNCHER") {
            "Drawn by Homeslice behind your home screen. Works on any phone; your lock screen keeps its own wallpaper."
        } else {
            "Set as a system live wallpaper, so it can also show on the lock screen (if HyperOS allows it)."
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (mode == "SYSTEM" && !active) {
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Turn on the Homeslice wallpaper", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                Text(
                    if (pickerMissing) {
                        "HyperOS won't let other apps set a live wallpaper here. Use \u201cBehind Homeslice\u201d instead."
                    } else {
                        "The system shows a preview; set it for the home screen (or home and lock screen)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = {
                        openedAt[0] = android.os.SystemClock.uptimeMillis()
                        pickerMissing = !WallpaperPlaylist.openPicker(context)
                        if (pickerMissing) openedAt[0] = 0L
                    }) { Text("Set as wallpaper") }
                    if (pickerMissing) OutlinedButton(onClick = { s.wallpaperMode.set("LAUNCHER") }) { Text("Use Behind Homeslice") }
                }
            }
        }
    }

    // ---- Playlist ----
    Text(
        if (items.isEmpty()) "Nothing added yet, so an animated scene in your colours plays." else "${items.size} in the playlist. Tap one to show it now.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    items.forEachIndexed { i, item ->
        PlaylistRow(
            item = item,
            showing = i == showing,
            onShow = {
                s.wallpaperChangedAt.set(System.currentTimeMillis().toString())
                s.wallpaperIndex.set(i)
            },
            onUp = if (i > 0) ({ save(items.toMutableList().apply { add(i - 1, removeAt(i)) }) }) else null,
            onDown = if (i < items.lastIndex) ({ save(items.toMutableList().apply { add(i + 1, removeAt(i)) }) }) else null,
            onRemove = {
                save(items.filterIndexed { j, _ -> j != i })
                if (i < showing) s.wallpaperIndex.set(showing - 1)
            },
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(onClick = { pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Text("+ Photos") }
        OutlinedButton(onClick = { pickVideo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) }) { Text("+ Video") }
        if (items.size > 1) {
            OutlinedButton(onClick = { WallpaperPlaylist.advance(s, "settings") }) { Text("Next now") }
        }
    }
    SceneAdder { scene, palette -> add(listOf(WallpaperItem(newId(), WallpaperKind.SCENE, scene = scene, palette = palette))) }

    // ---- Changing ----
    Label2("Change wallpaper")
    val rotate by s.wallpaperRotateMin.state.collectAsStateWithLifecycle()
    Chips(listOf(0 to "Never", 15 to "15 min", 60 to "Hourly", 360 to "6 hours", 1440 to "Daily"), rotate) { s.wallpaperRotateMin.set(it) }
    PrefSwitch("Each time the screen turns on", null, s.wallpaperRotateScreenOn)
    PrefSwitch("When you fold or unfold", null, s.wallpaperRotateFold)
    PrefSwitch("Shuffle", null, s.wallpaperShuffle)
    Label2("Crossfade")
    val fade by s.wallpaperFadeMs.state.collectAsStateWithLifecycle()
    Chips(listOf(400 to "Quick", 1200 to "Smooth", 2500 to "Slow"), fade) { s.wallpaperFadeMs.set(it) }

    // ---- Look and battery ----
    val dim by s.wallpaperDim.state.collectAsStateWithLifecycle()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Dim", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text("${(dim * 100).roundToInt()}%", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Slider(value = dim, onValueChange = { s.wallpaperDim.set(it) }, valueRange = 0f..0.6f)
    PrefSwitch("Zoom with unfolding and the app drawer", null, s.wallpaperZoom)
    Label2("Motion frame rate")
    val fps by s.wallpaperFps.state.collectAsStateWithLifecycle()
    Chips(listOf(30 to "30 fps (saves battery)", 60 to "60 fps"), fps) { s.wallpaperFps.set(it) }
    PrefSwitch("Pause motion in battery saver", "Videos and scenes freeze on their current frame", s.wallpaperBatterySaver)
}

/** Unfold animation choices, shown with the folded/unfolded home settings. */
@Composable
fun UnfoldAnimationSettings(s: LauncherSettings) {
    Label2("Unfold animation")
    val style by s.unfoldAnimation.state.collectAsStateWithLifecycle()
    Chips(listOf("BLOOM" to "Bloom", "OFF" to "Off"), style) { s.unfoldAnimation.set(it) }
    if (style != "OFF") {
        val speed by s.unfoldSpeed.state.collectAsStateWithLifecycle()
        Chips(listOf("FAST" to "Fast", "NORMAL" to "Normal", "SLOW" to "Slow"), speed) { s.unfoldSpeed.set(it) }
    }
}

private fun keep(context: android.content.Context, uri: Uri) {
    runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
}

@Composable
private fun PlaylistRow(
    item: WallpaperItem,
    showing: Boolean,
    onShow: () -> Unit,
    onUp: (() -> Unit)?,
    onDown: (() -> Unit)?,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val thumb by produceState<ImageBitmap?>(null, item.uri) {
        value = item.uri?.let { uri ->
            withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.loadThumbnail(Uri.parse(uri), Size(240, 240), null).asImageBitmap() }.getOrNull()
            }
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(if (showing) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(onClick = onShow)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(56.dp)
                .clip(MaterialTheme.shapes.small)
                .background(swatch(item)),
            contentAlignment = Alignment.Center,
        ) {
            thumb?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            if (item.kind == WallpaperKind.VIDEO) Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(item.title, style = MaterialTheme.typography.bodyLarge)
            if (showing) Text("Showing now", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            if (item.uri != null && thumb == null) {
                Text("Can't read this file", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
        IconButton(onClick = { onUp?.invoke() }, enabled = onUp != null) { Icon(Icons.Filled.KeyboardArrowUp, "Move up") }
        IconButton(onClick = { onDown?.invoke() }, enabled = onDown != null) { Icon(Icons.Filled.KeyboardArrowDown, "Move down") }
        IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, "Remove") }
    }
}

/** Pick a scene and colours, then add it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SceneAdder(onAdd: (Scene, Palette) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var scene by remember { mutableStateOf(Scene.AURORA) }
    var palette by remember { mutableStateOf(Palette.SYSTEM) }
    if (!open) {
        OutlinedButton(onClick = { open = true }) { Text("+ Animated scene") }
        return
    }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Scene", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Scene.entries.forEach { FilterChip(selected = scene == it, onClick = { scene = it }, label = { Text(it.label) }) }
            }
            Text("Colours", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Palette.entries.forEach { p ->
                    FilterChip(
                        selected = palette == p,
                        onClick = { palette = p },
                        label = { Text(p.label) },
                        leadingIcon = { Box(Modifier.size(16.dp).clip(MaterialTheme.shapes.extraSmall).background(paletteBrush(p))) },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = {
                    onAdd(scene, palette)
                    open = false
                }) { Text("Add") }
                OutlinedButton(onClick = { open = false }) { Text("Cancel") }
            }
        }
    }
}

@Composable
private fun swatch(item: WallpaperItem): Brush =
    if (item.kind == WallpaperKind.SCENE) paletteBrush(item.palette) else Brush.linearGradient(listOf(Color.DarkGray, Color.Black))

@Composable
private fun paletteBrush(p: Palette): Brush {
    val context = LocalContext.current
    val colors = if (p == Palette.SYSTEM) {
        listOf(
            Color(context.getColor(android.R.color.system_neutral1_900)),
            Color(context.getColor(android.R.color.system_accent1_600)),
            Color(context.getColor(android.R.color.system_accent3_300)),
        )
    } else {
        p.colors.map { Color(it) }
    }
    return Brush.linearGradient(colors)
}

@Composable
private fun Label2(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 6.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Chips(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            FilterChip(selected = value == selected, onClick = { onSelect(value) }, label = { Text(label) })
        }
    }
}

@Composable
private fun PrefSwitch(title: String, subtitle: String?, pref: LauncherSettings.Pref<Boolean>) {
    val value by pref.state.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked = value, onCheckedChange = { pref.set(it) })
    }
}
