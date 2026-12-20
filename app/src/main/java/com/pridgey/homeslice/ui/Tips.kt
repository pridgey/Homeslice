package com.pridgey.homeslice.ui

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * One-time tips for gestures that can't be seen: each shows once, the first time it applies,
 * near the top of the screen, and never again. One at a time; the rest wait their turn.
 */
object Tips {
    data class Tip(val key: String, val text: String)

    val current = MutableStateFlow<Tip?>(null)
    private val queue = ArrayDeque<Tip>()

    private fun prefs(context: Context) = context.getSharedPreferences("tips", Context.MODE_PRIVATE)

    fun show(context: Context, key: String, text: String) {
        val p = prefs(context)
        if (p.getBoolean(key, false)) return
        p.edit().putBoolean(key, true).apply()
        val tip = Tip(key, text)
        if (current.value == null) current.value = tip else queue.addLast(tip)
    }

    fun dismiss(tip: Tip) {
        if (current.value != tip) return
        current.value = queue.removeFirstOrNull()
    }

    /** Brings every tip back (from Advanced settings). */
    fun reset(context: Context) = prefs(context).edit().clear().apply()

    const val LIST_PINCH = "list_pinch"
    const val LIST_PAGES = "list_pages"
    const val GRID_PAGES = "grid_pages"
    const val EDIT_EDGE = "edit_edge"
    const val STUDIO = "studio"
    const val DRAWER_LETTERS = "drawer_letters"
}

/** Shows [text] once ever, the first time this enters composition while [whenTrue]. */
@Composable
fun TipOnce(key: String, text: String, whenTrue: Boolean = true) {
    val context = LocalContext.current
    LaunchedEffect(whenTrue) {
        if (!whenTrue) return@LaunchedEffect
        delay(700) // let the screen settle first
        Tips.show(context, key, text)
    }
}

@Composable
fun TipHost() {
    val tip by Tips.current.collectAsStateWithLifecycle()
    LaunchedEffect(tip) {
        val t = tip ?: return@LaunchedEffect
        delay(6_000)
        Tips.dismiss(t)
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            visible = tip != null,
            enter = slideInVertically(Motion.tipSpring) { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
        ) {
            val t = tip
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.inverseSurface,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .statusBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 12.dp)
                    .widthIn(max = 460.dp)
                    .clickable { t?.let(Tips::dismiss) },
            ) {
                Text(
                    t?.text.orEmpty(),
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                )
            }
        }
    }
}
