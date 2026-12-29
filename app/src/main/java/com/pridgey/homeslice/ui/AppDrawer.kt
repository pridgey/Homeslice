package com.pridgey.homeslice.ui

import androidx.compose.runtime.produceState
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.grid.GridItemSpan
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
    val frequentOn by settings.drawerFrequent.state.collectAsStateWithLifecycle()
    val webOn by settings.drawerWebSearch.state.collectAsStateWithLifecycle()
    val webEngine by settings.drawerWebEngine.state.collectAsStateWithLifecycle()
    val usageVersion by actions.app.apps.usage.version.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    val results = remember(apps, query, hidden, hiddenInSearch) {
        // Hidden apps never appear in the list; they can still be found by searching if allowed.
        val visible = if (query.isNotBlank() && hiddenInSearch) apps else apps.filter { it.key !in hidden }
        filterApps(visible, query)
    }
    val close by rememberUpdatedState(onClose)
    // App shortcuts ("New incognito tab", "Scan a document"…), gathered the first time you search.
    val searching = query.isNotBlank()
    val shortcutIndex by produceState(emptyList<Pair<AppEntry, android.content.pm.ShortcutInfo>>(), apps, searching) {
        if (!searching || value.isNotEmpty()) return@produceState
        value = withContext(Dispatchers.IO) {
            apps.filter { it.key !in hidden }.flatMap { a -> runCatching { actions.app.apps.shortcuts(a) }.getOrDefault(emptyList()).map { a to it } }
        }
    }
    val shortcutHits = remember(shortcutIndex, query) {
        val q = fold(query.trim())
        if (q.length < 2) emptyList() else shortcutIndex.filter { (_, sc) ->
            fold(sc.shortLabel?.toString().orEmpty()).contains(q) || fold(sc.longLabel?.toString().orEmpty()).contains(q)
        }.take(6)
    }
    val freeArea = LocalFreeArea.current
    val view = LocalView.current
    val pairFirst = actions.pairFirst
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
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

            if (results.isEmpty() && shortcutHits.isEmpty()) {
                Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "No apps match \u201c${query.trim()}\u201d",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (webOn) {
                        Spacer(Modifier.height(12.dp))
                        WebFallback(query, webEngine) { close() }
                    }
                }
            } else {
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                val showStrip = query.isBlank() && results.size > 24
                // The letter strip takes room from the grid, so count columns after making space for it.
                // The grid uses this same count, which keeps the frequent apps to exactly one row.
                val gridStart = 12.dp
                val gridEnd = if (showStrip) 30.dp else 12.dp
                val perRow = ((maxWidth - gridStart - gridEnd) / 92.dp).toInt().coerceAtLeast(1)
                val frequent = remember(apps, hidden, usageVersion, query, frequentOn, perRow) {
                    if (!frequentOn || query.isNotBlank()) emptyList() else {
                        val byKey = apps.filter { it.key !in hidden }.associateBy { it.key }
                        actions.app.apps.usage.top(byKey.keys, perRow).mapNotNull(byKey::get)
                    }
                }
                // Where each letter starts in the grid (after the frequent row and its headings).
                val letterIndex = remember(results, frequent) {
                    val offset = if (frequent.size >= 3) frequent.size + 2 else 0
                    val map = LinkedHashMap<Char, Int>()
                    results.forEachIndexed { i, a ->
                        val c = a.label.firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: '#'
                        if (c !in map) map[c] = i + offset
                    }
                    map
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(perRow),
                    state = gridState,
                    contentPadding = PaddingValues(start = gridStart, end = gridEnd, top = 4.dp, bottom = 24.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (frequent.size >= 3) {
                        item(key = "h-frequent", span = { GridItemSpan(maxLineSpan) }) { DrawerHeading("Frequently used") }
                        itemsIndexed(frequent, key = { _, entry -> "f:" + entry.key }) { _, entry ->
                            AppTile(
                                entry = entry,
                                iconSize = (AppRepository.ICON_SIZE_DP * iconScale).dp,
                                showLabel = labels,
                                generation = generation,
                                style = TileStyle.OnSurface,
                                from = "drawer frequent",
                                onLaunched = close,
                            )
                        }
                        item(key = "h-all", span = { GridItemSpan(maxLineSpan) }) { DrawerHeading("All apps") }
                    }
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
                    if (shortcutHits.isNotEmpty()) {
                        item(key = "h-shortcuts", span = { GridItemSpan(maxLineSpan) }) { DrawerHeading("Shortcuts") }
                        items(shortcutHits.size, key = { "sc:" + shortcutHits[it].first.key + shortcutHits[it].second.id }, span = { GridItemSpan(maxLineSpan) }) { i ->
                            val (entry, sc) = shortcutHits[i]
                            ShortcutRow(entry, sc) {
                                actions.app.apps.startShortcut(sc)
                                close()
                            }
                        }
                    }
                    if (webOn && query.isNotBlank()) {
                        item(key = "web", span = { GridItemSpan(maxLineSpan) }) {
                            WebFallback(query, webEngine) { close() }
                        }
                    }
                }
                if (showStrip) {
                    DrawerLetterStrip(
                        letters = letterIndex.keys.toList(),
                        onLetter = { c -> letterIndex[c]?.let { idx -> scope.launch { runCatching { gridState.scrollToItem(idx) } } } },
                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(0.86f).width(28.dp),
                    )
                }
                }
            }
        }
    }
}

