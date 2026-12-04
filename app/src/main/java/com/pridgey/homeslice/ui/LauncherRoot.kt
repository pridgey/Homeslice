package com.pridgey.homeslice.ui

import android.content.Intent
import android.graphics.Rect
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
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
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.layout.boundsInWindow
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
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.log.EventLog.Tag
import com.pridgey.homeslice.occlusion.LayoutPlanner
import com.pridgey.homeslice.occlusion.OcclusionState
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
    onExportLog: () -> Unit,
) {
    val defaultHome by isDefaultHome.collectAsStateWithLifecycle()
    val apps by app.apps.apps.collectAsStateWithLifecycle()
    val pinnedKeys by app.home.pinned.collectAsStateWithLifecycle()
    val reflowEnabled by app.settings.reflowEnabled.collectAsStateWithLifecycle()
    val ignoreSmall by app.settings.ignoreSmallWindows.collectAsStateWithLifecycle()
    val overlay by app.settings.debugOverlay.collectAsStateWithLifecycle()
    val windows by OcclusionState.windows.collectAsStateWithLifecycle()
    val serviceConnected by OcclusionState.serviceConnected.collectAsStateWithLifecycle()

    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    // ---- Drawer state: 0 = closed, 1 = open. Follows the finger, then springs. ----
    val drawer = remember { Animatable(0f) }
    var areaHeightPx by remember { mutableFloatStateOf(1f) }
    var query by rememberSaveable { mutableStateOf("") }
    var focusSearchToken by remember { mutableIntStateOf(0) }
    var debugOpen by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val drawerShown by remember { derivedStateOf { drawer.value > 0f } }

    fun dragDrawerBy(deltaPx: Float) {
        scope.launch { drawer.snapTo((drawer.value - deltaPx / areaHeightPx).coerceIn(0f, 1f)) }
    }

    fun settleDrawer(velocityPx: Float) {
        scope.launch {
            val v = -velocityPx / areaHeightPx
            val target = when {
                v > FLING_THRESHOLD -> 1f
                v < -FLING_THRESHOLD -> 0f
                drawer.value > 0.5f -> 1f
                else -> 0f
            }
            drawer.animateTo(target, Motion.drawer, initialVelocity = v)
        }
    }

    fun openDrawer(focusSearch: Boolean) {
        if (focusSearch) focusSearchToken++
        scope.launch { drawer.animateTo(1f, Motion.drawer) }
    }

    fun closeDrawer() {
        scope.launch { drawer.animateTo(0f, Motion.drawer) }
    }

    // Lets the app list hand drags to the sheet: pull down at the top to close, and finish
    // opening a half-open sheet before the list starts scrolling.
    val sheetScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y < 0 && drawer.value < 1f) {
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
                if (drawer.value < 1f) {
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
            focusManager.clearFocus()
            keyboard?.hide()
            gridState.scrollToItem(0)
        }
    }

    LaunchedEffect(Unit) {
        homePresses.collect {
            menuOpen = false
            debugOpen = false
            closeDrawer()
        }
    }

    BackHandler(enabled = drawerShown || debugOpen || menuOpen) {
        when {
            debugOpen -> debugOpen = false
            menuOpen -> menuOpen = false
            else -> closeDrawer()
        }
    }

    LogInsets()

    // ---- Work out where the content goes ----
    val view = LocalView.current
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

    val pinnedApps = remember(apps, pinnedKeys) {
        val byKey = apps.associateBy { it.key }
        pinnedKeys.mapNotNull { byKey[it] }
    }
    val freeArea = if (plan.mode == "reflowed") plan.area else null
    val homeDrag = rememberDraggableState { delta ->
        // Upward drags pull the drawer open; once it's moving, follow both ways.
        if (delta < 0 || drawer.value > 0f) dragDrawerBy(delta)
    }

    CompositionLocalProvider(LocalFreeArea provides freeArea) {
        Box(Modifier.fillMaxSize()) {
            // The inset box excludes the keyboard on purpose: the keyboard sliding in shouldn't
            // re-plan the whole layout every frame. The drawer pads for it on its own.
            Box(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                    .onGloballyPositioned { coords ->
                        val b = coords.boundsInWindow()
                        innerInWindow = Rect(b.left.roundToInt(), b.top.roundToInt(), b.right.roundToInt(), b.bottom.roundToInt())
                    },
            ) {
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
                            pinned = pinnedApps,
                            repo = app.apps,
                            home = app.home,
                            isDefaultHome = defaultHome,
                            onRequestDefaultHome = onRequestDefaultHome,
                            onSearch = { openDrawer(focusSearch = true) },
                            onOpenMenu = { menuOpen = true },
                            modifier = Modifier
                                .draggable(
                                    state = homeDrag,
                                    orientation = Orientation.Vertical,
                                    onDragStopped = { velocity -> settleDrawer(velocity) },
                                )
                                .graphicsLayer {
                                    // Home recedes as the drawer comes up.
                                    val p = drawer.value
                                    alpha = 1f - p
                                    scaleX = 1f - 0.06f * p
                                    scaleY = 1f - 0.06f * p
                                },
                        )

                        if (drawerShown) {
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = drawer.value }
                                    .background(Color.Black.copy(alpha = 0.3f)),
                            )
                            AppDrawer(
                                apps = apps,
                                repo = app.apps,
                                home = app.home,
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
                                    .graphicsLayer { translationY = (1f - drawer.value) * size.height }
                                    .imePadding(),
                            )
                        }

                        HomeMenu(
                            visible = menuOpen,
                            onDismiss = { menuOpen = false },
                            onDebug = {
                                menuOpen = false
                                debugOpen = true
                            },
                        )
                    }
                }
            }

            if (overlay) {
                DebugOverlay(plan = plan, windows = windows, ownPackage = view.context.packageName, serviceConnected = serviceConnected)
            }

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
        }
    }
}

/** Long-press on empty home space: a small card of launcher actions. */
@Composable
private fun HomeMenu(visible: Boolean, onDismiss: () -> Unit, onDebug: () -> Unit) {
    val context = LocalContext.current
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
                        MenuRow(Icons.Filled.Settings, "Home app settings") {
                            onDismiss()
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        }
                        MenuRow(Icons.Filled.Build, "Debug and logs", onDebug)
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
