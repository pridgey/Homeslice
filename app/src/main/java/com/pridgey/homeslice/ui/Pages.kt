package com.pridgey.homeslice.ui

import android.app.TimePickerDialog
import android.os.Bundle
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.home.HomePage
import com.pridgey.homeslice.home.HomePages
import com.pridgey.homeslice.home.HomeProfile
import com.pridgey.homeslice.wallpaper.WallpaperPlaylist
import com.pridgey.homeslice.widgets.WidgetTouch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor

/** Tells the wallpaper where among the pages the home is, so it can drift along. */
object WallpaperDrift {
    private var last = Float.NaN

    fun set(value: Float) {
        if (value == last || (value.isNaN() && last.isNaN())) return
        last = value
        InLauncherWallpaper.player?.command(WallpaperPlaylist.CMD_PAN, 0, 0, Bundle().apply { putFloat("pan", value) })
    }
}

/** Stops page swipes that start on a widget's own sideways-scrolling content. */
val WidgetSwipeGuard = object : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
        if (source == NestedScrollSource.UserInput && WidgetTouch.horizontal) Offset(available.x, 0f) else Offset.Zero
}

/**
 * The pager for a home's pages, kept in step with the launcher: it tells the store which page
 * is showing (new things go there), ticks when a page settles, drifts the wallpaper, and on
 * Home goes to the page Home should open (by schedule, the first page, or where you were).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun rememberHomePager(profile: HomeProfile, count: Int, realCount: Int): PagerState {
    val actions = LocalActions.current
    val store = actions.app.home
    val s = actions.app.settings
    val haptics = LocalHapticFeedback.current
    val state = rememberPagerState(initialPage = store.currentPage(profile).coerceIn(0, (count - 1).coerceAtLeast(0))) { count }
    val parallax by s.pageParallax.state.collectAsStateWithLifecycle()
    var settledOnce by remember { mutableStateOf(false) }
    LaunchedEffect(state, profile, realCount) {
        snapshotFlow { state.settledPage }.distinctUntilChanged().collect { page ->
            store.setCurrentPage(profile, page.coerceAtMost(realCount - 1))
            if (settledOnce && s.listHaptics.value) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            settledOnce = true
        }
    }
    LaunchedEffect(state, count, parallax) {
        if (!parallax || realCount <= 1) {
            WallpaperDrift.set(Float.NaN)
            return@LaunchedEffect
        }
        snapshotFlow { state.currentPage + state.currentPageOffsetFraction }.collect { pos ->
            WallpaperDrift.set((pos / (realCount - 1).coerceAtLeast(1)) * 2f - 1f)
        }
    }
    val presses by HomeSignals.presses.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    LaunchedEffect(presses) {
        if (presses == 0) return@LaunchedEffect
        val pages = HomePages.read(s, profile)
        val target = HomePages.homeTarget(s.pageHome.value, pages, state.currentPage, realCount)
        if (target != state.currentPage) scope.launch { runCatching { state.animateScrollToPage(target) } }
    }
    return state
}

/** Where the pager is, as a fractional page (2.5 = halfway from the third page to the fourth). */
@OptIn(ExperimentalFoundationApi::class)
fun PagerState.position(): Float = currentPage + currentPageOffsetFraction

/** How far page [page] is from the centre of the screen right now, in pages. */
@OptIn(ExperimentalFoundationApi::class)
fun PagerState.offsetOf(page: Int): Float = position() - page

