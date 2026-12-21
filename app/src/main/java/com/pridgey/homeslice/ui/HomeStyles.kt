package com.pridgey.homeslice.ui

import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.apps.AppEntry
import com.pridgey.homeslice.apps.LaunchSource
import com.pridgey.homeslice.home.HomeItem
import com.pridgey.homeslice.home.HomeProfile
import com.pridgey.homeslice.home.ItemType
import com.pridgey.homeslice.settings.LauncherSettings
import com.pridgey.homeslice.wallpaper.WallpaperKind
import com.pridgey.homeslice.wallpaper.WallpaperPlaylist
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The apps a list or tile home shows: the apps pinned to that home, in their own order. */
object Favorites {
    fun orderPref(s: LauncherSettings, profile: HomeProfile) = if (profile == HomeProfile.WIDE) s.favOrderWide else s.favOrderNarrow

    /** App keys, plus "w:<id>" for widgets (the List style shows those too). */
    fun keys(items: List<HomeItem>, order: String): List<String> {
        val pinned = items
            .filter { it.type != ItemType.APP || it.appKey != null }
            .sortedWith(compareBy({ it.y }, { it.x }))
            .map { if (it.type == ItemType.APP) it.appKey!! else "w:${it.id}" }
            .distinct()
        val saved = runCatching { JSONArray(order).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList())
        val rank = saved.withIndex().associate { it.value to it.index }
        return pinned.sortedBy { rank[it] ?: (saved.size + pinned.indexOf(it)) }
    }

    /** Moves [key] by [delta] places and saves the new order. */
    fun move(s: LauncherSettings, profile: HomeProfile, current: List<String>, key: String, delta: Int) {
        val i = current.indexOf(key)
        val j = (i + delta).coerceIn(0, current.lastIndex)
        if (i < 0 || i == j) return
        val next = current.toMutableList().apply { add(j, removeAt(i)) }
        // Keep the places of everything not in this list (other pages' items).
        val saved = runCatching { JSONArray(orderPref(s, profile).value).let { a -> (0 until a.length()).map { a.getString(it) } } }.getOrDefault(emptyList())
        orderPref(s, profile).set(JSONArray(next + saved.filter { it !in next }).toString())
    }

    fun sizes(json: String): Map<String, String> = runCatching {
        val o = JSONObject(json)
        o.keys().asSequence().associateWith { o.getString(it) }
    }.getOrDefault(emptyMap())

    fun setSize(s: LauncherSettings, key: String, size: String) {
        val o = runCatching { JSONObject(s.tileSizes.value) }.getOrDefault(JSONObject())
        o.put(key, size)
        s.tileSizes.set(o.toString())
    }
}

/** Opens an app from a home style, from the bounds of what was tapped. */
@Composable
private fun rememberOpener(): (AppEntry, LayoutCoordinates?) -> Unit {
    val actions = LocalActions.current
    val view = LocalView.current
    val freeArea = LocalFreeArea.current
    return { entry, coords ->
        val (inWindow, onScreen) = iconBounds(coords, view)
        actions.open(entry, LaunchSource(view, inWindow), "home", onScreen, freeArea)
    }
}

// =====================================================================================
// List home (Niagara-style)
// =====================================================================================

/** Every List home option, resolved once and handed down. */
/** Set inside List home so widgets (like the search bar) can take on its look. */
internal val LocalListLook = androidx.compose.runtime.compositionLocalOf<ListLook?> { null }

internal data class ListLook(
    val scale: Float,
    val rowGap: Dp,
    val widgetGap: Dp,
    val margin: Dp,
    val align: String,
    val vPos: String,
    val icons: Boolean,
    val iconSize: Dp,
    val iconEnd: Boolean,
    val label: androidx.compose.ui.text.TextStyle,
    val textColor: Color,
    val caseMode: String,
    val accent: Color,
    val clock: Boolean,
    val clockSize: String,
    val clockDate: Boolean,
    val railStart: Boolean,
    val railFaint: Boolean,
    val haptics: Boolean,
    /** How strongly to shade the wallpaper behind the list, and whether the shade is dark. */
    val scrim: Float = 0f,
    val scrimDark: Boolean = true,
) {
    fun text(label: String) = when (caseMode) {
        "UPPER" -> label.uppercase()
        "LOWER" -> label.lowercase()
        else -> label
    }

    val rowArrangement: Arrangement.Horizontal
        get() = when (align) {
            "CENTER" -> Arrangement.Center
            "END" -> Arrangement.End
            else -> Arrangement.Start
        }

    val columnAlignment: Alignment.Horizontal
        get() = when (align) {
            "CENTER" -> Alignment.CenterHorizontally
            "END" -> Alignment.End
            else -> Alignment.Start
        }
}

