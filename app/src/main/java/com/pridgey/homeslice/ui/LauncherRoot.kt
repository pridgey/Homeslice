package com.pridgey.homeslice.ui

import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.graphics.Rect
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Star
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Wallpaper
import androidx.compose.material.icons.outlined.Widgets
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.LauncherApp
import com.pridgey.homeslice.apps.AppEntry
import android.view.WindowManager
import kotlin.math.abs
import com.pridgey.homeslice.wallpaper.WallpaperPlaylist
import com.pridgey.homeslice.home.HomeItem
import com.pridgey.homeslice.home.HomeProfile
import com.pridgey.homeslice.home.WidgetTarget
import com.pridgey.homeslice.home.ItemType
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.log.EventLog.Tag
import com.pridgey.homeslice.occlusion.LayoutPlanner
import com.pridgey.homeslice.occlusion.OcclusionState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The free part of the screen (screen pixels) while another window covers the launcher,
 * or null when nothing does. Read by tiles for the launch outcome log.
 */
val LocalFreeArea = staticCompositionLocalOf<Rect?> { null }

private val MIN_AREA_WIDTH = 200.dp
private val MIN_AREA_HEIGHT = 240.dp

/** Flick speed, in drawer-heights per second, that opens or closes regardless of position. */
private const val FLING_THRESHOLD = 1.2f

