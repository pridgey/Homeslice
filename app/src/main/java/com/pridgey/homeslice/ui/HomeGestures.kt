package com.pridgey.homeslice.ui

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.occlusion.OcclusionService
import com.pridgey.homeslice.settings.LauncherSettings

/**
 * Gestures on empty home space: swiping down (notifications, quick settings, search) and
 * double-tapping (lock the screen, search).
 */
object HomeGestures {
    /** Runs a gesture's action; [search] opens the drawer's search. */
    fun run(context: Context, action: String, search: () -> Unit) {
        EventLog.log(EventLog.Tag.NAV, "home gesture: $action")
        when (action) {
            "NOTIFICATIONS" -> if (!statusBar(context, "expandNotificationsPanel")) global(context, AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            "QUICK_SETTINGS" -> if (!statusBar(context, "expandSettingsPanel")) global(context, AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            "LOCK" -> global(context, AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            "SEARCH" -> search()
        }
    }

    /** Pulls down the shade directly (works without accessibility on most phones). */
    @SuppressLint("WrongConstant")
    private fun statusBar(context: Context, method: String): Boolean = runCatching {
        val sb = context.getSystemService("statusbar") ?: return false
        Class.forName("android.app.StatusBarManager").getMethod(method).invoke(sb)
        true
    }.getOrDefault(false)

    private fun global(context: Context, action: Int) {
        val service = OcclusionService.instance
        if (service == null) {
            Toast.makeText(context, "Turn on Homeslice in Accessibility for this gesture", Toast.LENGTH_SHORT).show()
            return
        }
        service.performGlobalAction(action)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeGestureSettings(s: LauncherSettings) {
    val down by s.homeSwipeDown.state.collectAsStateWithLifecycle()
    val tap by s.homeDoubleTap.state.collectAsStateWithLifecycle()
    Text("Swipe down on the home screen", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("NOTIFICATIONS" to "Notifications", "QUICK_SETTINGS" to "Quick settings", "SEARCH" to "Search", "NONE" to "Nothing").forEach { (k, l) ->
            FilterChip(selected = down == k, onClick = { s.homeSwipeDown.set(k) }, label = { Text(l) })
        }
    }
    Text("Double-tap empty space", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("LOCK" to "Lock the screen", "SEARCH" to "Search", "NONE" to "Nothing").forEach { (k, l) ->
            FilterChip(selected = tap == k, onClick = { s.homeDoubleTap.set(k) }, label = { Text(l) })
        }
    }
    Text(
        "Locking uses the Homeslice accessibility service, like the gestures above.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