/**
 * Page dots: the current one stretches into a short bar. They show while you swipe and for a
 * moment after, then fade away (always shown in [pinned]).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PageDots(state: PagerState, count: Int, pinned: Boolean, color: Color, modifier: Modifier = Modifier) {
    if (count <= 1) return
    var recently by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { moving ->
            if (moving) recently = true else {
                kotlinx.coroutines.delay(1400)
                recently = false
            }
        }
    }
    val alpha by animateFloatAsState(if (pinned || recently || state.isScrollInProgress) 1f else 0f, tween(350), label = "dots")
    Row(
        modifier.graphicsLayer { this.alpha = alpha },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val pos = state.position()
        repeat(count) { i ->
            val near = (1f - abs(pos - i)).coerceIn(0f, 1f)
            Box(
                Modifier
                    .height(6.dp)
                    .size(width = (6f + 12f * near).dp, height = 6.dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.35f + 0.6f * near)),
            )
        }
    }
}

/**
 * The page names under the List home clock, laid end to end and slid with your finger, so
 * the current page's name sits in place and its neighbours trail off to the side, fading.
 * Tap a name to go there; long-press for the page's options.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PageTitleRail(
    state: PagerState,
    names: List<String>,
    style: TextStyle,
    color: Color,
    accent: Color,
    align: String,
    onTap: (Int) -> Unit,
    onLongPress: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val gap = 22.dp
    Layout(
        modifier = modifier.fillMaxWidth().graphicsLayer { clip = false },
        content = {
            names.forEachIndexed { i, name ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .graphicsLayer {
                            val d = abs(state.position() - i)
                            alpha = (1f - 0.62f * d.coerceAtMost(1f) - 0.3f * (d - 1f).coerceIn(0f, 1f)).coerceIn(0f, 1f)
                            val k = 1f - 0.1f * d.coerceAtMost(1f)
                            scaleX = k
                            scaleY = k
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(
                                if (align == "END") 1f else if (align == "CENTER") 0.5f else 0f, 1f,
                            )
                        }
                        .clip(MaterialTheme.shapes.small)
                        .pressable(onClick = { onTap(i) }, onLongClick = { onLongPress(i) }, shape = MaterialTheme.shapes.small)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    WText(name, style = style, color = color, maxLines = 1)
                    // A short accent mark under the page you're on, growing as it arrives.
                    Box(
                        Modifier
                            .padding(top = 3.dp)
                            .height(2.dp)
                            .size(width = 18.dp, height = 2.dp)
                            .graphicsLayer {
                                val near = (1f - abs(state.position() - i)).coerceIn(0f, 1f)
                                scaleX = near
                                alpha = near
                            }
                            .clip(CircleShape)
                            .background(accent),
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, maxWidth = Int.MAX_VALUE)
        val placeables = measurables.map { it.measure(loose) }
        val gapPx = gap.roundToPx()
        val starts = IntArray(placeables.size)
        var x = 0
        placeables.forEachIndexed { i, p -> starts[i] = x; x += p.width + gapPx }
        val height = placeables.maxOfOrNull { it.height } ?: 0
        layout(constraints.maxWidth, height) {
            if (placeables.isEmpty()) return@layout
            val pos = state.position().coerceIn(0f, (placeables.size - 1).toFloat())
            val i = floor(pos).toInt().coerceAtMost(placeables.size - 1)
            val j = (i + 1).coerceAtMost(placeables.size - 1)
            val f = pos - i
            fun anchorOf(k: Int): Float = when (align) {
                "CENTER" -> starts[k] + placeables[k].width / 2f
                "END" -> (starts[k] + placeables[k].width).toFloat()
                else -> starts[k].toFloat()
            }
            val scroll = anchorOf(i) + (anchorOf(j) - anchorOf(i)) * f
            val anchor = when (align) {
                "CENTER" -> constraints.maxWidth / 2f
                "END" -> constraints.maxWidth.toFloat()
                else -> 0f
            }
            placeables.forEachIndexed { k, p -> p.place((anchor - scroll + starts[k]).toInt(), 0) }
        }
    }
}

/** The long-press menu for a page: rename and schedule, reorder, add and remove pages. */
@Composable
fun PageMenu(
    profile: HomeProfile,
    page: Int,
    count: Int,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onGoTo: (Int) -> Unit,
) {
    val actions = LocalActions.current
    val store = actions.app.home
    var editing by remember { mutableStateOf(false) }
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text("Name & schedule…") }, onClick = { onDismiss(); editing = true })
        if (page > 0) DropdownMenuItem(text = { Text("Move page left") }, onClick = { onDismiss(); store.movePage(profile, page, -1); onGoTo(page - 1) })
        if (page < count - 1) DropdownMenuItem(text = { Text("Move page right") }, onClick = { onDismiss(); store.movePage(profile, page, 1); onGoTo(page + 1) })
        DropdownMenuItem(text = { Text("Add a page") }, onClick = { onDismiss(); onGoTo(store.addPage(profile)) })
        if (count > 1) {
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("Remove page", color = MaterialTheme.colorScheme.error) },
                onClick = {
                    onDismiss()
                    Undo.home(actions.app, "Removed page ${page + 1}") { store.removePage(profile, page) }
                    onGoTo((page - 1).coerceAtLeast(0))
                },
            )
        }
    }
    if (editing) PageEditor(profile, page, onDismiss = { editing = false })
}