@Composable
fun LauncherRoot(
    app: LauncherApp,
    homePresses: SharedFlow<Unit>,
    isDefaultHome: StateFlow<Boolean>,
    onRequestDefaultHome: () -> Unit,
    onAddWidget: (AppWidgetProviderInfo, Int, Int, WidgetTarget) -> Unit,
    onReconfigureWidget: (Int) -> Unit,
    onExportLog: () -> Unit,
) {
    val defaultHome by isDefaultHome.collectAsStateWithLifecycle()
    val view = LocalView.current
    val apps by app.apps.apps.collectAsStateWithLifecycle()
    val layouts by app.home.layouts.collectAsStateWithLifecycle()
    val generation by app.apps.iconGeneration.collectAsStateWithLifecycle()
    val reflowEnabled by app.settings.reflowEnabled.collectAsStateWithLifecycle()
    val ignoreSmall by app.settings.ignoreSmallWindows.collectAsStateWithLifecycle()
    val overlay by app.settings.debugOverlay.collectAsStateWithLifecycle()
    val windows by OcclusionState.windows.collectAsStateWithLifecycle()
    val serviceConnected by OcclusionState.serviceConnected.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    // ---- Drawer state: 0 = closed, 1 = open. Drags set it directly; releases spring it. ----
    var drawer by remember { mutableFloatStateOf(0f) }
    val settleJob = remember { arrayOfNulls<Job>(1) }
    var areaHeightPx by remember { mutableFloatStateOf(1f) }
    var query by rememberSaveable { mutableStateOf("") }
    var focusSearchToken by remember { mutableIntStateOf(0) }
    var debugOpen by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var settingsStart by remember { mutableStateOf<SettingsPage?>(null) }
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    var editMode by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var pairFirst by remember { mutableStateOf<AppEntry?>(null) }
    /** The home being edited when it isn't the one this posture shows; null = the natural one. */
    var editProfile by remember { mutableStateOf<HomeProfile?>(null) }
    /** Where the widget picker's choice goes: null = a new item on the home(s). */
    var pickerStack by remember { mutableStateOf<Long?>(null) }
    /** The item (and stack page) whose customization panel is open. */
    var customizing by remember { mutableStateOf<Pair<Long, Long?>?>(null) }
    val shownProfile = remember { mutableStateOf(HomeProfile.NARROW) }
    val gridState = rememberLazyGridState()
    val drawerShown by remember { derivedStateOf { drawer > 0f } }

    fun animateDrawer(target: Float, velocity: Float = 0f) {
        settleJob[0]?.cancel()
        settleJob[0] = scope.launch {
            animate(drawer, target, velocity, Motion.drawer) { value, _ -> drawer = value }
        }
    }

    fun dragDrawerBy(deltaPx: Float) {
        settleJob[0]?.cancel()
        val before = drawer
        drawer = (drawer - deltaPx / areaHeightPx).coerceIn(0f, 1f)
        // A light tick as a drag passes the point where letting go flips open/closed.
        if ((before - 0.5f) * (drawer - 0.5f) < 0f) Feel.tick(view)
    }

    fun settleDrawer(velocityPx: Float) {
        val v = -velocityPx / areaHeightPx
        val target = when {
            v > FLING_THRESHOLD -> 1f
            v < -FLING_THRESHOLD -> 0f
            drawer > 0.5f -> 1f
            else -> 0f
        }
        animateDrawer(target, v)
    }

    fun openDrawer(focusSearch: Boolean) {
        if (focusSearch) focusSearchToken++
        animateDrawer(1f)
    }

    fun closeDrawer() = animateDrawer(0f)

    // Lets the app list hand drags to the sheet: pull down at the top to close, and finish
    // opening a half-open sheet before the list starts scrolling.
    val sheetScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y < 0 && drawer < 1f) {
                    dragDrawerBy(available.y)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0) {
                    dragDrawerBy(available.y)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (drawer < 1f) {
                    settleDrawer(available.y)
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    LaunchedEffect(drawerShown) {
        EventLog.log(Tag.LIFE, if (drawerShown) "drawer opening" else "drawer closed")
        if (!drawerShown) {
            query = ""
            pairFirst = null
            focusManager.clearFocus()
            keyboard?.hide()
            gridState.scrollToItem(0)
        }
    }

    LaunchedEffect(Unit) {
        homePresses.collect {
            HomeSignals.presses.value++
            menuOpen = false
            debugOpen = false
            settingsOpen = false
            pickerOpen = false
            editMode = false
            customizing = null
            // Home leaves any editor or dialog too, like every other screen.
            WallpaperStudio.target.value = null
            RenameRequest.entry.value = null
            closeDrawer()
        }
    }

    BackHandler(enabled = drawerShown || debugOpen || menuOpen || settingsOpen || pickerOpen || editMode || customizing != null) {
        when {
            debugOpen -> debugOpen = false
            pickerOpen -> pickerOpen = false
            customizing != null -> customizing = null
            settingsOpen -> settingsOpen = false
            menuOpen -> menuOpen = false
            drawerShown -> closeDrawer()
            else -> editMode = false
        }
    }

    LogInsets()

    // ---- Work out where the content goes ----
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    var innerInWindow by remember { mutableStateOf(Rect()) }

    // Only follow window changes while the launcher is resumed. An app's opening animation
    // briefly looks like a window covering us; reacting to it made the grid jump on every launch.
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val resumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    var planWindows by remember { mutableStateOf(windows) }
    LaunchedEffect(windows, resumed) {
        if (resumed) planWindows = windows
    }
    LaunchedEffect(resumed) {
        EventLog.logIfChanged("plan-frozen", Tag.LAYOUT, if (resumed) "following windows" else "layout frozen while not resumed")
    }

    val plan = remember(innerInWindow, planWindows, serviceConnected, reflowEnabled, ignoreSmall, configuration) {
        val origin = IntArray(2).also(view::getLocationOnScreen)
        val launcherBounds = Rect(innerInWindow).apply { offset(origin[0], origin[1]) }
        LayoutPlanner.plan(
            launcherBounds = launcherBounds,
            originX = origin[0],
            originY = origin[1],
            windows = planWindows,
            ownPackage = view.context.packageName,
            ownDisplayId = view.display?.displayId ?: 0,
            serviceConnected = serviceConnected,
            reflowEnabled = reflowEnabled,
            ignoreSmallWindows = ignoreSmall,
            minWidthPx = with(density) { MIN_AREA_WIDTH.roundToPx() },
            minHeightPx = with(density) { MIN_AREA_HEIGHT.roundToPx() },
        )
    }
    LaunchedEffect(plan) { EventLog.logIfChanged("plan", Tag.LAYOUT, plan.describe()) }

    // The content area, relative to the inset box. Its size changes in one step (one relayout);
    // the move is animated as a translation on the GPU, so nothing re-measures per frame.
    val target = Rect(plan.area).apply { offset(-plan.launcherBounds.left, -plan.launcherBounds.top) }
    var shownArea by remember { mutableStateOf(target) }
    val slide = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val lastLauncherBounds = remember { arrayOfNulls<Rect>(1) }
    LaunchedEffect(target, plan.launcherBounds) {
        val previous = shownArea
        val boundsChanged = lastLauncherBounds[0] != plan.launcherBounds
        lastLauncherBounds[0] = Rect(plan.launcherBounds)
        shownArea = target
        if (boundsChanged || previous.isEmpty || previous == target) {
            slide.snapTo(Offset.Zero)
        } else {
            slide.snapTo(Offset((previous.left - target.left).toFloat(), (previous.top - target.top).toFloat()))
            slide.animateTo(Offset.Zero, Motion.area)
        }
    }

    val appsByKey = remember(apps) { apps.associateBy { it.key } }
    val density2 = LocalDensity.current

    // Folded = the phone's whole display is phone-sized (the cover screen), not just our window.
    val context = LocalContext.current
    val folded = remember(configuration) {
        val bounds = context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        minOf(bounds.width(), bounds.height()) / context.resources.displayMetrics.density < WIDE_LAYOUT_MIN_WIDTH.value
    }
    LaunchedEffect(folded) { EventLog.logIfChanged("posture", Tag.FOLD, "posture: ${if (folded) "folded" else "unfolded"}") }
    val itemPositions = remember { ItemPositions() }
    // Keep track of how bright the wallpaper is, so text on it can stay readable.
    val toneKeys = listOf(
        app.settings.wallpaperMode.state.collectAsStateWithLifecycle().value,
        app.settings.wallpaperItems.state.collectAsStateWithLifecycle().value,
        app.settings.wallpaperIndex.state.collectAsStateWithLifecycle().value,
        app.settings.wallpaperDim.state.collectAsStateWithLifecycle().value,
        app.settings.wallpaperLook.state.collectAsStateWithLifecycle().value,
        com.pridgey.homeslice.wallpaper.WallpaperSources.updated.collectAsStateWithLifecycle().value,
    )
    LaunchedEffect(toneKeys) { WallpaperTone.refresh(context, app.settings) }
    DisposableEffect(Unit) {
        val wm = android.app.WallpaperManager.getInstance(context)
        val listener = android.app.WallpaperManager.OnColorsChangedListener { _, _ ->
            scope.launch { WallpaperTone.refresh(context, app.settings) }
        }
        runCatching { wm.addOnColorsChangedListener(listener, android.os.Handler(android.os.Looper.getMainLooper())) }
        onDispose { runCatching { wm.removeOnColorsChangedListener(listener) } }
    }
    val unfold = rememberUnfoldTransition(folded, itemPositions, app.settings, view)
    // Let the Homeslice wallpaper zoom with the drawer.
    LaunchedEffect(Unit) {
        var last = 0f
        var wallpaperOn = false
        snapshotFlow { drawer }.collect { p ->
            if (last == 0f && p > 0f) {
                wallpaperOn = app.settings.wallpaperZoom.value &&
                    InLauncherWallpaper.player != null
            }
            if (wallpaperOn && (abs(p - last) > 0.02f || p == 0f || p == 1f)) {
                sendDrawerToWallpaper(p)
                last = p
            } else if (p == 0f) {
                last = 0f
            }
        }
    }
    LaunchedEffect(editMode) { if (!editMode) editProfile = null }

    fun releaseWidgets(items: List<HomeItem>) {
        items.filter { it.type == ItemType.WIDGET && it.widgetId >= 0 }.forEach {
            runCatching { app.widgetHost.deleteAppWidgetId(it.widgetId) }
        }
    }

    fun removeItem(item: HomeItem) {
        if (customizing?.first == item.id) customizing = null
        // Widgets are only let go once the undo has expired, so Undo brings them back working.
        var gone = emptyList<HomeItem>()
        val what = when (item.type) {
            com.pridgey.homeslice.home.ItemType.APP -> apps.firstOrNull { it.key == item.appKey }?.label ?: "App"
            com.pridgey.homeslice.home.ItemType.STACK -> "Widget stack"
            else -> "Widget"
        }
        Undo.home(app, "Removed $what", onFinal = { releaseWidgets(gone) }) {
            gone = app.home.removeFrom(shownProfile.value, item.id)
        }
    }

    /** Works out a widget's starting size in cells from its declared size and today's cells. */
    fun addWidget(info: AppWidgetProviderInfo) {
        pickerOpen = false
        val profile = shownProfile.value
        val wide = profile == HomeProfile.WIDE
        val s = app.settings
        val areaWidthDp = (if (wide) s.unfoldedAreaW.value else s.foldedAreaW.value).dp
        val areaHeightDp = (if (wide) s.unfoldedAreaH.value else s.foldedAreaH.value).dp
        val cols = if (wide) app.settings.wideColumns.value else app.settings.narrowColumns.value
        val rows = if (wide) app.settings.wideRows.value else app.settings.narrowRows.value
        val cellW = (areaWidthDp.value / cols).coerceAtLeast(1f)
        val cellH = (areaHeightDp.value / rows).coerceAtLeast(1f)
        val minW = with(density2) { info.minWidth.toDp().value }
        val minH = with(density2) { info.minHeight.toDp().value }
        val w = if (info.targetCellWidth > 0) info.targetCellWidth else kotlin.math.ceil(minW / cellW).toInt()
        val h = if (info.targetCellHeight > 0) info.targetCellHeight else kotlin.math.ceil(minH / cellH).toInt()
        val target = pickerStack?.let { WidgetTarget.Stack(it) } ?: WidgetTarget.NewItem(app.home.addTargets(profile))
        pickerStack = null
        onAddWidget(info, w.coerceIn(1, cols), h.coerceIn(1, rows), target)
    }

    // Remembered so tiles reading it don't recompose every time the root does.
    val actions = remember(pairFirst) { LauncherActions(
        app = app,
        pairFirst = pairFirst,
        startPairPick = { first ->
            pairFirst = first
            query = ""
            openDrawer(focusSearch = false)
        },
        finishPairPick = { second, source ->
            val first = pairFirst
            pairFirst = null
            closeDrawer()
            if (first != null) app.split.launchPair(first, second, source)
        },
        currentProfile = { shownProfile.value },
    ) }
    val gridCallbacks = remember {
        GridCallbacks(
            onEnterEdit = { editMode = true },
            onRemove = { removeItem(it) },
            onCustomize = { id, child -> customizing = id to child },
            onAddToStack = { id ->
                pickerStack = id
                pickerOpen = true
            },
            onRemoveFromStack = { stack, child ->
                app.home.removeFromStack(stack, child)?.let { releaseWidgets(it.flatten()) }
            },
            onReconfigure = onReconfigureWidget,
            onSearch = { openDrawer(focusSearch = true) },
        )
    }
    val freeArea = if (plan.mode == "reflowed") plan.area else null
    /**
     * Swiping up on the home pulls the drawer open. Written by hand rather than with draggable,
     * because draggable claims every vertical drag as soon as it starts, which cancels a
     * widget's own list scrolling. This one stands aside when the finger landed on something
     * in a widget that scrolls (the widget learns that before the drag starts), for sideways
     * swipes (pages), and for anything a child has already taken.
     */
    val homeSwipe = Modifier.pointerInput(editMode) {
        if (editMode) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val tracker = androidx.compose.ui.input.pointer.util.VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            var dragging = false
            var pulled = false
            var dx = 0f
            var dy = 0f
            val pullPx = 64.dp.toPx()
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                tracker.addPosition(change.uptimeMillis, change.position)
                val step = change.position.y - change.previousPosition.y
                if (!dragging) {
                    if (change.isConsumed) break
                    if (com.pridgey.homeslice.widgets.WidgetTouch.vertical && drawer == 0f) break
                    dx += change.position.x - change.previousPosition.x
                    dy += step
                    if (kotlin.math.abs(dy) < viewConfiguration.touchSlop && kotlin.math.abs(dx) < viewConfiguration.touchSlop) continue
                    // Sideways is for pages.
                    if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) break
                    // Down from rest: the swipe-down gesture (notifications by default), once far enough.
                    if (dy > 0 && drawer == 0f) {
                        val action = app.settings.homeSwipeDown.value
                        if (action == "NONE") break
                        change.consume()
                        if (!pulled && dy > pullPx) {
                            pulled = true
                            Feel.threshold(view)
                            HomeGestures.run(context, action) { openDrawer(focusSearch = true) }
                        }
                        continue
                    }
                    dragging = true
                }
                change.consume()
                if (step < 0 || drawer > 0f) dragDrawerBy(step)
            }
            if (dragging) settleDrawer(tracker.calculateVelocity().y)
        }
    }

    CompositionLocalProvider(
        LocalFreeArea provides freeArea,
        LocalActions provides actions,
        LocalItemPositions provides itemPositions,
        LocalUnfold provides unfold,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .onSizeChanged {
                    itemPositions.windowW = it.width.toFloat()
                    itemPositions.windowH = it.height.toFloat()
                },
        ) {
            val wallpaperMode by app.settings.wallpaperMode.state.collectAsStateWithLifecycle()
            if (wallpaperMode != "OFF") LauncherWallpaperSurface()
            // While the Wallpaper Studio is open, the home steps aside so the wallpaper is all you see.
            val studio by WallpaperStudio.target.collectAsStateWithLifecycle()
            val homeAlpha by androidx.compose.animation.core.animateFloatAsState(if (studio != null) 0f else 1f, tween(220), label = "studio-home")
            LaunchedEffect(studio) { if (studio != null) settingsStart = SettingsPage.WALLPAPER }
            if (homeAlpha > 0.01f) HomeScrimLayer(Modifier.graphicsLayer { alpha = homeAlpha })
            val unfoldStyle by app.settings.unfoldAnimation.state.collectAsStateWithLifecycle()
            TrackHinge(enabled = unfoldStyle == "DUO")
            // The inset box excludes the keyboard on purpose: the keyboard sliding in shouldn't
            // re-plan the whole layout every frame. The drawer pads for it on its own.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = homeAlpha }
                    .foldBlur()
                    .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                    .onGloballyPositioned { coords ->
                        val b = coords.boundsInWindow()
                        innerInWindow = Rect(b.left.roundToInt(), b.top.roundToInt(), b.right.roundToInt(), b.bottom.roundToInt())
                    },
            ) {
                Box(Modifier.fillMaxSize().foldSnapshot(folded, enabled = unfoldStyle == "DUO")) {
                    val area = shownArea
                    if (!area.isEmpty) {
                        Box(
                            Modifier
                                .offset { IntOffset(area.left, area.top) }
                                .size(with(density) { area.width().toDp() }, with(density) { area.height().toDp() })
                                .graphicsLayer {
                                    translationX = slide.value.x
                                    translationY = slide.value.y
                                }
                                .onSizeChanged { areaHeightPx = it.height.toFloat().coerceAtLeast(1f) },
                        ) {
                            HomeScreen(
                                layouts = layouts,
                                appsByKey = appsByKey,
                                generation = generation,
                                isDefaultHome = defaultHome,
                                onRequestDefaultHome = onRequestDefaultHome,
                                folded = folded,
                                editMode = editMode,
                                editProfile = editProfile,
                                onEditProfile = { editProfile = it },
                                onShownProfile = { shownProfile.value = it },
                                onExitEdit = { editMode = false },
                                onAddWidget = {
                                    pickerStack = null
                                    pickerOpen = true
                                },
                                onSearch = { openDrawer(focusSearch = true) },
                                onOpenMenu = { menuOpen = true },
                                callbacks = gridCallbacks,
                                modifier = Modifier
                                    .then(homeSwipe)
                                    .graphicsLayer {
                                        // Home recedes as the drawer comes up.
                                        val p = drawer
                                        alpha = 1f - p
                                        scaleX = 1f - 0.06f * p
                                        scaleY = 1f - 0.06f * p
                                    },
                            )

                            // The drawer stays composed so opening it never builds the grid from
                            // scratch; while closed it simply isn't placed (not drawn, not touchable).
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .layout { measurable, constraints ->
                                        val placeable = measurable.measure(constraints)
                                        layout(placeable.width, placeable.height) {
                                            if (drawer > 0f) placeable.place(0, 0)
                                        }
                                    },
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .graphicsLayer { alpha = drawer }
                                        .background(Color.Black.copy(alpha = 0.3f)),
                                )
                                AppDrawer(
                                    apps = apps,
                                    generation = generation,
                                    query = query,
                                    onQueryChange = { query = it },
                                    gridState = gridState,
                                    focusSearchToken = focusSearchToken,
                                    sheetScroll = sheetScroll,
                                    onHandleDrag = { dragDrawerBy(it) },
                                    onHandleDragStopped = { settleDrawer(it) },
                                    onClose = { closeDrawer() },
                                    modifier = Modifier
                                        .padding(top = 8.dp)
                                        .graphicsLayer { translationY = (1f - drawer) * size.height }
                                        .imePadding(),
                                )
                            }

                            HomeMenu(
                                visible = menuOpen,
                                onDismiss = { menuOpen = false },
                                onAddWidget = {
                                    menuOpen = false
                                    pickerStack = null
                                    pickerOpen = true
                                },
                                onEditHome = {
                                    menuOpen = false
                                    editMode = true
                                },
                                onSettings = {
                                    menuOpen = false
                                    settingsStart = null
                                    settingsOpen = true
                                },
                                onWallpaper = {
                                    menuOpen = false
                                    settingsStart = SettingsPage.WALLPAPER
                                    settingsOpen = true
                                },
                                onHomeStyle = {
                                    menuOpen = false
                                    settingsStart = SettingsPage.HOME
                                    settingsOpen = true
                                },
                                isDefaultHome = defaultHome,
                            onListSettings = {
                                    menuOpen = false
                                    settingsStart = SettingsPage.LIST
                                    settingsOpen = true
                                },
                            )
                        }
                    }
                }
                FoldRevealOverlay(folded)
            }

            if (overlay) {
                DebugOverlay(plan = plan, windows = windows, ownPackage = view.context.packageName, serviceConnected = serviceConnected)
            }

            AnimatedVisibility(
                visible = settingsOpen && studio == null,
                enter = Motion.panelIn,
                exit = Motion.panelOut,
            ) {
                SettingsScreen(
                    apps = apps,
                    generation = generation,
                    onEditHome = {
                        settingsOpen = false
                        editMode = true
                    },
                    onOpenDebug = {
                        settingsOpen = false
                        debugOpen = true
                    },
                    onClose = { settingsOpen = false },
                    startPage = settingsStart,
                )
            }

            AnimatedVisibility(
                visible = pickerOpen,
                enter = Motion.panelIn,
                exit = Motion.panelOut,
            ) {
                WidgetPicker(
                    title = if (pickerStack != null) "Stack a widget" else "Add a widget",
                    onPickBuiltin = { builtin ->
                        pickerOpen = false
                        val stack = pickerStack
                        pickerStack = null
                        if (stack != null) app.home.addToStack(stack, app.home.newBuiltin(builtin))
                        else app.home.addBuiltin(builtin, app.home.addTargets(shownProfile.value))
                    },
                    onPickWidget = ::addWidget,
                    onClose = {
                        pickerOpen = false
                        pickerStack = null
                    },
                )
            }

            val lastCustomizing = remember { arrayOfNulls<Pair<Long, Long?>>(1) }
            customizing?.let { lastCustomizing[0] = it }
            AnimatedVisibility(
                visible = customizing != null,
                enter = Motion.sheetIn,
                exit = Motion.sheetOut,
            ) {
                lastCustomizing[0]?.let { (id, child) ->
                    WidgetCustomizer(itemId = id, childId = child, onClose = { customizing = null })
                }
            }

            // The search bar's typing panel, above everything and above the keyboard.
            com.pridgey.homeslice.widgets.SearchPanelHost()

            if (debugOpen) {
                DebugPanel(
                    app = app,
                    plan = plan,
                    serviceConnected = serviceConnected,
                    windowCount = windows.size,
                    isDefaultHome = defaultHome,
                    onRequestDefaultHome = onRequestDefaultHome,
                    onClose = { debugOpen = false },
                    onExportLog = onExportLog,
                )
            }

            WallpaperStudioHost(onClosed = {})
            UndoHost()
            TipHost()
            RenameDialogHost()
        }
    }
}

