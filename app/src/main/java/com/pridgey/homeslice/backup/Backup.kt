package com.pridgey.homeslice.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.pridgey.homeslice.log.EventLog
import org.json.JSONArray
import org.json.JSONObject

/**
 * Saves everything you've set up (settings, both home layouts and their pages, the wallpaper
 * playlist and looks, pairs, renamed apps) to one JSON file, and puts it back. Photos and videos
 * themselves aren't in the file; on the same phone they keep working.
 */
object Backup {
    private val FILES = listOf("settings", "home_layout", "pairs", "labels", "usage")
    private const val FORMAT = 1

    fun export(context: Context, uri: Uri) {
        val root = JSONObject().put("app", "Homeslice").put("format", FORMAT).put("at", System.currentTimeMillis())
        val prefs = JSONObject()
        for (name in FILES) {
            val all = context.getSharedPreferences(name, Context.MODE_PRIVATE).all
            val o = JSONObject()
            for ((k, v) in all) {
                o.put(k, when (v) {
                    is Boolean -> JSONObject().put("t", "b").put("v", v)
                    is Int -> JSONObject().put("t", "i").put("v", v)
                    is Long -> JSONObject().put("t", "l").put("v", v)
                    is Float -> JSONObject().put("t", "f").put("v", v.toDouble())
                    is String -> JSONObject().put("t", "s").put("v", v)
                    is Set<*> -> JSONObject().put("t", "ss").put("v", JSONArray(v.map { it.toString() }))
                    else -> continue
                })
            }
            prefs.put(name, o)
        }
        root.put("prefs", prefs)
        context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(root.toString(2).toByteArray()) }
        EventLog.log(EventLog.Tag.SETTING, "backup saved")
    }

    /** Reads a backup; throws with a readable message if it isn't one. Restart afterwards. */
    fun import(context: Context, uri: Uri) {
        val text = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
        val root = runCatching { JSONObject(text) }.getOrNull() ?: error("That file isn't a Homeslice backup.")
        require(root.optString("app") == "Homeslice") { "That file isn't a Homeslice backup." }
        val prefs = root.getJSONObject("prefs")
        for (name in FILES) {
            val o = prefs.optJSONObject(name) ?: continue
            val e = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
            for (k in o.keys()) {
                val item = o.getJSONObject(k)
                when (item.getString("t")) {
                    "b" -> e.putBoolean(k, item.getBoolean("v"))
                    "i" -> e.putInt(k, item.getInt("v"))
                    "l" -> e.putLong(k, item.getLong("v"))
                    "f" -> e.putFloat(k, item.getDouble("v").toFloat())
                    "s" -> e.putString(k, item.getString("v"))
                    "ss" -> e.putStringSet(k, item.getJSONArray("v").let { a -> (0 until a.length()).map(a::getString).toSet() })
                }
            }
            e.commit()
        }
        EventLog.log(EventLog.Tag.SETTING, "backup restored")
    }

    /** Starts Homeslice fresh so everything reads the restored settings. */
    fun restart(context: Context) {
        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            context.startActivity(Intent.makeRestartActivityTask(it.component))
        }
        Runtime.getRuntime().exit(0)
    }
}
