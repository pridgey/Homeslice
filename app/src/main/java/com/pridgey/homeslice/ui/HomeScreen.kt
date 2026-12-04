package com.pridgey.homeslice.ui

import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pridgey.homeslice.apps.AppEntry
import com.pridgey.homeslice.apps.AppRepository
import com.pridgey.homeslice.home.HomeStore
import com.pridgey.homeslice.log.EventLog
import kotlinx.coroutines.delay

private val CELL_WIDTH = 88.dp

@Composable
fun HomeScreen(
    pinned: List<AppEntry>,
    repo: AppRepository,
    home: HomeStore,
    isDefaultHome: Boolean,
    onRequestDefaultHome: () -> Unit,
    onOpenDrawer: () -> Unit,
    onOpenDebug: () -> Unit,
) {
    val openDrawer by rememberUpdatedState(onOpenDrawer)
    Column(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                // Swipe up anywhere on home opens the drawer.
                var total = 0f
                val threshold = 64.dp.toPx()
                detectVerticalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = { if (total < -threshold) openDrawer() },
                    onDragCancel = { total = 0f },
                ) { _, dy -> total += dy }
            }
            .padding(12.dp),
    ) {
        if (!isDefaultHome) DefaultHomeBanner(onRequestDefaultHome)
        if (pinned.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    "Swipe up or tap Apps, then long-press an app and choose Add to home.",
                    style = MaterialTheme.typography.bodyMedium.merge(OnWallpaperLabel),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(32.dp),
                )
            }
        } else {
            HomeGrid(pinned, repo, home, Modifier.weight(1f).fillMaxWidth())
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onOpenDebug) {
                Text("Debug", style = MaterialTheme.typography.labelLarge.merge(OnWallpaperLabel))
            }
            FilledTonalButton(onClick = onOpenDrawer) { Text("Apps") }
        }
    }
}

/**
 * Pinned apps flow left to right into as many columns as fit, so the grid follows the
 * space it is given rather than holding fixed positions.
 */
@Composable
private fun HomeGrid(pinned: List<AppEntry>, repo: AppRepository, home: HomeStore, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val columns = (maxWidth / CELL_WIDTH).toInt().coerceIn(3, 10)
        val widthDp = maxWidth.value.toInt()
        LaunchedEffect(columns, widthDp) {
            delay(400) // log where the grid settles, not every animation frame
            EventLog.logIfChanged("home-grid", EventLog.Tag.LAYOUT, "home grid: $columns columns at ${widthDp}dp wide")
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            pinned.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { entry ->
                        AppTile(
                            entry = entry,
                            repo = repo,
                            pinned = true,
                            onPinToggle = { home.unpin(entry.key) },
                            from = "home",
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
private fun DefaultHomeBanner(onRequestDefaultHome: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        tonalElevation = 6.dp,
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Homeslice isn't your home app yet, so Home goes to your old launcher.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.padding(4.dp))
            Button(onClick = onRequestDefaultHome) { Text("Set as home") }
        }
    }
}
