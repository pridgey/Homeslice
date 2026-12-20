package com.pridgey.homeslice.ui

import android.content.pm.ShortcutInfo
import android.graphics.Rect
import android.view.View
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pridgey.homeslice.LauncherApp
import com.pridgey.homeslice.apps.AppEntry
import com.pridgey.homeslice.apps.LaunchSource
import com.pridgey.homeslice.home.HomeProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * What tiles and menus need from the launcher, provided once at the root instead of being
 * passed through every layer.
 */
class LauncherActions(
    val app: LauncherApp,
    /** Non-null while the drawer is open to choose the second app of a side-by-side pair. */
    val pairFirst: AppEntry?,
    val startPairPick: (AppEntry) -> Unit,
    val finishPairPick: (AppEntry, LaunchSource) -> Unit,
    /** The home on screen now (or being edited), for adding and removing apps. */
    val currentProfile: () -> HomeProfile,
)

val LocalActions = compositionLocalOf<LauncherActions> { error("LauncherActions not provided") }

/** Where a tile sits decides how its label is drawn. */
enum class TileStyle { OnWallpaper, OnSurface }

fun labelStyle(style: TileStyle, base: TextStyle, onSurface: Color): TextStyle = when (style) {
    TileStyle.OnWallpaper -> base.merge(OnWallpaperText)
    TileStyle.OnSurface -> base.copy(color = onSurface)
}

/** Opens an app, or completes a side-by-side pick if one is in progress. */
fun LauncherActions.open(entry: AppEntry, source: LaunchSource, from: String, iconOnScreen: Rect?, freeArea: Rect?) {
    val first = pairFirst
    if (first != null && first.key != entry.key) {
        finishPairPick(entry, source)
    } else {
        app.apps.launch(entry, iconOnScreen, from, freeArea, source)
    }
}

/** The icon's bounds in its window and on screen, from its layout coordinates. */
fun iconBounds(coordinates: LayoutCoordinates?, view: View): Pair<Rect?, Rect?> {
    val b = coordinates?.takeIf { it.isAttached }?.boundsInWindow() ?: return null to null
    val inWindow = Rect(b.left.roundToInt(), b.top.roundToInt(), b.right.roundToInt(), b.bottom.roundToInt())
    val origin = IntArray(2).also(view::getLocationOnScreen)
    return inWindow to Rect(inWindow).apply { offset(origin[0], origin[1]) }
}

/** A tile in the app drawer. Home grid apps use HomeAppItem, which can also be dragged. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppTile(
    entry: AppEntry,
    iconSize: Dp,
    showLabel: Boolean,
    generation: Int,
    style: TileStyle,
    from: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onLaunched: () -> Unit = {},
) {
    val actions = LocalActions.current
    var menuOpen by remember { mutableStateOf(false) }
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val view = LocalView.current
    val freeArea = LocalFreeArea.current
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed || menuOpen) 0.88f else 1f, Motion.press, label = "press")

    Box(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .then(if (highlighted) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)) else Modifier)
                .background(
                    if (pressed) {
                        if (style == TileStyle.OnSurface) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.12f)
                    } else Color.Transparent,
                )
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    onClickLabel = "Open ${entry.label}",
                    onLongClickLabel = "Options for ${entry.label}",
                    onClick = {
                        val (inWindow, onScreen) = iconBounds(coordinates[0], view)
                        actions.open(entry, LaunchSource(view, inWindow), from, onScreen, freeArea)
                        onLaunched()
                    },
                    onLongClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        menuOpen = true
                    },
                )
                .padding(vertical = 10.dp, horizontal = 4.dp),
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
                Spacer(Modifier.height(8.dp))
                Text(
                    text = entry.label,
                    style = labelStyle(style, MaterialTheme.typography.labelMedium, MaterialTheme.colorScheme.onSurface),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 2.dp),
                )
            }
        }
        AppMenu(entry, menuOpen, onDismiss = { menuOpen = false }, source = LaunchSource(view, null))
    }
}

/**
 * An app icon from the shared cache. [generation] comes from the parent list, so a whole grid
 * shares one subscription instead of one per tile.
 */
@Composable
fun AppIcon(entry: AppEntry, size: Dp, generation: Int) {
    val repo = LocalActions.current.app.apps
    val bitmap: ImageBitmap? by produceState(repo.cachedIcon(entry.key), entry.key, generation) {
        value = repo.cachedIcon(entry.key) ?: repo.icon(entry)
    }
    val b = bitmap
    if (b != null) {
        Image(bitmap = b, contentDescription = null, modifier = Modifier.size(size))
    } else {
        Box(
            Modifier
                .size(size)
                .clip(RoundedCornerShape(percent = 30))
                .background(Color.White.copy(alpha = 0.12f)),
        )
    }
}

/**
 * Long-press menu: app shortcuts, side-by-side suggestions, home and drawer options.
 * Built only while open, so it costs nothing per tile otherwise.
 */
