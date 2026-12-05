package com.pridgey.homeslice

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.ui.LauncherTheme
import com.pridgey.homeslice.ui.LibraryThumb
import com.pridgey.homeslice.ui.copyIn
import com.pridgey.homeslice.wallpaper.WallpaperItem
import com.pridgey.homeslice.wallpaper.WallpaperKind
import com.pridgey.homeslice.wallpaper.WallpaperPlaylist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Share to Homeslice": photos and videos shared from Google Photos (or any app) are copied
 * into Homeslice, because the sharing app's permission ends when this screen closes, and added
 * to the wallpaper playlist.
 */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val uris = sharedUris(intent)
        EventLog.log(EventLog.Tag.WALL, "share received: ${uris.size} item(s) from ${referrer?.host ?: "another app"}")
        if (uris.isEmpty()) {
            Toast.makeText(this, "Nothing Homeslice can use was shared", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        val kinds = uris.map { isVideo(it) }
        val app = application as LauncherApp
        setContent {
            LauncherTheme {
                val scope = rememberCoroutineScope()
                var copying by remember { mutableStateOf(false) }
                var done by remember { mutableIntStateOf(0) }
                fun add(showNow: Boolean) {
                    copying = true
                    scope.launch {
                        val copied = withContext(Dispatchers.IO) {
                            uris.mapIndexedNotNull { i, uri -> copyIn(this@ShareActivity, uri)?.let { it to kinds[i] }.also { done = i + 1 } }
                        }
                        WallpaperPlaylist.add(
                            app.settings,
                            copied.map { (uri, video) -> WallpaperItem(0, if (video) WallpaperKind.VIDEO else WallpaperKind.PHOTO, uri = uri.toString()) },
                            showFirst = showNow,
                        )
                        val failed = uris.size - copied.size
                        Toast.makeText(
                            this@ShareActivity,
                            "Added ${copied.size} to your wallpapers" + if (failed > 0) " ($failed couldn't be read)" else "",
                            Toast.LENGTH_SHORT,
                        ).show()
                        finish()
                    }
                }
                Box(
                    Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).clickable(enabled = !copying) { finish() },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(12.dp)
                            .widthIn(max = 560.dp)
                            .fillMaxWidth()
                            .clickable(enabled = false) {},
                    ) {
                        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            val photos = kinds.count { !it }
                            val videos = kinds.count { it }
                            Text("Add to Homeslice wallpapers", style = MaterialTheme.typography.titleLarge)
                            Text(
                                listOfNotNull(
                                    "$photos photo${if (photos == 1) "" else "s"}".takeIf { photos > 0 },
                                    "$videos video${if (videos == 1) "" else "s"}".takeIf { videos > 0 },
                                ).joinToString(" and "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                uris.take(20).forEachIndexed { i, uri ->
                                    LibraryThumb(
                                        WallpaperItem(i.toLong(), if (kinds[i]) WallpaperKind.VIDEO else WallpaperKind.PHOTO, uri = uri.toString()),
                                        Modifier.size(72.dp).clip(MaterialTheme.shapes.small),
                                    )
                                }
                            }
                            if (copying) {
                                Text("Copying ${done.coerceAtMost(uris.size)} of ${uris.size}…", style = MaterialTheme.typography.bodyMedium)
                                LinearProgressIndicator(progress = { done.toFloat() / uris.size }, modifier = Modifier.fillMaxWidth())
                            } else {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                                    TextButton(onClick = { finish() }) { Text("Cancel") }
                                    FilledTonalButton(onClick = { add(showNow = false) }) { Text("Add") }
                                    Button(onClick = { add(showNow = true) }) { Text("Add and show") }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun sharedUris(intent: Intent): List<Uri> = buildList {
        when (intent.action) {
            Intent.ACTION_SEND -> stream(intent)?.let(::add)
            Intent.ACTION_SEND_MULTIPLE -> streams(intent)?.let(::addAll)
        }
        if (isEmpty()) intent.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let(::add) }
    }.distinct().filter { val t = contentResolver.getType(it) ?: ""; t.startsWith("image/") || t.startsWith("video/") || t.isEmpty() }

    @Suppress("DEPRECATION")
    private fun stream(intent: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun streams(intent: Intent): List<Uri>? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)

    private fun isVideo(uri: Uri) = contentResolver.getType(uri)?.startsWith("video/") == true
}
