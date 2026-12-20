package com.pridgey.homeslice.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.runtime.remember
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import com.pridgey.homeslice.home.SUB
import com.pridgey.homeslice.widgets.WidgetStyle
import kotlin.math.roundToInt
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.apps.AppEntry
import com.pridgey.homeslice.apps.AppRepository
import com.pridgey.homeslice.home.GridSize
import com.pridgey.homeslice.home.HomeItem
import com.pridgey.homeslice.home.HomeProfile
import com.pridgey.homeslice.log.EventLog

/** Below this width the folded-style layout is used: the cover screen, or half the inner screen. */
val WIDE_LAYOUT_MIN_WIDTH = 600.dp

/** Which home goes where, worked out from the phone's posture and the space we have. */
fun naturalProfile(mirrored: Boolean, folded: Boolean, widthDp: Float, sideLayout: String): HomeProfile = when {
    mirrored || folded -> HomeProfile.NARROW
    widthDp >= WIDE_LAYOUT_MIN_WIDTH.value -> HomeProfile.WIDE
    sideLayout == "MINI" -> HomeProfile.WIDE
    else -> HomeProfile.NARROW
}

/**
 * Home: a banner or edit bar on top, the grid, and the search pill at the bottom.
 * Long-press empty space for the home menu.
 *
 * Normally shows the home for the current posture. A home shown somewhere it wasn't laid out
 * for (the unfolded home in half the screen, or the other home while editing it) is drawn at
 * the size it was last seen at, scaled down to fit, so it looks exactly as it will.
 */
