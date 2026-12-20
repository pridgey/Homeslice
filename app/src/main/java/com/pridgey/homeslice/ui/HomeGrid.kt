package com.pridgey.homeslice.ui

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.pridgey.homeslice.apps.AppEntry
import com.pridgey.homeslice.apps.LaunchSource
import com.pridgey.homeslice.home.GridSize
import com.pridgey.homeslice.home.HomeItem
import com.pridgey.homeslice.home.HomeProfile
import com.pridgey.homeslice.home.ItemType
import com.pridgey.homeslice.home.SUB
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.widgets.BuiltinWidget
import com.pridgey.homeslice.widgets.HomesliceWidgetView
import com.pridgey.homeslice.widgets.Opt
import com.pridgey.homeslice.widgets.WidgetFrame
import com.pridgey.homeslice.widgets.WidgetStyle
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** What the grid asks the launcher to do. */
class GridCallbacks(
    val onEnterEdit: () -> Unit,
    val onRemove: (HomeItem) -> Unit,
    /** Open the customization panel for an item (and, in a stack, the page showing). */
    val onCustomize: (itemId: Long, childId: Long?) -> Unit,
    val onAddToStack: (itemId: Long) -> Unit,
    val onRemoveFromStack: (stackId: Long, childId: Long) -> Unit,
    val onReconfigure: (widgetId: Int) -> Unit,
    val onSearch: () -> Unit,
)

/** An item being moved or resized: how far the finger has gone, in pixels. */
private data class DragState(val id: Long, val resize: Boolean, val dx: Float, val dy: Float)

private data class Cells(val x: Int, val y: Int, val w: Int, val h: Int)

/**
 * The home grid. Positions are in half cells. Normal mode: tap opens, long-press opens a menu,
 * long-press then drag moves an app. Edit mode: drag anything, corner dot resizes, cross removes.
 */
