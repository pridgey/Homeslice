package com.pridgey.homeslice.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.apps.AppEntry
import com.pridgey.homeslice.home.HomeProfile
import com.pridgey.homeslice.icons.IconPackInfo
import com.pridgey.homeslice.icons.IconShape
import com.pridgey.homeslice.settings.LauncherSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    apps: List<AppEntry>,
    generation: Int,
    onEditHome: () -> Unit,
    onOpenDebug: () -> Unit,
    onClose: () -> Unit,
) {
    val app = LocalActions.current.app
    val s = app.settings
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(12.dp),
        shape = MaterialTheme.shapes.extraLarge,
        tonalElevation = 6.dp,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Homeslice settings", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = onClose) { Text("Close") }
            }

            Section("Icons")
            IconPackPicker(s)
            Label("Shape")
            ShapePicker(s)
            SwitchRow("Themed icons", "Monochrome icons tinted to your wallpaper, for apps that provide one", s.themedIcons)
            SwitchRow("Match legacy icons", "Put older, non-adaptive icons on a shaped background", s.wrapLegacyIcons)
            IconSizeRow(s)
            SwitchRow("Labels on home", null, s.homeLabels)
            SwitchRow("Labels in app drawer", null, s.drawerLabels)

            Section("Folded and unfolded homes")
            ChoiceRow(
                s.homeMode,
                listOf(
                    "SEPARATE" to ("Separate homes" to "One layout for the cover screen, another for the inner screen"),
                    "MIRRORED" to ("Same home everywhere" to "The folded home is used on both screens; your unfolded layout is kept for later"),
                ),
            )
            val mode by s.homeMode.state.collectAsStateWithLifecycle()
            if (mode == "SEPARATE") {
                SwitchRow("Add new items to both homes", "Apps and widgets you add appear on both; removing only affects the home you're on", s.syncAdds)
                Label("When the launcher has half the inner screen")
                ChoiceRow(
                    s.sideLayout,
                    listOf(
                        "FOLDED" to ("Show the folded home" to "Fits a phone-shaped half best"),
                        "MINI" to ("Show a mini unfolded home" to "Your unfolded layout, scaled down to fit"),
                    ),
                )
                CopyLayoutButtons()
            }
            UnfoldAnimationSettings(s)

            Section("Wallpaper")
            WallpaperSettings(s)

            Section("Home style")
            val styles = listOf(
                "GRID" to ("Grid" to "Apps and widgets on a grid"),
                "LIST" to ("List" to "Favourite apps in big text, with a letter rail for everything else"),
                "TILES" to ("Tiles" to "Flat squared tiles in three sizes, with live clock, calendar and photos"),
            )
            Label("Unfolded home")
            ChoiceRow(s.homeStyleWide, styles)
            Label("Folded home")
            ChoiceRow(s.homeStyleNarrow, styles)
            Text(
                "List and Tiles show the apps you've added to that home. Edit mode always shows the grid.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val wideStyle by s.homeStyleWide.state.collectAsStateWithLifecycle()
            val narrowStyle by s.homeStyleNarrow.state.collectAsStateWithLifecycle()
            if (wideStyle == "LIST" || narrowStyle == "LIST") {
                Label("List")
                SwitchRow("Show app icons", null, s.listIcons)
                SwitchRow("Show the clock", null, s.listClock)
                ChoiceRow(s.listTextSize, listOf("M" to ("Medium text" to null), "L" to ("Large text" to null), "XL" to ("Extra large text" to null)))
            }
            if (wideStyle == "TILES" || narrowStyle == "TILES") {
                Label("Tiles")
                ChoiceRow(s.tileColor, listOf("ACCENT" to ("Accent colour" to "Solid tiles in your Material You colour"), "GLASS" to ("Glass" to "See-through tiles over your wallpaper")))
                SwitchRow("Show names", null, s.tileLabels)
                SwitchRow("Live tiles", "Clock, calendar and photo apps show the time, date and your wallpaper photos", s.tileLive)
            }

            Section("Home screen")
            SwitchRow("Search bar", null, s.searchBar)
            SwitchRow("Lock layout", "Stops long-press dragging; edit mode still works", s.lockLayout)
            SwitchRow("Fine placement", "Snap to half cells when moving and resizing", s.subgrid)
            SwitchRow("Allow overlapping", "Let widgets sit on top of each other; use Bring to front / Send to back", s.allowOverlap)
            Label("Unfolded grid")
            Stepper("Columns", s.wideColumns, 4..12)
            Stepper("Rows", s.wideRows, 3..8)
            Label("Folded grid")
            Stepper("Columns", s.narrowColumns, 3..6)
            Stepper("Rows", s.narrowRows, 4..9)
            OutlinedButton(onClick = onEditHome) { Text("Edit home screen") }

            Section("Widgets")
            Text(
                "Long-press any widget and choose Customize. With “Match all widgets” on, changes there restyle every widget at once.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = { s.globalWidgetStyle.set("") }) { Text("Reset shared widget look") }

            Section("App drawer")
            SwitchRow("Find hidden apps in search", "Hidden apps stay out of the list but still show up when you search", s.hiddenInSearch)
            HiddenApps(s, apps, generation)

            Section("Gesture navigation")
            GestureSettings(s)

            Section("Advanced")
            OutlinedButton(onClick = onOpenDebug) { Text("Debug and logs") }
            Spacer(Modifier.height(16.dp))
        }
    }
}

