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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
    val json by s.wallpaperItems.state.collectAsStateWithLifecycle()
    val index by s.wallpaperIndex.state.collectAsStateWithLifecycle()
    val items = remember(json) { WallpaperPlaylist.parse(json) }
    val showing = if (items.isEmpty()) -1 else index.mod(items.size)

    var libraryOpen by remember { mutableStateOf(false) }
    var addingSource by remember { mutableStateOf(false) }
    var addingScene by remember { mutableStateOf(false) }
    val pickPhotos = rememberMediaPicker(images = true, videos = false, multiple = true) { uris ->
        WallpaperPlaylist.addMedia(s, uris, video = { false })
    }
    val pickVideo = rememberMediaPicker(images = false, videos = true, multiple = true) { uris ->
        WallpaperPlaylist.addMedia(s, uris, video = { true })
    }
    if (libraryOpen) WallpaperLibrary(s, onClose = { libraryOpen = false })
    if (addingSource) SourceAdder(s, onDone = { addingSource = false })

    val mode by s.wallpaperMode.state.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Play behind Homeslice", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Your photos, videos and scenes behind the home screen and drawer. Off shows the phone's own wallpaper.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = mode != "OFF", onCheckedChange = { s.wallpaperMode.set(if (it) "LAUNCHER" else "OFF") })
    }
    if (mode == "OFF") return

    // ---- Now showing, and the playlist ----
    NowShowingCard(s, items.getOrNull(showing), items.size, onLibrary = { libraryOpen = true })
    PlaylistSummary(items, showing, onOpen = { libraryOpen = true })
    AddWallpaperRow(onPhotos = pickPhotos, onVideos = pickVideo, onScene = { addingScene = true }, onSource = { addingSource = true })
    if (addingScene) {
        SceneAdder(startOpen = true, onCancel = { addingScene = false }) { scene, palette ->
            WallpaperPlaylist.add(s, listOf(WallpaperItem(0, WallpaperKind.SCENE, scene = scene, palette = palette)), showFirst = true)
            addingScene = false
        }
    }
    Text(
        "Tip: share photos or videos to Homeslice from Google Photos (or any app) to add them here. Tap the preview to edit its look and framing.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    // ---- Look ----
    Label2("Look")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Shared look", style = MaterialTheme.typography.bodyLarge)
            Text(
                "Effects and adjustments for every wallpaper without its own look",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedButton(onClick = { WallpaperStudio.open(s, null) }) { Text("Edit") }
    }

    // ---- Motion and light ----
    Label2("Motion and light")
    WallpaperMotionSettings(s)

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
    Label2("Text on the wallpaper")
    val textMode by s.wallpaperTextMode.state.collectAsStateWithLifecycle()
    Chips(listOf("AUTO" to "Automatic", "LIGHT" to "Always light", "DARK" to "Always dark"), textMode) { s.wallpaperTextMode.set(it) }
    Text(
        "Automatic picks light or dark text for each wallpaper, tinted to match it.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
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
    Chips(listOf("DUO" to "Fold blur", "BLOOM" to "Bloom", "OFF" to "Off"), style) { s.unfoldAnimation.set(it) }
    if (style == "DUO") {
        Text(
            "The screen softens and darkens toward the edge that's moving, then comes into focus as the phone opens or closes, following the hinge.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (style != "OFF") {
        val speed by s.unfoldSpeed.state.collectAsStateWithLifecycle()
        Chips(listOf("FAST" to "Fast", "NORMAL" to "Normal", "SLOW" to "Slow"), speed) { s.unfoldSpeed.set(it) }
    }
}

/** A strip of the playlist in settings: counts and a few thumbnails, starting with what's showing. */
@Composable
private fun PlaylistSummary(items: List<WallpaperItem>, showing: Int, onOpen: () -> Unit) {
    if (items.isEmpty()) {
        Text("Nothing added yet, so an animated scene in your colours plays.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val photos = items.count { it.kind == WallpaperKind.PHOTO }
    val videos = items.count { it.kind == WallpaperKind.VIDEO }
    val scenes = items.count { it.kind == WallpaperKind.SCENE }
    Text(
        listOfNotNull("$photos photo${if (photos == 1) "" else "s"}".takeIf { photos > 0 }, "$videos video${if (videos == 1) "" else "s"}".takeIf { videos > 0 }, "$scenes scene${if (scenes == 1) "" else "s"}".takeIf { scenes > 0 })
            .joinToString(" · "),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val strip = (listOfNotNull(items.getOrNull(showing)) + items.filterIndexed { i, _ -> i != showing }).take(6)
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onOpen), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        strip.forEachIndexed { i, item ->
            Box(Modifier.weight(1f).aspectRatio(1f)) {
                LibraryThumb(item, Modifier.fillMaxSize().clip(MaterialTheme.shapes.small))
                if (i == 0) {
                    Text(
                        "Now", style = MaterialTheme.typography.labelSmall, color = Color.White,
                        modifier = Modifier.align(Alignment.BottomStart).padding(3.dp).background(Color.Black.copy(alpha = 0.55f), MaterialTheme.shapes.extraSmall).padding(horizontal = 4.dp),
                    )
                }
                if (i == strip.lastIndex && items.size > strip.size) {
                    Box(Modifier.fillMaxSize().clip(MaterialTheme.shapes.small).background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
                        Text("+${items.size - strip.size + 1}", color = Color.White, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
        repeat(6 - strip.size) { Spacer(Modifier.weight(1f)) }
    }
}

/** Pick a scene and colours, then add it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SceneAdder(startOpen: Boolean = false, onCancel: () -> Unit = {}, onAdd: (Scene, Palette) -> Unit) {
    var open by remember { mutableStateOf(startOpen) }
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
                OutlinedButton(onClick = {
                    open = false
                    onCancel()
                }) { Text("Cancel") }
            }
        }
    }
}

@Composable
internal fun swatch(item: WallpaperItem): Brush =
    if (item.kind == WallpaperKind.SCENE) paletteBrush(item.palette) else Brush.linearGradient(listOf(Color.DarkGray, Color.Black))

@Composable
internal fun paletteBrush(p: Palette): Brush {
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
internal fun <T> Chips(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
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
