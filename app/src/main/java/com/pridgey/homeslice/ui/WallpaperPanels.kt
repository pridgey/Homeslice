package com.pridgey.homeslice.ui

import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material.icons.outlined.Public

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.settings.LauncherSettings
import com.pridgey.homeslice.wallpaper.ColourFx
import com.pridgey.homeslice.wallpaper.Look
import com.pridgey.homeslice.wallpaper.Shape
import com.pridgey.homeslice.wallpaper.SourceKind
import com.pridgey.homeslice.wallpaper.WallpaperItem
import com.pridgey.homeslice.wallpaper.WallpaperKind
import com.pridgey.homeslice.wallpaper.WallpaperPlaylist
import com.pridgey.homeslice.wallpaper.WallpaperSources
import kotlinx.coroutines.launch

/**
 * The wallpaper on screen now, big, drawn with its look and framed for this screen, with what
 * it is (a source's caption: the photo's title, its photographer, "3 years ago today") and the
 * things you'd want to do with it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NowShowingCard(s: LauncherSettings, item: WallpaperItem?, count: Int, onLibrary: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val tick by WallpaperSources.updated.collectAsStateWithLifecycle()
    val sharedJson by s.wallpaperLook.state.collectAsStateWithLifecycle()
    val shown = item ?: WallpaperPlaylist.DEFAULT
    val uri = remember(shown, tick) { WallpaperSources.displayUri(context, shown) }
    val thumb by produceState(uri?.let { MediaThumbs.cached(Uri.parse(it)) }, uri) {
        if (value == null) value = uri?.let { MediaThumbs.load(context, Uri.parse(it), 720) }
    }
    val look = shown.look ?: Look.parse(sharedJson)
    val accent = remember { runCatching { context.getColor(android.R.color.system_accent1_300) }.getOrDefault(0xFFFFB74D.toInt()) }
    val filter = remember(look, accent) { ColorFilter.colorMatrix(ColorMatrix(ColourFx.matrix(look, accent))) }
    val caption = remember(shown, tick) { if (shown.kind == WallpaperKind.SOURCE) WallpaperSources.current(context, shown)?.caption else null }
    var refreshing by remember { mutableStateOf(false) }
    val aspect = (view.width.toFloat() / view.height.coerceAtLeast(1)).coerceIn(0.4f, 1.8f)

    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(
                Modifier
                    .width(if (aspect < 0.8f) 120.dp else 168.dp)
                    .aspectRatio(aspect)
                    .clip(RoundedCornerShape(18.dp))
                    .background(swatch(shown))
                    .clickable { WallpaperStudio.open(s, item?.id) },
            ) {
                thumb?.let {
                    // A rough idea of the framing: zoom about the framed point.
                    val f = look.frame(Shape.of(view.width, view.height))
                    Image(
                        it, contentDescription = null, contentScale = ContentScale.Crop, colorFilter = filter,
                        alignment = androidx.compose.ui.BiasAlignment(f.x * (f.zoom - 1f).coerceAtMost(1f), f.y * (f.zoom - 1f).coerceAtMost(1f)),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (shown.kind == WallpaperKind.SCENE) {
                    Text(shown.scene?.label ?: "Scene", color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.align(Alignment.Center))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Now showing", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(shown.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                caption?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                val errors by WallpaperSources.errors.collectAsStateWithLifecycle()
                if (shown.kind == WallpaperKind.SOURCE) {
                    val err = item?.let { errors[it.id] }
                    when {
                        err != null -> Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        thumb == null -> Text("Fetching the first photo…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(
                    buildString {
                        append(if (shown.look != null) "Its own look" else "Shared look")
                        if (look.effect != com.pridgey.homeslice.wallpaper.Effect.NONE) append(" · ${look.effect.label}")
                        if (count > 1) append(" · 1 of $count")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { WallpaperStudio.open(s, item?.id) }) { Text("Edit") }
                    if (count > 1) OutlinedButton(onClick = { WallpaperPlaylist.advance(s, "settings") }) { Text("Next") }
                    if (shown.kind == WallpaperKind.SOURCE && item != null) {
                        OutlinedButton(enabled = !refreshing, onClick = {
                            refreshing = true
                            scope.launch {
                                WallpaperSources.refresh(context, item.copy(refresh = 0))
                                refreshing = false
                            }
                        }) { Text(if (refreshing) "Fetching…" else "New photo") }
                    }
                    TextButton(onClick = onLibrary) { Text("Library") }
                }
            }
        }
    }
}

/** What can go in the playlist, as big, friendly tiles. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddWallpaperRow(onPhotos: () -> Unit, onVideos: () -> Unit, onScene: () -> Unit, onSource: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AddButton(androidx.compose.material.icons.Icons.Outlined.Photo, "Photos", onPhotos)
        AddButton(androidx.compose.material.icons.Icons.Outlined.Movie, "Videos", onVideos)
        AddButton(androidx.compose.material.icons.Icons.Outlined.AutoAwesome, "Scene", onScene)
        AddButton(androidx.compose.material.icons.Icons.Outlined.Public, "Photo source", onSource)
    }
}

@Composable
private fun AddButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 16.dp)) {
        androidx.compose.material3.Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

/**
 * Adding a photo source: pick one, fill in what it needs (a search, a subreddit, an Immich
 * server and album), choose how often it changes, and it starts showing right away.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SourceAdder(s: LauncherSettings, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf<SourceKind?>(null) }
    var query by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var server by remember { mutableStateOf("") }
    var albums by remember { mutableStateOf<List<WallpaperSources.ImmichAlbum>>(emptyList()) }
    var album by remember { mutableStateOf<WallpaperSources.ImmichAlbum?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableStateOf(1440) }
    val photosPermission = if (android.os.Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE
    val askPhotos = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (!ok) error = "Homeslice needs to see your photos for On this day."
    }

    fun add() {
        val k = kind ?: return
        val item = WallpaperItem(
            id = 0, kind = WallpaperKind.SOURCE, source = k,
            query = when (k) {
                SourceKind.IMMICH -> album?.id
                SourceKind.REDDIT, SourceKind.UNSPLASH -> query.trim().ifBlank { null }
                else -> null
            },
            server = server.trim().ifBlank { null }.takeIf { k == SourceKind.IMMICH },
            albumName = album?.name.takeIf { k == SourceKind.IMMICH },
            key = key.trim().ifBlank { null }.takeIf { k == SourceKind.IMMICH || k == SourceKind.UNSPLASH },
            refresh = refresh,
        )
        WallpaperPlaylist.add(s, listOf(item), showFirst = true)
        onDone()
    }

    val ready = when (kind) {
        null -> false
        SourceKind.UNSPLASH -> key.isNotBlank()
        SourceKind.IMMICH -> album != null
        SourceKind.ON_THIS_DAY -> context.checkSelfPermission(photosPermission) == PackageManager.PERMISSION_GRANTED
        else -> true
    }

    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(kind?.label ?: "Add a photo source") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val k = kind
                if (k == null) {
                    Text("A source brings in a new photo on its own: daily, every few hours, or each time it comes up.", style = MaterialTheme.typography.bodyMedium)
                    SourceKind.entries.forEach { sk ->
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).clickable {
                                kind = sk
                                query = when (sk) { SourceKind.REDDIT -> "EarthPorn"; SourceKind.UNSPLASH -> "nature"; else -> "" }
                                if (sk == SourceKind.ON_THIS_DAY && context.checkSelfPermission(photosPermission) != PackageManager.PERMISSION_GRANTED) askPhotos.launch(photosPermission)
                            },
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Text(sk.label, style = MaterialTheme.typography.titleMedium)
                                Text(sk.blurb, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    return@Column
                }
                Text(k.blurb, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when (k) {
                    SourceKind.REDDIT -> OutlinedTextField(query, { query = it }, label = { Text("Subreddit") }, prefix = { Text("r/") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    SourceKind.UNSPLASH -> {
                        OutlinedTextField(query, { query = it }, label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(key, { key = it }, label = { Text("Access key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                        Text("Free from unsplash.com/developers: create an app, then copy its Access Key.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    SourceKind.IMMICH -> {
                        OutlinedTextField(server, { server = it }, label = { Text("Server address") }, placeholder = { Text("https://photos.example.com") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(key, { key = it }, label = { Text("API key") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                        OutlinedButton(enabled = server.isNotBlank() && key.isNotBlank() && !loading, onClick = {
                            loading = true
                            error = null
                            scope.launch {
                                runCatching { WallpaperSources.immichAlbums(server, key) }
                                    .onSuccess { albums = it; if (it.isEmpty()) error = "No albums on that server." }
                                    .onFailure { error = "Couldn't reach Immich: ${it.message}" }
                                loading = false
                            }
                        }) { Text(if (loading) "Loading albums…" else "Load albums") }
                        if (albums.isNotEmpty()) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                albums.forEach { a -> FilterChip(selected = album == a, onClick = { album = a }, label = { Text("${a.name} (${a.count})") }) }
                            }
                        }
                    }
                    SourceKind.ON_THIS_DAY -> if (!ready) {
                        OutlinedButton(onClick = { askPhotos.launch(photosPermission) }) { Text("Allow access to photos") }
                    }
                    else -> Unit
                }
                Text("New photo", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
                val choices = if (k == SourceKind.APOD) listOf(1440 to "Daily (NASA updates once a day)")
                else listOf(0 to "Each time it comes up", 360 to "Every 6 hours", 1440 to "Daily")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    choices.forEach { (m, label) -> FilterChip(selected = refresh == m, onClick = { refresh = m }, label = { Text(label) }) }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { if (kind != null) TextButton(onClick = ::add, enabled = ready) { Text("Add and show") } },
        dismissButton = {
            TextButton(onClick = { if (kind != null) { kind = null; error = null } else onDone() }) { Text(if (kind != null) "Back" else "Cancel") }
        },
    )
}

/** Motion and light: Ken Burns drift, tilt parallax, and tuning to the room. */
@Composable
fun WallpaperMotionSettings(s: LauncherSettings) {
    val kb by s.wallpaperKenBurns.state.collectAsStateWithLifecycle()
    val kbSpeed by s.wallpaperKenBurnsSpeed.state.collectAsStateWithLifecycle()
    val tilt by s.wallpaperTilt.state.collectAsStateWithLifecycle()
    val tiltAmt by s.wallpaperTiltAmount.state.collectAsStateWithLifecycle()
    val ambient by s.wallpaperAmbient.state.collectAsStateWithLifecycle()
    ToggleLine("Slow drift", "Photos and videos pan and zoom gently, like a documentary (Ken Burns)", kb) { s.wallpaperKenBurns.set(it) }
    if (kb) Choices(listOf(0.5f to "Slower", 1f to "Gentle", 2f to "Livelier"), kbSpeed) { s.wallpaperKenBurnsSpeed.set(it) }
    ToggleLine("Tilt to look around", "The wallpaper shifts a little as you tilt the phone, for a sense of depth", tilt) { s.wallpaperTilt.set(it) }
    if (tilt) Choices(listOf(0.5f to "Subtle", 1f to "Natural", 1.8f to "Strong"), tiltAmt) { s.wallpaperTiltAmount.set(it) }
    ToggleLine("Adapt to the room", "Dimmer and warmer in the dark, clear in daylight, using the light sensor", ambient) { s.wallpaperAmbient.set(it) }
}

@Composable
private fun ToggleLine(title: String, subtitle: String, on: Boolean, onChange: (Boolean) -> Unit) = Kit.Switch(title, subtitle, on, onChange = onChange)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choices(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) = Kit.Chips(options, selected, onSelect)
