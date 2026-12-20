package com.pridgey.homeslice.ui

import android.graphics.Paint
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.ui.graphics.vector.ImageVector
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

/** The pages of settings. */
enum class SettingsPage(val title: String, val icon: ImageVector) {
    HOME("Home screen", Icons.Filled.Home),
    LIST("List home", Icons.Filled.Menu),
    FOLD("Folded & unfolded", Icons.Filled.Phone),
    WALLPAPER("Wallpaper", Icons.Filled.Star),
    WIDGETS("Widgets", Icons.Filled.AccountBox),
    ICONS("Icons", Icons.Filled.Face),
    DRAWER("App drawer", Icons.AutoMirrored.Filled.List),
    GESTURES("Gestures & navigation", Icons.Filled.ThumbUp),
    ADVANCED("Advanced", Icons.Filled.Build),
}

/**
 * Settings: a main page of categories, each with a summary of what's set, opening a page of
 * grouped options. Back goes from a page to the main page, then closes.
 */
@Composable
fun SettingsScreen(
    apps: List<AppEntry>,
    generation: Int,
    onEditHome: () -> Unit,
    onOpenDebug: () -> Unit,
    onClose: () -> Unit,
    startPage: SettingsPage? = null,
) {
    val app = LocalActions.current.app
    val s = app.settings
    var page by remember { mutableStateOf(startPage) }
    // A page opened from another page (List home from Home screen) goes back to it.
    var parent by remember { mutableStateOf<SettingsPage?>(null) }
    fun back(): Boolean {
        val p = parent
        return when {
            p != null && page != p -> { page = p; parent = null; true }
            page != null && startPage == null -> { page = null; true }
            else -> false
        }
    }
    BackHandler(enabled = (parent != null && page != parent) || (page != null && startPage == null)) { back() }
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                val forward = targetState != null
                (slideInHorizontally(tween(260)) { w -> if (forward) w / 4 else -w / 4 } + fadeIn(tween(220))) togetherWith
                    (slideOutHorizontally(tween(260)) { w -> if (forward) -w / 4 else w / 4 } + fadeOut(tween(160)))
            },
            label = "settings-page",
        ) { current ->
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                // Top bar
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { if (!back()) onClose() }) {
                        Icon(if (current == null || (current == startPage && parent == null)) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Text(
                        current?.title ?: "Settings",
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(start = 4.dp).weight(1f),
                    )
                }
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 24.dp)
                        .widthIn(max = 760.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (current) {
                        null -> SettingsHome(s) { page = it }
                        SettingsPage.HOME -> HomePage(s, onEditHome) { parent = SettingsPage.HOME; page = SettingsPage.LIST }
                        SettingsPage.LIST -> ListHomeSettings(s)
                        SettingsPage.FOLD -> FoldPage(s)
                        SettingsPage.WALLPAPER -> Group(null) { WallpaperSettings(s) }
                        SettingsPage.WIDGETS -> WidgetsPage(s)
                        SettingsPage.ICONS -> IconsPage(s)
                        SettingsPage.DRAWER -> {
                            Group("Drawer") {
                                SwitchRow("Frequently used", "A row of the apps you open most, at the top", s.drawerFrequent)
                                SwitchRow("Web search in results", "Search the web or Play Store when you type in the drawer", s.drawerWebSearch)
                                val engines = com.pridgey.homeslice.widgets.SearchEngine.entries.filter { it.url != null }
                                val web by s.drawerWebSearch.state.collectAsStateWithLifecycle()
                                if (web) {
                                    Label("Search the web with")
                                    ChoiceRow(s.drawerWebEngine, engines.map { it.name to (it.label to null) })
                                }
                            }
                            Group("Hidden apps") {
                                SwitchRow("Find hidden apps in search", "Hidden apps stay out of the list but still show up when you search", s.hiddenInSearch)
                                HiddenApps(s, apps, generation)
                            }
                        }
                        SettingsPage.GESTURES -> {
                            Group(null) { GestureSettings(s) }
                            Group("Home screen gestures") { HomeGestureSettings(s) }
                        }
                        SettingsPage.ADVANCED -> AdvancedPage(onOpenDebug)
                    }
                }
            }
        }
    }
}

