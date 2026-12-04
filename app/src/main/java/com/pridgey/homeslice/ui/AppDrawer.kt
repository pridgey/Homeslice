package com.pridgey.homeslice.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.apps.AppEntry
import com.pridgey.homeslice.apps.AppRepository
import com.pridgey.homeslice.apps.LaunchSource

/**
 * The app drawer: a sheet that follows your finger up from the bottom of the launcher's area.
 * Search sits at the top; Enter opens the highlighted first match. Pull down on the handle, or
 * on the list once it's scrolled to the top, to close.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppDrawer(
    apps: List<AppEntry>,
    generation: Int,
    query: String,
    onQueryChange: (String) -> Unit,
    gridState: LazyGridState,
    focusSearchToken: Int,
    sheetScroll: NestedScrollConnection,
    onHandleDrag: (Float) -> Unit,
    onHandleDragStopped: (Float) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val actions = LocalActions.current
    val settings = actions.app.settings
    val hidden by settings.hiddenApps.state.collectAsStateWithLifecycle()
    val hiddenInSearch by settings.hiddenInSearch.state.collectAsStateWithLifecycle()
    val iconScale by settings.iconScale.state.collectAsStateWithLifecycle()
    val labels by settings.drawerLabels.state.collectAsStateWithLifecycle()
    val results = remember(apps, query, hidden, hiddenInSearch) {
        // Hidden apps never appear in the list; they can still be found by searching if allowed.
        val visible = if (query.isNotBlank() && hiddenInSearch) apps else apps.filter { it.key !in hidden }
        filterApps(visible, query)
    }
    val close by rememberUpdatedState(onClose)
    val freeArea = LocalFreeArea.current
    val view = LocalView.current
    val pairFirst = actions.pairFirst
    val focus = remember { FocusRequester() }
    LaunchedEffect(focusSearchToken) {
        if (focusSearchToken == 0) return@LaunchedEffect
        // The sheet is only placed once it starts moving; give it a couple of frames first.
        withFrameNanos { }
        withFrameNanos { }
        runCatching { focus.requestFocus() }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.97f),
    ) {
        Column(Modifier.fillMaxSize().nestedScroll(sheetScroll)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .draggable(
                        state = rememberDraggableState(onHandleDrag),
                        orientation = Orientation.Vertical,
                        onDragStopped = { velocity -> onHandleDragStopped(velocity) },
                    )
                    .padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.height(24.dp), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier
                            .size(width = 36.dp, height = 4.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)),
                    )
                }
                TextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth()
                        .focusRequester(focus),
                    singleLine = true,
                    shape = CircleShape,
                    placeholder = { Text("Search apps") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                            }
                        }
                    },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = {
                        results.firstOrNull()?.let {
                            actions.open(it, LaunchSource(view, null), "drawer search enter", null, freeArea)
                            close()
                        }
                    }),
                )
                if (pairFirst != null) {
                    Text(
                        "Choose an app to open next to ${pairFirst.label}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }
                Box(Modifier.height(8.dp))
            }

            if (results.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.TopCenter) {
                    Text(
                        "No apps match \"$query\"",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(92.dp),
                    state = gridState,
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(results, key = { _, entry -> entry.key }) { index, entry ->
                        AppTile(
                            entry = entry,
                            iconSize = (AppRepository.ICON_SIZE_DP * iconScale).dp,
                            showLabel = labels,
                            generation = generation,
                            style = TileStyle.OnSurface,
                            from = if (query.isBlank()) "drawer" else "drawer search",
                            highlighted = query.isNotBlank() && index == 0,
                            onLaunched = close,
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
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
