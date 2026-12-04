package com.pridgey.homeslice.ui

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.apps.AppEntry
import com.pridgey.homeslice.apps.AppRepository
import com.pridgey.homeslice.home.GridSize
import com.pridgey.homeslice.home.HomeItem
import com.pridgey.homeslice.home.HomeProfile
import com.pridgey.homeslice.log.EventLog

/** Below this width the narrow layout is used: the cover screen, or half the inner screen. */
val WIDE_LAYOUT_MIN_WIDTH = 600.dp

/**
 * Home: a banner or edit bar on top, the grid, and the search pill at the bottom.
 * Long-press empty space for the home menu.
 */
@Composable
fun HomeScreen(
    layouts: Map<HomeProfile, List<HomeItem>>,
    appsByKey: Map<String, AppEntry>,
    generation: Int,
    isDefaultHome: Boolean,
    onRequestDefaultHome: () -> Unit,
    editMode: Boolean,
    onEnterEdit: () -> Unit,
    onExitEdit: () -> Unit,
    onAddWidget: () -> Unit,
    onSearch: () -> Unit,
    onOpenMenu: () -> Unit,
    onRemove: (HomeItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings = LocalActions.current.app.settings
    val haptics = LocalHapticFeedback.current
    val searchBar by settings.searchBar.state.collectAsStateWithLifecycle()
    val locked by settings.lockLayout.state.collectAsStateWithLifecycle()
    val iconScale by settings.iconScale.state.collectAsStateWithLifecycle()
    val labels by settings.homeLabels.state.collectAsStateWithLifecycle()
    val wideCols by settings.wideColumns.state.collectAsStateWithLifecycle()
    val wideRows by settings.wideRows.state.collectAsStateWithLifecycle()
    val narrowCols by settings.narrowColumns.state.collectAsStateWithLifecycle()
    val narrowRows by settings.narrowRows.state.collectAsStateWithLifecycle()

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .pointerInput(editMode) {
                detectTapGestures(onLongPress = {
                    if (!editMode) {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onOpenMenu()
                    }
                })
            },
    ) {
        val profile = if (maxWidth >= WIDE_LAYOUT_MIN_WIDTH) HomeProfile.WIDE else HomeProfile.NARROW
        val grid = when (profile) {
            HomeProfile.WIDE -> GridSize(wideCols, wideRows)
            HomeProfile.NARROW -> GridSize(narrowCols, narrowRows)
        }
        val widthDp = maxWidth.value.toInt()
        LaunchedEffect(profile, grid, widthDp) {
            EventLog.logIfChanged(
                "home-grid", EventLog.Tag.LAYOUT,
                "home: $profile layout, ${grid.columns}x${grid.rows} grid at ${widthDp}dp wide",
            )
        }
        val compact = profile == HomeProfile.NARROW
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = if (compact) 8.dp else 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when {
                editMode -> {
                    EditBar(onAddWidget, onExitEdit)
                    Spacer(Modifier.height(8.dp))
                }
                !isDefaultHome -> {
                    DefaultHomeBanner(onRequestDefaultHome)
                    Spacer(Modifier.height(8.dp))
                }
            }
            HomeGrid(
                profile = profile,
                grid = grid,
                items = layouts[profile].orEmpty(),
                appsByKey = appsByKey,
                editMode = editMode,
                locked = locked,
                iconSize = (AppRepository.ICON_SIZE_DP * iconScale).dp,
                showLabels = labels,
                generation = generation,
                onEnterEdit = onEnterEdit,
                onRemove = onRemove,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            if (searchBar && !editMode) {
                Spacer(Modifier.height(12.dp))
                SearchPill(onSearch, Modifier.widthIn(max = 560.dp).fillMaxWidth())
            }
        }
    }
}

@Composable
private fun EditBar(onAddWidget: () -> Unit, onDone: () -> Unit) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 20.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Drag to move · corner to resize",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            FilledTonalButton(onClick = onAddWidget) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Widget")
            }
            Spacer(Modifier.width(6.dp))
            Button(onClick = onDone) { Text("Done") }
        }
    }
}

@Composable
private fun SearchPill(onClick: () -> Unit, modifier: Modifier) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f),
        modifier = modifier.height(56.dp),
    ) {
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Filled.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(14.dp))
            Text(
                "Search apps",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DefaultHomeBanner(onRequestDefaultHome: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Make Homeslice your home app so Home comes here",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
            )
            Box(Modifier.width(8.dp))
            FilledTonalButton(onClick = onRequestDefaultHome) { Text("Set as home") }
        }
    }
}