/** Long-press on empty home space: a small card of launcher actions. */
@Composable
private fun HomeMenu(
    visible: Boolean,
    onDismiss: () -> Unit,
    onAddWidget: () -> Unit,
    onEditHome: () -> Unit,
    onSettings: () -> Unit,
    onWallpaper: () -> Unit,
    onHomeStyle: () -> Unit,
    onListSettings: () -> Unit,
    isDefaultHome: Boolean = true,
) {
    val context = LocalContext.current
    val ls = LocalActions.current.app.settings
    val wideStyle by ls.homeStyleWide.state.collectAsStateWithLifecycle()
    val narrowStyle by ls.homeStyleNarrow.state.collectAsStateWithLifecycle()
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
            contentAlignment = Alignment.BottomCenter,
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = scaleIn(initialScale = 0.92f) + fadeIn(),
                exit = scaleOut(targetScale = 0.92f) + fadeOut(),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .padding(start = 24.dp, end = 24.dp, bottom = 96.dp)
                        .widthIn(max = 360.dp)
                        .fillMaxWidth(),
                ) {
                    Column(Modifier.padding(vertical = 8.dp)) {
                        MenuRow(Icons.Outlined.Widgets, "Add widget", onAddWidget)
                        MenuRow(Icons.Outlined.Edit, "Edit home screen", onEditHome)
                        MenuRow(Icons.Outlined.Wallpaper, "Wallpaper", onWallpaper)
                        MenuRow(Icons.Outlined.Dashboard, "Home style", onHomeStyle)
                        if (wideStyle == "LIST" || narrowStyle == "LIST") MenuRow(Icons.AutoMirrored.Outlined.FormatListBulleted, "Customize list", onListSettings)
                        val update by com.pridgey.homeslice.update.Updater.state.collectAsStateWithLifecycle()
                        MenuRow(
                            Icons.Outlined.Settings,
                            if (update is com.pridgey.homeslice.update.Updater.State.Available) "Settings · update ready" else "Settings",
                            onSettings,
                        )
                        // Only needed until Homeslice is the home app.
                        if (!isDefaultHome) {
                            MenuRow(Icons.Outlined.Home, "Make Homeslice your home app") {
                                onDismiss()
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/** Logs system bar, cutout and keyboard insets whenever they change. */
@Composable
private fun LogInsets() {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val bars = WindowInsets.systemBars
    val cutout = WindowInsets.displayCutout
    val ime = WindowInsets.ime
    LaunchedEffect(bars, cutout, ime) {
        snapshotFlow {
            fun WindowInsets.text() =
                "l${getLeft(density, direction)} t${getTop(density)} r${getRight(density, direction)} b${getBottom(density)}"
            "insets: bars ${bars.text()} · cutout ${cutout.text()} · keyboard ${if (ime.getBottom(density) > 0) "shown" else "hidden"}"
        }.collect { EventLog.logIfChanged("insets", Tag.INSETS, it) }
    }
}
