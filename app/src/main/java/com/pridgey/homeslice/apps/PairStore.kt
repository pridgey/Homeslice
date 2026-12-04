package com.pridgey.homeslice.apps

import android.content.Context
import android.view.accessibility.AccessibilityWindowInfo
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.log.EventLog.Tag
import com.pridgey.homeslice.occlusion.OcclusionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Learns which apps you use side by side, and which apps you open most, so the long-press
 * menu can suggest pairs. Counts are by package and stay on the phone.
 */
class PairStore(context: Context) {
    private val prefs = context.getSharedPreferences("pairs", Context.MODE_PRIVATE)
    private val launches = load(KEY_LAUNCHES)
    private val pairs = load(KEY_PAIRS)
    private var currentPair: String? = null

    fun recordLaunch(packageName: String) = synchronized(this) {
        launches[packageName] = (launches[packageName] ?: 0) + 1
        save(KEY_LAUNCHES, launches)
    }

    fun recordPair(a: String, b: String) = synchronized(this) {
        if (a == b) return@synchronized
        val key = listOf(a, b).sorted().joinToString("|")
        pairs[key] = (pairs[key] ?: 0) + 1
        save(KEY_PAIRS, pairs)
        EventLog.log(Tag.APPS, "side-by-side pair seen: $key (${pairs[key]} times)")
    }

    /**
     * Up to [limit] packages to suggest next to [packageName]: ones it's been paired with
     * first, then the apps you open most. Each comes with a short reason.
     */
    fun suggestionsFor(packageName: String, candidates: Set<String>, limit: Int = 3): List<Pair<String, String>> =
        synchronized(this) {
            val result = LinkedHashMap<String, String>()
            pairs.entries
                .mapNotNull { (key, count) ->
                    val (a, b) = key.split('|').let { it[0] to it.getOrElse(1) { "" } }
                    val other = when (packageName) {
                        a -> b
                        b -> a
                        else -> null
                    }
                    other?.let { it to count }
                }
                .sortedByDescending { it.second }
                .forEach { (other, _) -> if (other in candidates) result.putIfAbsent(other, "Often side by side") }
            launches.entries
                .sortedByDescending { it.value }
                .forEach { (pkg, _) ->
                    if (pkg != packageName && pkg in candidates && result.size < limit) result.putIfAbsent(pkg, "Frequently used")
                }
            result.entries.take(limit).map { it.key to it.value }
        }

    /**
     * Watches the window list for two apps shown with a split-screen divider, and counts that
     * pair once each time it appears.
     */
    fun track(scope: CoroutineScope, ownPackage: String) {
        scope.launch {
            OcclusionState.windows.collect { windows ->
                val divider = windows.any { it.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER }
                val apps = windows
                    .filter {
                        it.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                            it.packageName != null && it.packageName != ownPackage &&
                            it.packageName != "com.android.systemui" &&
                            it.bounds.width() > 300 && it.bounds.height() > 300
                    }
                    .mapNotNull { it.packageName }
                    .distinct()
                if (divider && apps.size >= 2) {
                    val key = apps.take(2).sorted().joinToString("|")
                    if (key != currentPair) {
                        currentPair = key
                        recordPair(apps[0], apps[1])
                    }
                } else if (!divider) {
                    currentPair = null
                }
            }
        }
    }

    private fun load(key: String): HashMap<String, Int> {
        val map = HashMap<String, Int>()
        val json = prefs.getString(key, null) ?: return map
        runCatching {
            val obj = JSONObject(json)
            obj.keys().forEach { map[it] = obj.getInt(it) }
        }
        return map
    }

    private fun save(key: String, map: Map<String, Int>) {
        prefs.edit().putString(key, JSONObject(map as Map<*, *>).toString()).apply()
    }

    private companion object {
        const val KEY_LAUNCHES = "launch_counts"
        const val KEY_PAIRS = "pair_counts"
    }
}