@Composable
internal fun rememberListLook(liveScale: Float): ListLook {
    val s = LocalActions.current.app.settings
    val rowGap by s.listRowGap.state.collectAsStateWithLifecycle()
    val widgetGap by s.listWidgetGap.state.collectAsStateWithLifecycle()
    val margin by s.listMargin.state.collectAsStateWithLifecycle()
    val align by s.listAlign.state.collectAsStateWithLifecycle()
    val vPos by s.listVPos.state.collectAsStateWithLifecycle()
    val icons by s.listIcons.state.collectAsStateWithLifecycle()
    val iconScale by s.listIconScale.state.collectAsStateWithLifecycle()
    val iconSide by s.listIconSide.state.collectAsStateWithLifecycle()
    val weight by s.listWeight.state.collectAsStateWithLifecycle()
    val font by s.listFont.state.collectAsStateWithLifecycle()
    val caseMode by s.listCase.state.collectAsStateWithLifecycle()
    val colorMode by s.listTextColor.state.collectAsStateWithLifecycle()
    val customText by s.listTextCustom.state.collectAsStateWithLifecycle()
    val accentMode by s.listAccent.state.collectAsStateWithLifecycle()
    val customAccent by s.listAccentCustom.state.collectAsStateWithLifecycle()
    val clock by s.listClock.state.collectAsStateWithLifecycle()
    val clockSize by s.listClockSize.state.collectAsStateWithLifecycle()
    val clockDate by s.listClockDate.state.collectAsStateWithLifecycle()
    val railSide by s.listRailSide.state.collectAsStateWithLifecycle()
    val railFaint by s.listRailFaint.state.collectAsStateWithLifecycle()
    val haptics by s.listHaptics.state.collectAsStateWithLifecycle()
    val scrimMode by s.listScrim.state.collectAsStateWithLifecycle()
    val textMode by s.wallpaperTextMode.state.collectAsStateWithLifecycle()
    val tone by WallpaperTone.tone.collectAsStateWithLifecycle()
    val scale = liveScale.coerceIn(0.6f, 1.8f)
    val accent = when (accentMode) {
        "SYSTEM" -> MaterialTheme.colorScheme.primary
        "CUSTOM" -> Color(customAccent)
        else -> tone.accent
    }
    val base = MaterialTheme.typography.headlineSmall
    val label = base.copy(
        fontSize = base.fontSize * scale,
        lineHeight = base.lineHeight * scale,
        fontWeight = when (weight) {
            "LIGHT" -> FontWeight.Light
            "REGULAR" -> FontWeight.Normal
            "BOLD" -> FontWeight.Bold
            else -> FontWeight.Medium
        },
        fontFamily = when (font) {
            "SERIF" -> androidx.compose.ui.text.font.FontFamily.Serif
            "MONO" -> androidx.compose.ui.text.font.FontFamily.Monospace
            "ROUNDED" -> androidx.compose.ui.text.font.FontFamily.SansSerif
            else -> null
        },
        letterSpacing = if (caseMode == "UPPER") androidx.compose.ui.unit.TextUnit(0.08f, androidx.compose.ui.unit.TextUnitType.Em) else base.letterSpacing,
    )
    val textColor = when (colorMode) {
        "LIGHT" -> Color(0xFFF7F7F9)
        "DARK" -> Color(0xFF17181C)
        "ACCENT" -> accent
        "CUSTOM" -> Color(customText)
        else -> Color.Unspecified // the wallpaper's tone
    }
    return ListLook(
        scale = scale,
        rowGap = rowGap.dp * scale,
        widgetGap = widgetGap.dp * scale,
        margin = margin.dp,
        align = align,
        vPos = vPos,
        icons = icons,
        iconSize = 36.dp * scale * iconScale,
        iconEnd = iconSide == "END",
        label = label,
        textColor = textColor,
        caseMode = caseMode,
        accent = accent,
        clock = clock,
        clockSize = clockSize,
        clockDate = clockDate,
        railStart = railSide == "START",
        railFaint = railFaint,
        haptics = haptics,
        scrim = when (scrimMode) {
            "OFF" -> 0f
            "ON" -> 0.42f
            // Calm pictures need nothing; busy ones get a shade that grows with the busyness.
            else -> if (tone.busy < 0.2f) 0f else 0.10f + 0.32f * tone.busy
        },
        // Light text gets a dark shade; dark text a light one.
        scrimDark = when (colorMode) {
            "LIGHT" -> true
            "DARK" -> false
            "CUSTOM" -> Color(customText).luminance() > 0.45f
            else -> when (textMode) { "LIGHT" -> true; "DARK" -> false; else -> !tone.dark }
        },
    )
}

/** What List home wants shaded behind it; drawn full-screen by [HomeScrimLayer]. */
data class ScrimSpec(val strength: Float, val dark: Boolean, val align: String)

object HomeScrim {
    var spec by mutableStateOf<ScrimSpec?>(null)
}

/** Smoothstep-like falloff, so the shade has no visible start or end. */
private fun falloff(base: Color, strength: Float, steps: Int = 10): Array<Pair<Float, Color>> =
    Array(steps + 1) { i ->
        val t = i / steps.toFloat()
        val k = 1f - (t * t * (3f - 2f * t)) // 1 at the edge, easing to 0
        t to base.copy(alpha = strength * k * k)
    }

/**
 * The shade behind List home, drawn edge to edge over the whole screen (under the status bar
 * and past the margins), so it never shows a boundary: dense at the list's edge, easing away to
 * nothing past the middle, with a gentle lift at the top for the clock and status bar.
 */
@Composable
fun HomeScrimLayer(modifier: Modifier = Modifier) {
    val spec = HomeScrim.spec
    var last by remember { mutableStateOf(spec) }
    if (spec != null) last = spec
    val shown = last ?: return
    val alpha by androidx.compose.animation.core.animateFloatAsState(spec?.strength ?: 0f, tween(600), label = "home-scrim")
    if (alpha <= 0.001f) return
    val base = if (shown.dark) Color.Black else Color.White
    val strength = if (shown.dark) alpha else alpha * 0.85f
    Box(
        modifier.fillMaxSize().drawBehind {
            val reach = size.width * 0.72f
            val brush = when (shown.align) {
                "END" -> Brush.horizontalGradient(*falloff(base, strength), startX = size.width, endX = size.width - reach)
                "CENTER" -> Brush.radialGradient(*falloff(base, strength * 0.8f), center = center, radius = size.maxDimension * 0.6f)
                else -> Brush.horizontalGradient(*falloff(base, strength), startX = 0f, endX = reach)
            }
            drawRect(brush)
            drawRect(Brush.verticalGradient(*falloff(base, strength * 0.45f), startY = 0f, endY = size.height * 0.3f))
        },
    )
}

