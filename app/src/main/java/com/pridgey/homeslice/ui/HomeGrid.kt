package com.pridgey.homeslice.ui

import android.appwidget.AppWidgetManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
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
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.widgets.BuiltinWidget
import com.pridgey.homeslice.widgets.HomesliceWidgetView
import kotlin.math.roundToInt

/** An item being moved or resized: how far the finger has gone, in pixels. */
private data class DragState(val id: Long, val resize: Boolean, val dx: Float, val dy: Float)

private data class Cells(val x: Int, val y: Int, val w: Int, val h: Int)

/**
 * The home grid. Apps, widgets and built-ins each take a rectangle of cells.
 *
 * Normal mode: tap opens, long-press opens the menu, long-press then drag moves an app.
 * Long-press a widget to enter edit mode. Edit mode: every item can be dragged, widgets get a
 * resize handle, and everything gets a remove button.
 */
@Composable
fun HomeGrid(
    profile: HomeProfile,
    grid: GridSize,
    items: List<HomeItem>,
    appsByKey: Map<String, AppEntry>,
    editMode: Boolean,
    locked: Boolean,
    iconSize: Dp,
    showLabels: Boolean,
    generation: Int,
    onEnterEdit: () -> Unit,
    onRemove: (HomeItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val store = LocalActions.current.app.home
    LaunchedEffect(profile, grid) { store.normalize(profile) }

    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val cellW = maxWidth / grid.columns
        val cellH = maxHeight / grid.rows
        val cellWpx = with(density) { cellW.toPx() }
        val cellHpx = with(density) { cellH.toPx() }
        var drag by remember { mutableStateOf<DragState?>(null) }

        fun target(item: HomeItem, d: DragState): Cells = if (d.resize) {
            Cells(
                item.x, item.y,
                ((item.w * cellWpx + d.dx) / cellWpx).roundToInt().coerceIn(1, grid.columns - item.x),
                ((item.h * cellHpx + d.dy) / cellHpx).roundToInt().coerceIn(1, grid.rows - item.y),
            )
        } else {
            Cells(
                ((item.x * cellWpx + d.dx) / cellWpx).roundToInt().coerceIn(0, grid.columns - item.w),
                ((item.y * cellHpx + d.dy) / cellHpx).roundToInt().coerceIn(0, grid.rows - item.h),
                item.w, item.h,
            )
        }

        fun startDrag(item: HomeItem, resize: Boolean) {
            drag = DragState(item.id, resize, 0f, 0f)
        }

        fun dragBy(amount: Offset) {
            drag = drag?.let { it.copy(dx = it.dx + amount.x, dy = it.dy + amount.y) }
        }

        fun drop(item: HomeItem) {
            val d = drag ?: return
            val t = target(item, d)
            val ok = if (d.resize) store.resize(profile, item.id, t.w, t.h) else store.move(profile, item.id, t.x, t.y)
            if (!ok) EventLog.log(EventLog.Tag.LAYOUT, "home[$profile]: drop of ${item.id} at $t refused (occupied)")
            drag = null
        }

        if (editMode) GridGuides(grid)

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

        items.forEach { item ->
            key(item.id) {
                val d = drag?.takeIf { it.id == item.id }
                Box(
                    Modifier
                        .offset(cellW * item.x, cellH * item.y)
                        .size(cellW * item.w, cellH * item.h)
                        .zIndex(if (d != null) 2f else 0f)
                        .graphicsLayer {
                            if (d != null && !d.resize) {
                                translationX = d.dx
                                translationY = d.dy
                                scaleX = 1.05f
                                scaleY = 1.05f
                                alpha = 0.92f
                            }
                        },
                ) {
                    when (item.type) {
                        ItemType.APP -> {
                            val entry = item.appKey?.let(appsByKey::get)
                            if (entry != null) {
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
                        }
                        ItemType.WIDGET -> AppWidgetItem(item.widgetId, onLongPress = onEnterEdit)
                        ItemType.BUILTIN -> item.builtin?.let { builtin ->
                            val enterEdit by rememberUpdatedState(onEnterEdit)
                            BuiltinWidget(
                                builtin,
                                Modifier.pointerInput(Unit) { detectTapGestures(onLongPress = { enterEdit() }) },
                            )
                        }
                    }
                    if (editMode) {
                        EditOverlay(
                            canResize = item.type != ItemType.APP,
                            onMoveStart = { startDrag(item, resize = false) },
                            onResizeStart = { startDrag(item, resize = true) },
                            onDrag = ::dragBy,
                            onDragEnd = { drop(item) },
                            onDragCancel = { drag = null },
                            onRemove = { onRemove(item) },
                        )
                    }
                }
            }
        }

        if (items.isEmpty() && !editMode) {
            Text(
                "Long-press any app in the drawer to add it here, or long-press empty space to add widgets",
                style = MaterialTheme.typography.bodyMedium.merge(OnWallpaperText),
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(32.dp),
            )
        }
    }
}

/** Faint dots at cell corners while editing. Drawn once per frame on the GPU, no layout. */
@Composable
private fun GridGuides(grid: GridSize) {
    val color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width / grid.columns
        val h = size.height / grid.rows
        for (cx in 0..grid.columns) for (cy in 0..grid.rows) {
            drawCircle(color, radius = 2.5.dp.toPx(), center = Offset(cx * w, cy * h))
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
    // The gesture block below outlives recompositions; read the latest callbacks through these.
    val start by rememberUpdatedState(onDragStart)
    val move by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    val cancel by rememberUpdatedState(onDragCancel)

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
                            actions.open(entry, LaunchSource(view, inWindow), "home", onScreen, freeArea)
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
                Text(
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

/** Another app's widget, hosted in a view that reports long presses back to us. */
@Composable
private fun AppWidgetItem(widgetId: Int, onLongPress: () -> Unit) {
    val actions = LocalActions.current
    val context = LocalContext.current
    val info = remember(widgetId) { AppWidgetManager.getInstance(context).getAppWidgetInfo(widgetId) }
    val longPress by rememberUpdatedState(onLongPress)
    if (info == null) {
        Box(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.Center) {
            Text(
                "Widget unavailable",
                style = MaterialTheme.typography.labelMedium.merge(OnWallpaperText),
                textAlign = TextAlign.Center,
            )
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize().padding(6.dp).clip(MaterialTheme.shapes.large)) {
        val widthDp = maxWidth.value
        val heightDp = maxHeight.value
        AndroidView(
            factory = { ctx ->
                (actions.app.widgetHost.createView(ctx, widgetId, info) as HomesliceWidgetView).also { view ->
                    view.onLongPress = { longPress() }
                }
            },
            update = { it.setSizeDp(widthDp, heightDp) },
            modifier = Modifier.fillMaxSize(),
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
            Icon(
                Icons.Filled.Close,
                contentDescription = "Remove",
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(16.dp),
            )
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