@Composable
fun HomeScreen(
    layouts: Map<HomeProfile, List<HomeItem>>,
    appsByKey: Map<String, AppEntry>,
    generation: Int,
    isDefaultHome: Boolean,
    onRequestDefaultHome: () -> Unit,
    folded: Boolean,
    editMode: Boolean,
    editProfile: HomeProfile?,
    onEditProfile: (HomeProfile?) -> Unit,
    onShownProfile: (HomeProfile) -> Unit,
    onExitEdit: () -> Unit,
    onAddWidget: () -> Unit,
    onSearch: () -> Unit,
    onOpenMenu: () -> Unit,
    callbacks: GridCallbacks,
    modifier: Modifier = Modifier,
) {
    val settings = LocalActions.current.app.settings
    val haptics = LocalHapticFeedback.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val homeContext = androidx.compose.ui.platform.LocalContext.current
    val searchBar by settings.searchBar.state.collectAsStateWithLifecycle()
    val locked by settings.lockLayout.state.collectAsStateWithLifecycle()
    val iconScale by settings.iconScale.state.collectAsStateWithLifecycle()
    val labels by settings.homeLabels.state.collectAsStateWithLifecycle()
    val wideCols by settings.wideColumns.state.collectAsStateWithLifecycle()
    val wideRows by settings.wideRows.state.collectAsStateWithLifecycle()
    val narrowCols by settings.narrowColumns.state.collectAsStateWithLifecycle()
    val narrowRows by settings.narrowRows.state.collectAsStateWithLifecycle()
    val homeMode by settings.homeMode.state.collectAsStateWithLifecycle()
    val sideLayout by settings.sideLayout.state.collectAsStateWithLifecycle()
    val subgrid by settings.subgrid.state.collectAsStateWithLifecycle()
    val overlap by settings.allowOverlap.state.collectAsStateWithLifecycle()
    val globalJson by settings.globalWidgetStyle.state.collectAsStateWithLifecycle()
    val styleWide by settings.homeStyleWide.state.collectAsStateWithLifecycle()
    val styleNarrow by settings.homeStyleNarrow.state.collectAsStateWithLifecycle()
    val favOrderWide by settings.favOrderWide.state.collectAsStateWithLifecycle()
    val favOrderNarrow by settings.favOrderNarrow.state.collectAsStateWithLifecycle()
    val foldedW by settings.foldedAreaW.state.collectAsStateWithLifecycle()
    val foldedH by settings.foldedAreaH.state.collectAsStateWithLifecycle()
    val unfoldedW by settings.unfoldedAreaW.state.collectAsStateWithLifecycle()
    val unfoldedH by settings.unfoldedAreaH.state.collectAsStateWithLifecycle()
    val globalStyle = remember(globalJson) { WidgetStyle.fromString(globalJson) ?: WidgetStyle.DEFAULT }
    val mirrored = homeMode == "MIRRORED"

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .pointerInput(editMode) {
                detectTapGestures(
                    // Tapping empty space lets go of the search bar (and closes the keyboard).
                    onTap = { focusManager.clearFocus(force = true) },
                    onDoubleTap = {
                        if (!editMode) {
                            val action = settings.homeDoubleTap.value
                            if (action != "NONE") HomeGestures.run(homeContext, action) { callbacks.onSearch() }
                        }
                    },
                    onLongPress = {
                        if (!editMode) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onOpenMenu()
                        }
                    },
                )
            },
    ) {
        val natural = naturalProfile(mirrored, folded, maxWidth.value, sideLayout)
        val profile = if (editMode && !mirrored && editProfile != null) editProfile else natural
        // Whether this home belongs at this size; if not, it's drawn as a scaled preview.
        val native = mirrored || profile == HomeProfile.NARROW && natural == HomeProfile.NARROW ||
            profile == HomeProfile.WIDE && !folded && maxWidth >= WIDE_LAYOUT_MIN_WIDTH
        val grid = when (profile) {
            HomeProfile.WIDE -> GridSize(wideCols * SUB, wideRows * SUB)
            HomeProfile.NARROW -> GridSize(narrowCols * SUB, narrowRows * SUB)
        }
        val widthDp = maxWidth.value.toInt()
        LaunchedEffect(profile) { onShownProfile(profile) }
        LaunchedEffect(profile, grid, widthDp, native) {
            EventLog.logIfChanged(
                "home-grid", EventLog.Tag.LAYOUT,
                "home: ${profile.label} home${if (native) "" else " (scaled preview)"}, " +
                    "${grid.columns / SUB}x${grid.rows / SUB} grid at ${widthDp}dp wide, folded=$folded mode=$homeMode",
            )
        }
        val compact = maxWidth < WIDE_LAYOUT_MIN_WIDTH
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = if (compact) 8.dp else 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when {
                editMode -> {
                    EditBar(
                        profile = profile,
                        showToggle = !mirrored,
                        onProfile = { onEditProfile(if (it == natural) null else it) },
                        onAddWidget = onAddWidget,
                        onDone = onExitEdit,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                !isDefaultHome -> {
                    DefaultHomeBanner(onRequestDefaultHome)
                    Spacer(Modifier.height(8.dp))
                }
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val homeStyle = if (profile == HomeProfile.WIDE) styleWide else styleNarrow
                val favOrder = if (profile == HomeProfile.WIDE) favOrderWide else favOrderNarrow
                val gridContent: @Composable (Modifier) -> Unit = { m ->
                    val items = layouts[profile].orEmpty()
                    when {
                        // Edit mode always shows the grid, where widgets and placement are managed.
                        !editMode && homeStyle == "LIST" ->
                            ListHome(profile, favOrder, items, appsByKey, generation, globalStyle, callbacks, onAddWidget, m)
                        !editMode && homeStyle == "TILES" ->
                            TileHome(profile, Favorites.keys(items, favOrder), appsByKey, generation, m)
                        else -> GridPages(
                            profile = profile,
                            grid = grid,
                            items = layouts[profile].orEmpty(),
                            appsByKey = appsByKey,
                            editMode = editMode,
                            locked = locked,
                            subgrid = subgrid,
                            allowOverlap = overlap,
                            iconSize = (AppRepository.ICON_SIZE_DP * iconScale).dp,
                            showLabels = labels,
                            generation = generation,
                            globalStyle = globalStyle,
                            callbacks = callbacks,
                            modifier = m,
                    )
                    }
                }
                if (native) {
                    // Remember how big each home really is, for previews elsewhere.
                    val w = maxWidth.value.roundToInt()
                    val h = maxHeight.value.roundToInt()
                    LaunchedEffect(profile, w, h) {
                        if (w < 100 || h < 100) return@LaunchedEffect
                        when (profile) {
                            HomeProfile.WIDE -> { settings.unfoldedAreaW.set(w); settings.unfoldedAreaH.set(h) }
                            HomeProfile.NARROW -> if (folded) { settings.foldedAreaW.set(w); settings.foldedAreaH.set(h) }
                        }
                    }
                    gridContent(Modifier.fillMaxSize())
                } else {
                    val frameW = (if (profile == HomeProfile.WIDE) unfoldedW else foldedW).coerceAtLeast(100).dp
                    val frameH = (if (profile == HomeProfile.WIDE) unfoldedH else foldedH).coerceAtLeast(100).dp
                    val scale = minOf(maxWidth / frameW, maxHeight / frameH, 1f)
                    val outline = MaterialTheme.colorScheme.primary
                    Box(
                        Modifier
                            .size(frameW * scale, frameH * scale)
                            .then(
                                if (editMode) Modifier.border(1.dp, outline.copy(alpha = 0.6f), MaterialTheme.shapes.large)
                                else Modifier,
                            ),
                    ) {
                        gridContent(
                            Modifier
                                .wrapContentSize(Alignment.TopStart, unbounded = true)
                                .requiredSize(frameW, frameH)
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                    transformOrigin = TransformOrigin(0f, 0f)
                                },
                        )
                    }
                }
            }
            if (searchBar && !editMode) {
                Spacer(Modifier.height(12.dp))
                SearchPill(onSearch, Modifier.widthIn(max = 560.dp).fillMaxWidth())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditBar(
    profile: HomeProfile,
    showToggle: Boolean,
    onProfile: (HomeProfile) -> Unit,
    onAddWidget: () -> Unit,
    onDone: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 8.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (showToggle) {
                SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                    HomeProfile.entries.forEachIndexed { i, p ->
                        SegmentedButton(
                            selected = p == profile,
                            onClick = { onProfile(p) },
                            shape = SegmentedButtonDefaults.itemShape(i, HomeProfile.entries.size),
                            label = { Text(p.label, maxLines = 1) },
                        )
                    }
                }
            } else {
                Text(
                    "Drag to move · corner to resize",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).padding(start = 12.dp),
                )
            }
            Spacer(Modifier.width(6.dp))
            FilledTonalButton(onClick = onAddWidget) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Widget")
            }
            Spacer(Modifier.width(6.dp))
            Button(onClick = onDone) { Text("Done") }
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


/**
 * The grid home as pages you swipe between. In edit mode there's always an empty page at the
 * end to drag things onto, the dots stay up, and a page can be removed from the bar under them.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun GridPages(
    profile: HomeProfile,
    grid: GridSize,
    items: List<HomeItem>,
    appsByKey: Map<String, AppEntry>,
    editMode: Boolean,
    locked: Boolean,
    subgrid: Boolean,
    allowOverlap: Boolean,
    iconSize: androidx.compose.ui.unit.Dp,
    showLabels: Boolean,
    generation: Int,
    globalStyle: WidgetStyle,
    callbacks: GridCallbacks,
    modifier: Modifier,
) {
    val actions = LocalActions.current
    val store = actions.app.home
    val pagesJson by com.pridgey.homeslice.home.HomePages.pref(actions.app.settings, profile).state.collectAsStateWithLifecycle()
    val realCount = remember(items, pagesJson) { store.pageCount(profile, items) }
    val count = realCount + if (editMode) 1 else 0
    val pager = rememberHomePager(profile, count, realCount)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val byPage = remember(items) { items.groupBy { it.page } }
    Box(modifier) {
        androidx.compose.foundation.pager.HorizontalPager(
            state = pager,
            beyondViewportPageCount = 1,
            key = { it },
            userScrollEnabled = !com.pridgey.homeslice.widgets.WidgetTouch.holdingSideways.value,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(WidgetSwipeGuard),
        ) { page ->
            HomeGrid(
                profile = profile,
                grid = grid,
                items = byPage[page].orEmpty(),
                appsByKey = appsByKey,
                editMode = editMode,
                locked = locked,
                subgrid = subgrid,
                allowOverlap = allowOverlap,
                iconSize = iconSize,
                showLabels = showLabels,
                generation = generation,
                globalStyle = globalStyle,
                callbacks = callbacks,
                modifier = Modifier.fillMaxSize(),
                page = page,
                pageCount = count,
                onEdgeFlip = { item, dir ->
                    val to = (page + dir).coerceAtLeast(0)
                    if (store.moveToPage(profile, item.id, to)) {
                        scope.launch { runCatching { pager.animateScrollToPage(to) } }
                    }
                },
            )
        }
        val textColor = MaterialTheme.colorScheme.onSurface
        TipOnce(Tips.EDIT_EDGE, "Drag an item to the edge of the screen to move it to another page", editMode)
        TipOnce(Tips.GRID_PAGES, "Swipe sideways for your other pages. Pressing Home brings you back", !editMode && realCount > 1)
        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PageDots(pager, count, pinned = editMode, color = Color.White)
            if (editMode && realCount > 1 && pager.currentPage < realCount) {
                androidx.compose.material3.TextButton(onClick = {
                    val p = pager.currentPage
                    Undo.home(actions.app, "Removed page ${p + 1}") { store.removePage(profile, p) }
                    scope.launch { runCatching { pager.animateScrollToPage((p - 1).coerceAtLeast(0)) } }
                }) { Text("Remove page ${pager.currentPage + 1}", color = textColor) }
            }
        }
    }
}
