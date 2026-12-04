package com.pridgey.homeslice.home

import android.content.Context
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.log.EventLog.Tag
import com.pridgey.homeslice.settings.LauncherSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * Two home layouts, because a foldable has two very different shapes of space:
 * WIDE for the unfolded inner screen, NARROW for the cover screen and for the half-width
 * launcher next to a side app. Each has its own grid and positions; adding or removing an
 * item does it in both.
 */
enum class HomeProfile { WIDE, NARROW }

enum class ItemType { APP, WIDGET, BUILTIN }

/** Built-in widgets that Homeslice draws itself. */
enum class Builtin(val label: String, val defaultW: Int, val defaultH: Int) {
    CLOCK("Clock", 4, 2),
    BATTERY("Battery", 2, 2),
}

data class HomeItem(
    /** Shared by the same item in both layouts. */
    val id: Long,
    val type: ItemType,
    val x: Int,
    val y: Int,
    val w: Int = 1,
    val h: Int = 1,
    val appKey: String? = null,
    val widgetId: Int = -1,
    val builtin: Builtin? = null,
) {
    fun overlaps(x2: Int, y2: Int, w2: Int, h2: Int) = x < x2 + w2 && x2 < x + w && y < y2 + h2 && y2 < y + h
}

data class GridSize(val columns: Int, val rows: Int)

class HomeLayoutStore(context: Context, private val settings: LauncherSettings) {
    private val prefs = context.getSharedPreferences("home_layout", Context.MODE_PRIVATE)
    private var nextId = prefs.getLong(KEY_NEXT_ID, 1L)

    private val _layouts = MutableStateFlow(read() ?: migrate(context))
    val layouts: StateFlow<Map<HomeProfile, List<HomeItem>>> = _layouts

    fun grid(profile: HomeProfile): GridSize = when (profile) {
        HomeProfile.WIDE -> GridSize(settings.wideColumns.value, settings.wideRows.value)
        HomeProfile.NARROW -> GridSize(settings.narrowColumns.value, settings.narrowRows.value)
    }

    fun isPinned(appKey: String) = _layouts.value.values.any { list -> list.any { it.appKey == appKey } }

    fun addApp(appKey: String) {
        if (isPinned(appKey)) return
        add("app $appKey") { HomeItem(it, ItemType.APP, 0, 0, appKey = appKey) }
    }

    fun addWidget(widgetId: Int, w: Int, h: Int) =
        add("widget $widgetId ${w}x$h") { HomeItem(it, ItemType.WIDGET, 0, 0, w, h, widgetId = widgetId) }

    fun addBuiltin(builtin: Builtin) =
        add("builtin $builtin") { HomeItem(it, ItemType.BUILTIN, 0, 0, builtin.defaultW, builtin.defaultH, builtin = builtin) }

    /** Removes an item from both layouts and returns it, so a widget's id can be released. */
    fun remove(id: Long): HomeItem? {
        val found = _layouts.value.values.flatten().firstOrNull { it.id == id }
        update { _, items -> items.filterNot { it.id == id } }
        EventLog.log(Tag.LAYOUT, "home: removed item $id ($found)")
        return found
    }

    fun removeApp(appKey: String) {
        val ids = _layouts.value.values.flatten().filter { it.appKey == appKey }.map { it.id }.toSet()
        update { _, items -> items.filterNot { it.id in ids } }
        EventLog.log(Tag.LAYOUT, "home: removed app $appKey")
    }

    /** Can [id] sit at x,y with size w,h in [profile]? */
    fun fits(profile: HomeProfile, id: Long, x: Int, y: Int, w: Int, h: Int): Boolean {
        val grid = grid(profile)
        if (x < 0 || y < 0 || w < 1 || h < 1 || x + w > grid.columns || y + h > grid.rows) return false
        return _layouts.value[profile].orEmpty().none { it.id != id && it.overlaps(x, y, w, h) }
    }

