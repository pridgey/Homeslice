package com.pridgey.homeslice.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.media.NowPlaying
import kotlinx.coroutines.delay

/**
 * What's playing, under the List home clock, in the list's own type and colours: the cover,
 * title and artist, play/pause and skip, and a hairline of progress. Tap to open the player.
 * It slides in when something plays and folds away when it stops.
 */
@Composable
internal fun ListNowPlaying(look: ListLook) {
    val s = LocalActions.current.app.settings
    val on by s.listNowPlaying.state.collectAsStateWithLifecycle()
    val track by NowPlaying.track.collectAsStateWithLifecycle()
    // Keep the last track while folding away so the card doesn't empty itself mid-animation.
    var last by remember { mutableStateOf(track) }
    if (track != null) last = track
    AnimatedVisibility(
        visible = on && track != null,
        enter = expandVertically(Motion.tipSpringSize, expandFrom = Alignment.Top) + fadeIn(tween(260, delayMillis = 60)),
        exit = fadeOut(tween(160)) + shrinkVertically(tween(260)),
    ) {
        last?.let { NowPlayingCard(it, look) }
    }
}

@Composable
private fun NowPlayingCard(t: NowPlaying.Track, look: ListLook) {
    val context = LocalContext.current
    val view = LocalView.current
    val end = look.align == "END"
    val center = look.align == "CENTER"
    Column(
        Modifier
            .padding(bottom = 14.dp)
            .widthIn(max = 440.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .pressable(onClick = { NowPlaying.open(context) }, shape = RoundedCornerShape(18.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = look.columnAlignment,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (center) Arrangement.Center else Arrangement.spacedBy(12.dp, if (end) Alignment.End else Alignment.Start),
            modifier = Modifier.fillMaxWidth(),
        ) {
            val parts = listOf<@Composable () -> Unit>(
                { Cover(t) },
                {
                    Column(
                        Modifier.weight(1f, fill = !center).padding(horizontal = if (center) 12.dp else 0.dp),
                        horizontalAlignment = if (end) Alignment.End else Alignment.Start,
                    ) {
                        AnimatedContent(t.title to t.artist, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(140)) }, label = "np-text") { (title, artist) ->
                            Column(horizontalAlignment = if (end) Alignment.End else Alignment.Start) {
                                WText(
                                    title,
                                    style = look.label.copy(fontSize = look.label.fontSize * 0.82f),
                                    color = look.textColor,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                artist?.takeIf { it.isNotBlank() }?.let {
                                    WText(
                                        look.text(it),
                                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = look.label.fontFamily),
                                        color = look.textColor.copy(alpha = 0.72f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                },
                {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (t.canGoBack && !center) {
                            Control(Icons.Filled.SkipPrevious, "Previous", look, small = true) { Feel.tick(view); NowPlaying.previous() }
                        }
                        Control(if (t.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (t.playing) "Pause" else "Play", look) {
                            Feel.tick(view)
                            NowPlaying.playPause()
                        }
                        if (t.canSkip) {
                            Control(Icons.Filled.SkipNext, "Next", look, small = true) { Feel.tick(view); NowPlaying.next() }
                        }
                    }
                },
            )
            (if (end) parts.reversed() else parts).forEach { it() }
        }
        if (t.durationMs > 0) Progress(t, look)
    }
}

@Composable
private fun Cover(t: NowPlaying.Track) {
    val art = remember(t.art) { t.art?.asImageBitmap() }
    Box(
        Modifier
            .size(48.dp)
            .shadow(6.dp, RoundedCornerShape(10.dp), clip = false)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(art, transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(300)) }, label = "np-art") { a ->
            if (a != null) {
                Image(a, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Control(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, look: ListLook, small: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(50))
            .pressable(onClick = onClick, shape = RoundedCornerShape(50))
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = look.textColor, modifier = Modifier.size(if (small) 24.dp else 30.dp))
    }
}

/** A hairline that fills as the track plays, ticking a few times a second only while playing. */
@Composable
private fun Progress(t: NowPlaying.Track, look: ListLook) {
    var fraction by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(t) {
        while (true) {
            fraction = (t.position().toFloat() / t.durationMs).coerceIn(0f, 1f)
            if (!t.playing) break
            delay(250)
        }
    }
    Box(
        Modifier
            .padding(top = 8.dp)
            .fillMaxWidth()
            .height(2.dp)
            .clip(RoundedCornerShape(1.dp))
            .background(look.textColor.copy(alpha = 0.18f)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction)
                .height(2.dp)
                .background(look.accent),
        )
    }
}
