package com.pridgey.homeslice.wallpaper

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import com.pridgey.homeslice.log.EventLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Photo sources for the wallpaper playlist: each SOURCE item keeps its latest picture in app
 * storage, with a caption (title, photographer, "3 years ago today"), and fetches a new one
 * when it's due. The player shows whatever is stored, so a source always appears instantly.
 */
object WallpaperSources {
    /** What to show for [item] in thumbnails: its own file, or a source's latest picture. */
    fun displayUri(context: Context, item: WallpaperItem): String? =
        if (item.kind == WallpaperKind.SOURCE) current(context, item)?.path?.let { Uri.fromFile(File(it)).toString() } else item.uri

    data class Shot(val path: String, val caption: String?, val at: Long, val url: String?, val day: String)

    /** The id of a source that just fetched a new picture (the player and settings follow). */
    val updated = MutableStateFlow<Long?>(null)
    /** The last thing that went wrong per source (cleared when it next works), for settings to show. */
    val errors = MutableStateFlow<Map<Long, String>>(emptyMap())

    private val locks = HashMap<Long, Mutex>()
    private fun lock(id: Long) = synchronized(locks) { locks.getOrPut(id) { Mutex() } }

    private fun prefs(c: Context) = c.getSharedPreferences("wall_sources", Context.MODE_PRIVATE)
    private fun dir(c: Context) = File(c.filesDir, "wall_sources").apply { mkdirs() }

    fun current(context: Context, item: WallpaperItem): Shot? {
        val o = prefs(context).getString(item.id.toString(), null)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        val path = o.optString("path")
        if (!File(path).exists()) return null
        // A changed search, subreddit or album means the stored picture is stale.
        if (o.optString("key") != keyOf(item)) return null
        return Shot(path, o.optString("caption").ifEmpty { null }, o.optLong("at"), o.optString("url").ifEmpty { null }, o.optString("day"))
    }

    private fun keyOf(item: WallpaperItem) = "${item.source}|${item.query}|${item.server}"

    /** Whether it's time for a new picture. NASA and Bing (daily) change with the date. */
    fun due(item: WallpaperItem, shot: Shot?): Boolean {
        if (shot == null) return true
        val today = LocalDate.now().toString()
        return when {
            item.source == SourceKind.APOD -> shot.day != today
            item.source == SourceKind.BING && item.refresh >= 1440 -> shot.day != today
            item.refresh <= 0 -> System.currentTimeMillis() - shot.at > 60_000
            else -> System.currentTimeMillis() - shot.at >= item.refresh * 60_000L
        }
    }

    /** Fetches a new picture for [item]; returns it (or the old one if fetching failed). */
    suspend fun refresh(context: Context, item: WallpaperItem, notify: Boolean = true): Shot? = withContext(Dispatchers.IO) {
        lock(item.id).withLock {
            val old = current(context, item)
            val result = runCatching { fetch(context, item, old) }
            result.exceptionOrNull()?.let {
                EventLog.log(EventLog.Tag.WALL, "source ${item.title}: $it")
                val why = when (it) {
                    is java.net.UnknownHostException, is java.net.ConnectException, is java.net.SocketTimeoutException -> "Couldn't connect. Check your internet connection."
                    else -> it.message?.replaceFirstChar { c -> c.uppercase() } ?: "Something went wrong."
                }
                errors.value = errors.value + (item.id to why)
            }
            val next = result.getOrNull() ?: run {
                if (result.isSuccess) errors.value = errors.value + (item.id to "Nothing new to show right now.")
                return@withLock old
            }
            errors.value = errors.value - item.id
            if (next.path != old?.path) old?.path?.let { File(it).delete() }
            prefs(context).edit().putString(
                item.id.toString(),
                JSONObject().put("path", next.path).put("caption", next.caption ?: "").put("at", next.at)
                    .put("url", next.url ?: "").put("day", next.day).put("key", keyOf(item)).toString(),
            ).apply()
            EventLog.log(EventLog.Tag.WALL, "source ${item.title}: new picture${next.caption?.let { " ($it)" } ?: ""}")
            if (notify && next.path != old?.path) updated.value = item.id
            next
        }
    }

