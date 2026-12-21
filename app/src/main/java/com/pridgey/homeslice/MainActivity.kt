package com.pridgey.homeslice

import android.app.Activity
import android.app.role.RoleManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import androidx.window.layout.WindowLayoutInfo
import com.pridgey.homeslice.home.WidgetTarget
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.log.EventLog.Tag
import com.pridgey.homeslice.ui.LauncherRoot
import com.pridgey.homeslice.ui.LauncherTheme
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /** Fires when Home is pressed while the launcher is already showing. */
    private val homePresses = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val roleManager by lazy { getSystemService(RoleManager::class.java) }
    private val _isDefaultHome = MutableStateFlow(false)
    /** Whether Homeslice is the default home app right now. Rechecked on every resume. */
    val isDefaultHome: StateFlow<Boolean> = _isDefaultHome
    private var homeRequestFromButton = false

    private val homeRoleRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        refreshDefaultHome()
        EventLog.log(Tag.LIFE, "default home request result=${result.resultCode} isDefault=${_isDefaultHome.value}")
        // If the system dialog was declined or blocked (HyperOS may do either) and you asked for it
        // yourself, fall back to the Default apps screen.
        if (result.resultCode != Activity.RESULT_OK && !_isDefaultHome.value && homeRequestFromButton) {
            openHomeSettings()
        }
    }

    // ---- Adding another app's widget: allocate an id, get permission to bind, run its setup ----
    private data class PendingWidget(val id: Int, val info: AppWidgetProviderInfo, val w: Int, val h: Int, val target: WidgetTarget)
    private var pendingWidget: PendingWidget? = null

    private val bindRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val pending = pendingWidget ?: return@registerForActivityResult
        if (result.resultCode == Activity.RESULT_OK) {
            configureOrPlace(pending)
        } else {
            EventLog.log(Tag.LAYOUT, "widget bind declined for ${pending.info.provider.flattenToShortString()}")
            discardPending()
        }
    }

    private fun addWidget(info: AppWidgetProviderInfo, w: Int, h: Int, target: WidgetTarget) {
        val app = application as LauncherApp
        val id = app.widgetHost.allocateAppWidgetId()
        val pending = PendingWidget(id, info, w, h, target)
        pendingWidget = pending
        EventLog.log(Tag.LAYOUT, "adding widget ${info.provider.flattenToShortString()} as $id (${w}x$h) → $target")
        val bound = runCatching {
            AppWidgetManager.getInstance(this).bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null)
        }.getOrDefault(false)
        if (bound) {
            configureOrPlace(pending)
        } else {
            // First time for this provider: Android asks you to allow Homeslice to add widgets.
            bindRequest.launch(
                Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile),
            )
        }
    }

    private fun configureOrPlace(pending: PendingWidget) {
        val optional = pending.info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0
        if (pending.info.configure != null && !optional) {
            val app = application as LauncherApp
            val started = runCatching {
                app.widgetHost.startAppWidgetConfigureActivityForResult(this, pending.id, 0, REQUEST_CONFIGURE_WIDGET, null)
            }
            if (started.isSuccess) return
            EventLog.log(Tag.ERR, "widget setup screen failed to open: ${started.exceptionOrNull()}; placing anyway")
        }
        placePending()
    }

    private fun placePending() {
        val pending = pendingWidget ?: return
        pendingWidget = null
        val home = (application as LauncherApp).home
        when (val target = pending.target) {
            is WidgetTarget.NewItem -> home.addWidget(pending.id, pending.w, pending.h, target.profiles)
            is WidgetTarget.Stack -> home.addToStack(target.itemId, home.newWidgetChild(pending.id))
        }
    }

    /** Opens a placed widget's own settings screen again. */
    private fun reconfigureWidget(widgetId: Int) {
        val started = runCatching {
            (application as LauncherApp).widgetHost.startAppWidgetConfigureActivityForResult(this, widgetId, 0, REQUEST_RECONFIGURE_WIDGET, null)
        }
        EventLog.log(Tag.LAYOUT, "reconfigure widget $widgetId: ${if (started.isSuccess) "opened" else started.exceptionOrNull()}")
    }

    private fun discardPending() {
        val pending = pendingWidget ?: return
        pendingWidget = null
        runCatching { (application as LauncherApp).widgetHost.deleteAppWidgetId(pending.id) }
    }

    @Deprecated("AppWidgetHost's configure flow only reports back through onActivityResult")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_RECONFIGURE_WIDGET) {
            EventLog.log(Tag.LAYOUT, "widget settings closed (result=$resultCode)")
            return
        }
        if (requestCode != REQUEST_CONFIGURE_WIDGET) return
        if (resultCode == Activity.RESULT_OK) placePending() else {
            EventLog.log(Tag.LAYOUT, "widget setup cancelled")
            discardPending()
        }
    }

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
                LauncherRoot(
                    app = app,
                    homePresses = homePresses,
                    isDefaultHome = isDefaultHome,
                    onRequestDefaultHome = { requestDefaultHome(fromButton = true) },
                    onAddWidget = ::addWidget,
                    onReconfigureWidget = ::reconfigureWidget,
                    onExportLog = ::exportLog,
                )
            }
        }

        // First launch: ask once to become the home app. After that the banner and debug panel offer it.
        refreshDefaultHome()
        val prefs = getSharedPreferences("activity", Context.MODE_PRIVATE)
        if (!_isDefaultHome.value && !prefs.getBoolean(KEY_ASKED_HOME, false)) {
            prefs.edit().putBoolean(KEY_ASKED_HOME, true).apply()
            requestDefaultHome(fromButton = false)
        }
    }

    private fun refreshDefaultHome() {
        val held = runCatching { roleManager.isRoleHeld(RoleManager.ROLE_HOME) }.getOrDefault(false)
        _isDefaultHome.value = held
        EventLog.logIfChanged("default-home", Tag.LIFE, "default home app: ${if (held) "Homeslice" else "another launcher"}")
    }

    private fun requestDefaultHome(fromButton: Boolean) {
        homeRequestFromButton = fromButton
        val available = runCatching { roleManager.isRoleAvailable(RoleManager.ROLE_HOME) }.getOrDefault(false)
        EventLog.log(Tag.LIFE, "asking to become default home (role available=$available, from button=$fromButton)")
        if (!available) {
            if (fromButton) openHomeSettings()
            return
        }
        runCatching { homeRoleRequest.launch(roleManager.createRequestRoleIntent(RoleManager.ROLE_HOME)) }
            .onFailure {
                EventLog.log(Tag.ERR, "home role request failed: $it")
                if (fromButton) openHomeSettings()
            }
    }

    private fun openHomeSettings() {
        EventLog.log(Tag.LIFE, "opening Default home app settings")
        runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
            .recoverCatching { startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) }
            .onFailure { EventLog.log(Tag.ERR, "couldn't open home settings: $it") }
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

    override fun onStart() {
        super.onStart()
        EventLog.log(Tag.LIFE, "start")
        runCatching { (application as LauncherApp).widgetHost.startListening() }
            .onFailure { EventLog.log(Tag.ERR, "widget host failed to start: $it") }
    }
    override fun onResume() {
        super.onResume()
        EventLog.log(Tag.LIFE, "resume")
        logWindowMetrics("resume")
        refreshDefaultHome()
        com.pridgey.homeslice.update.Updater.checkIfDue(this)
        // If notification access is on but the listener isn't connected (e.g. after an update), ask for it again.
        if (com.pridgey.homeslice.media.NowPlaying.hasAccess(this) && com.pridgey.homeslice.media.NowPlaying.track.value == null) {
            runCatching {
                android.service.notification.NotificationListenerService.requestRebind(
                    android.content.ComponentName(this, com.pridgey.homeslice.media.MediaListener::class.java),
                )
            }
        }
    }
    override fun onPause() { super.onPause(); EventLog.log(Tag.LIFE, "pause") }
    override fun onStop() {
        super.onStop()
        EventLog.log(Tag.LIFE, "stop")
        runCatching { (application as LauncherApp).widgetHost.stopListening() }
    }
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

    private companion object {
        const val KEY_ASKED_HOME = "asked_default_home"
        const val REQUEST_CONFIGURE_WIDGET = 4021
        const val REQUEST_RECONFIGURE_WIDGET = 4022
    }
}
