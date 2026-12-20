package com.pridgey.homeslice.ui

import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.settings.LauncherSettings
import com.pridgey.homeslice.wallpaper.WallpaperItem
import com.pridgey.homeslice.wallpaper.WallpaperKind
import com.pridgey.homeslice.wallpaper.WallpaperPlaylist

/**
 * Full-screen grid of everything in the wallpaper playlist. Tap to show one now; long-press to
 * select several, then show, move to the start or end, or remove them. Filter by kind.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun WallpaperLibrary(s: LauncherSettings, onClose: () -> Unit) {
    val context = LocalContext.current
    val json by s.wallpaperItems.state.collectAsStateWithLifecycle()
    val index by s.wallpaperIndex.state.collectAsStateWithLifecycle()
    val items = remember(json) { WallpaperPlaylist.parse(json) }
    val showingId = items.getOrNull(index.mod(items.size.coerceAtLeast(1)))?.id
    var filter by remember { mutableStateOf<WallpaperKind?>(null) }
    val selected = remember { mutableStateListOf<Long>() }
    var addMenu by remember { mutableStateOf(false) }
    var addingScene by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val selecting = selected.isNotEmpty()

    val pickPhotos = rememberMediaPicker(images = true, videos = false, multiple = true) { WallpaperPlaylist.addMedia(s, it, video = { false }) }
    val pickVideos = rememberMediaPicker(images = false, videos = true, multiple = true) { WallpaperPlaylist.addMedia(s, it, video = { true }) }

    Dialog(
        onDismissRequest = { if (selecting) selected.clear() else onClose() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                // ---- Top bar ----
                Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (selecting) {
                        IconButton(onClick = { selected.clear(); confirmDelete = false }) { Icon(Icons.Filled.Close, "Cancel selection") }
                        Text("${selected.size} selected", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        if (selected.size == 1) {
                            IconButton(onClick = { WallpaperPlaylist.showNow(s, selected.first()); selected.clear() }) { Icon(Icons.Filled.PlayArrow, "Show now") }
                            TextButton(onClick = {
                                val id = selected.first()
                                selected.clear()
                                onClose()
                                WallpaperStudio.open(s, id)
                            }) { Text("Edit") }
                        }
                        IconButton(onClick = { WallpaperPlaylist.move(s, selected.toSet(), toStart = true); selected.clear() }) { Icon(Icons.Filled.KeyboardArrowUp, "Move to start") }
                        IconButton(onClick = { WallpaperPlaylist.move(s, selected.toSet(), toStart = false); selected.clear() }) { Icon(Icons.Filled.KeyboardArrowDown, "Move to end") }
                        if (confirmDelete) {
                            TextButton(onClick = {
                                WallpaperPlaylist.remove(context, s, selected.toSet())
                                selected.clear()
                                confirmDelete = false
                            }) { Text("Remove ${selected.size}?", color = MaterialTheme.colorScheme.error) }
                        } else {
                            IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, "Remove") }
                        }
                    } else {
                        IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close") }
                        Text("Wallpapers", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        if (items.isNotEmpty()) TextButton(onClick = { items.firstOrNull()?.let { selected.add(it.id) } }) { Text("Select") }
                        Box {
                            IconButton(onClick = { addMenu = true }) { Icon(Icons.Filled.Add, "Add") }
                            DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                                DropdownMenuItem(text = { Text("Photos") }, onClick = { addMenu = false; pickPhotos() })
                                DropdownMenuItem(text = { Text("Videos") }, onClick = { addMenu = false; pickVideos() })
                                DropdownMenuItem(text = { Text("Animated scene") }, onClick = { addMenu = false; addingScene = true })
                            }
                        }
                    }
                }

                // ---- Filters ----
                val counts = remember(items) { items.groupingBy { it.kind }.eachCount() }
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(selected = filter == null, onClick = { filter = null }, label = { Text("All ${items.size}") })
                    listOf(WallpaperKind.PHOTO to "Photos", WallpaperKind.VIDEO to "Videos", WallpaperKind.SCENE to "Scenes", WallpaperKind.SOURCE to "Sources").forEach { (kind, label) ->
                        val n = counts[kind] ?: 0
                        if (n > 0) FilterChip(selected = filter == kind, onClick = { filter = kind }, label = { Text("$label $n") })
                    }
                    if (selecting) {
                        TextButton(onClick = {
                            selected.clear()
                            selected.addAll(items.filter { filter == null || it.kind == filter }.map { it.id })
                        }) { Text("Select all") }
                    }
                }

                if (addingScene) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                        SceneAdder(startOpen = true, onCancel = { addingScene = false }) { scene, palette ->
                            WallpaperPlaylist.add(s, listOf(WallpaperItem(0, WallpaperKind.SCENE, scene = scene, palette = palette)))
                            addingScene = false
                        }
                    }
                }

                // ---- Grid ----
                val shown = remember(items, filter) { items.filter { filter == null || it.kind == filter } }
                if (shown.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "Add photos, videos or a scene with +, or share them to Homeslice from another app.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(32.dp),
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(104.dp),
                        modifier = Modifier.fillMaxSize().padding(horizontal = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        items(shown, key = { it.id }) { item ->
                            val isSelected = item.id in selected
                            val now = item.id == showingId
                            Box(
                                Modifier
                                    .aspectRatio(1f)
                                    .combinedClickable(
                                        onClick = {
                                            when {
                                                selecting && isSelected -> selected.remove(item.id)
                                                selecting -> selected.add(item.id)
                                                else -> WallpaperPlaylist.showNow(s, item.id)
                                            }
                                        },
                                        onLongClick = { if (!isSelected) selected.add(item.id) },
                                    )
                                    .then(if (now) Modifier.border(3.dp, MaterialTheme.colorScheme.primary) else Modifier),
                            ) {
                                LibraryThumb(item, Modifier.fillMaxSize())
                                if (item.kind == WallpaperKind.VIDEO) {
                                    Icon(
                                        Icons.Filled.PlayArrow, null, tint = Color.White,
                                        modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).size(20.dp)
                                            .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                                    )
                                }
                                if (now) {
                                    Text(
                                        "Now", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.align(Alignment.BottomStart).background(MaterialTheme.colorScheme.primary).padding(horizontal = 6.dp, vertical = 1.dp),
                                    )
                                }
                                if (selecting) {
                                    Box(
                                        Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape)
                                            .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.25f))
                                            .border(1.5.dp, Color.White, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (isSelected) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A playlist item's picture: the photo or video frame, or the scene's colours. */
