package com.pridgey.homeslice.ui

import android.graphics.Rect
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.geometry.Rect as AreaRect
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
import kotlin.math.roundToInt

/**
 * The free part of the screen (screen pixels) while another window covers the launcher,
 * or null when nothing does. Tiles read it so new apps can be asked to open there.
 */
val LocalFreeArea = staticCompositionLocalOf<Rect?> { null }

private val MIN_AREA_WIDTH = 200.dp
private val MIN_AREA_HEIGHT = 240.dp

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

    var drawerOpen by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var debugOpen by rememberSaveable { mutableStateOf(false) }

    fun closeDrawer() {
        drawerOpen = false
        query = ""
    }

    LaunchedEffect(Unit) {
        homePresses.collect {
            closeDrawer()
            debugOpen = false
        }
    }
    LaunchedEffect(drawerOpen) { EventLog.log(Tag.LIFE, if (drawerOpen) "drawer opened" else "drawer closed") }

    BackHandler(enabled = drawerOpen || debugOpen) {
        if (debugOpen) debugOpen = false else closeDrawer()
    }

    LogInsets()

    // ---- Work out where the content goes ----
    val view = LocalView.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    var innerInWindow by remember { mutableStateOf(Rect()) }

    // Only follow window changes while the launcher is resumed. When an app launches from home
    // its opening animation briefly looks like a window covering us; reacting to that made the
    // grid shrink and grow on every launch and return.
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

    // Target area relative to the inset content box. Animate between reflows; snap on the first
    // layout and whenever the launcher's own bounds change (fold, unfold, split resize).
    val target = AreaRect(
        left = (plan.area.left - plan.launcherBounds.left).toFloat(),
        top = (plan.area.top - plan.launcherBounds.top).toFloat(),
        right = (plan.area.right - plan.launcherBounds.left).toFloat(),
        bottom = (plan.area.bottom - plan.launcherBounds.top).toFloat(),
    )
    val animatedArea = remember { Animatable(AreaRect.Zero, AreaRect.VectorConverter) }
    val lastLauncherBounds = remember { arrayOfNulls<Rect>(1) }
    LaunchedEffect(target, plan.launcherBounds) {
        val boundsChanged = lastLauncherBounds[0] != plan.launcherBounds
        lastLauncherBounds[0] = Rect(plan.launcherBounds)
        if (boundsChanged || animatedArea.value == AreaRect.Zero) {
            animatedArea.snapTo(target)
        } else {
            animatedArea.animateTo(target, spring(stiffness = Spring.StiffnessMediumLow))
        }
    }

    val pinnedApps = remember(apps, pinnedKeys) {
        val byKey = apps.associateBy { it.key }
        pinnedKeys.mapNotNull { byKey[it] }
    }

    val freeArea = if (plan.mode == "reflowed") plan.area else null

    CompositionLocalProvider(LocalFreeArea provides freeArea) { Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .onGloballyPositioned { coords ->
                    val b = coords.boundsInWindow()
                    innerInWindow = Rect(b.left.roundToInt(), b.top.roundToInt(), b.right.roundToInt(), b.bottom.roundToInt())
                },
        ) {
            val area = animatedArea.value
            if (area.width > 1f && area.height > 1f) {
                Box(
                    Modifier
                        .offset { IntOffset(area.left.roundToInt(), area.top.roundToInt()) }
                        .size(with(density) { area.width.toDp() }, with(density) { area.height.toDp() }),
                ) {
                    HomeScreen(
                        pinned = pinnedApps,
                        repo = app.apps,
                        home = app.home,
                        isDefaultHome = defaultHome,
                        onRequestDefaultHome = onRequestDefaultHome,
                        onOpenDrawer = { drawerOpen = true },
                        onOpenDebug = { debugOpen = true },
                    )
                    AnimatedVisibility(
                        visible = drawerOpen,
                        enter = fadeIn() + slideInVertically { it / 8 },
                        exit = fadeOut() + slideOutVertically { it / 8 },
                    ) {
                        AppDrawer(
                            apps = apps,
                            repo = app.apps,
                            home = app.home,
                            query = query,
                            onQueryChange = { query = it },
                            onClose = ::closeDrawer,
                        )
                    }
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
    } }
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
