package com.pridgey.homeslice.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.home.Builtin
import com.pridgey.homeslice.home.HomeItem
import com.pridgey.homeslice.home.ItemType
import com.pridgey.homeslice.widgets.Opt
import com.pridgey.homeslice.widgets.Weather
import com.pridgey.homeslice.widgets.WidgetBackground
import com.pridgey.homeslice.widgets.WidgetStyle
import com.pridgey.homeslice.widgets.defaultUnit
import com.pridgey.homeslice.widgets.rememberPhotoPicker
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The customization panel: a card along the bottom, so the widget above updates live as you
 * change things. Frame settings apply to the whole tile (the stack, for a stack); content
 * settings apply to [childId]'s page when given.
 */
@Composable
fun WidgetCustomizer(itemId: Long, childId: Long?, onClose: () -> Unit) {
    val app = LocalActions.current.app
    val store = app.home
    // Re-read on every layout change so the panel always shows what's saved.
    val layouts by store.layouts.collectAsStateWithLifecycle()
    val globalJson by app.settings.globalWidgetStyle.state.collectAsStateWithLifecycle()
    val item = remember(layouts, itemId) { store.find(itemId) }
    if (item == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val content = remember(layouts, childId) { childId?.let(store::find) } ?: item
    val global = WidgetStyle.fromString(globalJson) ?: WidgetStyle.DEFAULT
    val ownStyle = item.style
    val matchAll = ownStyle == null
    val style = ownStyle ?: global

    fun setStyle(next: WidgetStyle) {
        if (matchAll) app.settings.globalWidgetStyle.set(next.toJson().toString()) else store.updateStyle(item.id, next)
    }

    fun setOption(key: String, value: String?) = store.updateOptions(content.id) { if (value == null) it - key else it + (key to value) }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.navigationBars)
                .imePadding()
                .padding(10.dp)
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .heightIn(max = 460.dp),
        ) {
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 8.dp, top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title(item, content), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose) { Text("Done") }
                }
                Column(
                    Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(start = 22.dp, end = 22.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // ---- Content ----
                    ContentOptions(content, ::setOption) { change -> store.updateOptions(content.id, change) }
                    if (item.type == ItemType.STACK) {
                        Heading("Stack")
                        Label("Rotate pages automatically")
                        val rotate = item.options[Opt.ROTATE] ?: "0"
                        Choices(listOf("0" to "Off", "5" to "5 s", "10" to "10 s", "30" to "30 s", "60" to "1 min"), rotate) { v ->
                            store.updateOptions(item.id) { it + (Opt.ROTATE to v) }
                        }
                        Text(
                            "${item.children.size} pages. Swipe the stack to switch; long-press it to add or remove pages.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    // ---- Frame ----
                    Heading("Look")
                    ToggleRow("Match all widgets", "Changes here restyle every widget that matches", matchAll) { on ->
                        if (on) store.updateStyle(item.id, null) else store.updateStyle(item.id, global)
                    }
                    Label("Background")
                    Choices(WidgetBackground.entries.map { it.name to it.label }, style.background.name) {
                        setStyle(style.copy(background = WidgetBackground.valueOf(it)))
                    }
                    if (style.background != WidgetBackground.NONE) {
                        SliderRow("Background opacity", style.backgroundAlpha, 0f..1f, percent = true) { setStyle(style.copy(backgroundAlpha = it)) }
                    }
                    SliderRow("Corner radius", style.corner.toFloat(), 0f..48f, suffix = " dp") { setStyle(style.copy(corner = it.roundToInt())) }
                    SliderRow("Padding", style.padding.toFloat(), 0f..32f, suffix = " dp") { setStyle(style.copy(padding = it.roundToInt())) }
                    SliderRow("Margin", style.margin.toFloat(), 0f..24f, suffix = " dp") { setStyle(style.copy(margin = it.roundToInt())) }
                    SliderRow("Widget opacity", style.opacity, 0.2f..1f, percent = true) { setStyle(style.copy(opacity = it)) }
                    if (item.type == ItemType.WIDGET || item.type == ItemType.STACK) {
                        SliderRow("Content scale", style.scale, 0.6f..1.4f, percent = true) { setStyle(style.copy(scale = it)) }
                    }
                    ToggleRow("Outline", null, style.outline) { setStyle(style.copy(outline = it)) }
                    ToggleRow("Shadow", null, style.shadow) { setStyle(style.copy(shadow = it)) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { setStyle(WidgetStyle.DEFAULT) }) { Text("Reset look") }
                        if (!matchAll) {
                            OutlinedButton(onClick = { app.settings.globalWidgetStyle.set(style.toJson().toString()) }) { Text("Use for all widgets") }
                        }
                    }
                }
            }
        }
    }
}

private fun title(item: HomeItem, content: HomeItem): String = when {
    content.type == ItemType.BUILTIN -> content.builtin?.label ?: "Widget"
    item.type == ItemType.STACK -> "Widget stack"
    else -> "Widget"
}