/**
 * A calm list of favourite apps (and widgets) in large text, with a clock on top, in the style of
 * Niagara. Touching the letter strip turns it into the full A–Z list of apps and scrolls to the
 * letter under your finger, with the letters swelling in a wave. Back, Home or leaving the home
 * screen returns to the favourites. Pinch to resize. Everything is adjustable in settings.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ListHome(
    profile: HomeProfile,
    favOrder: String,
    items: List<HomeItem>,
    appsByKey: Map<String, AppEntry>,
    generation: Int,
    globalStyle: com.pridgey.homeslice.widgets.WidgetStyle,
    callbacks: GridCallbacks,
    onAddWidget: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = LocalActions.current.app.settings
    val savedScale by s.listScale.state.collectAsStateWithLifecycle()
    val hidden by s.hiddenApps.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var liveScale by remember(savedScale) { mutableStateOf(savedScale) }
    val baseLook = rememberListLook(liveScale)
    // With an app window beside the home (split with Homeslice on one side), the letter strip
    // goes to the outer edge, away from the window, so it isn't squeezed against it.
    val railAuto by s.listRailAuto.state.collectAsStateWithLifecycle()
    val freeArea = LocalFreeArea.current
    val hostView = LocalView.current
    val edgeSlop = with(LocalDensity.current) { 48.dp.toPx() }
    val railStart = remember(baseLook.railStart, railAuto, freeArea, hostView.width) {
        if (!railAuto || freeArea == null) return@remember baseLook.railStart
        val origin = IntArray(2).also(hostView::getLocationOnScreen)
        val gapLeft = freeArea.left - origin[0]
        val gapRight = origin[0] + hostView.width - freeArea.right
        when {
            gapRight > gapLeft + edgeSlop -> true // a window on the right: letters on the left
            gapLeft > gapRight + edgeSlop -> false // a window on the left: letters on the right
            else -> baseLook.railStart
        }
    }
    val look = if (railStart == baseLook.railStart) baseLook else baseLook.copy(railStart = railStart)
    val sections = remember(appsByKey, hidden) {
        appsByKey.values.filter { it.key !in hidden }
            .sortedBy { it.label.lowercase() }
            .groupBy { a -> a.label.firstOrNull()?.uppercaseChar()?.takeIf { it.isLetter() } ?: '#' }
            .toSortedMap(compareBy { if (it == '#') '~' else it })
    }
    val letters = remember(sections) { sections.keys.toList() }
    val headerRow = remember(sections) {
        var i = 0
        sections.map { (l, apps) -> (l to i).also { i += 1 + apps.size } }.toMap()
    }
    var allMode by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    BackHandler(enabled = allMode) { allMode = false }
    // Home (the gesture or button) closes the full list too.
    val homePresses by HomeSignals.presses.collectAsStateWithLifecycle()
    LaunchedEffect(homePresses) { allMode = false }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) allMode = false }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val visibleLetter by remember(headerRow) {
        derivedStateOf {
            val first = listState.firstVisibleItemIndex
            headerRow.entries.lastOrNull { it.value <= first }?.key
        }
    }
    val railWidth = 52.dp
    // Pages: each a list of its own; the clock stays, the lists swipe.
    val store = LocalActions.current.app.home
    val pagesJson by com.pridgey.homeslice.home.HomePages.pref(s, profile).state.collectAsStateWithLifecycle()
    val pageCount = remember(items, pagesJson) { store.pageCount(profile, items) }
    val pageMeta = remember(pagesJson) { com.pridgey.homeslice.home.HomePages.decode(pagesJson) }
    val pageNames = remember(pageMeta, pageCount) { List(pageCount) { com.pridgey.homeslice.home.HomePages.name(pageMeta, it) } }
    val pageFavorites = remember(items, favOrder, pageCount) {
        List(pageCount) { p -> Favorites.keys(items.filter { it.page == p }, favOrder) }
    }
    val pager = rememberHomePager(profile, pageCount, pageCount)

    DisposableEffect(look.scrim, look.scrimDark, look.align) {
        HomeScrim.spec = ScrimSpec(look.scrim, look.scrimDark, look.align)
        onDispose { HomeScrim.spec = null }
    }
    // Browsing from the other edge: a vertical slide near the edge without the letters scrubs
    // A–Z just like the strip, and a faint copy of the letters fades in under your thumb.
    val edgeBrowse by s.listEdgeBrowse.state.collectAsStateWithLifecycle()
    var ghostY by remember { mutableStateOf<Float?>(null) }
    var ghostLetter by remember { mutableStateOf<Char?>(null) }
    val edgeHaptics = LocalHapticFeedback.current
    val edgeModifier = if (!edgeBrowse || letters.isEmpty()) Modifier else Modifier.pointerInput(letters, look.railStart, look.haptics) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
            val band = 48.dp.toPx()
            val onEdge = if (look.railStart) down.position.x > size.width - band else down.position.x < band
            if (!onEdge) return@awaitEachGesture
            val top = size.height * 0.09f
            val span = size.height * 0.82f
            var scrubbing = false
            var dx = 0f
            var dy = 0f
            try {
                while (true) {
                    val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    if (!scrubbing) {
                        if (event.changes.count { it.pressed } > 1 || change.isConsumed) break
                        dx += change.position.x - change.previousPosition.x
                        dy += change.position.y - change.previousPosition.y
                        val slop = viewConfiguration.touchSlop
                        when {
                            kotlin.math.abs(dy) > slop && kotlin.math.abs(dy) > kotlin.math.abs(dx) * 1.5f -> scrubbing = true
                            kotlin.math.abs(dx) > slop -> break // sideways: pages, not letters
                            else -> continue
                        }
                    }
                    change.consume()
                    val y = (change.position.y - top).coerceIn(0f, span)
                    ghostY = y
                    val l = letters[((y / span) * letters.size).toInt().coerceIn(0, letters.lastIndex)]
                    if (l != ghostLetter) {
                        ghostLetter = l
                        if (look.haptics) edgeHaptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        allMode = true
                        headerRow[l]?.let { row -> scope.launch { runCatching { listState.scrollToItem(row) } } }
                    }
                }
            } finally {
                ghostY = null
                ghostLetter = null
            }
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalListLook provides look) {
    Box(modifier.fillMaxSize().then(edgeModifier)) {
        AnimatedContent(
            targetState = allMode,
            transitionSpec = { (fadeIn(tween(220)) + slideInVertically(tween(260)) { it / 16 }) togetherWith fadeOut(tween(150)) },
            label = "list-mode",
            modifier = Modifier
                .fillMaxSize()
                .padding(start = if (look.railStart) railWidth else 0.dp, end = if (look.railStart) 0.dp else railWidth),
        ) { all ->
            if (all) {
                AllAppsList(sections, listState, look, generation)
            } else {
                FavoritesList(
                    profile, pageFavorites, pager, pageNames, items, appsByKey, look, generation, globalStyle, callbacks, onAddWidget,
                    Modifier.pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            var pinched = false
                            do {
                                val event = awaitPointerEvent()
                                if (event.changes.count { it.pressed } >= 2) {
                                    val zoom = event.calculateZoom()
                                    if (zoom != 1f) {
                                        liveScale = (liveScale * zoom).coerceIn(0.6f, 1.8f)
                                        pinched = true
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                            if (pinched) s.listScale.set(liveScale)
                        }
                    },
                )
            }
        }
        WaveRail(
            letters = letters,
            highlight = if (allMode) visibleLetter else null,
            look = look,
            onLetter = { l ->
                allMode = true
                headerRow[l]?.let { row -> scope.launch { runCatching { listState.scrollToItem(row) } } }
            },
            modifier = Modifier.align(if (look.railStart) Alignment.CenterStart else Alignment.CenterEnd).width(railWidth),
        )
        // The ghost strip on the other edge: invisible until you slide there.
        val ghostAlpha by androidx.compose.animation.core.animateFloatAsState(if (ghostY != null) 1f else 0f, tween(if (ghostY != null) 140 else 260), label = "ghost")
        if (ghostAlpha > 0f) {
            Box(
                Modifier
                    .align(if (look.railStart) Alignment.CenterEnd else Alignment.CenterStart)
                    .width(railWidth)
                    .fillMaxHeight(0.82f)
                    .graphicsLayer { alpha = ghostAlpha },
            ) {
                RailLetters(letters, ghostY, ghostLetter, null, look, start = !look.railStart)
            }
        }
    }
    }
}

/** One app in the list: icon and name, laid out by the List home settings. */
@Composable
private fun ListAppRow(
    entry: AppEntry,
    look: ListLook,
    style: androidx.compose.ui.text.TextStyle,
    iconSize: Dp,
    generation: Int,
    onClick: (LayoutCoordinates?) -> Unit,
    onLongClick: () -> Unit,
) {
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Row(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords[0] = it }
            .pressable(onClick = { onClick(coords[0]) }, onLongClick = onLongClick, shape = MaterialTheme.shapes.large)
            .padding(vertical = look.rowGap / 2, horizontal = 8.dp),
        horizontalArrangement = look.rowArrangement,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (look.icons && !look.iconEnd) {
            AppIcon(entry, iconSize, generation)
            Spacer(Modifier.width(16.dp * look.scale))
        }
        WText(
            look.text(entry.label),
            style = style,
            color = look.textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (look.icons && look.iconEnd) {
            Spacer(Modifier.width(16.dp * look.scale))
            AppIcon(entry, iconSize, generation)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FavoritesList(
    profile: HomeProfile,
    pages: List<List<String>>,
    pager: androidx.compose.foundation.pager.PagerState,
    pageNames: List<String>,
    items: List<HomeItem>,
    appsByKey: Map<String, AppEntry>,
    look: ListLook,
    generation: Int,
    globalStyle: com.pridgey.homeslice.widgets.WidgetStyle,
    callbacks: GridCallbacks,
    onAddWidget: () -> Unit,
    modifier: Modifier,
) {
    val s = LocalActions.current.app.settings
    val home = LocalActions.current.app.home
    val launcherApp = LocalActions.current.app
    val open = rememberOpener()
    val view = LocalView.current
    val byId = remember(items) { items.associateBy { "w:${it.id}" } }
    val edgeStart = if (look.align == "END") 8.dp else look.margin
    val edgeEnd = if (look.align == "END") look.margin else 8.dp
    Column(
        modifier.fillMaxSize().padding(start = edgeStart, end = edgeEnd),
        horizontalAlignment = look.columnAlignment,
    ) {
        if (look.clock) ListClock(look)
        ListNowPlaying(look)
        val scope = rememberCoroutineScope()
        TipOnce(Tips.LIST_PINCH, "Pinch the list to make it bigger or smaller")
        TipOnce(Tips.LIST_PAGES, "Long-press a page name to rename it or give it a schedule", pages.size > 1)
        if (pages.size > 1) {
            var menuPage by remember { mutableStateOf<Int?>(null) }
            val indicator by s.listPageIndicator.state.collectAsStateWithLifecycle()
            Box(Modifier.fillMaxWidth().padding(bottom = if (indicator == "NAMES") 6.dp else 0.dp)) {
                if (indicator != "NAMES") MinimalPageIndicator(
                    state = pager,
                    names = pageNames.map(look::text),
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = look.label.fontFamily),
                    color = look.textColor,
                    accent = look.accent,
                    align = look.align,
                    hidden = indicator == "HIDDEN",
                    onTap = { p -> scope.launch { runCatching { pager.animateScrollToPage(p) } } },
                    onLongPress = { p -> menuPage = p },
                ) else PageTitleRail(
                    state = pager,
                    names = pageNames.map(look::text),
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = look.label.fontFamily, fontWeight = look.label.fontWeight),
                    color = look.textColor,
                    accent = look.accent,
                    align = look.align,
                    onTap = { p -> scope.launch { runCatching { pager.animateScrollToPage(p) } } },
                    onLongPress = { p -> menuPage = p },
                )
                menuPage?.let { p ->
                    PageMenu(
                        profile = profile, page = p, count = pages.size, expanded = true,
                        onDismiss = { menuPage = null },
                        onGoTo = { to -> scope.launch { runCatching { pager.animateScrollToPage(to) } } },
                    )
                }
            }
        }
        androidx.compose.foundation.pager.HorizontalPager(
            state = pager,
            beyondViewportPageCount = 1,
            key = { it },
            verticalAlignment = Alignment.Top,
            userScrollEnabled = !com.pridgey.homeslice.widgets.WidgetTouch.holdingSideways.value,
            modifier = Modifier.weight(1f).fillMaxWidth().nestedScroll(WidgetSwipeGuard),
        ) { page ->
        val favorites = pages.getOrElse(page) { emptyList() }
        // Rows trail the page a little, more the further down they are, so a page change
        // reads as the list peeling across rather than a slab sliding.
        fun Modifier.peel(index: Int): Modifier = graphicsLayer {
            val off = pager.offsetOf(page)
            val lag = (0.035f * index).coerceAtMost(0.22f)
            val sign = if (page == pager.settledPage) 1f else -1f
            translationX = sign * off * size.width * lag
            alpha = 1f - 0.55f * kotlin.math.abs(off).coerceAtMost(1f)
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            verticalArrangement = when (look.vPos) {
                "TOP" -> Arrangement.Top
                "BOTTOM" -> Arrangement.Bottom
                else -> Arrangement.Center
            },
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 8.dp),
        ) {
            itemsIndexed(favorites, key = { _, k -> k }) { index, key ->
                val widget = byId[key]
                if (widget != null) {
                    ListWidgetRow(profile, widget, index, favorites, globalStyle, callbacks, onAddWidget, look, Modifier.animateItem().peel(index), page)
                    return@itemsIndexed
                }
                val entry = appsByKey[key] ?: return@itemsIndexed
                var menu by remember { mutableStateOf(false) }
                var more by remember { mutableStateOf(false) }
                Box(Modifier.animateItem().peel(index)) {
                    ListAppRow(entry, look, look.label, look.iconSize, generation, onClick = { open(entry, it) }, onLongClick = { menu = true })
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        if (index > 0) DropdownMenuItem(text = { Text("Move up") }, onClick = { menu = false; Favorites.move(s, profile, favorites, key, -1) })
                        if (index < favorites.lastIndex) DropdownMenuItem(text = { Text("Move down") }, onClick = { menu = false; Favorites.move(s, profile, favorites, key, 1) })
                        DropdownMenuItem(text = { Text("Remove from list") }, onClick = { menu = false; Undo.home(launcherApp, "Removed ${entry.label}") { home.removeApp(key, profile) } })
                        DropdownMenuItem(text = { Text("Add widget") }, onClick = { menu = false; onAddWidget() })
                        HorizontalDivider()
                        idForKey(key, items)?.let { id -> MoveToPageItems(profile, id, page, onDone = { menu = false }) }
                        HorizontalDivider()
                        DropdownMenuItem(text = { Text("More options") }, onClick = { menu = false; more = true })
                    }
                    AppMenu(entry, more, onDismiss = { more = false }, source = LaunchSource(view, null))
                }
            }
            if (favorites.isEmpty()) {
                item {
                    WText(
                        if (page > 0) "Nothing here yet. Long-press an app on another page and choose Move to ${pageNames.getOrElse(page) { "this page" }}, or add apps from the letters while you're on this page."
                        else "Touch the letters to find any app, then long-press it and choose Add to home to list it here. Long-press empty space to add widgets.",
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(end = 16.dp),
                    )
                }
            }
        }
        }
    }
}

