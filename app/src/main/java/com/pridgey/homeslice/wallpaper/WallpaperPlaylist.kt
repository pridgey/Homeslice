package com.pridgey.homeslice.wallpaper

import org.json.JSONArray
import org.json.JSONObject

/** What a wallpaper in the playlist is. */
enum class WallpaperKind { PHOTO, VIDEO, SCENE, SOURCE }

/** Where a SOURCE wallpaper gets its photos. Each refreshes on its own schedule. */
enum class SourceKind(val label: String, val blurb: String) {
    ON_THIS_DAY("On this day", "Your own photos from this date in past years"),
    BING("Bing daily", "Bing's photo of the day, from around the world"),
    APOD("NASA picture of the day", "Astronomy Picture of the Day"),
    UNSPLASH("Unsplash", "Photos for a search term (needs a free access key)"),
    REDDIT("Reddit", "Top image posts from a subreddit this week"),
    IMMICH("Immich", "An album from your Immich server"),
}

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
    /** Its own look, or null to use the shared one. */
    val look: Look? = null,
    // ---- SOURCE ----
    val source: SourceKind? = null,
    /** The subreddit, Unsplash search, or Immich album id. */
    val query: String? = null,
    /** Immich server address, and the album's name for display. */
    val server: String? = null,
    val albumName: String? = null,
    /** Unsplash access key or Immich API key. */
    val key: String? = null,
    /** Minutes between new photos; 0 = a new one each time it comes up. */
    val refresh: Int = 1440,
) {
    val title: String
        get() = when (kind) {
            WallpaperKind.PHOTO -> "Photo"
            WallpaperKind.VIDEO -> "Video"
            WallpaperKind.SCENE -> "${scene?.label ?: "Scene"} · ${palette.label}"
            WallpaperKind.SOURCE -> when (source) {
                SourceKind.REDDIT -> "r/${query.orEmpty()}"
                SourceKind.UNSPLASH -> "Unsplash · ${query.orEmpty()}"
                SourceKind.IMMICH -> "Immich · ${albumName ?: "album"}"
                else -> source?.label ?: "Source"
            }
        }

    fun toJson() = JSONObject().apply {
        put("id", id)
        put("kind", kind.name)
        uri?.let { put("uri", it) }
        scene?.let { put("scene", it.name) }
        put("palette", palette.name)
        look?.let { put("look", it.toJson()) }
        source?.let { put("source", it.name) }
        query?.let { put("query", it) }
        server?.let { put("server", it) }
        albumName?.let { put("album", it) }
        key?.let { put("key", it) }
        if (kind == WallpaperKind.SOURCE) put("refresh", refresh)
    }

    companion object {
        fun fromJson(o: JSONObject): WallpaperItem? = runCatching {
            WallpaperItem(
                id = o.getLong("id"),
                kind = WallpaperKind.valueOf(o.getString("kind")),
                uri = o.optString("uri").ifEmpty { null },
                scene = o.optString("scene").ifEmpty { null }?.let { runCatching { Scene.valueOf(it) }.getOrNull() },
                palette = runCatching { Palette.valueOf(o.optString("palette", "SYSTEM")) }.getOrDefault(Palette.SYSTEM),
                look = o.optJSONObject("look")?.let { Look.fromJson(it) },
                source = o.optString("source").ifEmpty { null }?.let { runCatching { SourceKind.valueOf(it) }.getOrNull() },
                query = o.optString("query").ifEmpty { null },
                server = o.optString("server").ifEmpty { null },
                albumName = o.optString("album").ifEmpty { null },
                key = o.optString("key").ifEmpty { null },
                refresh = o.optInt("refresh", 1440),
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

    // ---- editing (used by settings, the library and sharing) ----

    private fun save(settings: com.pridgey.homeslice.settings.LauncherSettings, list: List<WallpaperItem>, showingId: Long?) {
        settings.wallpaperItems.set(encode(list))
        // Keep the same wallpaper on screen if it's still there.
        val i = list.indexOfFirst { it.id == showingId }
        if (i >= 0) settings.wallpaperIndex.set(i) else settings.wallpaperIndex.set(settings.wallpaperIndex.value.coerceIn(0, (list.size - 1).coerceAtLeast(0)))
    }

    private fun showingId(settings: com.pridgey.homeslice.settings.LauncherSettings, list: List<WallpaperItem>): Long? =
        list.getOrNull(settings.wallpaperIndex.value.mod(list.size.coerceAtLeast(1)))?.id

    /** Adds photos and videos (by URI) or ready-made items; returns the new items. */
    fun add(settings: com.pridgey.homeslice.settings.LauncherSettings, new: List<WallpaperItem>, showFirst: Boolean = false): List<WallpaperItem> {
        if (new.isEmpty()) return new
        val list = parse(settings.wallpaperItems.value)
        var id = (list.maxOfOrNull { it.id } ?: 0L) + 1
        val stamped = new.map { it.copy(id = id++) }
        val showing = if (showFirst || list.isEmpty()) stamped.first().id else showingId(settings, list)
        save(settings, list + stamped, showing)
        if (showFirst) settings.wallpaperChangedAt.set(System.currentTimeMillis().toString())
        com.pridgey.homeslice.log.EventLog.log(com.pridgey.homeslice.log.EventLog.Tag.WALL, "added ${stamped.size} to the playlist (now ${list.size + stamped.size})")
        return stamped
    }

    fun addMedia(settings: com.pridgey.homeslice.settings.LauncherSettings, uris: List<android.net.Uri>, video: (android.net.Uri) -> Boolean, showFirst: Boolean = false) =
        add(settings, uris.map { WallpaperItem(0, if (video(it)) WallpaperKind.VIDEO else WallpaperKind.PHOTO, uri = it.toString()) }, showFirst)

    /** Removes items, deleting any files that were copied into Homeslice for them. */
    fun remove(context: android.content.Context, settings: com.pridgey.homeslice.settings.LauncherSettings, ids: Set<Long>) {
        val list = parse(settings.wallpaperItems.value)
        val showing = showingId(settings, list)
        list.filter { it.id in ids }.forEach { com.pridgey.homeslice.ui.MediaThumbs.deleteIfCopied(context, it.uri) }
        WallpaperSources.forget(context, ids)
        save(settings, list.filterNot { it.id in ids }, showing)
    }

    /** Moves items to the start (or end) of the playlist, keeping their order. */
    fun move(settings: com.pridgey.homeslice.settings.LauncherSettings, ids: Set<Long>, toStart: Boolean) {
        val list = parse(settings.wallpaperItems.value)
        val showing = showingId(settings, list)
        val (moved, rest) = list.partition { it.id in ids }
        save(settings, if (toStart) moved + rest else rest + moved, showing)
    }

    /** Sets one item's own look (null goes back to the shared look). */
    fun setLook(settings: com.pridgey.homeslice.settings.LauncherSettings, id: Long, look: Look?) {
        val list = parse(settings.wallpaperItems.value)
        settings.wallpaperItems.set(encode(list.map { if (it.id == id) it.copy(look = look) else it }))
    }

    /** Gives every item the colour part of [look] (each keeps its own framing). */
    fun applyLookToAll(settings: com.pridgey.homeslice.settings.LauncherSettings, look: Look) {
        val list = parse(settings.wallpaperItems.value)
        settings.wallpaperItems.set(encode(list.map { item -> item.copy(look = look.colourOnly().copy(frames = item.look?.frames.orEmpty())) }))
        settings.wallpaperLook.set(look.colourOnly().toJson().toString())
    }

    fun replace(settings: com.pridgey.homeslice.settings.LauncherSettings, item: WallpaperItem) {
        val list = parse(settings.wallpaperItems.value)
        settings.wallpaperItems.set(encode(list.map { if (it.id == item.id) item else it }))
    }

    fun showNow(settings: com.pridgey.homeslice.settings.LauncherSettings, id: Long) {
        val i = parse(settings.wallpaperItems.value).indexOfFirst { it.id == id }
        if (i < 0) return
        settings.wallpaperChangedAt.set(System.currentTimeMillis().toString())
        settings.wallpaperIndex.set(i)
    }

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

    /** Commands the launcher sends the wallpaper player. */
    const val CMD_FOLD = "com.pridgey.homeslice.FOLD"      // z = 1 unfolded, 0 folded
    const val CMD_DRAWER = "com.pridgey.homeslice.DRAWER"  // x = drawer progress 0..1
    const val CMD_LOOK = "com.pridgey.homeslice.LOOK" // extras: id, look (JSON; absent ends the preview)
    const val CMD_PAN = "com.pridgey.homeslice.PAN" // extras: pan (-1..1, or NaN for none)
    const val CMD_FOLD_BLUR = "com.pridgey.homeslice.FOLD_BLUR" // extras: strength, hinge, side
    const val CMD_NEXT = "com.pridgey.homeslice.NEXT"      // show the next wallpaper now
}
