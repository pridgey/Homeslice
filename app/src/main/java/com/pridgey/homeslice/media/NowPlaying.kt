package com.pridgey.homeslice.media

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Exists only so Android lets Homeslice see which app is playing media (the media session list
 * is gated behind notification access). Homeslice doesn't read or keep any notifications.
 */
class MediaListener : NotificationListenerService() {
    override fun onListenerConnected() {
        NowPlaying.start(applicationContext)
    }

    override fun onListenerDisconnected() {
        NowPlaying.stop()
    }
}

/**
 * What's playing right now, from the most relevant media session: the one that's playing, or
 * else the one paused most recently. Null when nothing is.
 */
object NowPlaying {
    data class Track(
        val title: String,
        val artist: String?,
        val art: Bitmap?,
        val packageName: String,
        val playing: Boolean,
        val positionMs: Long,
        val positionAt: Long,
        val speed: Float,
        val durationMs: Long,
        val canSkip: Boolean,
        val canGoBack: Boolean,
    ) {
        /** Where playback is now, extrapolated from the last report. */
        fun position(now: Long = SystemClock.elapsedRealtime()): Long {
            if (!playing) return positionMs
            val p = positionMs + ((now - positionAt) * speed).toLong()
            return if (durationMs > 0) p.coerceIn(0, durationMs) else p.coerceAtLeast(0)
        }
    }

    private val _track = MutableStateFlow<Track?>(null)
    val track: StateFlow<Track?> = _track

    private val main = Handler(Looper.getMainLooper())
    private var manager: MediaSessionManager? = null
    private var component: ComponentName? = null
    private var controller: MediaController? = null
    private var sessionsListener: MediaSessionManager.OnActiveSessionsChangedListener? = null

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onSessionDestroyed() = refresh()
    }

    fun hasAccess(context: Context): Boolean {
        val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: return false
        val mine = ComponentName(context, MediaListener::class.java)
        return flat.split(':').any { ComponentName.unflattenFromString(it) == mine }
    }

    fun accessIntent(context: Context): android.content.Intent {
        val mine = ComponentName(context, MediaListener::class.java)
        return android.content.Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, mine.flattenToString())
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun start(context: Context) = main.post {
        if (manager != null) return@post
        val m = context.getSystemService(MediaSessionManager::class.java) ?: return@post
        val c = ComponentName(context, MediaListener::class.java)
        val l = MediaSessionManager.OnActiveSessionsChangedListener { refresh() }
        runCatching { m.addOnActiveSessionsChangedListener(l, c, main) }.onFailure { return@post }
        manager = m
        component = c
        sessionsListener = l
        refresh()
    }

    fun stop() = main.post {
        sessionsListener?.let { l -> runCatching { manager?.removeOnActiveSessionsChangedListener(l) } }
        controller?.unregisterCallback(callback)
        controller = null
        manager = null
        sessionsListener = null
        _track.value = null
    }

    private fun refresh() {
        val m = manager ?: return
        val sessions = runCatching { m.getActiveSessions(component) }.getOrDefault(emptyList())
        val best = sessions.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: sessions.filter { it.metadata != null }.maxByOrNull { it.playbackState?.lastPositionUpdateTime ?: 0L }
        if (best?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(callback)
            controller = best
            best?.registerCallback(callback, main)
        }
        publish()
    }

    private fun publish() {
        val c = controller
        val meta = c?.metadata
        val state = c?.playbackState
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        if (c == null || title.isNullOrBlank() || state == null ||
            state.state == PlaybackState.STATE_STOPPED || state.state == PlaybackState.STATE_NONE || state.state == PlaybackState.STATE_ERROR
        ) {
            _track.value = null
            return
        }
        val meta = meta ?: return
        val playing = state.state == PlaybackState.STATE_PLAYING || state.state == PlaybackState.STATE_BUFFERING
        _track.value = Track(
            title = title,
            artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
            art = meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: meta.getBitmap(MediaMetadata.METADATA_KEY_ART)
                ?: meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
            packageName = c.packageName,
            playing = playing,
            positionMs = state.position,
            positionAt = state.lastPositionUpdateTime.takeIf { it > 0 } ?: SystemClock.elapsedRealtime(),
            speed = state.playbackSpeed.takeIf { it > 0f } ?: 1f,
            durationMs = meta.getLong(MediaMetadata.METADATA_KEY_DURATION),
            canSkip = state.actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L,
            canGoBack = state.actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L,
        )
    }

    fun playPause() {
        val c = controller ?: return
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
    }

    fun next() = controller?.transportControls?.skipToNext()
    fun previous() = controller?.transportControls?.skipToPrevious()
    fun seekTo(ms: Long) = controller?.transportControls?.seekTo(ms)

    /** Opens the player: its own "now playing" screen if it offers one, else the app. */
    fun open(context: Context) {
        val c = controller ?: return
        val pi: PendingIntent? = c.sessionActivity
        val opened = pi != null && runCatching {
            val opts = android.app.ActivityOptions.makeBasic()
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                opts.setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
            }
            pi.send(context, 0, null, null, null, null, opts.toBundle())
        }.isSuccess
        if (!opened) {
            context.packageManager.getLaunchIntentForPackage(c.packageName)?.let {
                runCatching { context.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
    }
}