/** A widget in the list: fitted to its content (or a fixed size), lined up with the apps. */
@Composable
private fun ListWidgetRow(
    profile: HomeProfile,
    item: HomeItem,
    index: Int,
    favorites: List<String>,
    globalStyle: com.pridgey.homeslice.widgets.WidgetStyle,
    callbacks: GridCallbacks,
    onAddWidget: () -> Unit,
    look: ListLook,
    modifier: Modifier,
    page: Int = 0,
) {
    val s = LocalActions.current.app.settings
    val store = LocalActions.current.app.home
    var menu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val textLike = item.builtin == com.pridgey.homeslice.home.Builtin.SEARCH &&
        com.pridgey.homeslice.widgets.SearchOpt.listDesign(item.options, inList = true)
    val size = if (textLike) "AUTO" else item.options["list_h"] ?: "AUTO"
    val style = if (textLike) com.pridgey.homeslice.widgets.WidgetStyle(padding = 0, margin = 0) else item.style ?: globalStyle
    val height = when (size) {
        "S" -> 110.dp
        "M" -> 200.dp
        "L" -> 320.dp
        else -> remember(item) { listAutoHeight(context, item) } + (style.margin * 2).dp
    }
    val key = "w:${item.id}"
    // Line the widget's edge up with the app icons (rows are inset 8 dp).
    val inset = if (textLike) 0.dp else (8 - style.margin).coerceAtLeast(0).dp
    val gap = when {
        textLike -> look.widgetGap / 3
        size == "AUTO" -> look.widgetGap
        else -> look.widgetGap / 2
    }
    Box(modifier.fillMaxWidth().padding(start = inset, end = inset, top = gap, bottom = gap)) {
        HomeWidgetContent(
            item, style, callbacks, onLongPress = { menu = true },
            modifier = if (textLike) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().height(height),
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            if (!textLike) {
                listOf("AUTO" to "Fit content", "S" to "Small", "M" to "Medium", "L" to "Large").forEach { (k, name) ->
                    DropdownMenuItem(
                        text = { Text(if (k == size) "$name ✓" else name) },
                        onClick = { menu = false; store.updateOptions(item.id) { it + ("list_h" to k) } },
                    )
                }
                HorizontalDivider()
            }
            if (index > 0) DropdownMenuItem(text = { Text("Move up") }, onClick = { menu = false; Favorites.move(s, profile, favorites, key, -1) })
            if (index < favorites.lastIndex) DropdownMenuItem(text = { Text("Move down") }, onClick = { menu = false; Favorites.move(s, profile, favorites, key, 1) })
            DropdownMenuItem(text = { Text("Customize") }, onClick = { menu = false; callbacks.onCustomize(item.id, null) })
            DropdownMenuItem(text = { Text("Stack another widget here") }, onClick = { menu = false; callbacks.onAddToStack(item.id) })
            DropdownMenuItem(text = { Text("Add widget") }, onClick = { menu = false; onAddWidget() })
            HorizontalDivider()
            MoveToPageItems(profile, item.id, page, onDone = { menu = false })
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Remove", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; callbacks.onRemove(item) })
        }
    }
}

