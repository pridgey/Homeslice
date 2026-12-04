package com.pridgey.homeslice.ui

import android.text.format.DateFormat
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pridgey.homeslice.apps.AppEntry
import com.pridgey.homeslice.apps.AppRepository
import com.pridgey.homeslice.home.HomeStore
import com.pridgey.homeslice.log.EventLog
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val CELL_WIDTH = 92.dp

/**
 * Calm, glanceable home: the time and date on the wallpaper, pinned apps low where a thumb
 * reaches them, and a search pill at the bottom. Long-press empty space for the home menu.
 */
@Composable
fun HomeScreen(
    pinned: List<AppEntry>,
    repo: AppRepository,
    home: HomeStore,
    isDefaultHome: Boolean,
    onRequestDefaultHome: () -> Unit,
    onSearch: () -> Unit,
    onOpenMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onLongPress = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onOpenMenu()
                })
            },
    ) {
        val compact = maxWidth < 420.dp
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = if (compact) 16.dp else 28.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!isDefaultHome) {
                DefaultHomeBanner(onRequestDefaultHome)
                Spacer(Modifier.height(16.dp))
            }
            ClockBlock(compact, Modifier.fillMaxWidth().padding(horizontal = 8.dp))
            Spacer(Modifier.weight(1f))
            if (pinned.isEmpty()) {
                Text(
                    "Long-press any app in the drawer to add it here",
                    style = MaterialTheme.typography.bodyMedium.merge(OnWallpaperText),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                )
            } else {
                PinnedGrid(pinned, repo, home, Modifier.widthIn(max = 760.dp).fillMaxWidth())
            }
            Spacer(Modifier.height(16.dp))
            SearchPill(onSearch, Modifier.widthIn(max = 560.dp).fillMaxWidth())
        }
    }
}

@Composable
private fun ClockBlock(compact: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    val now by rememberMinuteClock()
    val timeFormat = remember(context) {
        DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm")
    }
    val dateFormat = remember { DateTimeFormatter.ofPattern("EEEE, MMMM d") }
    Column(modifier) {
        Text(
            now.format(timeFormat),
            style = MaterialTheme.typography.displayLarge.merge(OnWallpaperText).copy(
                fontSize = if (compact) 56.sp else 76.sp,
                fontWeight = FontWeight.Light,
                letterSpacing = (-1.5).sp,
            ),
        )
        Text(
            now.format(dateFormat),
            style = MaterialTheme.typography.titleMedium.merge(OnWallpaperText).copy(fontWeight = FontWeight.Medium),
        )
    }
}

/** The current time, updated once a minute on the minute rather than polled. */
@Composable
private fun rememberMinuteClock() = produceState(LocalDateTime.now()) {
    while (true) {
        value = LocalDateTime.now()
        delay(60_000L - System.currentTimeMillis() % 60_000L + 50L)
    }
}

/**
 * Pinned apps flow left to right into as many columns as fit, so the grid follows the space
 * it's given instead of holding fixed positions.
 */
@Composable
private fun PinnedGrid(pinned: List<AppEntry>, repo: AppRepository, home: HomeStore, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val columns = (maxWidth / CELL_WIDTH).toInt().coerceIn(3, 8)
        val widthDp = maxWidth.value.toInt()
        LaunchedEffect(columns, widthDp) {
            delay(400) // log where the grid settles
            EventLog.logIfChanged("home-grid", EventLog.Tag.LAYOUT, "home grid: $columns columns at ${widthDp}dp wide")
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            pinned.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { entry ->
                        AppTile(
                            entry = entry,
                            repo = repo,
                            pinned = true,
                            onPinToggle = { home.unpin(entry.key) },
                            from = "home",
                            style = TileStyle.OnWallpaper,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun SearchPill(onClick: () -> Unit, modifier: Modifier) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f),
        modifier = modifier.height(56.dp),
    ) {
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(14.dp))
            Text(
                "Search apps",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DefaultHomeBanner(onRequestDefaultHome: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Make Homeslice your home app so Home comes here",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            Box(Modifier.width(8.dp))
            FilledTonalButton(onClick = onRequestDefaultHome) { Text("Set as home") }
        }
    }
}