    fun forget(context: Context, ids: Collection<Long>) {
        val p = prefs(context)
        ids.forEach { id ->
            p.getString(id.toString(), null)?.let { runCatching { File(JSONObject(it).optString("path")).delete() } }
            p.edit().remove(id.toString()).apply()
        }
    }

    private fun stamp(path: String, caption: String?, url: String?) =
        Shot(path, caption, System.currentTimeMillis(), url, LocalDate.now().toString())

    private fun newFile(c: Context, item: WallpaperItem) = File(dir(c), "${item.id}_${System.currentTimeMillis()}.jpg")

    private fun fetch(c: Context, item: WallpaperItem, old: Shot?): Shot? = when (item.source) {
        SourceKind.ON_THIS_DAY -> onThisDay(c, item, old)
        SourceKind.BING -> {
            val o = JSONObject(get("https://www.bing.com/HPImageArchive.aspx?format=js&idx=0&n=8&mkt=en-US"))
            val images = o.optJSONArray("images") ?: JSONArray()
            val list = (0 until images.length()).map { images.getJSONObject(it) }
            val pick = if (item.refresh >= 1440) list.firstOrNull() else list.filter { it.optString("urlbase") != old?.url }.randomOrNull()
            pick?.let { p ->
                val base = p.optString("urlbase")
                // UHD has the most room for framing on a big screen.
                val caption = p.optString("title").ifBlank { p.optString("copyright") }.ifBlank { null }
                download(c, item, "https://www.bing.com${base}_UHD.jpg", caption, base, old)
            }
        }
        SourceKind.APOD -> {
            val o = JSONObject(get("https://api.nasa.gov/planetary/apod?api_key=DEMO_KEY&thumbs=true"))
            val url = if (o.optString("media_type") == "image") o.optString("hdurl").ifBlank { o.optString("url") } else o.optString("thumbnail_url")
            url.ifBlank { null }?.let { download(c, item, it, o.optString("title").ifBlank { null }, it, old) }
        }
        SourceKind.UNSPLASH -> {
            val key = item.key?.trim().orEmpty()
            require(key.isNotBlank()) { "needs an Unsplash access key" }
            val q = URLEncoder.encode(item.query?.ifBlank { null } ?: "nature", "UTF-8")
            val o = JSONObject(get("https://api.unsplash.com/photos/random?query=$q&content_filter=high", mapOf("Authorization" to "Client-ID $key")))
            val url = o.getJSONObject("urls").optString("raw").ifBlank { null }?.let { "$it&w=2800&q=85&fm=jpg" }
                ?: o.getJSONObject("urls").getString("full")
            val who = o.optJSONObject("user")?.optString("name")?.ifBlank { null }
            download(c, item, url, who?.let { "Photo by $it on Unsplash" }, url, old)
        }
        SourceKind.REDDIT -> {
            val sub = item.query?.trim()?.removePrefix("r/")?.ifBlank { null } ?: "EarthPorn"
            val o = JSONObject(get("https://www.reddit.com/r/$sub/top.json?t=week&limit=50&raw_json=1"))
            val posts = o.getJSONObject("data").getJSONArray("children").let { a -> (0 until a.length()).map { a.getJSONObject(it).getJSONObject("data") } }
                .filter { d ->
                    val u = d.optString("url")
                    !d.optBoolean("over_18") && (u.endsWith(".jpg") || u.endsWith(".jpeg") || u.endsWith(".png")) && u != old?.url
                }
            posts.randomOrNull()?.let { d -> download(c, item, d.getString("url"), d.optString("title").ifBlank { null }, d.getString("url"), old) }
        }
        SourceKind.IMMICH -> {
            val base = item.server?.trim()?.trimEnd('/').orEmpty()
            val key = item.key?.trim().orEmpty()
            val album = item.query.orEmpty()
            require(base.isNotBlank() && key.isNotBlank() && album.isNotBlank()) { "needs a server, API key and album" }
            val headers = mapOf("x-api-key" to key)
            val o = JSONObject(get("$base/api/albums/$album", headers))
            val assets = o.optJSONArray("assets") ?: JSONArray()
            val asset = (0 until assets.length()).map { assets.getJSONObject(it) }
                .filter { it.optString("type") == "IMAGE" && it.optString("id") != old?.url }.randomOrNull()
            asset?.let { a ->
                val id = a.getString("id")
                download(c, item, "$base/api/assets/$id/thumbnail?size=preview", item.albumName, id, old, headers)
            }
        }
        null -> null
    }