/**
 * Finds apps the way people type: whole-label prefix first, then any word that starts with it,
 * then initials ("gm" → Google Maps), then anywhere in the name, then (3+ letters) the letters in
 * order with gaps, which forgives small typos. Accents are ignored.
 */
private fun filterApps(apps: List<AppEntry>, query: String): List<AppEntry> {
    val q = fold(query.trim())
    if (q.isEmpty()) return apps
    return apps.mapNotNull { a ->
        val label = fold(a.label)
        val words = label.split(' ', '-', '_', '.').filter { it.isNotEmpty() }
        val initials = words.joinToString("") { it.take(1) }
        val rank = when {
            label.startsWith(q) -> 0
            words.any { it.startsWith(q) } -> 1
            q.length >= 2 && initials.startsWith(q) -> 2
            q in label -> 3
            q.length >= 3 && isSubsequence(q, label) -> 4
            else -> return@mapNotNull null
        }
        a to rank
    }.sortedWith(compareBy({ it.second }, { it.first.label.length })).map { it.first }
}

private fun fold(s: String): String =
    java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

private fun isSubsequence(q: String, s: String): Boolean {
    var i = 0
    for (c in s) if (i < q.length && c == q[i]) i++
    return i == q.length
}

@Composable
private fun DrawerHeading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 8.dp, top = 8.dp, bottom = 2.dp),
    )
}

/** When search can't find (just) an app: search the web or the Play Store instead. */
@Composable
private fun WebFallback(query: String, engineName: String, onDone: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val engine = runCatching { com.pridgey.homeslice.widgets.SearchEngine.valueOf(engineName) }.getOrDefault(com.pridgey.homeslice.widgets.SearchEngine.DUCKDUCKGO)
    val q = query.trim()
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FallbackRow("Search ${engine.label} for \u201c$q\u201d") {
            com.pridgey.homeslice.widgets.runWebSearch(context, engine, emptyMap(), q)
            onDone()
        }
        FallbackRow("Search Play Store for \u201c$q\u201d") {
            runCatching {
                context.startActivity(
                    android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("market://search?q=" + android.net.Uri.encode(q)))
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            onDone()
        }
    }
}

@Composable
private fun FallbackRow(text: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .widthIn(max = 640.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(14.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}


/** One app shortcut in search results: its icon, its name, and which app it's from. */
@Composable
private fun ShortcutRow(entry: AppEntry, shortcut: android.content.pm.ShortcutInfo, onClick: () -> Unit) {
    val app = LocalActions.current.app
    val icon by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, shortcut.id) {
        value = withContext(Dispatchers.IO) { app.apps.shortcutIcon(shortcut)?.asImageBitmap() }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            icon?.let { androidx.compose.foundation.Image(it, contentDescription = null, modifier = Modifier.size(28.dp)) }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(shortcut.shortLabel?.toString() ?: shortcut.id, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
            Text(entry.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

/** A–Z down the drawer's edge: touch or slide to jump, with a tick per letter. */
@Composable
private fun DrawerLetterStrip(letters: List<Char>, onLetter: (Char) -> Unit, modifier: Modifier) {
    TipOnce(Tips.DRAWER_LETTERS, "Slide along the letters on the side to jump through your apps")
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    var height by remember { mutableStateOf(1) }
    var current by remember { mutableStateOf<Char?>(null) }
    fun at(y: Float) {
        if (letters.isEmpty()) return
        val c = letters[((y / height) * letters.size).toInt().coerceIn(0, letters.lastIndex)]
        if (c != current) {
            current = c
            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            onLetter(c)
        }
    }
    Box(
        modifier
            .onSizeChanged { height = it.height.coerceAtLeast(1) }
            .pointerInput(letters) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    at(down.position.y)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        ch.consume()
                        at(ch.position.y)
                    }
                    current = null
                }
            },
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally) {
            letters.forEach { c ->
                Text(
                    c.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (c == current) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Medium,
                    color = if (c == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