/** Settings for what a built-in widget shows. App widgets have their own settings screen. */
@Composable
private fun ContentOptions(
    item: HomeItem,
    setOption: (String, String?) -> Unit,
    update: ((Map<String, String>) -> Map<String, String>) -> Unit,
) {
    val o = item.options
    when (item.builtin) {
        Builtin.CLOCK -> {
            Heading("Clock")
            Choices(listOf("DIGITAL" to "Digital", "STACKED" to "Stacked", "ANALOG" to "Analog", "DATE" to "Date first", "MINIMAL" to "Minimal"), o[Opt.STYLE] ?: "DIGITAL") { setOption(Opt.STYLE, it) }
            TextLook(o, setOption)
            ToggleRow("Show date", null, o[Opt.DATE] != "false") { setOption(Opt.DATE, it.toString()) }
        }
        Builtin.WEATHER -> {
            Heading("Weather")
            PlaceSearch(o[Opt.PLACE]) { place ->
                update {
                    it + mapOf(
                        Opt.PLACE to place.name,
                        Opt.LAT to place.latitude.toString(),
                        Opt.LON to place.longitude.toString(),
                    )
                }
            }
            Label("Units")
            Choices(listOf("F" to "°F", "C" to "°C"), o[Opt.UNIT] ?: defaultUnit()) { setOption(Opt.UNIT, it) }
            Label("Forecast days")
            Choices((0..5).map { "$it" to if (it == 0) "None" else "$it" }, o[Opt.DAYS] ?: "4") { setOption(Opt.DAYS, it) }
            TextLook(o, setOption)
        }
        Builtin.AGENDA -> {
            Heading("Agenda")
            Label("Look ahead")
            Choices(listOf("1" to "Today", "3" to "3 days", "7" to "Week", "14" to "2 weeks"), o[Opt.DAYS] ?: "3") { setOption(Opt.DAYS, it) }
            TextLook(o, setOption)
        }
        Builtin.PHOTO -> {
            Heading("Photo")
            val pick = rememberPhotoPicker(update)
            FilledTonalButton(onClick = pick) { Text(if (o[Opt.URI] == null) "Choose a photo" else "Change photo") }
            Label("Fit")
            Choices(listOf("CROP" to "Fill", "FIT" to "Whole photo"), o[Opt.FIT] ?: "CROP") { setOption(Opt.FIT, it) }
        }
        Builtin.NOTE -> {
            Heading("Note")
            Label("Text size")
            Choices(listOf("S" to "Small", "M" to "Medium", "L" to "Large"), o[Opt.SIZE] ?: "M") { setOption(Opt.SIZE, it) }
            TextLook(o, setOption)
        }
        Builtin.BATTERY -> {
            Heading("Battery")
            Choices(listOf("RING" to "Ring", "BAR" to "Bar", "TEXT" to "Text"), o[Opt.STYLE] ?: "RING") { setOption(Opt.STYLE, it) }
            TextLook(o, setOption)
        }
        Builtin.SEARCH -> {
            Heading("Search")
            SearchOptions(o, setOption)
        }
        null -> Unit
    }
}

/** Text colour, alignment and weight, shared by the text-based widgets. */
@Composable
private fun TextLook(o: Map<String, String>, setOption: (String, String?) -> Unit) {
    Label("Text colour")
    Choices(listOf("WHITE" to "White", "ACCENT" to "Accent", "DARK" to "Dark"), o[Opt.COLOR] ?: "WHITE") { setOption(Opt.COLOR, it) }
    Label("Alignment")
    Choices(listOf("START" to "Left", "CENTER" to "Centre", "END" to "Right"), o[Opt.ALIGN] ?: "CENTER") { setOption(Opt.ALIGN, it) }
    Label("Weight")
    Choices(listOf("LIGHT" to "Light", "REGULAR" to "Regular", "BOLD" to "Bold"), o[Opt.WEIGHT] ?: "REGULAR") { setOption(Opt.WEIGHT, it) }
}

@Composable
private fun PlaceSearch(current: String?, onFound: (Weather.Place) -> Unit) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf(current ?: "") }
    var status by remember { mutableStateOf<String?>(null) }
    fun search() {
        if (text.isBlank()) return
        status = "Looking up…"
        scope.launch {
            val place = Weather.geocode(text)
            if (place == null) {
                status = "Couldn't find “$text”"
            } else {
                status = "Showing ${place.name}"
                text = place.name
                onFound(place)
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("City") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        FilledTonalButton(onClick = ::search) { Text("Set") }
    }
    status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
private fun Heading(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp),
    )
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choices(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            FilterChip(selected = value == selected, onClick = { onSelect(value) }, label = { Text(label) })
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** A slider that shows its value and saves as you drag, so the widget updates live. */
@Composable
private fun SliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    percent: Boolean = false,
    suffix: String = "",
    onChange: (Float) -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                if (percent) "${(value * 100).roundToInt()}%" else "${value.roundToInt()}$suffix",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(value = value.coerceIn(range), onValueChange = onChange, valueRange = range)
    }
}

