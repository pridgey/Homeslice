package com.pridgey.homeslice.widgets

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Surface
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import android.view.WindowManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.ui.pressable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pridgey.homeslice.log.EventLog
import java.net.URLEncoder

/** Where a search can go. [url] has %s where the search goes; APPS searches this phone. */
enum class SearchEngine(val label: String, val url: String?, val color: Long) {
    APPS("Apps", null, 0),
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q=%s", 0xFFDE5833),
    BRAVE("Brave", "https://search.brave.com/search?q=%s", 0xFFFB542B),
    GOOGLE("Google", "https://www.google.com/search?q=%s", 0xFF4285F4),
    STARTPAGE("Startpage", "https://www.startpage.com/do/search?query=%s", 0xFF6573FF),
    KAGI("Kagi", "https://kagi.com/search?q=%s", 0xFFFFB319),
    ECOSIA("Ecosia", "https://www.ecosia.org/search?q=%s", 0xFF36ACB8),
    BING("Bing", "https://www.bing.com/search?q=%s", 0xFF008373),
    PERPLEXITY("Perplexity", "https://www.perplexity.ai/search?q=%s", 0xFF20808D),
    WIKIPEDIA("Wikipedia", "https://en.wikipedia.org/wiki/Special:Search?search=%s", 0xFF636466),
    YOUTUBE("YouTube", "https://www.youtube.com/results?search_query=%s", 0xFFE62117),
    CUSTOM("Custom", null, 0),
}

object SearchOpt {
    const val ENGINES = "engines"         // comma-separated SearchEngine names, in menu order
    const val ENGINE = "engine"           // the one in use
    const val BROWSER = "browser"         // package to open results in; "" = default browser
    const val CUSTOM_NAME = "custom_name"
    const val CUSTOM_URL = "custom_url"   // with %s
    const val DEFAULT_ENGINES = "DUCKDUCKGO,BRAVE,APPS"
    const val HEIGHT = "bar_height"       // S | M | L | FILL
    const val VALIGN = "valign"           // TOP | CENTER | BOTTOM
    const val WIDTH = "bar_width"         // FULL | COMPACT
    const val SHAPE = "bar_shape"         // PILL | ROUNDED
    const val BACKGROUND = "bar_bg"       // SOLID | SUBTLE | NONE
    const val SUGGEST = "suggest"         // "false" turns off suggestions
    const val DESIGN = "design"           // AUTO (List look inside List home) | BAR | LIST
    const val UNDERLINE = "underline"     // "false" hides the List look's accent line

    /** Whether to draw the List look: asked for, or automatic and sitting in List home. */
    fun listDesign(o: Map<String, String>, inList: Boolean): Boolean = when (o[DESIGN]) {
        "LIST" -> true
        "BAR" -> false
        else -> inList
    }

    fun engines(o: Map<String, String>): List<SearchEngine> =
        (o[ENGINES] ?: DEFAULT_ENGINES).split(',').mapNotNull { runCatching { SearchEngine.valueOf(it.trim()) }.getOrNull() }
            .ifEmpty { listOf(SearchEngine.DUCKDUCKGO) }

    fun current(o: Map<String, String>): SearchEngine {
        val list = engines(o)
        return o[ENGINE]?.let { runCatching { SearchEngine.valueOf(it) }.getOrNull() }?.takeIf { it in list } ?: list.first()
    }

    fun label(e: SearchEngine, o: Map<String, String>) =
        if (e == SearchEngine.CUSTOM) o[CUSTOM_NAME]?.ifBlank { null } ?: "Custom" else e.label

    /** Browsers installed on the phone, as (package, name). */
    fun browsers(context: Context): List<Pair<String, String>> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
        return pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != context.packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
    }
}

/** Opens a web search for [query] with [engine], in the chosen browser if it's installed. */
fun runWebSearch(context: Context, engine: SearchEngine, o: Map<String, String>, query: String) {
    val template = if (engine == SearchEngine.CUSTOM) o[SearchOpt.CUSTOM_URL] else engine.url
    if (template.isNullOrBlank()) return
    val encoded = URLEncoder.encode(query.trim(), "UTF-8")
    val url = if ("%s" in template) template.replace("%s", encoded) else template + encoded
    val base = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val browser = o[SearchOpt.BROWSER].orEmpty()
    val opened = browser.isNotEmpty() && runCatching { context.startActivity(Intent(base).setPackage(browser)) }.isSuccess ||
        runCatching { context.startActivity(base) }.isSuccess
    EventLog.log(EventLog.Tag.LAUNCH, "web search with ${engine.name}${if (browser.isNotEmpty()) " in $browser" else ""}: ${if (opened) "opened" else "failed"}")
}