/**
 * How tall a widget naturally is in the list: built-ins by what they show (a search bar is just
 * the bar), other apps' widgets by the minimum height they ask for.
 */
private fun listAutoHeight(context: android.content.Context, item: HomeItem): Dp {
    fun builtin(i: HomeItem): Dp = when (i.builtin) {
        com.pridgey.homeslice.home.Builtin.SEARCH -> when (i.options[com.pridgey.homeslice.widgets.SearchOpt.HEIGHT]) {
            "S" -> 44.dp
            "L", "FILL" -> 64.dp
            else -> 52.dp
        }
        com.pridgey.homeslice.home.Builtin.CLOCK -> 132.dp
        com.pridgey.homeslice.home.Builtin.WEATHER -> 150.dp
        com.pridgey.homeslice.home.Builtin.AGENDA -> 190.dp
        com.pridgey.homeslice.home.Builtin.PHOTO -> 220.dp
        com.pridgey.homeslice.home.Builtin.NOTE -> 150.dp
        com.pridgey.homeslice.home.Builtin.BATTERY -> 110.dp
        null -> 150.dp
    }
    fun appWidget(i: HomeItem): Dp {
        val info = android.appwidget.AppWidgetManager.getInstance(context).getAppWidgetInfo(i.widgetId) ?: return 150.dp
        val density = context.resources.displayMetrics.density
        val minPx = if (info.minHeight > 0) info.minHeight else info.minResizeHeight
        return (minPx / density + 16f).coerceIn(90f, 360f).dp
    }
    fun of(i: HomeItem): Dp = when (i.type) {
        ItemType.BUILTIN -> builtin(i)
        ItemType.WIDGET -> appWidget(i)
        ItemType.STACK -> i.children.maxOfOrNull { of(it) } ?: 150.dp
        ItemType.APP -> 0.dp
    }
    return of(item)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AllAppsList(
    sections: Map<Char, List<AppEntry>>,
    state: androidx.compose.foundation.lazy.LazyListState,
    look: ListLook,
    generation: Int,
) {
    val open = rememberOpener()
    val view = LocalView.current
    // The full list is a little smaller than favourites, so more fits.
    val style = look.label.copy(fontSize = look.label.fontSize * 0.85f, lineHeight = look.label.lineHeight * 0.85f)
    val edgeStart = if (look.align == "END") 8.dp else look.margin
    val edgeEnd = if (look.align == "END") look.margin else 8.dp
    LazyColumn(
        state = state,
        modifier = Modifier.fillMaxSize().padding(start = edgeStart, end = edgeEnd),
        horizontalAlignment = look.columnAlignment,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 48.dp),
    ) {
        sections.forEach { (letter, apps) ->
            item(key = "h$letter") {
                Text(
                    letter.toString(),
                    style = MaterialTheme.typography.titleMedium.copy(shadow = shadowFor(look.accent)),
                    color = look.accent,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp, start = 8.dp, end = 8.dp),
                )
            }
            apps.forEach { entry ->
                item(key = entry.key) {
                    var more by remember { mutableStateOf(false) }
                    Box {
                        ListAppRow(entry, look.copy(rowGap = look.rowGap * 0.8f), style, look.iconSize * 0.9f, generation,
                            onClick = { open(entry, it) }, onLongClick = { more = true })
                        AppMenu(entry, more, onDismiss = { more = false }, source = LaunchSource(view, null))
                    }
                }
            }
        }
    }
}

