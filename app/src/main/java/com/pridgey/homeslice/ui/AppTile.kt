package com.pridgey.homeslice.ui

import android.content.pm.ShortcutInfo
import android.graphics.Rect
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.apps.AppEntry
import com.pridgey.homeslice.apps.AppRepository
import com.pridgey.homeslice.apps.LaunchSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Where a tile sits decides how its label is drawn. */
enum class TileStyle { OnWallpaper, OnSurface }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AppTile(
    entry: AppEntry,
    repo: AppRepository,
    pinned: Boolean,
    onPinToggle: () -> Unit,
    from: String,
    style: TileStyle,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    onLaunched: () -> Unit = {},
) {
    var menuOpen by remember { mutableStateOf(false) }
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val view = LocalView.current
    val freeArea = LocalFreeArea.current
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed || menuOpen) 0.88f else 1f, Motion.press, label = "press")

    fun iconInWindow(): Rect? {
        val b = coordinates[0]?.takeIf { it.isAttached }?.boundsInWindow() ?: return null
        return Rect(b.left.roundToInt(), b.top.roundToInt(), b.right.roundToInt(), b.bottom.roundToInt())
    }

    fun iconOnScreen(): Rect? {
        val r = iconInWindow() ?: return null
        val origin = IntArray(2).also(view::getLocationOnScreen)
        return Rect(r).apply { offset(origin[0], origin[1]) }
    }

    Box(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .then(
                    if (highlighted) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)) else Modifier,
                )
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    onClickLabel = "Open ${entry.label}",
                    onLongClickLabel = "Options for ${entry.label}",
                    onClick = {
                        repo.launch(entry, iconOnScreen(), from, freeArea, LaunchSource(view, iconInWindow()))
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
                AppIcon(entry, repo, AppRepository.ICON_SIZE_DP.dp)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = entry.label,
                style = when (style) {
                    TileStyle.OnWallpaper -> MaterialTheme.typography.labelMedium.merge(OnWallpaperText)
                    TileStyle.OnSurface -> MaterialTheme.typography.labelMedium.copy(color = MaterialTheme.colorScheme.onSurface)
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
        }
        AppMenu(
            expanded = menuOpen,
            onDismiss = { menuOpen = false },
            entry = entry,
            repo = repo,
            pinned = pinned,
            onPinToggle = onPinToggle,
        )
    }
}

@Composable
fun AppIcon(entry: AppEntry, repo: AppRepository, size: Dp) {
    val generation by repo.iconGeneration.collectAsStateWithLifecycle()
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

@Composable
private fun AppMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    entry: AppEntry,
    repo: AppRepository,
    pinned: Boolean,
    onPinToggle: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        val shortcuts by produceState(emptyList<ShortcutInfo>(), entry.key) {
            value = withContext(Dispatchers.IO) { repo.shortcuts(entry) }
        }
        shortcuts.forEach { shortcut ->
            DropdownMenuItem(
                text = { Text(shortcut.shortLabel?.toString() ?: shortcut.id) },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                onClick = {
                    onDismiss()
                    repo.startShortcut(shortcut)
                },
            )
        }
        if (shortcuts.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 4.dp))
        DropdownMenuItem(
            text = { Text(if (pinned) "Remove from home" else "Add to home") },
            leadingIcon = { Icon(if (pinned) Icons.Filled.Close else Icons.Filled.Home, contentDescription = null) },
            onClick = {
                onDismiss()
                onPinToggle()
            },
        )
        DropdownMenuItem(
            text = { Text("App info") },
            leadingIcon = { Icon(Icons.Filled.Info, contentDescription = null) },
            onClick = {
                onDismiss()
                repo.openAppInfo(entry)
            },
        )
        DropdownMenuItem(
            text = { Text("Uninstall") },
            leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
            onClick = {
                onDismiss()
                repo.uninstall(entry)
            },
        )
    }
}
