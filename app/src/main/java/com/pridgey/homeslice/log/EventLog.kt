package com.pridgey.homeslice.log

import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * One log for everything the launcher observes. Each entry goes to three places:
 * logcat (tag "Homeslice"), an in-memory buffer the in-app viewer shows, and a
 * per-session file under files/logs that the debug panel can export.
 */
object EventLog {

    enum class Tag {
        LIFE,    // activity and app lifecycle
        CONFIG,  // configuration and window metrics
        FOLD,    // Jetpack WindowManager fold / hinge reports
        INSETS,  // system bars, cutout, keyboard
        WIN,     // raw window list from the accessibility service
        A11Y,    // accessibility service state
        LAYOUT,  // what the launcher decided to do with its space
        APPS,    // app list and package changes
        LAUNCH,  // apps and shortcuts launched
        NAV,     // gesture navigation and the button bar
        WALL,    // live wallpaper
        SETTING, // debug settings toggled
        MARK,    // markers you add by hand
        ERR,     // failures and crashes
    }

    data class Entry(val time: Long, val tag: Tag, val message: String) {
        val timeText: String get() = TIME.format(Instant.ofEpochMilli(time))
        fun format(): String = "$timeText  ${tag.name.padEnd(7)} $message"
    }

    private val TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault())
    private val FILE_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.systemDefault())
    private const val MAX_IN_MEMORY = 3000
    private const val MAX_SESSION_FILES = 10

    private val buffer = ArrayDeque<Entry>()
    private val _version = MutableStateFlow(0L)
    /** Bumps on every new entry. The log viewer watches this and copies the buffer only then. */
    val version: StateFlow<Long> = _version

    fun snapshot(): List<Entry> = synchronized(buffer) { buffer.toList() }

    private val lastByKey = ConcurrentHashMap<String, String>()
    private val writer = Executors.newSingleThreadExecutor { r ->
        Thread(r, "event-log").apply { isDaemon = true }
    }

    @Volatile
    var sessionFile: File? = null
        private set

    fun init(context: Context) {
        val dir = File(context.filesDir, "logs").apply { mkdirs() }
        dir.listFiles { f -> f.name.endsWith(".log") }
            ?.sortedByDescending { it.name }
            ?.drop(MAX_SESSION_FILES - 1)
            ?.forEach { it.delete() }
        sessionFile = File(dir, "session-${FILE_STAMP.format(Instant.now())}.log")
        log(
            Tag.LIFE,
            "session start · ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}) · " +
                "Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT} · build ${Build.DISPLAY}",
        )
    }

    fun log(tag: Tag, message: String) {
        val entry = record(tag, message)
        val file = sessionFile ?: return
        writer.execute { runCatching { file.appendText(entry.format() + "\n") } }
    }

    /**
     * Copies this session's log into Downloads/Homeslice (no permission needed on Android 10+).
     * Runs on the writer thread so every line logged before the tap is included.
     */
    fun saveToDownloads(context: Context, onDone: (String?) -> Unit) {
        val file = sessionFile ?: return onDone(null)
        log(Tag.LIFE, "saving ${file.name} to Downloads")
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        writer.execute {
            val saved = runCatching {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Downloads.DISPLAY_NAME, "homeslice-${file.name}")
                    put(android.provider.MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(android.provider.MediaStore.Downloads.RELATIVE_PATH, "Download/Homeslice")
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("couldn't create the file")
                resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                    ?: error("couldn't open the file")
                "Download/Homeslice/homeslice-${file.name}"
            }
            saved.exceptionOrNull()?.let { record(Tag.ERR, "saving log failed: $it") }
            main.post { onDone(saved.getOrNull()) }
        }
    }

    /** True when [value] differs from the last value seen under [key]. */
    fun changed(key: String, value: String): Boolean = lastByKey.put(key, value) != value

    /** Logs only when the message for [key] differs from the last one logged under it. */
    fun logIfChanged(key: String, tag: Tag, message: String) {
        if (changed(key, message)) log(tag, message)
    }

    /** Writes to the file synchronously. Only for moments the process may die right after. */
    fun logNow(tag: Tag, message: String) {
        val entry = record(tag, message)
        runCatching { sessionFile?.appendText(entry.format() + "\n") }
    }

    /** Clears the on-screen buffer. The session file keeps everything. */
    fun clearMemory() {
        synchronized(buffer) {
            buffer.clear()
            _version.value += 1
        }
    }

    private fun record(tag: Tag, message: String): Entry {
        val entry = Entry(System.currentTimeMillis(), tag, message)
        Log.d("Homeslice", "${tag.name} $message")
        synchronized(buffer) {
            buffer.addLast(entry)
            while (buffer.size > MAX_IN_MEMORY) buffer.removeFirst()
            _version.value += 1
        }
        return entry
    }
}