@Composable
private fun ListClock(look: ListLook) {
    val context = LocalContext.current
    val now by produceState(Date()) {
        while (true) {
            value = Date()
            delay(1_000L * (60 - (System.currentTimeMillis() / 1000) % 60))
        }
    }
    Column(
        Modifier
            .padding(top = 28.dp, bottom = 12.dp)
            .clip(MaterialTheme.shapes.large)
            .pressable(onClick = {
                runCatching {
                    context.startActivity(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }, shape = MaterialTheme.shapes.large)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalAlignment = look.columnAlignment,
    ) {
        val is24 = android.text.format.DateFormat.is24HourFormat(context)
        val timeStyle = when (look.clockSize) {
            "S" -> MaterialTheme.typography.displaySmall
            "M" -> MaterialTheme.typography.displayMedium
            else -> MaterialTheme.typography.displayLarge
        }
        WText(
            SimpleDateFormat(if (is24) "HH:mm" else "h:mm", Locale.getDefault()).format(now),
            // Regular, not light: thin strokes vanish into photos. Tabular digits stop the time
            // shifting sideways as it changes.
            style = timeStyle.copy(fontFamily = look.label.fontFamily, fontFeatureSettings = "tnum", letterSpacing = (-1).sp),
            color = look.textColor,
            fontWeight = FontWeight.Normal,
        )
        if (look.clockDate) {
            WText(
                look.text(SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(now)),
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = look.label.fontFamily),
                color = look.textColor,
            )
        }
    }
}

/**
 * The A–Z strip. Letters near your finger swell and lean out in a wave; the letter under it is
 * reported as you slide (with a tick, if enabled), and a tap reports it too.
 */
@Composable
private fun WaveRail(
    letters: List<Char>,
    highlight: Char?,
    look: ListLook,
    onLetter: (Char) -> Unit,
    modifier: Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    var touchY by remember { mutableStateOf<Float?>(null) }
    var railHeight by remember { mutableIntStateOf(1) }
    var current by remember { mutableStateOf<Char?>(null) }
    val report by androidx.compose.runtime.rememberUpdatedState(onLetter)
    val faint by androidx.compose.animation.core.animateFloatAsState(
        if (look.railFaint && touchY == null) 0.5f else 1f, tween(250), label = "rail-faint",
    )

    fun letterAt(y: Float): Char? =
        letters.getOrNull(((y / railHeight) * letters.size).toInt().coerceIn(0, (letters.size - 1).coerceAtLeast(0)))

    Box(
        modifier
            .fillMaxHeight(0.82f)
            .graphicsLayer { alpha = faint }
            .onGloballyPositioned { railHeight = it.size.height.coerceAtLeast(1) }
            .pointerInput(letters, look.haptics) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun at(y: Float) {
                        touchY = y
                        val l = letterAt(y) ?: return
                        if (l != current) {
                            current = l
                            if (look.haptics) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            report(l)
                        }
                    }
                    at(down.position.y)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        at(change.position.y)
                    }
                    touchY = null
                    current = null
                }
            },
    ) {
        RailLetters(letters, touchY, current, highlight, look, start = look.railStart)
    }
}

