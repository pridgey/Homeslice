package com.pridgey.homeslice

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.log.EventLog.Tag
import com.pridgey.homeslice.ui.LauncherRoot
import com.pridgey.homeslice.ui.LauncherTheme
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /** Fires when Home is pressed while the launcher is already showing. */
    private val homePresses = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        EventLog.log(Tag.LIFE, "activity create (restored=${savedInstanceState != null})")
        EventLog.log(Tag.CONFIG, "config at create: ${describe(resources.configuration)}")
        logWindowMetrics("create")

        // Back at home does nothing; the drawer and panels register their own handlers above this.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                EventLog.log(Tag.LIFE, "back pressed at home (ignored)")
            }
        })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                WindowInfoTracker.getOrCreate(this@MainActivity)
                    .windowLayoutInfo(this@MainActivity)
                    .collect { EventLog.logIfChanged("fold", Tag.FOLD, describe(it)) }
            }
        }

        val app = application as LauncherApp
        setContent {
            LauncherTheme {
                LauncherRoot(app = app, homePresses = homePresses, onExportLog = ::exportLog)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val isHome = intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)
        EventLog.log(Tag.LIFE, "new intent action=${intent.action} categories=${intent.categories} home=$isHome")
        if (isHome) homePresses.tryEmit(Unit)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        EventLog.log(Tag.CONFIG, "config changed: ${describe(newConfig)}")
        logWindowMetrics("config change")
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        EventLog.log(Tag.CONFIG, "multi-window mode changed: $isInMultiWindowMode")
        logWindowMetrics("multi-window change")
    }

    override fun onStart() { super.onStart(); EventLog.log(Tag.LIFE, "start") }
    override fun onResume() { super.onResume(); EventLog.log(Tag.LIFE, "resume"); logWindowMetrics("resume") }
    override fun onPause() { super.onPause(); EventLog.log(Tag.LIFE, "pause") }
    override fun onStop() { super.onStop(); EventLog.log(Tag.LIFE, "stop") }
    override fun onDestroy() { EventLog.log(Tag.LIFE, "destroy (finishing=$isFinishing)"); super.onDestroy() }

    override fun onTopResumedActivityChanged(isTopResumedActivity: Boolean) {
        super.onTopResumedActivityChanged(isTopResumedActivity)
        EventLog.log(Tag.LIFE, "top resumed = $isTopResumedActivity")
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        EventLog.log(Tag.LIFE, "window focus = $hasFocus")
    }

    private fun logWindowMetrics(reason: String) {
        val current = windowManager.currentWindowMetrics.bounds
        val max = windowManager.maximumWindowMetrics.bounds
        EventLog.logIfChanged(
            "window-metrics",
            Tag.CONFIG,
            "window metrics: current=${current.toShortString()} (${current.width()}x${current.height()}) " +
                "max=${max.toShortString()} (${max.width()}x${max.height()}) " +
                "multiWindow=$isInMultiWindowMode rotation=${display?.rotation} displayId=${display?.displayId} [$reason]",
        )
    }

    private fun describe(c: Configuration): String {
        val orientation = when (c.orientation) {
            Configuration.ORIENTATION_LANDSCAPE -> "landscape"
            Configuration.ORIENTATION_PORTRAIT -> "portrait"
            else -> "undefined"
        }
        return "${c.screenWidthDp}x${c.screenHeightDp}dp sw${c.smallestScreenWidthDp}dp $orientation " +
            "${c.densityDpi}dpi fontScale=${c.fontScale}"
    }

    private fun describe(info: WindowLayoutInfo): String {
        if (info.displayFeatures.isEmpty()) return "no display features (flat with no reported fold, or on the cover screen)"
        return info.displayFeatures.joinToString("; ") { f ->
            if (f is FoldingFeature) {
                "fold bounds=${f.bounds} state=${f.state} orientation=${f.orientation} " +
                    "occlusion=${f.occlusionType} separating=${f.isSeparating}"
            } else {
                "${f.javaClass.simpleName} bounds=${f.bounds}"
            }
        }
    }

    private fun exportLog() {
        val file = EventLog.sessionFile ?: return
        EventLog.log(Tag.LIFE, "exporting ${file.name}")
        val uri = FileProvider.getUriForFile(this, "$packageName.logs", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "Homeslice log ${file.name}")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, "Export launcher log"))
    }
}
