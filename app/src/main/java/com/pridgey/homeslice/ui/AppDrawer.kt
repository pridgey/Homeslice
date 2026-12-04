package com.pridgey.homeslice.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.apps.AppEntry
import com.pridgey.homeslice.apps.AppRepository
import com.pridgey.homeslice.apps.LaunchSource
import com.pridgey.homeslice.home.HomeStore

@Composable
fun AppDrawer(
    apps: List<AppEntry>,
    repo: AppRepository,
    home: HomeStore,
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    val pinned by home.pinned.collectAsStateWithLifecycle()
    val results = remember(apps, query) { filterApps(apps, query) }
    val close by rememberUpdatedState(onClose)
    val freeArea = LocalFreeArea.current
    val view = LocalView.current

    Column(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xF0121417))
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        // Drag handle: pull down to close.
        Box(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .pointerInput(Unit) {
                    var total = 0f
                    val threshold = 48.dp.toPx()
                    detectVerticalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = { if (total > threshold) close() },
                        onDragCancel = { total = 0f },
                    ) { _, dy -> total += dy }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(width = 40.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.4f)),
            )
        }
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Search apps") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = {
                results.firstOrNull()?.let {
                    repo.launch(it, null, "drawer search enter", freeArea, LaunchSource(view, null))
                    close()
                }
            }),
        )
        Spacer(Modifier.height(8.dp))
        LazyVerticalGrid(columns = GridCells.Adaptive(88.dp), modifier = Modifier.fillMaxSize()) {
            items(results, key = { it.key }) { entry ->
                val isPinned = entry.key in pinned
                AppTile(
                    entry = entry,
                    repo = repo,
                    pinned = isPinned,
                    onPinToggle = { if (isPinned) home.unpin(entry.key) else home.pin(entry.key) },
                    from = if (query.isBlank()) "drawer" else "drawer search",
                    onLaunched = close,
                )
            }
        }
    }
}

/** Matches anywhere in the label; labels that start with the query come first. */
private fun filterApps(apps: List<AppEntry>, query: String): List<AppEntry> {
    val q = query.trim()
    if (q.isEmpty()) return apps
    return apps
        .filter { it.label.contains(q, ignoreCase = true) }
        .sortedBy { if (it.label.startsWith(q, ignoreCase = true)) 0 else 1 }
}