/** The letters of a strip, swelling and leaning away from the edge around [touchY]. */
@Composable
private fun RailLetters(letters: List<Char>, touchY: Float?, current: Char?, highlight: Char?, look: ListLook, start: Boolean) {
    val density = LocalDensity.current
    val reach = with(density) { 36.dp.toPx() } * (if (start) -1f else 1f)
    var railHeight by remember { mutableIntStateOf(1) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { railHeight = it.size.height.coerceAtLeast(1) }) {
        val step = railHeight.toFloat() / letters.size.coerceAtLeast(1)
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceEvenly, horizontalAlignment = Alignment.CenterHorizontally) {
            letters.forEachIndexed { i, l ->
                val y = touchY
                val wave = if (y == null) 0f else {
                    val d = (y - (i + 0.5f) * step) / (step * 2.6f)
                    kotlin.math.exp(-(d * d))
                }
                val active = l == current || (touchY == null && l == highlight)
                WText(
                    l.toString(),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (active) look.accent else look.textColor,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                    modifier = Modifier.graphicsLayer {
                        val k = 1f + 1.3f * wave
                        scaleX = k
                        scaleY = k
                        translationX = -reach * wave
                    },
                )
            }
        }
    }
}

// =====================================================================================
// Tile home (Windows Phone-style)
// =====================================================================================

private data class Placed(val key: String, val col: Int, val row: Int, val w: Int, val h: Int)

/** Packs tiles in order, each into the first gap that fits, like Windows Phone's start screen. */
private fun pack(keys: List<String>, sizes: Map<String, String>, columns: Int): List<Placed> {
    val grid = ArrayList<BooleanArray>()
    fun free(r: Int, c: Int, w: Int, h: Int): Boolean {
        if (c + w > columns) return false
        for (rr in r until r + h) {
            while (grid.size <= rr) grid += BooleanArray(columns)
            for (cc in c until c + w) if (grid[rr][cc]) return false
        }
        return true
    }
    return keys.map { key ->
        val (w, h) = when (sizes[key]) {
            "S" -> 1 to 1
            "W" -> minOf(4, columns) to 2
            else -> 2 to 2
        }
        var r = 0
        var placed: Placed? = null
        while (placed == null) {
            for (c in 0..(columns - w)) {
                if (free(r, c, w, h)) {
                    for (rr in r until r + h) for (cc in c until c + w) grid[rr][cc] = true
                    placed = Placed(key, c, r, w, h)
                    break
                }
            }
            r++
        }
        placed
    }
}

/**
 * Flat, squared-off tiles in three sizes that scroll vertically. Clock, calendar and photo apps
 * get live tiles. Long-press a tile to resize, move or remove it.
 */
