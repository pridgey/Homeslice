package com.pridgey.homeslice.widgets

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.foundation.background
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
 * The search bar widget: pick an engine from the button on the left, type, and press search.
 * "Apps" opens Homeslice's app search instead.
 */
@Composable
fun WebSearchWidget(
    o: Map<String, String>,
    onOptions: ((Map<String, String>) -> Map<String, String>) -> Unit,
    onSearchApps: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val engines = SearchOpt.engines(o)
    val engine = SearchOpt.current(o)
    var menu by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    // The field only takes focus after you tap it, so coming home never pops the keyboard up,
    // and leaving home lets go of it.
    var armed by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    LaunchedEffect(armed) { if (armed) runCatching { requester.requestFocus() } }
    fun letGo() {
        armed = false
        focus.clearFocus(force = true)
    }
    // Back lets go of the search bar.
    BackHandler(enabled = armed) { letGo() }
    // So does closing the keyboard.
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
    val imeWasShown = remember { booleanArrayOf(false) }
    LaunchedEffect(imeBottom, armed) {
        if (imeBottom > 0) {
            imeWasShown[0] = true
        } else if (imeWasShown[0]) {
            imeWasShown[0] = false
            if (armed) letGo()
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                armed = false
                query = ""
                focus.clearFocus(force = true)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val onSurface = MaterialTheme.colorScheme.onSurfaceVariant

    fun submit() {
        if (query.isBlank()) return
        runWebSearch(context, engine, o, query)
        query = ""
        armed = false
        focus.clearFocus(force = true)
    }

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
            .then(if (engine == SearchEngine.APPS) Modifier.clickable(onClick = onSearchApps) else Modifier)
            .padding(start = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Engine button
        Box {
            Row(
                Modifier
                    .clip(CircleShape)
                    .clickable(enabled = engines.size > 1) { menu = true }
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EngineBadge(engine, o)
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
        Spacer(Modifier.width(6.dp))
        if (engine == SearchEngine.APPS) {
            Text("Search apps", style = textStyle, color = onSurface, modifier = Modifier.weight(1f))
            Icon(Icons.Filled.Search, null, tint = onSurface, modifier = Modifier.padding(end = 10.dp).size(22.dp))
        } else {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text(
                        "Search ${SearchOpt.label(engine, o)}",
                        style = textStyle,
                        color = onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = textStyle.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(requester)
                        .focusProperties { canFocus = armed }
                        .onFocusChanged { if (!it.isFocused && armed && query.isEmpty()) armed = false },
                )
                if (!armed) Box(Modifier.matchParentSize().clickable { armed = true })
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "Clear", tint = onSurface) }
                IconButton(onClick = ::submit) { Icon(Icons.AutoMirrored.Filled.ArrowForward, "Search", tint = MaterialTheme.colorScheme.primary) }
            } else {
                Icon(Icons.Filled.Search, null, tint = onSurface, modifier = Modifier.padding(end = 10.dp).size(22.dp))
            }
        }
    }
    }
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