/** Radio options for a text setting: value to (title, subtitle). */
@Composable
private fun ChoiceRow(pref: LauncherSettings.Pref<String>, options: List<Pair<String, Pair<String, String?>>>) {
    val value by pref.state.collectAsStateWithLifecycle()
    options.forEach { (key, text) ->
        Row(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { pref.set(key) }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(selected = value == key, onClick = { pref.set(key) })
            Column(Modifier.weight(1f)) {
                Text(text.first, style = MaterialTheme.typography.bodyLarge)
                text.second?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

/** Copy one home's layout over the other, with a second tap to confirm. */
@Composable
private fun CopyLayoutButtons() {
    val store = LocalActions.current.app.home
    var confirm by remember { mutableStateOf<HomeProfile?>(null) }
    Label("Copy a layout")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HomeProfile.entries.forEach { from ->
            val to = HomeProfile.entries.first { it != from }
            val asking = confirm == from
            OutlinedButton(onClick = {
                if (asking) {
                    store.copyLayout(from, to)
                    confirm = null
                } else {
                    confirm = from
                }
            }) { Text(if (asking) "Replace ${to.label.lowercase()} home?" else "${from.label} → ${to.label.lowercase()}") }
        }
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(8.dp))
    HorizontalDivider()
    Spacer(Modifier.height(8.dp))
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
}

@Composable
private fun SwitchRow(title: String, subtitle: String?, pref: LauncherSettings.Pref<Boolean>) {
    val checked by pref.state.collectAsStateWithLifecycle()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable { pref.set(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = { pref.set(it) })
    }
}

@Composable
private fun Stepper(title: String, pref: LauncherSettings.Pref<Int>, range: IntRange) {
    val value by pref.state.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = { pref.set((value - 1).coerceIn(range)) }, enabled = value > range.first) { Text("−") }
        Text("$value", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(48.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        OutlinedButton(onClick = { pref.set((value + 1).coerceIn(range)) }, enabled = value < range.last) { Text("+") }
    }
}

@Composable
private fun IconSizeRow(s: LauncherSettings) {
    val scale by s.iconScale.state.collectAsStateWithLifecycle()
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Icon size", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text("${(scale * 100).roundToInt()}%", style = MaterialTheme.typography.bodyMedium)
        }
        Slider(
            value = scale,
            onValueChange = { s.iconScale.set((it * 20).roundToInt() / 20f) },
            valueRange = 0.8f..1.25f,
            steps = 8,
        )
    }
}

@Composable
private fun IconPackPicker(s: LauncherSettings) {
    val app = LocalActions.current.app
    val selected by s.iconPack.state.collectAsStateWithLifecycle()
    val packs by produceState(emptyList<IconPackInfo>()) {
        value = withContext(Dispatchers.IO) { app.apps.iconPacks.installed() }
    }
    Label("Icon pack")
    Column {
        PackRow("None (shaped adaptive icons)", selected.isEmpty()) { s.iconPack.set("") }
        packs.forEach { pack -> PackRow(pack.label, selected == pack.packageName) { s.iconPack.set(pack.packageName) } }
        if (packs.isEmpty()) {
            Text(
                "No icon packs installed. Any pack that works with Nova or Lawnchair works here.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PackRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ShapePicker(s: LauncherSettings) {
    val selected by s.iconShape.state.collectAsStateWithLifecycle()
    val fill = MaterialTheme.colorScheme.primary
    val ring = MaterialTheme.colorScheme.primary
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        IconShape.entries.forEach { shape ->
            val isSelected = shape.name == selected
            Column(
                Modifier
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { s.iconShape.set(shape.name) }
                    .then(if (isSelected) Modifier.border(2.dp, ring, MaterialTheme.shapes.medium) else Modifier)
                    .padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
                Canvas(Modifier.size(44.dp)) {
                    paint.color = fill.copy(alpha = if (isSelected) 1f else 0.55f).toArgb()
                    val path = shape.path(size.minDimension) ?: IconShape.SQUIRCLE.path(size.minDimension)!!
                    drawContext.canvas.nativeCanvas.drawPath(path, paint)
                }
                Spacer(Modifier.height(6.dp))
                Text(shape.label, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun HiddenApps(s: LauncherSettings, apps: List<AppEntry>, generation: Int) {
    val hidden by s.hiddenApps.state.collectAsStateWithLifecycle()
    val hiddenApps = remember(hidden, apps) { apps.filter { it.key in hidden } }
    Label("Hidden apps")
    if (hiddenApps.isEmpty()) {
        Text(
            "None. Long-press an app and choose Hide from app drawer.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    hiddenApps.forEach { entry ->
        Row(
            Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp)
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(entry, 32.dp, generation)
            Spacer(Modifier.width(12.dp))
            Text(entry.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Button(onClick = { s.unhide(entry.key) }) { Text("Unhide") }
        }
    }
}