/** Which engines the search bar offers, which it starts with, and which browser opens results. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchOptions(o: Map<String, String>, setOption: (String, String?) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val enabled = com.pridgey.homeslice.widgets.SearchOpt.engines(o)
    Label("Search with (tap to add or remove)")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        com.pridgey.homeslice.widgets.SearchEngine.entries.forEach { e ->
            val on = e in enabled
            FilterChip(
                selected = on,
                onClick = {
                    val next = if (on) enabled - e else enabled + e
                    if (next.isNotEmpty()) setOption(com.pridgey.homeslice.widgets.SearchOpt.ENGINES, next.joinToString(",") { it.name })
                },
                label = { Text(com.pridgey.homeslice.widgets.SearchOpt.label(e, o)) },
                leadingIcon = { com.pridgey.homeslice.widgets.EngineBadge(e, o) },
            )
        }
    }
    if (enabled.size > 1) {
        Label("Starts on")
        Choices(enabled.map { it.name to com.pridgey.homeslice.widgets.SearchOpt.label(it, o) }, com.pridgey.homeslice.widgets.SearchOpt.current(o).name) {
            setOption(com.pridgey.homeslice.widgets.SearchOpt.ENGINE, it)
        }
        Text(
            "Tap the letter on the search bar to switch engines; it remembers the last one used.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (com.pridgey.homeslice.widgets.SearchEngine.CUSTOM in enabled) {
        OutlinedTextField(
            value = o[com.pridgey.homeslice.widgets.SearchOpt.CUSTOM_NAME].orEmpty(),
            onValueChange = { setOption(com.pridgey.homeslice.widgets.SearchOpt.CUSTOM_NAME, it) },
            label = { Text("Custom engine name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = o[com.pridgey.homeslice.widgets.SearchOpt.CUSTOM_URL].orEmpty(),
            onValueChange = { setOption(com.pridgey.homeslice.widgets.SearchOpt.CUSTOM_URL, it) },
            label = { Text("Search URL, with %s for the search") },
            placeholder = { Text("https://example.com/search?q=%s") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    val so = com.pridgey.homeslice.widgets.SearchOpt
    ToggleRow("Suggestions as you type", "From DuckDuckGo's autocomplete; what you type is sent to DuckDuckGo", o[so.SUGGEST] != "false") {
        setOption(so.SUGGEST, if (it) null else "false")
    }
    Label("Design")
    Choices(
        listOf("AUTO" to "Automatic", "BAR" to "Search bar", "LIST" to "List"),
        o[so.DESIGN] ?: "AUTO",
    ) { setOption(so.DESIGN, if (it == "AUTO") null else it) }
    Text(
        when (o[so.DESIGN]) {
            "LIST" -> "A line of text in List home's type, colours and spacing, with an accent underline."
            "BAR" -> "A rounded search bar, everywhere."
            else -> "The List design in List home, the search bar everywhere else."
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (o[so.DESIGN] != "BAR") {
        ToggleRow("Accent underline", "A fine line in the List accent colour", o[so.UNDERLINE] != "false") {
            setOption(so.UNDERLINE, if (it) null else "false")
        }
    }
    Label("Bar height")
    Choices(listOf("S" to "Slim", "M" to "Medium", "L" to "Large", "FILL" to "Fill its space"), o[so.HEIGHT] ?: "M") { setOption(so.HEIGHT, it) }
    if ((o[so.HEIGHT] ?: "M") != "FILL") {
        Label("Position in its space")
        Choices(listOf("TOP" to "Top", "CENTER" to "Middle", "BOTTOM" to "Bottom"), o[so.VALIGN] ?: "CENTER") { setOption(so.VALIGN, it) }
    }
    Label("Width")
    Choices(listOf("FULL" to "Full", "COMPACT" to "Compact"), o[so.WIDTH] ?: "FULL") { setOption(so.WIDTH, it) }
    Label("Shape")
    Choices(listOf("PILL" to "Pill", "ROUNDED" to "Rounded"), o[so.SHAPE] ?: "PILL") { setOption(so.SHAPE, it) }
    Label("Bar background")
    Choices(listOf("SOLID" to "Solid", "SUBTLE" to "Subtle", "NONE" to "None"), o[so.BACKGROUND] ?: "SOLID") { setOption(so.BACKGROUND, it) }
    if (enabled.any { it != com.pridgey.homeslice.widgets.SearchEngine.APPS }) {
        val browsers = remember { com.pridgey.homeslice.widgets.SearchOpt.browsers(context) }
        Label("Open results in")
        Choices(listOf("" to "Default browser") + browsers, o[com.pridgey.homeslice.widgets.SearchOpt.BROWSER].orEmpty()) {
            setOption(com.pridgey.homeslice.widgets.SearchOpt.BROWSER, it.ifEmpty { null })
        }
    }
}
