package com.pridgey.homeslice.apps

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.log.EventLog.Tag
import com.pridgey.homeslice.occlusion.OcclusionService
import com.pridgey.homeslice.occlusion.OcclusionState
import com.pridgey.homeslice.occlusion.WindowSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Opens two apps side by side from the home screen.
 *
 * 1. Open the first app from home, as usual.
 * 2. Ask the system to split the screen with it (an accessibility global action).
 * 3. On HyperOS, that leaves the first app on one side and home on the other: the same
 *    "pick the second app" state as putting an app on the side by hand.
 * 4. Open the second app from home, which fills that other half.
 *
 * Each step waits on the real window list and logs what happened, so if HyperOS does
 * something else the log shows where it went differently.
 */
class SplitLauncher(private val context: Context, private val repo: AppRepository) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun launchPair(first: AppEntry, second: AppEntry, source: LaunchSource?) {
        scope.launch {
            EventLog.log(Tag.LAUNCH, "pair: ${first.packageName} + ${second.packageName}")
            val service = OcclusionService.instance
            if (service == null) {
                fail("Side by side needs window tracking turned on in Accessibility settings.")
                return@launch
            }

            repo.launch(first, null, "pair 1/2", null, source)
            val opened = waitForWindows(3_000) { list -> list.any { it.isApp(first.packageName) } }
            if (opened == null) {
                fail("${first.label} didn't open in time.")
                return@launch
            }
            delay(350) // let the opening animation settle before asking for a split

            val accepted = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
            EventLog.log(Tag.LAUNCH, "pair: split-screen request ${if (accepted) "accepted" else "refused"}")
            val hasDivider = { list: List<WindowSnapshot> -> list.any { it.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER } }
            var split = if (accepted) waitForWindows(3_000, hasDivider) else null
            if (split == null) {
                // HyperOS refuses the request with a third-party launcher; use its window handle instead.
                EventLog.log(Tag.LAUNCH, "pair: trying the HyperOS window handle")
                if (HyperWindowControls.enterSplit(service, first.packageName)) split = waitForWindows(3_000, hasDivider)
            }
            if (split == null) {
                fail("HyperOS didn't start split screen. Put ${first.label} on the side, then open ${second.label}.")
                return@launch
            }
            delay(300)

            repo.launch(second, null, "pair 2/2", null, source)
            delay(1_500)
            val final = OcclusionState.windows.value
            val a = final.firstOrNull { it.isApp(first.packageName) }
            val b = final.firstOrNull { it.isApp(second.packageName) }
            EventLog.log(
                Tag.LAUNCH,
                "pair outcome: ${first.packageName}=${a?.bounds?.toShortString() ?: "gone"} " +
                    "${second.packageName}=${b?.bounds?.toShortString() ?: "gone"} " +
                    "divider=${final.any { it.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER }}",
            )
        }
    }

    private suspend fun waitForWindows(timeoutMs: Long, condition: (List<WindowSnapshot>) -> Boolean): List<WindowSnapshot>? =
        withTimeoutOrNull(timeoutMs) { OcclusionState.windows.first(condition) }

    private fun fail(message: String) {
        EventLog.log(Tag.LAUNCH, "pair failed: $message")
        android.os.Handler(android.os.Looper.getMainLooper()).post { com.pridgey.homeslice.ui.Undo.notice(message) }
    }

    private fun WindowSnapshot.isApp(pkg: String) =
        packageName == pkg && type == AccessibilityWindowInfo.TYPE_APPLICATION && bounds.width() > 200
}