    /**
     * Moves an item. If a single item of the same size sits exactly where it's going, the two
     * swap places, like dropping an icon onto another icon's spot.
     */
    fun move(profile: HomeProfile, id: Long, x: Int, y: Int): Boolean {
        val items = _layouts.value[profile].orEmpty()
        val item = items.firstOrNull { it.id == id } ?: return false
        if (item.x == x && item.y == y) return true
        if (fits(profile, id, x, y, item.w, item.h)) {
            replace(profile) { list -> list.map { if (it.id == id) it.copy(x = x, y = y) else it } }
            EventLog.log(Tag.LAYOUT, "home[$profile]: moved $id to $x,$y")
            return true
        }
        val blockers = items.filter { it.id != id && it.overlaps(x, y, item.w, item.h) }
        val other = blockers.singleOrNull()
        if (other != null && other.x == x && other.y == y && other.w == item.w && other.h == item.h) {
            replace(profile) { list ->
                list.map {
                    when (it.id) {
                        id -> it.copy(x = x, y = y)
                        other.id -> it.copy(x = item.x, y = item.y)
                        else -> it
                    }
                }
            }
            EventLog.log(Tag.LAYOUT, "home[$profile]: swapped $id with ${other.id}")
            return true
        }
        return false
    }

    fun resize(profile: HomeProfile, id: Long, w: Int, h: Int): Boolean {
        val item = _layouts.value[profile].orEmpty().firstOrNull { it.id == id } ?: return false
        if (!fits(profile, id, item.x, item.y, w, h)) return false
        replace(profile) { list -> list.map { if (it.id == id) it.copy(w = w, h = h) else it } }
        EventLog.log(Tag.LAYOUT, "home[$profile]: resized $id to ${w}x$h")
        return true
    }

    /**
     * After a grid size change: shrink anything too big, re-place anything that no longer fits.
     * Items that can't be placed at all stay in the other layout only.
     */
    fun normalize(profile: HomeProfile) {
        val grid = grid(profile)
        val items = _layouts.value[profile].orEmpty()
        val kept = ArrayList<HomeItem>()
        var changed = false
        for (item in items.sortedWith(compareBy({ it.y }, { it.x }))) {
            var candidate = item.copy(w = item.w.coerceAtMost(grid.columns), h = item.h.coerceAtMost(grid.rows))
            val inBounds = candidate.x + candidate.w <= grid.columns && candidate.y + candidate.h <= grid.rows
            val free = inBounds && kept.none { it.overlaps(candidate.x, candidate.y, candidate.w, candidate.h) }
            if (!free) {
                val spot = firstFree(kept, grid, candidate.w, candidate.h)
                if (spot == null) {
                    changed = true
                    EventLog.log(Tag.LAYOUT, "home[$profile]: no room for ${item.id} after grid change; dropped from this layout")
                    continue
                }
                candidate = candidate.copy(x = spot.first, y = spot.second)
            }
            if (candidate != item) changed = true
            kept += candidate
        }
        if (changed) replace(profile) { kept }
    }

    private fun add(what: String, make: (Long) -> HomeItem) {
        val id = nextId++
        prefs.edit().putLong(KEY_NEXT_ID, nextId).apply()
        update { profile, items ->
            val grid = grid(profile)
            val proto = make(id)
            val w = proto.w.coerceAtMost(grid.columns)
            val h = proto.h.coerceAtMost(grid.rows)
            val spot = firstFree(items, grid, w, h)
            if (spot == null) {
                EventLog.log(Tag.LAYOUT, "home[$profile]: no room for $what")
                items
            } else {
                items + proto.copy(x = spot.first, y = spot.second, w = w, h = h)
            }
        }
        EventLog.log(Tag.LAYOUT, "home: added $what as $id")
    }

    private fun firstFree(items: List<HomeItem>, grid: GridSize, w: Int, h: Int): Pair<Int, Int>? {
        for (y in 0..grid.rows - h) for (x in 0..grid.columns - w) {
            if (items.none { it.overlaps(x, y, w, h) }) return x to y
        }
        return null
    }

