package com.pridgey.homeslice.wallpaper

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.app.WallpaperManager
import org.json.JSONArray
import org.json.JSONObject

/** What a wallpaper in the playlist is. */
enum class WallpaperKind { PHOTO, VIDEO, SCENE }

/** Built-in animated scenes, drawn by shaders. All original. */
enum class Scene(val label: String) {
    AURORA("Aurora"),
    WAVES("Waves"),
    BLOBS("Lava"),
    MESH("Drift"),
    STARS("Stars"),
}

/** Colour sets for scenes. SYSTEM follows the phone's Material You accent colours. */
enum class Palette(val label: String, val colors: IntArray) {
    SYSTEM("Your colours", intArrayOf()),
    DUSK("Dusk", intArrayOf(0xFF1B1035.toInt(), 0xFF7A2E8E.toInt(), 0xFFFF7A59.toInt())),
    OCEAN("Ocean", intArrayOf(0xFF031B34.toInt(), 0xFF0F6E8C.toInt(), 0xFF6FE3D4.toInt())),
    FOREST("Forest", intArrayOf(0xFF0B1F14.toInt(), 0xFF2F6B3F.toInt(), 0xFFC7E59A.toInt())),
    EMBER("Ember", intArrayOf(0xFF1A0A06.toInt(), 0xFF9C2B12.toInt(), 0xFFFFB347.toInt())),
    MONO("Mono", intArrayOf(0xFF0E0E10.toInt(), 0xFF3A3A40.toInt(), 0xFFBDBDC4.toInt())),
}

data class WallpaperItem(
    val id: Long,
    val kind: WallpaperKind,
    /** Content URI for photos and videos. */
    val uri: String? = null,
    val scene: Scene? = null,
    val palette: Palette = Palette.SYSTEM,
) {
    val title: String
        get() = when (kind) {
            WallpaperKind.PHOTO -> "Photo"
            WallpaperKind.VIDEO -> "Video"
            WallpaperKind.SCENE -> "${scene?.label ?: "Scene"} · ${palette.label}"
        }

    fun toJson() = JSONObject().apply {
        put("id", id)
        put("kind", kind.name)
        uri?.let { put("uri", it) }
        scene?.let { put("scene", it.name) }
        put("palette", palette.name)
    }

    companion object {
        fun fromJson(o: JSONObject): WallpaperItem? = runCatching {
            WallpaperItem(
                id = o.getLong("id"),
                kind = WallpaperKind.valueOf(o.getString("kind")),
                uri = o.optString("uri").ifEmpty { null },
                scene = o.optString("scene").ifEmpty { null }?.let { runCatching { Scene.valueOf(it) }.getOrNull() },
                palette = runCatching { Palette.valueOf(o.optString("palette", "SYSTEM")) }.getOrDefault(Palette.SYSTEM),
            )
        }.getOrNull()
    }
}

object WallpaperPlaylist {
    fun parse(json: String): List<WallpaperItem> = runCatching {
        val a = JSONArray(json)
        (0 until a.length()).mapNotNull { WallpaperItem.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    fun encode(items: List<WallpaperItem>): String = JSONArray().apply { items.forEach { put(it.toJson()) } }.toString()

    /** Shown when the playlist is empty, so the wallpaper is never blank. */
    val DEFAULT = WallpaperItem(id = 0, kind = WallpaperKind.SCENE, scene = Scene.AURORA, palette = Palette.SYSTEM)

    fun component(context: Context) = ComponentName(context, HomesliceWallpaperService::class.java)

    /** Whether Homeslice's live wallpaper is the one the phone is using. */
    fun isActive(context: Context): Boolean =
        runCatching { WallpaperManager.getInstance(context).wallpaperInfo?.component == component(context) }.getOrDefault(false)

    /**
     * Opens whatever screen this phone has for setting a live wallpaper, trying the direct
     * preview first, then the live wallpaper list. Returns false if there's none (HyperOS
     * often ships without them).
     */
    fun openPicker(context: Context): Boolean {
        val attempts = listOf(
            "live wallpaper preview" to chooserIntent(context),
            "live wallpaper list" to Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        for ((name, intent) in attempts) {
            val ok = runCatching { context.startActivity(intent) }
            com.pridgey.homeslice.log.EventLog.log(
                com.pridgey.homeslice.log.EventLog.Tag.WALL,
                "open $name: ${if (ok.isSuccess) "opened" else ok.exceptionOrNull()?.javaClass?.simpleName}",
            )
            if (ok.isSuccess) return true
        }
        return false
    }

    /** Opens the system screen that previews and sets Homeslice's live wallpaper. */
    fun chooserIntent(context: Context): Intent =
        Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component(context))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Moves to the next wallpaper in the playlist; the wallpaper picks the change up itself. */
    fun advance(settings: com.pridgey.homeslice.settings.LauncherSettings, why: String) {
        val list = parse(settings.wallpaperItems.value)
        if (list.size < 2) return
        val index = settings.wallpaperIndex.value.mod(list.size)
        val next = if (settings.wallpaperShuffle.value) (list.indices - index).random() else (index + 1) % list.size
        com.pridgey.homeslice.log.EventLog.log(
            com.pridgey.homeslice.log.EventLog.Tag.WALL,
            "changing wallpaper ($why): ${index + 1} → ${next + 1} of ${list.size}",
        )
        settings.wallpaperChangedAt.set(System.currentTimeMillis().toString())
        settings.wallpaperIndex.set(next)
    }

    /** Commands the launcher sends the wallpaper (WallpaperManager.sendWallpaperCommand). */
    const val CMD_FOLD = "com.pridgey.homeslice.FOLD"      // z = 1 unfolded, 0 folded
    const val CMD_DRAWER = "com.pridgey.homeslice.DRAWER"  // x = drawer progress 0..1
    const val CMD_NEXT = "com.pridgey.homeslice.NEXT"      // show the next wallpaper now
}
