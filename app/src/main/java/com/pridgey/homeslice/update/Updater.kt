package com.pridgey.homeslice.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.SystemClock
import com.pridgey.homeslice.log.EventLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Keeps Homeslice up to date from its GitHub releases: checks for a newer build (by the build
 * number in the tag, v0.1.N), downloads its APK, and hands it to Android's installer. After the
 * first update you approve, Android lets later ones install without asking.
 */
object Updater {
    private const val REPO = "pridgey/Homeslice"
    private const val CHECK_EVERY_MS = 6 * 60 * 60 * 1000L

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data class UpToDate(val version: String) : State
        data class Available(val release: Release) : State
        data class Downloading(val release: Release, val progress: Float) : State
        data class Installing(val release: Release) : State
        data class Failed(val message: String, val release: Release?) : State
    }

    data class Release(val build: Int, val name: String, val notes: String, val apkUrl: String, val size: Long)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state
    private var job: Job? = null
    private var lastCheck = 0L

    fun currentBuild(context: Context): Int = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else @Suppress("DEPRECATION") info.versionCode
    }.getOrDefault(0)

    fun currentName(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()

    /** A quiet check, at most every few hours (called when the home screen comes up). */
    fun checkIfDue(context: Context) {
        if (SystemClock.elapsedRealtime() - lastCheck < CHECK_EVERY_MS && lastCheck != 0L) return
        check(context, quiet = true)
    }

    fun check(context: Context, quiet: Boolean = false) {
        if (job?.isActive == true) return
        val app = context.applicationContext
        job = scope.launch {
            if (!quiet) _state.value = State.Checking
            lastCheck = SystemClock.elapsedRealtime()
            val result = runCatching { latest() }
            val release = result.getOrNull()
            _state.value = when {
                release == null -> if (quiet) _state.value else State.Failed(result.exceptionOrNull()?.message ?: "Couldn't reach GitHub", null)
                release.build > currentBuild(app) -> State.Available(release)
                else -> State.UpToDate(currentName(app))
            }
            if (release != null) EventLog.log(EventLog.Tag.LIFE, "update check: latest ${release.name}, have ${currentName(app)}")
        }
    }

    private fun latest(): Release {
        val c = URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "Homeslice")
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        if (c.responseCode != 200) error("GitHub answered ${c.responseCode}")
        val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        val tag = o.getString("tag_name")
        val build = tag.substringAfterLast('.').toIntOrNull() ?: error("Unrecognised release $tag")
        val assets = o.getJSONArray("assets")
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.getString("name").endsWith(".apk") }
            ?: error("Release $tag has no APK")
        return Release(
            build = build,
            name = tag.removePrefix("v"),
            notes = o.optString("body").trim(),
            apkUrl = apk.getString("browser_download_url"),
            size = apk.optLong("size"),
        )
    }

    /** Downloads [release] and starts the install. */
    fun install(context: Context, release: Release) {
        if (job?.isActive == true) return
        val app = context.applicationContext
        job = scope.launch {
            try {
                _state.value = State.Downloading(release, 0f)
                val dir = File(app.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                val file = File(dir, "homeslice-${release.name}.apk")
                var url = URL(release.apkUrl)
                var c: HttpURLConnection
                var hops = 0
                while (true) {
                    c = url.openConnection() as HttpURLConnection
                    c.instanceFollowRedirects = false
                    c.setRequestProperty("User-Agent", "Homeslice")
                    c.connectTimeout = 15_000
                    c.readTimeout = 30_000
                    val code = c.responseCode
                    if (code in 300..399 && hops++ < 5) {
                        url = URL(url, c.getHeaderField("Location"))
                        continue
                    }
                    if (code != 200) error("Download failed ($code)")
                    break
                }
                val total = c.contentLengthLong.takeIf { it > 0 } ?: release.size
                c.inputStream.use { input ->
                    file.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var lastReport = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0 && done - lastReport > 256 * 1024) {
                                lastReport = done
                                _state.value = State.Downloading(release, (done.toFloat() / total).coerceIn(0f, 1f))
                            }
                        }
                    }
                }
                _state.value = State.Installing(release)
                startSession(app, file)
                EventLog.log(EventLog.Tag.LIFE, "update: installing ${release.name}")
            } catch (e: Exception) {
                EventLog.log(EventLog.Tag.ERR, "update failed: $e")
                _state.value = State.Failed(e.message ?: "Update failed", release)
            }
        }
    }

    private fun startSession(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("homeslice.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(context, InstallResultReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
        }
    }

    internal fun installFinished(ok: Boolean, message: String?) {
        val release = (_state.value as? State.Installing)?.release
        _state.value = if (ok) State.Idle else State.Failed(message ?: "Android didn't install the update", release)
    }

    /** Cancelled by the user at Android's prompt: offer it again. */
    internal fun installCancelled() {
        val release = (_state.value as? State.Installing)?.release
        _state.value = if (release != null) State.Available(release) else State.Idle
    }
}

/** Android's answer to an install: ask the user when it must, otherwise report how it went. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { runCatching { context.startActivity(it) } }
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.installFinished(true, null)
            PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.installCancelled()
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                EventLog.log(EventLog.Tag.ERR, "update install failed ($status): $msg")
                Updater.installFinished(false, msg)
            }
        }
    }
}