    /** One of your own photos from this date in an earlier year (widening to ±3 days if none). */
    private fun onThisDay(c: Context, item: WallpaperItem, old: Shot?): Shot? {
        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        data class M(val uri: Uri, val taken: Long, val days: Long)
        val found = ArrayList<M>()
        c.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_TAKEN, MediaStore.Images.Media.WIDTH, MediaStore.Images.Media.HEIGHT),
            "${MediaStore.Images.Media.DATE_TAKEN} > 0", null, null,
        )?.use { cur ->
            while (cur.moveToNext()) {
                val taken = cur.getLong(1)
                // Skip screenshots and small images: wallpapers want real photos.
                if (maxOf(cur.getInt(2), cur.getInt(3)) in 1 until 1200) continue
                val d = Instant.ofEpochMilli(taken).atZone(zone).toLocalDate()
                if (d.year >= today.year) continue
                val same = runCatching { d.withYear(today.year) }.getOrNull() ?: continue
                val days = kotlin.math.abs(same.toEpochDay() - today.toEpochDay())
                if (days <= 3) found += M(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cur.getLong(0)), taken, days)
            }
        }
        val best = found.minOfOrNull { it.days } ?: return null
        val pick = found.filter { it.days == best && it.uri.toString() != old?.url }.ifEmpty { found.filter { it.days == best } }.randomOrNull() ?: return null
        val f = newFile(c, item)
        saveUpright(c, pick.uri, f)
        val years = today.year - Instant.ofEpochMilli(pick.taken).atZone(zone).year
        val caption = when {
            best == 0L && years == 1 -> "1 year ago today"
            best == 0L -> "$years years ago today"
            years == 1 -> "This week, 1 year ago"
            else -> "This week, $years years ago"
        }
        return stamp(f.absolutePath, caption, pick.uri.toString())
    }

    private fun saveUpright(c: Context, uri: Uri, out: File) {
        val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > 3000) {
                val f = 3000f / longest
                d.setTargetSize((info.size.width * f).toInt(), (info.size.height * f).toInt())
            }
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bmp.recycle()
    }

    private fun download(c: Context, item: WallpaperItem, url: String, caption: String?, id: String?, old: Shot?, headers: Map<String, String> = emptyMap()): Shot {
        // The same picture as now (NASA and Bing repeat all day): keep the file.
        if (old != null && id != null && old.url == id && File(old.path).exists()) return old.copy(caption = caption ?: old.caption)
        val f = newFile(c, item)
        val conn = open(url, headers)
        conn.inputStream.use { input -> f.outputStream().use { input.copyTo(it) } }
        return stamp(f.absolutePath, caption, id)
    }

    private fun open(url: String, headers: Map<String, String>): HttpURLConnection {
        var u = URL(url)
        repeat(5) {
            val c = u.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 12_000
            c.readTimeout = 30_000
            c.setRequestProperty("User-Agent", "Homeslice/1.0 (Android launcher)")
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            val code = c.responseCode
            if (code in 300..399) {
                u = URL(u, c.getHeaderField("Location"))
                c.disconnect()
            } else {
                if (code !in 200..299) error("HTTP $code from ${u.host}")
                return c
            }
        }
        error("too many redirects")
    }

    private fun get(url: String, headers: Map<String, String> = emptyMap()): String =
        open(url, headers).inputStream.bufferedReader().use { it.readText() }

    data class ImmichAlbum(val id: String, val name: String, val count: Int)

    /** The albums on an Immich server, for picking one. */
    suspend fun immichAlbums(server: String, key: String): List<ImmichAlbum> = withContext(Dispatchers.IO) {
        val a = JSONArray(get("${server.trim().trimEnd('/')}/api/albums", mapOf("x-api-key" to key.trim())))
        (0 until a.length()).map { a.getJSONObject(it) }.map { ImmichAlbum(it.getString("id"), it.optString("albumName", "Album"), it.optInt("assetCount")) }
    }
}