/** The main page: a card per category with a short summary of the current setup. */
@Composable
private fun SettingsHome(s: LauncherSettings, open: (SettingsPage) -> Unit) {
    val wide by s.homeStyleWide.state.collectAsStateWithLifecycle()
    val narrow by s.homeStyleNarrow.state.collectAsStateWithLifecycle()
    val mode by s.homeMode.state.collectAsStateWithLifecycle()
    val wpMode by s.wallpaperMode.state.collectAsStateWithLifecycle()
    val wpItems by s.wallpaperItems.state.collectAsStateWithLifecycle()
    val pack by s.iconPack.state.collectAsStateWithLifecycle()
    val shape by s.iconShape.state.collectAsStateWithLifecycle()
    val gestures by s.gestureNav.state.collectAsStateWithLifecycle()
    val hidden by s.hiddenApps.state.collectAsStateWithLifecycle()
    val lScale by s.listScale.state.collectAsStateWithLifecycle()
    val lAccent by s.listAccent.state.collectAsStateWithLifecycle()
    val listSummary = "${(lScale * 100).roundToInt()}% · accent " + when (lAccent) { "SYSTEM" -> "Material You"; "CUSTOM" -> "custom"; else -> "from wallpaper" }
    fun styleName(v: String) = when (v) { "LIST" -> "List"; "TILES" -> "Tiles"; else -> "Grid" }
    val summaries = mapOf(
        SettingsPage.HOME to "Unfolded: ${styleName(wide)} · Folded: ${styleName(narrow)}",
        SettingsPage.LIST to listSummary,
        SettingsPage.FOLD to if (mode == "MIRRORED") "Same home on both screens" else "Separate homes for each screen",
        SettingsPage.WALLPAPER to if (wpMode == "OFF") "Using the phone's wallpaper" else {
            val n = com.pridgey.homeslice.wallpaper.WallpaperPlaylist.parse(wpItems).size
            if (n == 0) "Animated scene" else "$n in the playlist"
        },
        SettingsPage.WIDGETS to "Shared look, customizing, stacks",
        SettingsPage.ICONS to (if (pack.isEmpty()) "System icons" else "Icon pack") + " · " + shape.lowercase().replaceFirstChar { it.uppercase() },
        SettingsPage.DRAWER to if (hidden.isEmpty()) "No hidden apps" else "${hidden.size} hidden",
        SettingsPage.GESTURES to if (gestures) "Homeslice gestures on" else "Off",
        SettingsPage.ADVANCED to "Logs, window tracking, about",
    )
    com.pridgey.homeslice.update.UpdateCard()
    SetupCard()
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(vertical = 6.dp)) {
            SettingsPage.entries.forEachIndexed { i, p ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { open(p) }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) { Icon(p.icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(22.dp)) }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.title, style = MaterialTheme.typography.titleMedium)
                        Text(summaries[p].orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (i < SettingsPage.entries.lastIndex) HorizontalDivider(Modifier.padding(start = 72.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            }
        }
    }
}