@Composable
fun HomeGrid(
    profile: HomeProfile,
    grid: GridSize,
    items: List<HomeItem>,
    appsByKey: Map<String, AppEntry>,
    editMode: Boolean,
    locked: Boolean,
    subgrid: Boolean,
    allowOverlap: Boolean,
    iconSize: Dp,
    showLabels: Boolean,
    generation: Int,
    globalStyle: WidgetStyle,
    callbacks: GridCallbacks,
    modifier: Modifier = Modifier,
    page: Int = 0,
    pageCount: Int = 1,
    /** Called when something is held past the left (-1) or right (+1) edge while dragged. */
    onEdgeFlip: ((HomeItem, Int) -> Unit)? = null,
) {
    val store = LocalActions.current.app.home
    LaunchedEffect(profile, grid) { store.normalize(profile) }

    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val cellW = maxWidth / grid.columns
        val cellH = maxHeight / grid.rows
        val cellWpx = with(density) { cellW.toPx() }
        val cellHpx = with(density) { cellH.toPx() }
        val step = if (subgrid) 1 else SUB
        var drag by remember { mutableStateOf<DragState?>(null) }
        var menuFor by remember { mutableStateOf<Long?>(null) }
        /** Which page each stack is showing, for the menu. */
        val stackPages = remember { HashMap<Long, Int>() }

        fun snap(value: Float, unit: Float): Int = ((value / unit) / step).roundToInt() * step

        fun target(item: HomeItem, d: DragState): Cells = if (d.resize) {
            Cells(
                item.x, item.y,
                snap(item.w * cellWpx + d.dx, cellWpx).coerceIn(step, grid.columns - item.x),
                snap(item.h * cellHpx + d.dy, cellHpx).coerceIn(step, grid.rows - item.y),
            )
        } else {
            Cells(
                snap(item.x * cellWpx + d.dx, cellWpx).coerceIn(0, (grid.columns - item.w).coerceAtLeast(0)),
                snap(item.y * cellHpx + d.dy, cellHpx).coerceIn(0, (grid.rows - item.h).coerceAtLeast(0)),
                item.w, item.h,
            )
        }

        val gridHaptics = LocalHapticFeedback.current
        val lastTarget = remember { arrayOfNulls<Cells>(1) }

        fun startDrag(item: HomeItem, resize: Boolean) {
            menuFor = null
            lastTarget[0] = null
            drag = DragState(item.id, resize, 0f, 0f)
        }

        // Holding a dragged item past a side edge carries it to the next page.
        var edge by remember { mutableStateOf(0) }
        val gridWidthPx = constraints.maxWidth.toFloat()

        fun dragBy(amount: Offset) {
            drag = drag?.let { it.copy(dx = it.dx + amount.x, dy = it.dy + amount.y) }
            // A light tick each time the drop spot moves to a new cell.
            val d = drag ?: return
            val item = items.firstOrNull { it.id == d.id } ?: return
            if (!d.resize && onEdgeFlip != null) {
                val left = item.x * cellWpx + d.dx
                val right = left + item.w * cellWpx
                val over = item.w * cellWpx * 0.3f
                edge = when {
                    left < -over && page > 0 -> -1
                    right > gridWidthPx + over -> 1
                    else -> 0
                }
            }
            val t = target(item, d)
            if (lastTarget[0] != null && lastTarget[0] != t) gridHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            lastTarget[0] = t
        }

        val gridView = androidx.compose.ui.platform.LocalView.current
        fun drop(item: HomeItem) {
            val d = drag ?: return
            val t = target(item, d)
            val ok = if (d.resize) store.resize(profile, item.id, t.w, t.h) else store.move(profile, item.id, t.x, t.y)
            if (!ok) EventLog.log(EventLog.Tag.LAYOUT, "home[$profile]: drop of ${item.id} at $t refused (occupied)")
            if (ok) Feel.confirm(gridView) else Feel.reject(gridView)
            drag = null
        }

        LaunchedEffect(edge) {
            if (edge == 0) return@LaunchedEffect
            delay(520)
            val d = drag ?: return@LaunchedEffect
            val item = items.firstOrNull { it.id == d.id } ?: return@LaunchedEffect
            gridHaptics.performHapticFeedback(HapticFeedbackType.LongPress)
            val dir = edge
            drag = null
            edge = 0
            onEdgeFlip?.invoke(item, dir)
        }

        if (editMode) GridGuides(grid, subgrid)

        // Where the dragged item will land.
        drag?.let { d ->
            items.firstOrNull { it.id == d.id }?.let { item ->
                val t = target(item, d)
                val valid = store.fits(profile, item.id, t.x, t.y, t.w, t.h)
                Box(
                    Modifier
                        .offset(cellW * t.x, cellH * t.y)
                        .size(cellW * t.w, cellH * t.h)
                        .padding(4.dp)
                        .clip(MaterialTheme.shapes.large)
                        .background(
                            if (valid) MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
                            else MaterialTheme.colorScheme.error.copy(alpha = 0.18f),
                        ),
                )
            }
        }

        items.forEachIndexed { index, item ->
            key(item.id) {
                val d = drag?.takeIf { it.id == item.id }
                val style = item.style ?: globalStyle
                Box(
                    Modifier
                        .offset(cellW * item.x, cellH * item.y)
                        .size(cellW * item.w, cellH * item.h)
                        .unfoldItem(item.id)
                        .zIndex(if (d != null) 1000f else index.toFloat())
                        .graphicsLayer {
                            if (d != null && !d.resize) {
                                translationX = d.dx
                                translationY = d.dy
                                scaleX = 1.04f
                                scaleY = 1.04f
                                alpha = 0.92f
                            }
                        },
                ) {
                    val openMenu: () -> Unit = { menuFor = item.id }
                    when (item.type) {
                        ItemType.APP -> item.appKey?.let(appsByKey::get)?.let { entry ->
                            HomeAppItem(
                                entry = entry,
                                iconSize = iconSize,
                                showLabel = showLabels,
                                generation = generation,
                                dragEnabled = !locked && !editMode,
                                onDragStart = { startDrag(item, resize = false) },
                                onDrag = ::dragBy,
                                onDragEnd = { drop(item) },
                                onDragCancel = { drag = null },
                            )
                        }
                        ItemType.WIDGET -> WidgetFrame(style) {
                            AppWidgetItem(item.widgetId, style.scale, onLongPress = openMenu)
                        }
                        ItemType.BUILTIN -> WidgetFrame(style, Modifier.interceptLongPress(enabled = !editMode, onLongPress = openMenu)) {
                            BuiltinWidget(
                                item = item,
                                onOptions = { change -> store.updateOptions(item.id, change) },
                                onConfigure = { callbacks.onCustomize(item.id, null) },
                                onSearch = callbacks.onSearch,
                            )
                        }
                        ItemType.STACK -> WidgetFrame(style, Modifier.interceptLongPress(enabled = !editMode, onLongPress = openMenu)) {
                            StackContent(
                                item = item,
                                onPageChange = { stackPages[item.id] = it },
                                onLongPress = openMenu,
                                callbacks = callbacks,
                            )
                        }
                    }
                    if (item.type != ItemType.APP) {
                        WidgetMenu(
                            expanded = menuFor == item.id,
                            item = item,
                            profile = profile,
                            page = page,
                            currentChild = item.children.getOrNull(stackPages[item.id] ?: 0),
                            allowOverlap = allowOverlap,
                            onDismiss = { menuFor = null },
                            onBringToFront = { store.bringToFront(profile, item.id) },
                            onSendToBack = { store.sendToBack(profile, item.id) },
                            callbacks = callbacks,
                        )
                    }
                    if (editMode) {
                        EditOverlay(
                            canResize = item.type != ItemType.APP,
                            onMoveStart = { startDrag(item, resize = false) },
                            onResizeStart = { startDrag(item, resize = true) },
                            onDrag = ::dragBy,
                            onDragEnd = { drop(item) },
                            onDragCancel = { drag = null },
                            onRemove = { callbacks.onRemove(item) },
                        )
                    }
                }
            }
        }

        if (items.isEmpty() && editMode && page > 0) {
            WText(
                "An empty page. Drag something past the screen's edge to bring it here, or long-press a widget and choose Move to.",
                style = MaterialTheme.typography.bodyMedium.merge(OnWallpaperText),
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
        }
        if (items.isEmpty() && !editMode && page == 0) {
            WText(
                "Long-press empty space to add widgets, or long-press any app in the drawer to add it here",
                style = MaterialTheme.typography.bodyMedium.merge(OnWallpaperText),
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
        }
    }
}

/**
 * One widget, stack or built-in widget outside the grid (the List home style): its frame and
 * content, with long-press reported to [onLongPress].
 */
@Composable
fun HomeWidgetContent(item: HomeItem, style: WidgetStyle, callbacks: GridCallbacks, onLongPress: () -> Unit, modifier: Modifier = Modifier) {
    val store = LocalActions.current.app.home
    Box(modifier) {
        when (item.type) {
            ItemType.WIDGET -> WidgetFrame(style) { AppWidgetItem(item.widgetId, style.scale, onLongPress = onLongPress) }
            ItemType.BUILTIN -> WidgetFrame(style, Modifier.interceptLongPress(enabled = true, onLongPress = onLongPress)) {
                BuiltinWidget(
                    item = item,
                    onOptions = { change -> store.updateOptions(item.id, change) },
                    onConfigure = { callbacks.onCustomize(item.id, null) },
                    onSearch = callbacks.onSearch,
                )
            }
            ItemType.STACK -> WidgetFrame(style, Modifier.interceptLongPress(enabled = true, onLongPress = onLongPress)) {
                StackContent(item = item, onPageChange = {}, onLongPress = onLongPress, callbacks = callbacks)
            }
            ItemType.APP -> Unit
        }
    }
}

/**
 * Notices a long press anywhere inside, even over buttons and text fields, without stealing
 * ordinary taps. After the long press it swallows the rest of the gesture so the child doesn't
 * also act on it.
 */
private fun Modifier.interceptLongPress(enabled: Boolean, onLongPress: () -> Unit): Modifier =
    if (!enabled) this else pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val slop = viewConfiguration.touchSlop
            val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                var done = false
                while (!done) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    done = change == null || !change.pressed ||
                        (change.position - down.position).getDistance() > slop
                }
                true
            }
            if (ended == null) {
                onLongPress()
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
            }
        }
    }

