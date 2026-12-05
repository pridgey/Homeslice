package com.pridgey.homeslice.ui

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pridgey.homeslice.log.EventLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** One photo or video on the phone. */
data class MediaEntry(val uri: Uri, val video: Boolean, val album: String, val durationMs: Long)

/**
 * Homeslice's own photo and video picker, replacing the system one: album tabs, a thumbnail
 * grid, numbered multi-select, video lengths, and "Other apps" for Google Photos and the like
 * (anything picked there is copied into Homeslice so it keeps working).
 *
 * Returns a function that opens it. [onPicked] gets the chosen items in the order picked.
 */
@Composable
fun rememberMediaPicker(images: Boolean, videos: Boolean, multiple: Boolean, onPicked: (List<Uri>) -> Unit): () -> Unit {
    var open by remember { mutableStateOf(false) }
    val picked by rememberUpdatedState(onPicked)
    if (open) {
        MediaPickerDialog(
            images = images,
            videos = videos,
            multiple = multiple,
            onPicked = {
                open = false
                if (it.isNotEmpty()) picked(it)
            },
            onDismiss = { open = false },
        )
    }
    return { open = true }
}

private enum class Access { NONE, PARTIAL, FULL }

private fun access(context: Context): Access {
    fun has(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    return when {
        Build.VERSION.SDK_INT >= 33 && (has(Manifest.permission.READ_MEDIA_IMAGES) || has(Manifest.permission.READ_MEDIA_VIDEO)) -> Access.FULL
        Build.VERSION.SDK_INT >= 34 && has(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> Access.PARTIAL
        Build.VERSION.SDK_INT < 33 && has(Manifest.permission.READ_EXTERNAL_STORAGE) -> Access.FULL
        else -> Access.NONE
    }
}

private fun permissionsToAsk(): Array<String> = when {
    Build.VERSION.SDK_INT >= 34 -> arrayOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    )
    Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
    else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
}

@Composable
internal fun MediaPickerDialog(
    images: Boolean,
    videos: Boolean,
    multiple: Boolean,
    /** Off when another app opened Homeslice as its picker (it can't receive our private copies). */
    showOtherApps: Boolean = true,
    onPicked: (List<Uri>) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var accessState by remember { mutableStateOf(access(context)) }
    var reload by remember { mutableIntStateOf(0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        accessState = access(context)
        reload++
    }
    LaunchedEffect(Unit) { if (accessState == Access.NONE) ask.launch(permissionsToAsk()) }

    val all by produceState<List<MediaEntry>?>(null, accessState, reload) {
        value = if (accessState == Access.NONE) emptyList() else withContext(Dispatchers.IO) { queryMedia(context, images, videos) }
    }
    var album by remember { mutableStateOf<String?>(null) } // null = everything, "\u0000video" = videos only
    val selected = remember { mutableStateListOf<Uri>() }
    var copying by remember { mutableStateOf(false) }

    val otherApps = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data ?: return@rememberLauncherForActivityResult
        val uris = buildList {
            data.clipData?.let { clip -> for (i in 0 until clip.itemCount) add(clip.getItemAt(i).uri) }
            if (isEmpty()) data.data?.let(::add)
        }
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        copying = true
        scope.launch {
            val copied = withContext(Dispatchers.IO) { uris.mapNotNull { copyIn(context, it) } }
            copying = false
            onPicked(if (multiple) copied else copied.take(1))
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                // Top bar
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, contentDescription = "Close") }
                    Text(
                        when {
                            images && videos -> if (multiple) "Choose photos and videos" else "Choose a photo or video"
                            videos -> if (multiple) "Choose videos" else "Choose a video"
                            else -> if (multiple) "Choose photos" else "Choose a photo"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    if (showOtherApps) TextButton(onClick = {
                        val mimes = listOfNotNull("image/*".takeIf { images }, "video/*".takeIf { videos }).toTypedArray()
                        val intent = Intent(Intent.ACTION_GET_CONTENT)
                            .setType(if (mimes.size == 1) mimes[0] else "*/*")
                            .putExtra(Intent.EXTRA_MIME_TYPES, mimes)
                            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
                            .addCategory(Intent.CATEGORY_OPENABLE)
                        otherApps.launch(Intent.createChooser(intent, "Pick from"))
                    }) { Text("Other apps") }
                }

                when {
                    copying -> Centered("Copying into Homeslice…")
                    accessState == Access.NONE -> Column(
                        Modifier.fillMaxSize().padding(32.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Homeslice needs to see your photos and videos to show them here.", style = MaterialTheme.typography.bodyLarge)
                        Button(onClick = { ask.launch(permissionsToAsk()) }) { Text("Allow access") }
                        Text(
                            "If you said no before, allow it in Homeslice's app info under Permissions. Or use “Other apps” above.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    all == null -> Centered("Loading…")
                    else -> {
                        val list = all.orEmpty()
                        if (accessState == Access.PARTIAL) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(MaterialTheme.shapes.medium)
                                    .background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "Homeslice can only see some of your photos.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { ask.launch(permissionsToAsk()) }) { Text("Change") }
                            }
                        }
                        // Album tabs
                        val albums = remember(list) {
                            list.groupingBy { it.album }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
                        }
                        Row(
                            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(selected = album == null, onClick = { album = null }, label = { Text("All") })
                            if (images && videos && list.any { it.video }) {
                                FilterChip(selected = album == VIDEOS, onClick = { album = VIDEOS }, label = { Text("Videos") })
                            }
                            albums.forEach { a -> FilterChip(selected = album == a, onClick = { album = a }, label = { Text(a) }) }
                        }
                        val shown = remember(list, album) {
                            when (album) {
                                null -> list
                                VIDEOS -> list.filter { it.video }
                                else -> list.filter { it.album == album }
                            }
                        }
                        if (shown.isEmpty()) {
                            Centered("Nothing here")
                        } else {
                            Box(Modifier.weight(1f)) {
                                LazyVerticalGrid(
                                    columns = GridCells.Adaptive(108.dp),
                                    modifier = Modifier.fillMaxSize(),
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    items(shown, key = { it.uri.toString() }) { entry ->
                                        val order = selected.indexOf(entry.uri)
                                        Tile(entry, order, multiple) {
                                            if (!multiple) {
                                                onPicked(listOf(entry.uri))
                                            } else if (order >= 0) {
                                                selected.remove(entry.uri)
                                            } else {
                                                selected.add(entry.uri)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (multiple) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                                if (selected.isNotEmpty()) OutlinedButton(onClick = { selected.clear() }) { Text("Clear") }
                                Button(onClick = { onPicked(selected.toList()) }, enabled = selected.isNotEmpty()) {
                                    Text(if (selected.isEmpty()) "Add" else "Add ${selected.size}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val VIDEOS = "\u0000videos"

@Composable
private fun Centered(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Tile(entry: MediaEntry, order: Int, multiple: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val thumb by produceState(MediaThumbs.cached(entry.uri), entry.uri) {
        if (value == null) value = MediaThumbs.load(context, entry.uri, 256)
    }
    val picked = order >= 0
    Box(
        Modifier
            .aspectRatio(1f)
            .clickable(onClick = onClick)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .then(if (picked) Modifier.border(3.dp, MaterialTheme.colorScheme.primary) else Modifier),
    ) {
        thumb?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        if (entry.video) {
            Text(
                formatDuration(entry.durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                    .background(Color.Black.copy(alpha = 0.55f), MaterialTheme.shapes.extraSmall).padding(horizontal = 4.dp, vertical = 1.dp),
            )
        }
        if (multiple) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape)
                    .background(if (picked) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.25f))
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                if (picked) Text("${order + 1}", color = MaterialTheme.colorScheme.onPrimary, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun formatDuration(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

private fun queryMedia(context: Context, images: Boolean, videos: Boolean): List<MediaEntry> {
    val types = listOfNotNull(
        MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE.takeIf { images },
        MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO.takeIf { videos },
    )
    val projection = arrayOf(
        MediaStore.Files.FileColumns._ID,
        MediaStore.Files.FileColumns.MEDIA_TYPE,
        MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
        MediaStore.MediaColumns.DURATION,
    )
    val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (${types.joinToString(",")})"
    val out = ArrayList<MediaEntry>()
    runCatching {
        context.contentResolver.query(
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL),
            projection, selection, null,
            "${MediaStore.MediaColumns.DATE_ADDED} DESC",
        )?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val type = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MEDIA_TYPE)
            val bucket = c.getColumnIndexOrThrow(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            val duration = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DURATION)
            while (c.moveToNext()) {
                val video = c.getInt(type) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO
                val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                out += MediaEntry(
                    uri = ContentUris.withAppendedId(base, c.getLong(id)),
                    video = video,
                    album = c.getString(bucket) ?: "Other",
                    durationMs = if (c.isNull(duration)) 0L else c.getLong(duration),
                )
            }
        }
    }.onFailure { EventLog.log(EventLog.Tag.ERR, "media picker query failed: $it") }
    return out
}

/** Copies a file picked from another app into Homeslice, so access doesn't expire. */
internal fun copyIn(context: Context, uri: Uri): Uri? = runCatching {
    val resolver = context.contentResolver
    val type = resolver.getType(uri)
    val ext = type?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) } ?: "bin"
    val dir = File(context.filesDir, "media").apply { mkdirs() }
    val file = File(dir, "${UUID.randomUUID()}.$ext")
    resolver.openInputStream(uri)!!.use { input -> file.outputStream().use { input.copyTo(it) } }
    EventLog.log(EventLog.Tag.WALL, "copied picked file in: ${file.name} (${file.length() / 1024} KB)")
    Uri.fromFile(file)
}.onFailure { EventLog.log(EventLog.Tag.ERR, "couldn't copy $uri: $it") }.getOrNull()

/** Thumbnails for photos and videos, from the media store or (for copied files) decoded directly. */
object MediaThumbs {
    private val cache = object : LruCache<String, ImageBitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    fun cached(uri: Uri): ImageBitmap? = cache.get(uri.toString())

    suspend fun load(context: Context, uri: Uri, px: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        cache.get(uri.toString())?.let { return@withContext it }
        val bitmap = runCatching { context.contentResolver.loadThumbnail(uri, Size(px, px), null) }.getOrNull()
            ?: runCatching {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                    val scale = px.toFloat() / minOf(info.size.width, info.size.height)
                    if (scale < 1f) d.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                }
            }.getOrNull()
            ?: runCatching {
                MediaMetadataRetriever().use { r ->
                    r.setDataSource(context, uri)
                    r.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, px, px)
                }
            }.getOrNull()
        bitmap?.asImageBitmap()?.also { cache.put(uri.toString(), it) }
    }

    /** Deletes a file that was copied in, when it's no longer used. */
    fun deleteIfCopied(context: Context, uri: String?) {
        val u = uri?.let(Uri::parse) ?: return
        if (u.scheme == "file" && u.path?.startsWith(File(context.filesDir, "media").path) == true) {
            runCatching { File(u.path!!).delete() }
        }
    }
}