/**
 * The search bar widget. Tapping it opens the search panel above the keyboard (so you can see
 * what you type); the letter on the left switches engine. "Apps" opens Homeslice's app search.
 */
@Composable
fun WebSearchWidget(
    o: Map<String, String>,
    onOptions: ((Map<String, String>) -> Map<String, String>) -> Unit,
    onSearchApps: () -> Unit,
    modifier: Modifier,
) {
    val listLook = com.pridgey.homeslice.ui.LocalListLook.current
    if (SearchOpt.listDesign(o, inList = listLook != null)) {
        val savedScale by com.pridgey.homeslice.ui.LocalActions.current.app.settings.listScale.state.collectAsStateWithLifecycle()
        ListSearchBar(o, onOptions, onSearchApps, listLook ?: com.pridgey.homeslice.ui.rememberListLook(savedScale), modifier)
        return
    }
    val engines = SearchOpt.engines(o)
    val engine = SearchOpt.current(o)
    var menu by remember { mutableStateOf(false) }
    val onSurface = MaterialTheme.colorScheme.onSurfaceVariant

    // The bar keeps a sensible height and sits inside its grid space, so it doesn't turn into a
    // slab when rows are tall (like the unfolded screen).
    val heightMode = o[SearchOpt.HEIGHT] ?: "M"
    val barHeight = when (heightMode) {
        "S" -> 44.dp
        "L" -> 64.dp
        else -> 52.dp
    }
    val textStyle = if (heightMode == "S") MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge
    val shape = if (o[SearchOpt.SHAPE] == "ROUNDED") RoundedCornerShape(16.dp) else CircleShape
    val bg = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
        alpha = when (o[SearchOpt.BACKGROUND]) {
            "SUBTLE" -> 0.5f
            "NONE" -> 0f
            else -> 0.92f
        },
    )
    val align = when (o[SearchOpt.VALIGN]) {
        "TOP" -> Alignment.TopCenter
        "BOTTOM" -> Alignment.BottomCenter
        else -> Alignment.Center
    }
    Box(modifier.fillMaxSize(), contentAlignment = align) {
        Row(
            Modifier
                .then(if (o[SearchOpt.WIDTH] == "COMPACT") Modifier.widthIn(max = 560.dp).fillMaxWidth() else Modifier.fillMaxWidth())
                .then(if (heightMode == "FILL") Modifier.fillMaxHeight() else Modifier.heightIn(max = barHeight).fillMaxHeight())
                .clip(shape)
                .background(bg)
                .clickable {
                    if (engine == SearchEngine.APPS) {
                        onSearchApps()
                    } else {
                        SearchPanelRequest.current = SearchPanelArgs(
                            o = o,
                            start = engine,
                            onEngine = { e -> onOptions { it + (SearchOpt.ENGINE to e.name) } },
                            onSearchApps = onSearchApps,
                        )
                    }
                }
                .padding(start = 6.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                Row(
                    Modifier.clip(CircleShape).clickable(enabled = engines.size > 1) { menu = true }.padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { EngineBadge(engine, o) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    engines.forEach { e ->
                        DropdownMenuItem(
                            text = { Text(SearchOpt.label(e, o), fontWeight = if (e == engine) FontWeight.Bold else FontWeight.Normal) },
                            leadingIcon = { EngineBadge(e, o) },
                            onClick = {
                                menu = false
                                onOptions { it + (SearchOpt.ENGINE to e.name) }
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            Text(
                if (engine == SearchEngine.APPS) "Search apps" else "Search ${SearchOpt.label(engine, o)}",
                style = textStyle,
                color = onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.Filled.Search, null, tint = onSurface, modifier = Modifier.padding(end = 10.dp).size(22.dp))
        }
    }
}

/** Opens the search panel (or the app drawer's search) for this widget. */
private fun startSearch(o: Map<String, String>, onOptions: ((Map<String, String>) -> Map<String, String>) -> Unit, onSearchApps: () -> Unit) {
    val engine = SearchOpt.current(o)
    if (engine == SearchEngine.APPS) {
        onSearchApps()
    } else {
        SearchPanelRequest.current = SearchPanelArgs(
            o = o,
            start = engine,
            onEngine = { e -> onOptions { it + (SearchOpt.ENGINE to e.name) } },
            onSearchApps = onSearchApps,
        )
    }
}

/**
 * The search widget in List home's language: no pill, just a line of list text with the search
 * icon where app icons go, a hairline in the accent colour underneath, and the same type, colour,
 * alignment and spacing as the apps around it. The icon switches engines.
 */
@Composable
private fun ListSearchBar(
    o: Map<String, String>,
    onOptions: ((Map<String, String>) -> Map<String, String>) -> Unit,
    onSearchApps: () -> Unit,
    look: com.pridgey.homeslice.ui.ListLook,
    modifier: Modifier,
) {
    val engines = SearchOpt.engines(o)
    val engine = SearchOpt.current(o)
    var menu by remember { mutableStateOf(false) }
    val tone by com.pridgey.homeslice.ui.WallpaperTone.tone.collectAsStateWithLifecycle()
    val ink = if (look.textColor == androidx.compose.ui.graphics.Color.Unspecified) tone.text else look.textColor
    val underline = o[SearchOpt.UNDERLINE] != "false"
    val iconBox = look.iconSize.value.coerceAtLeast(24f).dp
    val label = look.text(if (engine == SearchEngine.APPS) "Search apps" else "Search ${SearchOpt.label(engine, o)}")
    val iconSlot = @Composable {
        Box {
            Box(
                Modifier
                    .size(iconBox)
                    .clip(CircleShape)
                    .clickable(enabled = engines.size > 1) { menu = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Search,
                    contentDescription = if (engines.size > 1) "Change search engine" else null,
                    tint = look.accent,
                    modifier = Modifier.size(iconBox * 0.72f),
                )
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                engines.forEach { e ->
                    DropdownMenuItem(
                        text = { Text(SearchOpt.label(e, o), fontWeight = if (e == engine) FontWeight.Bold else FontWeight.Normal) },
                        leadingIcon = { EngineBadge(e, o) },
                        onClick = {
                            menu = false
                            onOptions { it + (SearchOpt.ENGINE to e.name) }
                        },
                    )
                }
            }
        }
    }
    // The underline is as long as the bar's content, not the screen.
    Box(
        modifier.fillMaxWidth(),
        contentAlignment = when (look.align) { "CENTER" -> Alignment.Center; "END" -> Alignment.CenterEnd; else -> Alignment.CenterStart },
    ) {
    Column(Modifier.width(androidx.compose.foundation.layout.IntrinsicSize.Max), horizontalAlignment = look.columnAlignment) {
        Row(
            Modifier
                .fillMaxWidth()
                .pressable(onClick = { startSearch(o, onOptions, onSearchApps) }, shape = MaterialTheme.shapes.large)
                .padding(vertical = look.rowGap / 2, horizontal = 8.dp),
            horizontalArrangement = look.rowArrangement,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!look.iconEnd) {
                iconSlot()
                Spacer(Modifier.width(16.dp * look.scale))
            }
            com.pridgey.homeslice.ui.WText(
                label,
                style = look.label,
                color = ink.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (look.iconEnd) {
                Spacer(Modifier.width(16.dp * look.scale))
                iconSlot()
            }
        }
        if (underline) {
            val a = look.accent
            Box(
                Modifier
                    .padding(horizontal = 8.dp)
                    .fillMaxWidth()
                    .height(1.5.dp)
                    .clip(CircleShape)
                    .background(
                        androidx.compose.ui.graphics.Brush.horizontalGradient(
                            when (look.align) {
                                "END" -> listOf(a.copy(alpha = 0f), a.copy(alpha = 0.7f))
                                "CENTER" -> listOf(a.copy(alpha = 0f), a.copy(alpha = 0.7f), a.copy(alpha = 0f))
                                else -> listOf(a.copy(alpha = 0.7f), a.copy(alpha = 0f))
                            },
                        ),
                    ),
            )
        }
    }
    }
}

/** What the search panel needs; set by a search bar, shown by [SearchPanelHost] in the launcher. */
class SearchPanelArgs(
    val o: Map<String, String>,
    val start: SearchEngine,
    val onEngine: (SearchEngine) -> Unit,
    val onSearchApps: () -> Unit,
)

object SearchPanelRequest {
    var current by mutableStateOf<SearchPanelArgs?>(null)
}

/**
 * Shows the search panel when a search bar asks for it. Lives at the top of the launcher's own
 * window, which moves content above the keyboard properly (a separate dialog window didn't).
 */
@Composable
fun SearchPanelHost() {
    val args = SearchPanelRequest.current ?: return
    val close = { SearchPanelRequest.current = null }
    BackHandler(onBack = close)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) SearchPanelRequest.current = null }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    SearchPanel(
        o = args.o,
        start = args.start,
        onEngine = args.onEngine,
        onSearchApps = {
            close()
            args.onSearchApps()
        },
        onClose = close,
    )
}

/**
 * Full-width search panel that sits right above the keyboard: engine chips, a big text field,
 * and (optionally) suggestions from DuckDuckGo as you type. Back or tapping outside closes it.
 */
@Composable
private fun SearchPanel(
    o: Map<String, String>,
    start: SearchEngine,
    onEngine: (SearchEngine) -> Unit,
    onSearchApps: () -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val engines = SearchOpt.engines(o).filter { it != SearchEngine.APPS }.ifEmpty { listOf(SearchEngine.DUCKDUCKGO) }
    var engine by remember { mutableStateOf(if (start == SearchEngine.APPS) engines.first() else start) }
    var query by remember { mutableStateOf("") }
    val requester = remember { FocusRequester() }
    val suggestOn = o[SearchOpt.SUGGEST] != "false"
    val suggestions by produceState(emptyList<String>(), query, suggestOn) {
        value = if (!suggestOn || query.isBlank()) emptyList() else {
            delay(150) // wait for a pause in typing
            fetchSuggestions(query)
        }
    }

    fun go(text: String = query) {
        if (text.isBlank()) return
        runWebSearch(context, engine, o, text)
        onClose()
    }

    // With an app window covering part of the screen, the panel sits in the part that's free
    // (where the home has moved to), not under the app.
    val free = com.pridgey.homeslice.ui.LocalFreeArea.current
    val view = androidx.compose.ui.platform.LocalView.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val inset = remember(free, view.width) {
        if (free == null || view.width == 0) null else {
            val origin = IntArray(2).also(view::getLocationOnScreen)
            val left = (free.left - origin[0]).coerceIn(0, view.width)
            val right = (origin[0] + view.width - free.right).coerceIn(0, view.width)
            with(density) { left.toDp() to right.toDp() }
        }
    }
    run {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.35f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)
                .padding(start = inset?.first ?: 0.dp, end = inset?.second ?: 0.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 720.dp)
                    .imePadding()
                    .navigationBarsPadding()
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            ) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Suggestions, nearest the field at the bottom. They only get the space that's
                    // left after the field and engine chips, and scroll inside it, so the field
                    // always stays visible above the keyboard.
                    if (suggestions.isNotEmpty()) Column(
                        Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState(), reverseScrolling = true),
                    ) {
                    suggestions.take(8).reversed().forEach { s ->
                        Row(
                            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { go(s) }.padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(12.dp))
                            Text(s, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowForward, "Use this",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp).clickable { query = s },
                            )
                        }
                    }
                    }
                    // Engines
                    if (engines.size > 1 || SearchEngine.APPS in SearchOpt.engines(o)) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            engines.forEach { e ->
                                FilterChip(
                                    selected = e == engine,
                                    onClick = {
                                        engine = e
                                        onEngine(e)
                                    },
                                    label = { Text(SearchOpt.label(e, o)) },
                                    leadingIcon = { EngineBadge(e, o) },
                                )
                            }
                            if (SearchEngine.APPS in SearchOpt.engines(o)) {
                                FilterChip(selected = false, onClick = onSearchApps, label = { Text("Apps") }, leadingIcon = { EngineBadge(SearchEngine.APPS, o) })
                            }
                        }
                    }
                    // The field
                    Row(
                        Modifier.fillMaxWidth().clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.weight(1f).padding(vertical = 14.dp), contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text("Search ${SearchOpt.label(engine, o)}", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { go() }),
                                modifier = Modifier.fillMaxWidth().focusRequester(requester),
                            )
                        }
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "Clear") }
                        IconButton(onClick = { go() }, enabled = query.isNotBlank()) {
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, "Search", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
        LaunchedEffect(Unit) {
            delay(80)
            runCatching { requester.requestFocus() }
        }
    }
}

/** Search suggestions from DuckDuckGo's public autocomplete. */
private suspend fun fetchSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
    runCatching {
        val url = java.net.URL("https://duckduckgo.com/ac/?type=list&q=" + URLEncoder.encode(query, "UTF-8"))
        val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 3000
            readTimeout = 3000
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        val arr = org.json.JSONArray(body).getJSONArray(1)
        (0 until arr.length()).map { arr.getString(it) }.filter { !it.equals(query.trim(), ignoreCase = true) }
    }.getOrDefault(emptyList())
}

/** A small round badge with the engine's first letter. */
@Composable
fun EngineBadge(e: SearchEngine, o: Map<String, String>) {
    val color = when (e) {
        SearchEngine.APPS -> MaterialTheme.colorScheme.primary
        SearchEngine.CUSTOM -> MaterialTheme.colorScheme.tertiary
        else -> Color(e.color)
    }
    Box(Modifier.size(26.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
        if (e == SearchEngine.APPS) {
            Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
        } else {
            Text(SearchOpt.label(e, o).take(1).uppercase(), color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    }
}