@Composable
fun AppMenu(entry: AppEntry, expanded: Boolean, onDismiss: () -> Unit, source: LaunchSource) {
    val actions = LocalActions.current
    val app = actions.app
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        val shortcuts by produceState(emptyList<Pair<ShortcutInfo, ImageBitmap?>>(), entry.key) {
            value = withContext(Dispatchers.IO) {
                app.apps.shortcuts(entry).map { it to app.apps.shortcutIcon(it)?.asImageBitmap() }
            }
        }
        val hidden0 = remember(expanded) { entry.key in app.settings.hiddenApps.value }
        // Which app this is, and the quick things you do to an app, as one compact row.
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(entry, 28.dp, 0)
            Spacer(Modifier.width(12.dp))
            Text(entry.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        }
        Row(Modifier.padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            QuickAction(Icons.Filled.Info, "Info") { onDismiss(); app.apps.openAppInfo(entry) }
            QuickAction(Icons.Filled.Edit, "Rename") { onDismiss(); RenameRequest.entry.value = entry }
            QuickAction(if (hidden0) Icons.Filled.Visibility else Icons.Filled.VisibilityOff, if (hidden0) "Show" else "Hide") {
                onDismiss()
                if (hidden0) app.settings.unhide(entry.key) else {
                    app.settings.hide(entry.key)
                    Undo.offer("Hid ${entry.label} from the drawer") { app.settings.unhide(entry.key) }
                }
            }
            QuickAction(Icons.Filled.Delete, "Uninstall", danger = true) { onDismiss(); app.apps.uninstall(entry) }
        }
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        val suggestions by produceState(emptyList<Pair<AppEntry, String>>(), entry.key) {
            value = withContext(Dispatchers.Default) {
                val hidden = app.settings.hiddenApps.value
                val byPackage = app.apps.apps.value
                    .filter { !it.isWorkProfile && it.key !in hidden }
                    .associateBy { it.packageName }
                app.pairs.suggestionsFor(entry.packageName, byPackage.keys)
                    .mapNotNull { (pkg, why) -> byPackage[pkg]?.let { it to why } }
            }
        }
        val profile = remember(expanded) { actions.currentProfile() }
        val pinned = remember(expanded) { app.home.isPinned(entry.key, profile) }

        shortcuts.take(4).forEach { (shortcut, icon) ->
            DropdownMenuItem(
                text = { Text(shortcut.shortLabel?.toString() ?: shortcut.id) },
                leadingIcon = {
                    if (icon != null) Image(icon, contentDescription = null, modifier = Modifier.size(24.dp))
                    else Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
                },
                onClick = {
                    onDismiss()
                    app.apps.startShortcut(shortcut)
                },
            )
        }
        if (shortcuts.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 4.dp))

        if (!entry.isWorkProfile) {
            Text(
                "Open side by side",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            suggestions.take(2).forEach { (other, why) ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text("With ${other.label}")
                            Text(why, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    leadingIcon = { AppIcon(other, 24.dp, 0) },
                    onClick = {
                        onDismiss()
                        app.split.launchPair(entry, other, source)
                    },
                )
            }
            DropdownMenuItem(
                text = { Text("Choose an app…") },
                leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null) },
                onClick = {
                    onDismiss()
                    actions.startPairPick(entry)
                },
            )
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
        }

        DropdownMenuItem(
            text = { Text(if (pinned) "Remove from home" else "Add to home") },
            leadingIcon = { Icon(if (pinned) Icons.Filled.Close else Icons.Filled.Home, contentDescription = null) },
            onClick = {
                onDismiss()
                if (pinned) Undo.home(app, "Removed ${entry.label} from home") { app.home.removeApp(entry.key, profile) }
                else app.home.addApp(entry.key, app.home.addTargets(profile))
            },
        )
    }
}


/** Asks for a new name for an app; shown by the launcher root so it outlives the menu. */
object RenameRequest {
    val entry = kotlinx.coroutines.flow.MutableStateFlow<AppEntry?>(null)
}

@Composable
fun RenameDialogHost() {
    val entry by RenameRequest.entry.collectAsStateWithLifecycle()
    val e = entry ?: return
    val app = LocalActions.current.app
    val original = remember(e) { app.apps.originalLabel(e) }
    var name by remember(e) { mutableStateOf(e.label) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { RenameRequest.entry.value = null },
        title = { Text("Rename") },
        text = {
            androidx.compose.material3.OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(40) },
                singleLine = true,
                placeholder = { Text(original) },
                supportingText = { if (name.trim() != original) Text("Its own name is $original") },
            )
        },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                app.apps.rename(e, name)
                RenameRequest.entry.value = null
            }) { Text("Save") }
        },
        dismissButton = {
            if (e.label != original) {
                androidx.compose.material3.TextButton(onClick = {
                    app.apps.rename(e, null)
                    RenameRequest.entry.value = null
                }) { Text("Use its own name") }
            } else {
                androidx.compose.material3.TextButton(onClick = { RenameRequest.entry.value = null }) { Text("Cancel") }
            }
        },
    )
}


/** An icon with a small label under it, for the app menu's quick actions. */
@Composable
private fun QuickAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val tint = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    Column(
        Modifier
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = tint)
    }
}