@Composable
fun LibraryThumb(item: WallpaperItem, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val sourceTick by com.pridgey.homeslice.wallpaper.WallpaperSources.updated.collectAsStateWithLifecycle()
    val shown = remember(item, sourceTick) { com.pridgey.homeslice.wallpaper.WallpaperSources.displayUri(context, item) }
    var tried by remember(shown) { mutableStateOf(false) }
    val thumb by produceState(shown?.let { MediaThumbs.cached(Uri.parse(it)) }, shown) {
        if (value == null) value = shown?.let { MediaThumbs.load(context, Uri.parse(it), 256) }
        tried = true
    }
    Box(modifier.background(swatch(item))) {
        thumb?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        if (item.kind == WallpaperKind.SCENE) {
            Text(
                item.scene?.label ?: "Scene",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                modifier = Modifier.align(Alignment.Center),
            )
        } else if (item.kind == WallpaperKind.SOURCE && thumb == null) {
            Text(
                item.source?.label ?: "Source",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                modifier = Modifier.align(Alignment.Center).padding(6.dp),
            )
        } else if (item.uri != null && thumb == null && tried) {
            Text("Can't read", style = MaterialTheme.typography.labelSmall, color = Color.White, modifier = Modifier.align(Alignment.Center))
        }
    }
}
