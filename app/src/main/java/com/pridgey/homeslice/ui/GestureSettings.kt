package com.pridgey.homeslice.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.nav.NavBar
import com.pridgey.homeslice.occlusion.OcclusionState
import com.pridgey.homeslice.settings.LauncherSettings
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Setup and tuning for Homeslice's own gesture navigation. Shows what's still missing (the
 * accessibility service, the adb grant) and checks again every couple of seconds, so it
 * updates as soon as you run the command.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GestureSettings(s: LauncherSettings) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val serviceOn by OcclusionState.serviceConnected.collectAsStateWithLifecycle()
    val enabled by s.gestureNav.state.collectAsStateWithLifecycle()
    val hide by s.hideNavButtons.state.collectAsStateWithLifecycle()
    var granted by remember { mutableStateOf(NavBar.canWrite(context)) }
    var hidden by remember { mutableStateOf(NavBar.buttonsHidden(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            granted = NavBar.canWrite(context)
            hidden = NavBar.buttonsHidden(context)
            delay(1500)
        }
    }
    val appInfo = {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    // 1. Where things stand, in one sentence, with the one thing to do next.
    val (headline, detail) = when {
        !serviceOn -> "Gestures are off" to "Homeslice needs its accessibility service turned on before it can handle gestures."
        !enabled -> "Ready when you are" to "Swipe up for Home, up and pause for Recents, in from a side for Back, and along the bottom to switch apps."
        !granted || !hide -> "Gestures are on" to "The button bar is still showing. Hiding it takes a one-time step from a computer (below)."
        hidden -> "Gestures are on" to "The button bar is hidden. It comes back by itself if gestures ever stop working."
        else -> "Gestures are on" to "Hiding the button bar…"
    }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(headline, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            if (!serviceOn) {
                FilledTonalButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("Turn on in Accessibility") }
            }
        }
    }

    // 2. The switches people actually use.
    Toggle("Homeslice gestures", if (serviceOn) null else "Turn on the accessibility service first", enabled, serviceOn) {
        if (it) s.gestureVerified.set(false) // re-arm the 30-second safety check
        s.gestureNav.set(it)
    }
    if (enabled) {
        Toggle(
            "Hide the button bar",
            if (!granted) "Needs the one-time setup below" else null,
            hide, granted,
        ) { s.hideNavButtons.set(it) }
        val blocked by s.quickSwitchBlocked.state.collectAsStateWithLifecycle()
        if (blocked) {
            Step(
                "HyperOS blocked an app switch",
                "In app info, open Other permissions and allow “Open new windows while running in the background”. " +
                    "This note clears after the next switch that works.",
            ) { FilledTonalButton(onClick = appInfo) { Text("Open app info") } }
        }
        Toggle("Swipe along the bottom to switch apps", "Right goes back through recent apps, left comes forward again", s.gestureQuickSwitch)
        Toggle("Show the handle", null, s.gestureHandle)
        Toggle("Vibrate on gestures", null, s.gestureHaptics)
        Kit.Label("Back from")
        val edges by s.gestureBackEdges.state.collectAsStateWithLifecycle()
        Kit.Chips(
            listOf("BOTH" to "Both sides", "LEFT" to "Left", "RIGHT" to "Right", "NONE" to "Off"),
            edges,
        ) { s.gestureBackEdges.set(it) }

        // 3. Tuning and experiments, out of the way.
        Disclosure("Fine-tuning") {
            IntSlider("Bottom gesture area", s.gestureBottomDp, 12..40)
            IntSlider("Side gesture area", s.gestureSideDp, 8..32)
            Toggle(
                "Home for one side of split screen",
                "Experimental: swipe up under one app to send just that side home.",
                s.splitSideHome,
            )
        }
    }

    // 4. The technical bits, only when they're needed or asked for.
    if (enabled && !granted) {
        val command = NavBar.grantCommand(context)
        Step(
            "One-time setup to hide the button bar",
            "Connect to a computer with USB debugging on and run this once. It survives reboots. Gestures work without it; the buttons just stay visible.",
        ) {
            Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                Text(command, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
            }
            OutlinedButton(onClick = { clipboard.setText(AnnotatedString(command)) }) { Text("Copy command") }
        }
    }
    if (serviceOn) {
        Disclosure("Reliability and safety") {
            Kit.Hint(
                "The buttons come back if the accessibility service stops, or if no gesture works within 30 seconds of first hiding them. " +
                    "To keep HyperOS from stopping the service, allow Autostart and set Battery saver to No restrictions.",
            )
            OutlinedButton(onClick = appInfo) { Text("Open app info") }
            if (granted) {
                Toggle(
                    "Keep the accessibility service on",
                    "HyperOS sometimes switches it off; Homeslice turns it back on (and gives up after 3 times in 10 minutes). Turn this off before disabling the service yourself.",
                    s.keepServiceOn,
                )
            }
        }
    }
}

/** A quiet "more" row that expands in place. Used to keep advanced options out of the main path. */
@Composable
internal fun Disclosure(title: String, content: @Composable () -> Unit) {
    var open by remember { mutableStateOf(false) }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable {
                    haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                    open = !open
                }
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            val turn by androidx.compose.animation.core.animateFloatAsState(if (open) 180f else 0f, label = "chevron")
            androidx.compose.material3.Icon(
                androidx.compose.material.icons.Icons.Filled.KeyboardArrowDown,
                contentDescription = if (open) "Collapse" else "Expand",
                modifier = Modifier.graphicsLayer { rotationZ = turn },
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        androidx.compose.animation.AnimatedVisibility(open, enter = androidx.compose.animation.expandVertically() + androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.shrinkVertically() + androidx.compose.animation.fadeOut()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 8.dp)) { content() }
        }
    }
}

@Composable
private fun Step(title: String, body: String, content: @Composable () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
            content()
        }
    }
}

@Composable
private fun Toggle(title: String, subtitle: String?, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) = Kit.Switch(title, subtitle, checked, enabled, onChange)

@Composable
private fun Toggle(title: String, subtitle: String?, pref: LauncherSettings.Pref<Boolean>) {
    val value by pref.state.collectAsStateWithLifecycle()
    Toggle(title, subtitle, value, true) { pref.set(it) }
}

/** Saves when you let go, so the zones aren't rebuilt on every step of the drag. */
@Composable
private fun IntSlider(title: String, pref: LauncherSettings.Pref<Int>, range: IntRange) {
    val saved by pref.state.collectAsStateWithLifecycle()
    var value by remember(saved) { mutableStateOf(saved.toFloat()) }
    Column {
        Row {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text("${value.roundToInt()} dp", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = value,
            onValueChange = { value = it },
            onValueChangeFinished = { pref.set(value.roundToInt()) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
        )
    }
}
