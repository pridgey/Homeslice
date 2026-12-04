package com.pridgey.homeslice.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.LauncherApp
import com.pridgey.homeslice.apps.LaunchStrategy
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.log.EventLog.Tag
import com.pridgey.homeslice.occlusion.LayoutPlan

/** Quick markers for the things worth testing. One tap each, so it's easy to do mid-test. */
private val QUICK_MARKERS = listOf(
    "About to put an app on the side",
    "About to open split screen",
    "About to open a floating window",
    "About to fold",
    "About to unfold",
    "Launcher looked wrong just now",
)

@Composable
fun DebugPanel(
    app: LauncherApp,
    plan: LayoutPlan,
    serviceConnected: Boolean,
    windowCount: Int,
    isDefaultHome: Boolean,
    onRequestDefaultHome: () -> Unit,
    onClose: () -> Unit,
    onExportLog: () -> Unit,
) {
    var showLog by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(12.dp),
        shape = RoundedCornerShape(24.dp),
        tonalElevation = 6.dp,
    ) {
        if (showLog) {
            LogViewer(onBack = { showLog = false })
        } else {
            DebugControls(
                app, plan, serviceConnected, windowCount, isDefaultHome, onRequestDefaultHome, onClose, onExportLog,
                onShowLog = { showLog = true },
            )
        }
    }
}

@Composable
private fun DebugControls(
    app: LauncherApp,
    plan: LayoutPlan,
    serviceConnected: Boolean,
    windowCount: Int,
    isDefaultHome: Boolean,
    onRequestDefaultHome: () -> Unit,
    onClose: () -> Unit,
    onExportLog: () -> Unit,
    onShowLog: () -> Unit,
) {
    val context = LocalContext.current
    val reflow by app.settings.reflowEnabled.collectAsStateWithLifecycle()
    val ignoreSmall by app.settings.ignoreSmallWindows.collectAsStateWithLifecycle()
    val overlay by app.settings.debugOverlay.collectAsStateWithLifecycle()
    val strategy by app.settings.launchStrategy.collectAsStateWithLifecycle()
    var marker by remember { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Debug and logs", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onClose) { Text("Close") }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Default home app: ${if (isDefaultHome) "Homeslice" else "another launcher"}",
                modifier = Modifier.weight(1f),
            )
            if (!isDefaultHome) OutlinedButton(onClick = onRequestDefaultHome) { Text("Set as home") }
        }
        Text("Window tracking: ${if (serviceConnected) "on" else "off"} · $windowCount windows seen")
        Text("Layout: ${plan.mode}")
        Text(
            "Area ${plan.area.width()}x${plan.area.height()} px of ${plan.launcherBounds.width()}x${plan.launcherBounds.height()}",
            style = MaterialTheme.typography.bodySmall,
        )

        if (!serviceConnected) {
            Text(
                "Window tracking is off, so the drawer stays full width. Turn on \"Homeslice window tracking\" in " +
                    "Accessibility. If Android greys it out, open App info, tap the three-dot menu and choose " +
                    "\"Allow restricted settings\" first.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("Accessibility") }
                OutlinedButton(onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }) { Text("App info") }
            }
        }

        HorizontalDivider()
        SettingRow("Move content out from under other windows", reflow, app.settings::setReflowEnabled)
        SettingRow("Ignore small windows (picture-in-picture, bubbles)", ignoreSmall, app.settings::setIgnoreSmallWindows)
        SettingRow("Show window outlines", overlay, app.settings::setDebugOverlay)

        HorizontalDivider()
        Text("Opening apps next to a side window", style = MaterialTheme.typography.titleMedium)
        Text(
            "Used only while another window covers part of the screen. Try each one; the log's " +
                "\"outcome\" line says where the app actually opened.",
            style = MaterialTheme.typography.bodySmall,
        )
        Column(Modifier.selectableGroup()) {
            LaunchStrategy.entries.forEach { option ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = option == strategy,
                            onClick = { app.settings.setLaunchStrategy(option) },
                            role = Role.RadioButton,
                        )
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = option == strategy, onClick = null)
                    Column(Modifier.padding(start = 8.dp)) {
                        Text(option.label)
                        Text(option.description, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        HorizontalDivider()
        Text("Add a marker", style = MaterialTheme.typography.titleMedium)
        Text(
            "Markers go in the log so you can match what HyperOS did to what you were doing.",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QUICK_MARKERS.forEach { text ->
                AssistChip(onClick = { EventLog.log(Tag.MARK, text) }, label = { Text(text) })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = marker,
                onValueChange = { marker = it },
                label = { Text("Your own marker") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Button(
                enabled = marker.isNotBlank(),
                onClick = {
                    EventLog.log(Tag.MARK, marker.trim())
                    marker = ""
                },
            ) { Text("Add") }
        }

        HorizontalDivider()
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onShowLog) { Text("View log") }
            OutlinedButton(onClick = onExportLog) { Text("Export log") }
        }
        Text(
            "Log file: ${EventLog.sessionFile?.name ?: "none"} (last 10 sessions are kept)",
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun SettingRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun LogViewer(onBack: () -> Unit) {
    val entries by EventLog.entries.collectAsStateWithLifecycle()
    var filter by remember { mutableStateOf("") }
    val shown = remember(entries, filter) {
        val f = filter.trim()
        val matching = if (f.isEmpty()) entries else entries.filter {
            it.tag.name.contains(f, ignoreCase = true) || it.message.contains(f, ignoreCase = true)
        }
        matching.asReversed()
    }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onBack) { Text("Back") }
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = { Text("Filter: WIN, LAYOUT, a package…") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = EventLog::clearMemory) { Text("Clear") }
        }
        Text(
            "Newest first · ${shown.size} of ${entries.size} entries",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(vertical = 6.dp),
        )
        LazyColumn(Modifier.fillMaxSize()) {
            items(shown) { entry ->
                Column(Modifier.padding(vertical = 6.dp)) {
                    Text(
                        "${entry.timeText}  ${entry.tag.name}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(entry.message, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp)
                }
                HorizontalDivider()
            }
        }
    }
}