/** Swipeable pages of widgets, with optional auto-rotation and page dots. */
@Composable
private fun StackContent(item: HomeItem, onPageChange: (Int) -> Unit, onLongPress: () -> Unit, callbacks: GridCallbacks) {
    val store = LocalActions.current.app.home
    val pages = item.children
    val pager = rememberPagerState { pages.size }
    val rotate = item.options[Opt.ROTATE]?.toIntOrNull() ?: 0
    val pageChanged by rememberUpdatedState(onPageChange)
    LaunchedEffect(pager.currentPage) { pageChanged(pager.currentPage) }
    LaunchedEffect(rotate, pages.size) {
        if (rotate <= 0 || pages.size < 2) return@LaunchedEffect
        while (true) {
            delay(rotate * 1000L)
            if (!pager.isScrollInProgress) pager.animateScrollToPage((pager.currentPage + 1) % pages.size)
        }
    }
    Box(Modifier.fillMaxSize()) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), key = { pages.getOrNull(it)?.id ?: it.toLong() }) { page ->
            val child = pages.getOrNull(page) ?: return@HorizontalPager
            when (child.type) {
                ItemType.WIDGET -> AppWidgetItem(child.widgetId, (child.style?.scale ?: 1f), onLongPress = onLongPress)
                ItemType.BUILTIN -> BuiltinWidget(
                    item = child,
                    onOptions = { change -> store.updateOptions(child.id, change) },
                    onConfigure = { callbacks.onCustomize(item.id, child.id) },
                    onSearch = callbacks.onSearch,
                )
                else -> Unit
            }
        }
        if (pages.size > 1) {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(pages.size) { i ->
                    Box(
                        Modifier
                            .size(if (i == pager.currentPage) 7.dp else 5.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = if (i == pager.currentPage) 0.95f else 0.45f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun WidgetMenu(
    expanded: Boolean,
    item: HomeItem,
    profile: HomeProfile,
    page: Int,
    currentChild: HomeItem?,
    allowOverlap: Boolean,
    onDismiss: () -> Unit,
    onBringToFront: () -> Unit,
    onSendToBack: () -> Unit,
    callbacks: GridCallbacks,
) {
    val context = LocalContext.current
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        @Composable
        fun entry(label: String, icon: ImageVector, action: () -> Unit) {
            DropdownMenuItem(
                text = { Text(label) },
                leadingIcon = { Icon(icon, contentDescription = null) },
                onClick = {
                    onDismiss()
                    action()
                },
            )
        }
        entry("Customize", Icons.Filled.Settings) { callbacks.onCustomize(item.id, currentChild?.id) }
        entry("Stack another widget here", Icons.Filled.Add) { callbacks.onAddToStack(item.id) }
        val target = if (item.type == ItemType.STACK) currentChild else item
        val reconfigurable = target?.takeIf { it.type == ItemType.WIDGET }?.takeIf { w ->
            val info = AppWidgetManager.getInstance(context).getAppWidgetInfo(w.widgetId)
            info?.configure != null && (info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE) != 0
        }
        if (reconfigurable != null) entry("Widget settings", Icons.Filled.Refresh) { callbacks.onReconfigure(reconfigurable.widgetId) }
        HorizontalDivider()
        MoveToPageItems(profile, item.id, page, onDone = onDismiss)
        if (item.type == ItemType.STACK && currentChild != null) {
            entry("Remove this page", Icons.Filled.Close) { callbacks.onRemoveFromStack(item.id, currentChild.id) }
        }
        if (allowOverlap) {
            entry("Bring to front", Icons.Filled.KeyboardArrowUp, onBringToFront)
            entry("Send to back", Icons.Filled.KeyboardArrowDown, onSendToBack)
        }
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        entry("Edit home screen", Icons.Filled.Edit) { callbacks.onEnterEdit() }
        entry("Remove", Icons.Filled.Delete) { callbacks.onRemove(item) }
    }
}

/** Faint dots at cell corners (and half cells with subgrid on) while editing. */
@Composable
private fun GridGuides(grid: GridSize, subgrid: Boolean) {
    val color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width / grid.columns
        val h = size.height / grid.rows
        for (cx in 0..grid.columns) for (cy in 0..grid.rows) {
            val major = cx % SUB == 0 && cy % SUB == 0
            if (!major && !subgrid) continue
            drawCircle(
                color.copy(alpha = if (major) color.alpha else color.alpha * 0.5f),
                radius = (if (major) 2.5f else 1.5f) * density,
                center = Offset(cx * w, cy * h),
            )
        }
    }
}

/** An app on the home grid: tap to open, long-press for the menu, keep holding and drag to move. */
@Composable
private fun HomeAppItem(
    entry: AppEntry,
    iconSize: Dp,
    showLabel: Boolean,
    generation: Int,
    dragEnabled: Boolean,
    onDragStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
) {
    val actions = LocalActions.current
    val view = LocalView.current
    val freeArea = LocalFreeArea.current
    val haptics = LocalHapticFeedback.current
    val slop = LocalViewConfiguration.current.touchSlop
    var menuOpen by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed || menuOpen) 0.88f else 1f, Motion.press, label = "press")
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val enabled by rememberUpdatedState(dragEnabled)
    val start by rememberUpdatedState(onDragStart)
    val move by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    val cancel by rememberUpdatedState(onDragCancel)
    val area by rememberUpdatedState(freeArea)

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .pointerInput(entry.key) {
                    detectTapGestures(
                        onPress = {
                            pressed = true
                            tryAwaitRelease()
                            pressed = false
                        },
                        onTap = {
                            val (inWindow, onScreen) = iconBounds(coordinates[0], view)
                            actions.open(entry, LaunchSource(view, inWindow), "home", onScreen, area)
                        },
                        onLongPress = { /* handled below, so a long press never counts as a tap */ },
                    )
                }
                .pointerInput(entry.key) {
                    var dragging = false
                    var total = Offset.Zero
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            menuOpen = true
                            dragging = false
                            total = Offset.Zero
                        },
                        onDrag = { change, amount ->
                            change.consume()
                            if (!enabled) return@detectDragGesturesAfterLongPress
                            total += amount
                            if (!dragging && total.getDistance() > slop * 2) {
                                dragging = true
                                menuOpen = false
                                start()
                                move(total)
                            } else if (dragging) {
                                move(amount)
                            }
                        },
                        onDragEnd = {
                            if (dragging) end()
                            dragging = false
                        },
                        onDragCancel = {
                            if (dragging) cancel()
                            dragging = false
                        },
                    )
                },
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .onGloballyPositioned { coordinates[0] = it }
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    },
            ) {
                AppIcon(entry, iconSize, generation)
            }
            if (showLabel) {
                Spacer(Modifier.height(6.dp))
                WText(
                    entry.label,
                    style = MaterialTheme.typography.labelMedium.merge(OnWallpaperText),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
        AppMenu(entry, menuOpen, onDismiss = { menuOpen = false }, source = LaunchSource(view, null))
    }
}

