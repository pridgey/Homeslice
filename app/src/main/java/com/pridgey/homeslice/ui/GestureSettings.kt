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

    Text(
        "HyperOS switches to buttons when another launcher is home. Homeslice can hide the buttons and " +
            "handle gestures itself: swipe up for Home, swipe up and pause for Recents, swipe in from a side " +
            "for Back, swipe along the bottom for the previous app.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    if (!serviceOn) {
        Step("1. Turn on Homeslice in Accessibility", "Gestures run in the same service as window tracking.") {
            FilledTonalButton(onClick = {
                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("Open Accessibility") }
        }
    }
    if (!granted) {
        val command = NavBar.grantCommand(context)
        Step(
            "${if (serviceOn) 1 else 2}. Allow Homeslice to hide the button bar",
            "Connect the phone to a computer with USB debugging on and run this once. It survives reboots.",
        ) {
            Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                Text(command, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(10.dp))
            }
            OutlinedButton(onClick = { clipboard.setText(AnnotatedString(command)) }) { Text("Copy command") }
            Text(
                "Without it, gestures still work but the buttons stay visible.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (granted) {
        Toggle(
            "Keep the accessibility service on",
            "HyperOS sometimes switches it off. Homeslice turns it back on (and gives up if it's switched off 3 times in 10 minutes). Turn this off before disabling the service yourself.",
            s.keepServiceOn,
        )
    }
    Toggle("Homeslice gestures", if (serviceOn) null else "Needs the accessibility service", enabled, serviceOn) {
        if (it) s.gestureVerified.set(false) // re-arm the 30-second safety check
        s.gestureNav.set(it)
    }
    if (enabled) {
        Text(
            "Safety: the buttons come back if the accessibility service stops, or if no gesture works within " +
                "30 seconds of first hiding them. To keep HyperOS from stopping the service, allow Autostart " +
                "and set Battery saver to No restrictions for Homeslice.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }) { Text("Open Homeslice app info") }
    }
    if (enabled) {
        Toggle(
            "Hide the button bar",
            when {
                !granted -> "Needs the adb command above"
                hide && hidden -> "Hidden. If HyperOS brings it back, Homeslice hides it again; it comes back if gestures stop."
                else -> null
            },
            hide, granted,
        ) { s.hideNavButtons.set(it) }
        Toggle("Swipe along the bottom to switch apps", "Right goes back through recent apps, left comes forward again", s.gestureQuickSwitch)
        val blocked by s.quickSwitchBlocked.state.collectAsStateWithLifecycle()
        if (blocked) {
            Step(
                "HyperOS blocked an app switch",
                "In Homeslice's app info, open Other permissions and allow “Open new windows while running in the background” " +
                    "(and “Display pop-up windows”, if listed). This note clears after the next switch that works.",
            ) {
                FilledTonalButton(onClick = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }) { Text("Open Homeslice app info") }
            }
        }
        Toggle(
            "Home for one side of split screen",
            "Experimental: swipe up under one app to send just that side home. The other app may move to the other side.",
            s.splitSideHome,
        )
        Toggle("Show the handle", null, s.gestureHandle)
        Toggle("Vibrate on gestures", null, s.gestureHaptics)
        Text("Back from", style = MaterialTheme.typography.bodyLarge)
        val edges by s.gestureBackEdges.state.collectAsStateWithLifecycle()
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("BOTH" to "Both sides", "LEFT" to "Left", "RIGHT" to "Right", "NONE" to "Off").forEach { (v, label) ->
                FilterChip(selected = edges == v, onClick = { s.gestureBackEdges.set(v) }, label = { Text(label) })
            }
        }
        IntSlider("Bottom gesture area", s.gestureBottomDp, 12..40)
        IntSlider("Side gesture area", s.gestureSideDp, 8..32)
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
private fun Toggle(title: String, subtitle: String?, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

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