/** Steps still missing for Homeslice to work fully; hidden once everything is set up. */
@Composable
private fun SetupCard() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val tracking by com.pridgey.homeslice.occlusion.OcclusionState.serviceConnected.collectAsStateWithLifecycle()
    var isHome by remember { mutableStateOf(true) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            isHome = runCatching {
                context.getSystemService(android.app.role.RoleManager::class.java).isRoleHeld(android.app.role.RoleManager.ROLE_HOME)
            }.getOrDefault(true)
            kotlinx.coroutines.delay(1_500)
        }
    }
    if (isHome && tracking) return
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Getting started", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            if (!isHome) {
                SetupStep("Make Homeslice your home app", "So the Home gesture comes here", "Set") {
                    runCatching {
                        context.startActivity(android.content.Intent(android.provider.Settings.ACTION_HOME_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
            if (!tracking) {
                SetupStep("Turn on window tracking", "Lets Homeslice fit around side-by-side apps, and powers gestures", "Open") {
                    runCatching {
                        context.startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupStep(title: String, detail: String, action: String, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
        }
        Spacer(Modifier.width(12.dp))
        FilledTonalButton(onClick = onClick) { Text(action) }
    }
}

/** A titled group of options on a rounded card. */
@Composable
private fun Group(title: String?, content: @Composable ColumnScope.() -> Unit) {
    Column {
        if (title != null) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, bottom = 6.dp, top = 8.dp),
            )
        }
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
        }
    }
}

@Composable
private fun HomePage(s: LauncherSettings, onEditHome: () -> Unit, openList: () -> Unit) {
    val styles = listOf(
        "GRID" to ("Grid" to "Apps and widgets on a grid"),
        "LIST" to ("List" to "Favourite apps in big text; the letter strip opens every app"),
        "TILES" to ("Tiles" to "Flat squared tiles in three sizes, with live clock, calendar and photos"),
    )
    Group("Style") {
        Label("Unfolded home")
        ChoiceRow(s.homeStyleWide, styles)
        Label("Folded home")
        ChoiceRow(s.homeStyleNarrow, styles)
        Hint("List and Tiles show the apps you've added to that home. Edit mode always shows the grid.")
    }
    Group("Pages") {
        Hint("Swipe sideways between pages on the Grid and List homes; they share the same pages. Add one from an item's long-press menu (Move to a new page), or by dragging something past the screen's edge in edit mode. In List home, long-press a page's name to rename it, give it hours, reorder or remove it.")
        Label("Home button opens")
        ChoiceRow(
            s.pageHome,
            listOf(
                "SMART" to ("The page for now" to "A page whose hours cover now, otherwise the first page"),
                "FIRST" to ("The first page" to null),
                "STAY" to ("Where you were" to null),
            ),
        )
        SwitchRow("Wallpaper drifts between pages", "The picture shifts slightly as you change pages", s.pageParallax)
    }
    val wideStyle by s.homeStyleWide.state.collectAsStateWithLifecycle()
    val narrowStyle by s.homeStyleNarrow.state.collectAsStateWithLifecycle()
    if (wideStyle == "LIST" || narrowStyle == "LIST") {
        Group("List") {
            Hint("Spacing, alignment, icons, type, colours, the clock and the letter strip are all in List home settings.")
            FilledTonalButton(onClick = { openList() }) { Text("Customize List home") }
        }
    }
    if (wideStyle == "TILES" || narrowStyle == "TILES") {
        Group("Tiles") {
            ChoiceRow(s.tileColor, listOf("ACCENT" to ("Accent colour" to "Solid tiles in your Material You colour"), "GLASS" to ("Glass" to "See-through tiles over your wallpaper")))
            SwitchRow("Show names", null, s.tileLabels)
            SwitchRow("Live tiles", "Clock, calendar and photo apps show the time, date and your wallpaper photos", s.tileLive)
        }
    }
    Group("Grid") {
        SwitchRow("Search bar", "A search pill at the bottom of the home screen", s.searchBar)
        SwitchRow("Lock layout", "Stops long-press dragging; edit mode still works", s.lockLayout)
        SwitchRow("Fine placement", "Snap to half cells when moving and resizing", s.subgrid)
        SwitchRow("Allow overlapping", "Let widgets sit on top of each other", s.allowOverlap)
        Label("Unfolded grid")
        Stepper("Columns", s.wideColumns, 4..12)
        Stepper("Rows", s.wideRows, 3..8)
        Label("Folded grid")
        Stepper("Columns", s.narrowColumns, 3..6)
        Stepper("Rows", s.narrowRows, 4..9)
        Spacer(Modifier.height(4.dp))
        FilledTonalButton(onClick = onEditHome) { Text("Edit home screen") }
    }
}

@Composable
private fun FoldPage(s: LauncherSettings) {
    Group("Homes") {
        ChoiceRow(
            s.homeMode,
            listOf(
                "SEPARATE" to ("Separate homes" to "One layout for the cover screen, another for the inner screen"),
                "MIRRORED" to ("Same home everywhere" to "The folded home on both screens; your unfolded layout is kept"),
            ),
        )
    }
    val mode by s.homeMode.state.collectAsStateWithLifecycle()
    if (mode == "SEPARATE") {
        Group("When the inner screen is shared") {
            ChoiceRow(
                s.sideLayout,
                listOf(
                    "FOLDED" to ("Show the folded home" to "Fits a phone-shaped half best"),
                    "MINI" to ("Show a mini unfolded home" to "Your unfolded layout, scaled down to fit"),
                ),
            )
        }
        Group("Adding and copying") {
            SwitchRow("Add new items to both homes", "Removing only affects the home you're on", s.syncAdds)
            CopyLayoutButtons()
        }
    }
    Group("Animation") { UnfoldAnimationSettings(s) }
}

@Composable
private fun WidgetsPage(s: LauncherSettings) {
    Group(null) {
        Hint("Long-press any widget and choose Customize for its look and content. Turn on \u201cMatch all widgets\u201d there to restyle every widget at once.")
        Hint("Stack widgets by choosing \u201cStack another widget here\u201d; swipe a stack to change page.")
        OutlinedButton(onClick = { s.globalWidgetStyle.set("") }) { Text("Reset the shared widget look") }
    }
}

@Composable
private fun IconsPage(s: LauncherSettings) {
    Group("Icon pack") { IconPackPicker(s) }
    Group("Shape and style") {
        ShapePicker(s)
        SwitchRow("Themed icons", "Monochrome icons tinted to your colours, for apps that provide one", s.themedIcons)
        SwitchRow("Match legacy icons", "Put older icons on a shaped background", s.wrapLegacyIcons)
        IconSizeRow(s)
    }
    Group("Labels") {
        SwitchRow("Labels on home", null, s.homeLabels)
        SwitchRow("Labels in app drawer", null, s.drawerLabels)
    }
}

@Composable
private fun AdvancedPage(onOpenDebug: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }
    var backupMsg by remember { mutableStateOf<String?>(null) }
    var pendingRestore by remember { mutableStateOf<android.net.Uri?>(null) }
    val save = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) backupMsg = runCatching { com.pridgey.homeslice.backup.Backup.export(context, uri); "Saved." }.getOrElse { "Couldn't save: ${it.message}" }
    }
    val open = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> pendingRestore = uri }
    Group("Backup") {
        Hint("Save your settings, both homes and their pages, widgets' places, the wallpaper playlist and looks, and renamed apps to one file. Restore it after a reset or on a new phone (photos and videos themselves aren't in the file).")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = {
                val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                save.launch("homeslice-$day.json")
            }) { Text("Save backup") }
            OutlinedButton(onClick = { open.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("Restore") }
        }
        backupMsg?.let { Hint(it) }
    }
    pendingRestore?.let { uri ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Restore this backup?") },
            text = { Text("Your current settings and homes are replaced, and Homeslice restarts. Widgets from other apps may need adding again.") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    pendingRestore = null
                    runCatching { com.pridgey.homeslice.backup.Backup.import(context, uri) }
                        .onSuccess { com.pridgey.homeslice.backup.Backup.restart(context) }
                        .onFailure { backupMsg = it.message ?: "Couldn't restore that file." }
                }) { Text("Restore") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { pendingRestore = null }) { Text("Cancel") } },
        )
    }
    Group("Troubleshooting") {
        Hint("Window tracking, launches and gestures are logged here; save or share the log when something misbehaves.")
        FilledTonalButton(onClick = onOpenDebug) { Text("Debug and logs") }
    }
    Group("About") {
        Text("Homeslice $version", style = MaterialTheme.typography.bodyLarge)
        Hint("A foldable-first launcher for the Xiaomi 18 Fold.")
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        FilledTonalIconButton(onClick = { pref.set((value - 1).coerceIn(range)) }, enabled = value > range.first) {
            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Fewer")
        }
        Text("$value", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(44.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        FilledTonalIconButton(onClick = { pref.set((value + 1).coerceIn(range)) }, enabled = value < range.last) {
            Icon(Icons.Filled.KeyboardArrowUp, contentDescription = "More")
        }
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