    private fun update(change: (HomeProfile, List<HomeItem>) -> List<HomeItem>) {
        val next = HomeProfile.entries.associateWith { change(it, _layouts.value[it].orEmpty()) }
        _layouts.value = next
        write(next)
    }

    private fun replace(profile: HomeProfile, change: (List<HomeItem>) -> List<HomeItem>) {
        val next = _layouts.value.toMutableMap()
        next[profile] = change(next[profile].orEmpty())
        _layouts.value = next
        write(next)
    }

    // ---- Persistence (JSON in SharedPreferences) ----

    private fun write(layouts: Map<HomeProfile, List<HomeItem>>) {
        val root = JSONObject()
        layouts.forEach { (profile, items) ->
            root.put(profile.name, JSONArray().apply {
                items.forEach { item ->
                    put(JSONObject().apply {
                        put("id", item.id)
                        put("type", item.type.name)
                        put("x", item.x); put("y", item.y); put("w", item.w); put("h", item.h)
                        item.appKey?.let { put("app", it) }
                        if (item.widgetId >= 0) put("widget", item.widgetId)
                        item.builtin?.let { put("builtin", it.name) }
                    })
                }
            })
        }
        prefs.edit().putString(KEY_LAYOUTS, root.toString()).apply()
    }

    private fun read(): Map<HomeProfile, List<HomeItem>>? {
        val json = prefs.getString(KEY_LAYOUTS, null) ?: return null
        return runCatching {
            val root = JSONObject(json)
            HomeProfile.entries.associateWith { profile ->
                val array = root.optJSONArray(profile.name) ?: JSONArray()
                (0 until array.length()).mapNotNull { i ->
                    val o = array.getJSONObject(i)
                    runCatching {
                        HomeItem(
                            id = o.getLong("id"),
                            type = ItemType.valueOf(o.getString("type")),
                            x = o.getInt("x"), y = o.getInt("y"), w = o.getInt("w"), h = o.getInt("h"),
                            appKey = o.optString("app").ifEmpty { null },
                            widgetId = o.optInt("widget", -1),
                            builtin = o.optString("builtin").ifEmpty { null }?.let { Builtin.valueOf(it) },
                        )
                    }.getOrNull()
                }
            }
        }.onFailure { EventLog.log(Tag.ERR, "home layout unreadable, starting fresh: $it") }.getOrNull()
    }

    /** First run of the grid home: a clock up top and the apps pinned in v0.1. */
    private fun migrate(context: Context): Map<HomeProfile, List<HomeItem>> {
        val oldKeys = context.getSharedPreferences("home", Context.MODE_PRIVATE)
            .getString("pinned_keys", null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
        val start = HomeProfile.entries.associateWith { emptyList<HomeItem>() }.toMutableMap()
        fun place(make: (Long) -> HomeItem) {
            val id = nextId++
            for (profile in HomeProfile.entries) {
                val grid = grid(profile)
                val proto = make(id)
                val w = proto.w.coerceAtMost(grid.columns)
                val h = proto.h.coerceAtMost(grid.rows)
                val spot = firstFree(start.getValue(profile), grid, w, h) ?: continue
                start[profile] = start.getValue(profile) + proto.copy(x = spot.first, y = spot.second, w = w, h = h)
            }
        }
        place { HomeItem(it, ItemType.BUILTIN, 0, 0, Builtin.CLOCK.defaultW, Builtin.CLOCK.defaultH, builtin = Builtin.CLOCK) }
        oldKeys.forEach { key -> place { HomeItem(it, ItemType.APP, 0, 0, appKey = key) } }
        prefs.edit().putLong(KEY_NEXT_ID, nextId).apply()
        write(start)
        EventLog.log(Tag.LAYOUT, "home: created grid layouts (clock + ${oldKeys.size} pinned apps from v0.1)")
        return start
    }

    private companion object {
        const val KEY_LAYOUTS = "layouts"
        const val KEY_NEXT_ID = "next_id"
    }
}