@Composable
fun TileHome(
    profile: HomeProfile,
    favorites: List<String>,
    appsByKey: Map<String, AppEntry>,
    generation: Int,
    modifier: Modifier = Modifier,
) {
    val s = LocalActions.current.app.settings
    val sizesJson by s.tileSizes.state.collectAsStateWithLifecycle()
    val color by s.tileColor.state.collectAsStateWithLifecycle()
    val labels by s.tileLabels.state.collectAsStateWithLifecycle()
    val live by s.tileLive.state.collectAsStateWithLifecycle()
    val sizes = remember(sizesJson) { Favorites.sizes(sizesJson) }
    val keys = favorites.filter { it in appsByKey }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val gap = 6.dp
        // About 90 dp per small tile; keep an even number of columns so medium tiles line up.
        val columns = ((maxWidth / 92.dp).toInt() / 2 * 2).coerceIn(4, 12)
        val cell = (maxWidth - gap * (columns - 1)) / columns
        val placed = remember(keys, sizes, columns) { pack(keys, sizes, columns) }
        val rows = (placed.maxOfOrNull { it.row + it.h } ?: 0)
        Box(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            Box(Modifier.fillMaxWidth().height((cell + gap) * rows + 24.dp)) {
                placed.forEach { p ->
                    val entry = appsByKey[p.key] ?: return@forEach
                    Tile(
                        profile = profile,
                        entry = entry,
                        size = sizes[p.key] ?: "M",
                        favorites = keys,
                        accent = color != "GLASS",
                        label = labels,
                        live = live,
                        generation = generation,
                        modifier = Modifier
                            .offset((cell + gap) * p.col, (cell + gap) * p.row)
                            .size(cell * p.w + gap * (p.w - 1), cell * p.h + gap * (p.h - 1)),
                    )
                }
            }
            if (keys.isEmpty()) {
                WText(
                    "Long-press apps in the drawer and add them to home to pin them as tiles.",
                    style = MaterialTheme.typography.bodyLarge.merge(OnWallpaperText),
                    modifier = Modifier.padding(24.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(
    profile: HomeProfile,
    entry: AppEntry,
    size: String,
    favorites: List<String>,
    accent: Boolean,
    label: Boolean,
    live: Boolean,
    generation: Int,
    modifier: Modifier,
) {
    val s = LocalActions.current.app.settings
    val home = LocalActions.current.app.home
    val launcherApp = LocalActions.current.app
    val open = rememberOpener()
    val view = LocalView.current
    var menu by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val bg = if (accent) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.35f)
    val fg = if (accent) MaterialTheme.colorScheme.onPrimary else Color.White
    val pkg = entry.packageName.lowercase()
    val kind = when {
        !live || size == "S" -> null
        "clock" in pkg -> "CLOCK"
        "calendar" in pkg -> "CALENDAR"
        "photos" in pkg || "gallery" in pkg -> "PHOTOS"
        else -> null
    }
    Box(modifier) {
        // Live tiles flip between the app's icon and their live face now and then.
        var flipped by remember { mutableStateOf(false) }
        if (kind != null) {
            LaunchedEffect(kind) {
                delay(1_500L + (entry.key.hashCode() and 0xFFF))
                while (true) {
                    flipped = !flipped
                    delay(if (flipped) 7_000L else 3_500L)
                }
            }
        }
        val flip by androidx.compose.animation.core.animateFloatAsState(
            if (flipped) 180f else 0f,
            androidx.compose.animation.core.tween(650, easing = androidx.compose.animation.core.FastOutSlowInEasing),
            label = "tile-flip",
        )
        Box(
            Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords[0] = it }
                .pressable(onClick = { open(entry, coords[0]) }, onLongClick = { menu = true }, pressedScale = 0.95f, tilt = true, highlight = Color.White.copy(alpha = 0.10f))
                .graphicsLayer {
                    rotationX = flip
                    cameraDistance = 14f * density
                }
                .background(bg)
                .then(if (!accent) Modifier.border(1.dp, Color.White.copy(alpha = 0.25f)) else Modifier),
        ) {
            val showLive = kind != null && flip > 90f
            Box(Modifier.fillMaxSize().graphicsLayer { if (showLive) rotationX = 180f }) {
                when {
                    showLive && kind == "CLOCK" -> LiveClock(fg, Modifier.align(Alignment.Center))
                    showLive && kind == "CALENDAR" -> LiveDate(fg, Modifier.align(Alignment.Center))
                    showLive && kind == "PHOTOS" -> LivePhotos(Modifier.fillMaxSize())
                    else -> Box(Modifier.align(Alignment.Center)) { AppIcon(entry, if (size == "S") 34.dp else 52.dp, generation) }
                }
            if (label && size != "S") {
                Text(
                    entry.label,
                    color = fg,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
                )
            }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            listOf("S" to "Small", "M" to "Medium", "W" to "Wide").forEach { (k, name) ->
                DropdownMenuItem(
                    text = { Text(if (k == size) "$name ✓" else name) },
                    onClick = { menu = false; Favorites.setSize(s, entry.key, k) },
                )
            }
            HorizontalDivider()
            val i = favorites.indexOf(entry.key)
            if (i > 0) DropdownMenuItem(text = { Text("Move earlier") }, onClick = { menu = false; Favorites.move(s, profile, favorites, entry.key, -1) })
            if (i < favorites.lastIndex) DropdownMenuItem(text = { Text("Move later") }, onClick = { menu = false; Favorites.move(s, profile, favorites, entry.key, 1) })
            DropdownMenuItem(text = { Text("Unpin") }, onClick = { menu = false; Undo.home(launcherApp, "Unpinned ${entry.label}") { home.removeApp(entry.key, profile) } })
            HorizontalDivider()
            DropdownMenuItem(text = { Text("More options") }, onClick = { menu = false; more = true })
        }
        AppMenu(entry, more, onDismiss = { more = false }, source = LaunchSource(view, null))
    }
}

@Composable
private fun LiveClock(color: Color, modifier: Modifier) {
    val context = LocalContext.current
    val now by produceState(Date()) {
        while (true) {
            value = Date()
            delay(1_000L * (60 - (System.currentTimeMillis() / 1000) % 60))
        }
    }
    val is24 = android.text.format.DateFormat.is24HourFormat(context)
    Text(
        SimpleDateFormat(if (is24) "HH:mm" else "h:mm", Locale.getDefault()).format(now),
        color = color,
        fontSize = 34.sp,
        fontWeight = FontWeight.Light,
        modifier = modifier,
    )
}

@Composable
private fun LiveDate(color: Color, modifier: Modifier) {
    val now = remember { Date() }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(SimpleDateFormat("d", Locale.getDefault()).format(now), color = color, fontSize = 44.sp, fontWeight = FontWeight.Light)
        Text(SimpleDateFormat("EEEE", Locale.getDefault()).format(now), color = color, style = MaterialTheme.typography.labelLarge)
    }
}

/** Cycles through the photos in the wallpaper playlist. */
@Composable
private fun LivePhotos(modifier: Modifier) {
    val context = LocalContext.current
    val s = LocalActions.current.app.settings
    val json by s.wallpaperItems.state.collectAsStateWithLifecycle()
    val photos = remember(json) { WallpaperPlaylist.parse(json).filter { it.kind == WallpaperKind.PHOTO }.mapNotNull { it.uri } }
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(photos.size) {
        while (photos.size > 1) {
            delay(6_000)
            index = (index + 1) % photos.size
        }
    }
    val uri = photos.getOrNull(index % photos.size.coerceAtLeast(1))
    val thumb by produceState(uri?.let { MediaThumbs.cached(Uri.parse(it)) }, uri) {
        value = uri?.let { MediaThumbs.load(context, Uri.parse(it), 512) }
    }
    thumb?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier) }
}