/**
 * Another app's widget, hosted in a view that reports long presses back to us. [scale] zooms
 * the content: the widget is told it has 1/scale of the space, then drawn scaled to fill.
 */
@Composable
private fun AppWidgetItem(widgetId: Int, scale: Float, onLongPress: () -> Unit) {
    val actions = LocalActions.current
    val context = LocalContext.current
    val info = remember(widgetId) { AppWidgetManager.getInstance(context).getAppWidgetInfo(widgetId) }
    val longPress by rememberUpdatedState(onLongPress)
    if (info == null) {
        Box(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.Center) {
            WText("Widget unavailable", style = MaterialTheme.typography.labelMedium.merge(OnWallpaperText), textAlign = TextAlign.Center)
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val s = scale.coerceIn(0.5f, 1.5f)
        val w = maxWidth / s
        val h = maxHeight / s
        AndroidView(
            factory = { ctx ->
                (actions.app.widgetHost.createView(ctx, widgetId, info) as HomesliceWidgetView).also { view ->
                    view.onLongPress = { longPress() }
                }
            },
            update = { it.setSizeDp(w.value, h.value) },
            modifier = Modifier
                .wrapContentSize(Alignment.TopStart, unbounded = true)
                .requiredSize(w, h)
                .graphicsLayer {
                    scaleX = s
                    scaleY = s
                    transformOrigin = TransformOrigin(0f, 0f)
                },
        )
    }
}

/** Edit-mode handles: drag anywhere to move, the corner dot to resize, the cross to remove. */
@Composable
private fun EditOverlay(
    canResize: Boolean,
    onMoveStart: () -> Unit,
    onResizeStart: () -> Unit,
    onDrag: (Offset) -> Unit,
    onDragEnd: () -> Unit,
    onDragCancel: () -> Unit,
    onRemove: () -> Unit,
) {
    val outline = MaterialTheme.colorScheme.primary
    val moveStart by rememberUpdatedState(onMoveStart)
    val resizeStart by rememberUpdatedState(onResizeStart)
    val dragBy by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    val cancel by rememberUpdatedState(onDragCancel)
    val remove by rememberUpdatedState(onRemove)
    Box(
        Modifier
            .fillMaxSize()
            .padding(3.dp)
            .border(1.5.dp, outline.copy(alpha = 0.8f), MaterialTheme.shapes.large)
            .background(outline.copy(alpha = 0.08f), MaterialTheme.shapes.large)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { moveStart() },
                    onDragEnd = { end() },
                    onDragCancel = { cancel() },
                ) { change, amount ->
                    change.consume()
                    dragBy(amount)
                }
            },
    ) {
        Box(
            Modifier
                .align(Alignment.TopStart)
                .offset((-6).dp, (-6).dp)
                .size(28.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.errorContainer)
                .pointerInput(Unit) { detectTapGestures(onTap = { remove() }) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Close, contentDescription = "Remove", tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(16.dp))
        }
        if (canResize) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .offset(6.dp, 6.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(outline)
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { resizeStart() },
                            onDragEnd = { end() },
                            onDragCancel = { cancel() },
                        ) { change, amount ->
                            change.consume()
                            dragBy(amount)
                        }
                    },
            )
        }
    }
}