/** Names a page and, optionally, gives it hours when Home should open to it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PageEditor(profile: HomeProfile, page: Int, onDismiss: () -> Unit) {
    val s = LocalActions.current.app.settings
    val context = LocalContext.current
    val is24 = android.text.format.DateFormat.is24HourFormat(context)
    val initial = remember { HomePages.read(s, profile).getOrNull(page) ?: HomePage() }
    var name by remember { mutableStateOf(initial.name) }
    var scheduled by remember { mutableStateOf(initial.scheduled) }
    var days by remember { mutableIntStateOf(if (initial.scheduled) initial.days else 0b0011111) }
    var start by remember { mutableIntStateOf(initial.start) }
    var end by remember { mutableIntStateOf(initial.end) }
    fun pick(minutes: Int, set: (Int) -> Unit) {
        TimePickerDialog(context, { _, h, m -> set(h * 60 + m) }, minutes / 60, minutes % 60, is24).show()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Page ${page + 1}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(24) },
                    label = { Text("Name") },
                    placeholder = { Text(if (page == 0) "Home" else "Page ${page + 1}") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Open this page on a schedule", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "During these hours, Home opens here.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = scheduled, onCheckedChange = { scheduled = it })
                }
                if (scheduled) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("M", "T", "W", "T", "F", "S", "S").forEachIndexed { i, d ->
                            FilterChip(
                                selected = days and (1 shl i) != 0,
                                onClick = { days = days xor (1 shl i) },
                                label = { Text(d) },
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { pick(start) { start = it } }) { Text("From ${HomePage.time(start, is24)}") }
                        OutlinedButton(onClick = { pick(end) { end = it } }) { Text("To ${HomePage.time(end, is24)}") }
                    }
                    if (start == end) {
                        Text("Same start and end: all day.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val pages = HomePages.read(s, profile).toMutableList()
                while (pages.size <= page) pages += HomePage()
                pages[page] = HomePage(name.trim(), if (scheduled) days else 0, start, end)
                HomePages.write(s, profile, pages)
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** "Move to…" entries for an item's long-press menu: every other page, plus a new one. */
@Composable
fun MoveToPageItems(profile: HomeProfile, itemId: Long, currentPage: Int, onDone: () -> Unit) {
    val actions = LocalActions.current
    val store = actions.app.home
    val pagesJson by HomePages.pref(actions.app.settings, profile).state.collectAsStateWithLifecycle()
    val layouts by store.layouts.collectAsStateWithLifecycle()
    val pages = remember(pagesJson) { HomePages.decode(pagesJson) }
    val count = store.pageCount(profile, layouts[profile].orEmpty())
    for (p in 0 until count) {
        if (p == currentPage) continue
        DropdownMenuItem(
            text = { Text("Move to ${HomePages.name(pages, p)}") },
            onClick = { onDone(); store.moveToPage(profile, itemId, p) },
        )
    }
    DropdownMenuItem(
        text = { Text("Move to a new page") },
        onClick = { onDone(); store.moveToPage(profile, itemId, count) },
    )
}

/** The id of a List home key ("w:12" for widgets, an app key otherwise) in [items]. */
fun idForKey(key: String, items: List<com.pridgey.homeslice.home.HomeItem>): Long? =
    if (key.startsWith("w:")) key.removePrefix("w:").toLongOrNull() else items.firstOrNull { it.appKey == key }?.id

/**
 * The quiet page indicator for List home: a row of tiny marks, the current one a short bar in
 * the accent colour, sitting at half strength. While you change pages it brightens and the
 * page's name appears beside it for a moment, then both settle back. Tap for the next page,
 * long-press for the current page's options. With [hidden], the marks aren't drawn at all and
 * only the passing name shows, taking no room in the list.
 */
@Composable
fun MinimalPageIndicator(
    state: PagerState,
    names: List<String>,
    style: androidx.compose.ui.text.TextStyle,
    color: Color,
    accent: Color,
    align: String,
    hidden: Boolean,
    onTap: (Int) -> Unit,
    onLongPress: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val count = names.size
    if (count <= 1) return
    var recently by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { moving ->
            if (moving) recently = true else {
                kotlinx.coroutines.delay(1300)
                recently = false
            }
        }
    }
    val awake = recently || state.isScrollInProgress
    val marks by animateFloatAsState(if (awake) 1f else 0.45f, tween(if (awake) 120 else 600), label = "marks")
    val label by animateFloatAsState(if (awake) 1f else 0f, tween(if (awake) 160 else 500), label = "name")
    val current = state.settledPage.coerceIn(0, count - 1)
    val arrangement = when (align) {
        "CENTER" -> Arrangement.Center
        "END" -> Arrangement.End
        else -> Arrangement.Start
    }
    if (hidden) {
        // No marks and no space taken: just the name, floating, while pages change.
        Box(modifier.fillMaxWidth().height(0.dp).wrapContentHeight(Alignment.Top, unbounded = true)) {
            Row(Modifier.fillMaxWidth().graphicsLayer { alpha = label }, horizontalArrangement = arrangement) {
                WText(names[current], style = style, color = color)
            }
        }
        return
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(24.dp),
        horizontalArrangement = arrangement,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val nameFirst = align == "END"
        if (nameFirst) {
            Box(Modifier.graphicsLayer { alpha = label }) {
                WText(names[current], style = style, color = color, modifier = Modifier.padding(horizontal = 6.dp))
            }
        }
        Row(
            Modifier
                .clip(CircleShape)
                .pressable(onClick = { onTap((current + 1) % count) }, onLongClick = { onLongPress(current) }, shape = CircleShape)
                .padding(horizontal = 6.dp, vertical = 9.dp)
                .graphicsLayer { alpha = marks },
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val pos = state.position()
            repeat(count) { i ->
                val near = (1f - abs(pos - i)).coerceIn(0f, 1f)
                Box(
                    Modifier
                        .size(width = (4f + 10f * near).dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(if (near > 0.5f) accent else color.copy(alpha = 0.55f)),
                )
            }
        }
        if (!nameFirst) {
            Box(Modifier.graphicsLayer { alpha = label }) {
                WText(names[current], style = style, color = color, modifier = Modifier.padding(horizontal = 6.dp))
            }
        }
    }
}
