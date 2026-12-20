package com.pridgey.homeslice.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pridgey.homeslice.LauncherApp
import com.pridgey.homeslice.home.HomePages
import com.pridgey.homeslice.home.HomeProfile
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * "Removed Chrome · Undo": one undoable change at a time. A new one (or the timer running out)
 * makes the last one final.
 */
object Undo {
    class Entry(val message: String, val undo: () -> Unit, val onFinal: () -> Unit, val canUndo: Boolean = true) {
        val stamp = System.nanoTime()
    }

    val current = MutableStateFlow<Entry?>(null)

    /** A plain message in the same bar, for when something couldn't happen. Safe from any thread. */
    fun notice(message: String) {
        current.value?.onFinal?.invoke()
        current.value = Entry(message, {}, {}, canUndo = false)
    }

    fun offer(message: String, onFinal: () -> Unit = {}, undo: () -> Unit) {
        current.value?.onFinal?.invoke()
        current.value = Entry(message, undo, onFinal)
    }

    fun undo(view: android.view.View? = null) {
        view?.let(Feel::confirm)
        val e = current.value ?: return
        current.value = null
        e.undo()
    }

    fun expire(entry: Entry) {
        if (current.value !== entry) return
        current.value = null
        entry.onFinal()
    }

    /** Snapshots the home layouts and page names, runs [change], and offers to put them back. */
    fun home(app: LauncherApp, message: String, onFinal: () -> Unit = {}, change: () -> Unit) {
        val layouts = app.home.layouts.value
        val pages = HomeProfile.entries.associateWith { HomePages.pref(app.settings, it).value }
        change()
        offer(message, onFinal) {
            app.home.restore(layouts)
            pages.forEach { (p, json) -> HomePages.pref(app.settings, p).set(json) }
        }
    }
}

/** The undo bar, floating above the bottom edge for five seconds. */
@Composable
fun UndoHost() {
    val entry by Undo.current.collectAsStateWithLifecycle()
    val undoView = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(entry) {
        val e = entry ?: return@LaunchedEffect
        delay(5_000)
        Undo.expire(e)
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = entry != null,
            enter = slideInVertically(tween(220)) { it } + fadeIn(tween(180)),
            exit = slideOutVertically(tween(180)) { it } + fadeOut(tween(150)),
        ) {
            val e = entry
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.inverseSurface,
                shadowElevation = 6.dp,
                modifier = Modifier.navigationBarsPadding().padding(16.dp).widthIn(max = 520.dp),
            ) {
                Row(Modifier.padding(start = 20.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        e?.message.orEmpty(),
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).padding(vertical = 14.dp),
                    )
                    if (e?.canUndo != false) {
                        TextButton(onClick = { Undo.undo(undoView) }) {
                            Text("Undo", color = MaterialTheme.colorScheme.inversePrimary)
                        }
                    } else {
                        androidx.compose.foundation.layout.Spacer(Modifier.width(14.dp))
                    }
                }
            }
        }
    }
}
