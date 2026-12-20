package com.pridgey.homeslice.home

import android.content.Context
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.log.EventLog.Tag
import com.pridgey.homeslice.settings.LauncherSettings
import com.pridgey.homeslice.widgets.WidgetStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Two homes, one per screen shape: WIDE for the unfolded inner screen and NARROW for the
 * folded cover screen (also used next to a side app). Both are always saved, so switching
 * between separate and mirrored homes never loses either layout.
 */
enum class HomeProfile(val label: String) { WIDE("Unfolded"), NARROW("Folded") }

enum class ItemType { APP, WIDGET, BUILTIN, STACK }

/** Widgets Homeslice draws itself. Default sizes are in whole cells. */
enum class Builtin(val label: String, val description: String, val defaultW: Int, val defaultH: Int) {
    CLOCK("Clock", "Digital, stacked, analog or minimal, with the date", 4, 2),
    WEATHER("Weather", "Current conditions and a short forecast, from Open-Meteo", 3, 2),
    AGENDA("Agenda", "Your next calendar events", 3, 2),
    PHOTO("Photo", "A picture you choose", 2, 2),
    NOTE("Note", "A short note you can edit in place", 2, 2),
    BATTERY("Battery", "Charge level as a ring, bar or text", 2, 2),
    SEARCH("Search bar", "Search the web (DuckDuckGo, Brave and more) or your apps", 4, 1),
}

/** Every position and size is in half cells, so items can sit between grid lines. */
const val SUB = 2

data class HomeItem(
    /** Shared by the same item in both homes. */
    val id: Long,
    val type: ItemType,
    val x: Int = 0,
    val y: Int = 0,
    val w: Int = SUB,
    val h: Int = SUB,
    val appKey: String? = null,
    val widgetId: Int = -1,
    val builtin: Builtin? = null,
    /** Null means "use the global widget style". */
    val style: WidgetStyle? = null,
    /** Per-widget settings for built-ins and stacks (clock style, photo, note text, rotation...). */
    val options: Map<String, String> = emptyMap(),
    /** For STACK: the widgets inside it, in page order. */
    val children: List<HomeItem> = emptyList(),
    /** Which home page it's on (top-level items only). */
    val page: Int = 0,
) {
    fun overlaps(x2: Int, y2: Int, w2: Int, h2: Int) = x < x2 + w2 && x2 < x + w && y < y2 + h2 && y2 < y + h

    /** This item and everything inside it. */
    fun flatten(): List<HomeItem> = listOf(this) + children.flatMap { it.flatten() }
}

/** Grid size in half cells. */
data class GridSize(val columns: Int, val rows: Int)

/** Where a newly bound widget goes. */
sealed interface WidgetTarget {
    data class NewItem(val profiles: Set<HomeProfile>) : WidgetTarget
    data class Stack(val itemId: Long) : WidgetTarget
}

class HomeLayoutStore(context: Context, private val settings: LauncherSettings) {
    private val prefs = context.getSharedPreferences("home_layout", Context.MODE_PRIVATE)
    private var nextId = prefs.getLong(KEY_NEXT_ID, 1L)

    private val _layouts = MutableStateFlow(read() ?: migrateFromPinned(context))
    val layouts: StateFlow<Map<HomeProfile, List<HomeItem>>> = _layouts

    fun grid(profile: HomeProfile): GridSize = when (profile) {
        HomeProfile.WIDE -> GridSize(settings.wideColumns.value * SUB, settings.wideRows.value * SUB)
        HomeProfile.NARROW -> GridSize(settings.narrowColumns.value * SUB, settings.narrowRows.value * SUB)
    }

    val mirrored: Boolean get() = settings.homeMode.value == "MIRRORED"

    /** Which homes something new should go to, given the home on screen now. */
    fun addTargets(current: HomeProfile): Set<HomeProfile> = when {
        mirrored -> setOf(HomeProfile.NARROW)
        settings.syncAdds.value -> HomeProfile.entries.toSet()
        else -> setOf(current)
    }

    fun isPinned(appKey: String, profile: HomeProfile) = _layouts.value[profile].orEmpty().any { it.appKey == appKey }

    fun find(id: Long): HomeItem? = _layouts.value.values.flatten().flatMap { it.flatten() }.firstOrNull { it.id == id }

    // ---- Adding ----

    fun addApp(appKey: String, profiles: Set<HomeProfile>) {
        val targets = profiles.filterNot { isPinned(appKey, it) }.toSet()
        if (targets.isEmpty()) return
        add("app $appKey", targets, HomeItem(newId(), ItemType.APP, appKey = appKey))
    }

    fun addWidget(widgetId: Int, wCells: Int, hCells: Int, profiles: Set<HomeProfile>) =
        add("widget $widgetId", profiles, HomeItem(newId(), ItemType.WIDGET, w = wCells * SUB, h = hCells * SUB, widgetId = widgetId))

    fun addBuiltin(builtin: Builtin, profiles: Set<HomeProfile>) =
        add("builtin $builtin", profiles, newBuiltin(builtin).copy(w = builtin.defaultW * SUB, h = builtin.defaultH * SUB))

    fun newBuiltin(builtin: Builtin) = HomeItem(newId(), ItemType.BUILTIN, builtin = builtin)
    fun newWidgetChild(widgetId: Int) = HomeItem(newId(), ItemType.WIDGET, widgetId = widgetId)

    /**
     * Adds [child] to a stack. If [itemId] is a single widget, it becomes a stack of two in the
     * same spot, in both homes.
     */
    fun addToStack(itemId: Long, child: HomeItem) {
        val firstChildId = newId()
        transform("stack $itemId += ${child.id}") { item ->
            if (item.id != itemId) return@transform item
            when (item.type) {
                ItemType.STACK -> item.copy(children = item.children + child)
                ItemType.WIDGET, ItemType.BUILTIN -> HomeItem(
                    id = item.id, type = ItemType.STACK, x = item.x, y = item.y, w = item.w, h = item.h,
                    style = item.style,
                    children = listOf(item.copy(id = firstChildId, x = 0, y = 0, style = null), child),
                )
                ItemType.APP -> item
            }
        }
    }

    /** Removes one page from a stack; a stack left with one page turns back into that widget. */
    fun removeFromStack(stackId: Long, childId: Long): HomeItem? {
        val removed = find(childId)
        transform("stack $stackId -= $childId") { item ->
            if (item.id != stackId || item.type != ItemType.STACK) return@transform item
            val rest = item.children.filterNot { it.id == childId }
            if (rest.size == 1) {
                rest[0].copy(id = item.id, x = item.x, y = item.y, w = item.w, h = item.h, style = item.style ?: rest[0].style)
            } else {
                item.copy(children = rest)
            }
        }
        return removed
    }

    // ---- Removing ----

    /**
     * Removes [id] from one home. Returns everything that's now gone from both homes, so the
     * caller can release widget ids.
     */
    fun removeFrom(profile: HomeProfile, id: Long): List<HomeItem> {
        val item = _layouts.value[profile].orEmpty().firstOrNull { it.id == id } ?: return emptyList()
        replace(profile) { list -> list.filterNot { it.id == id } }
        val stillThere = _layouts.value.values.flatten().any { it.id == id }
        EventLog.log(Tag.LAYOUT, "home[$profile]: removed $id${if (stillThere) " (still on the other home)" else ""}")
        return if (stillThere) emptyList() else item.flatten()
    }

    fun removeApp(appKey: String, profile: HomeProfile) {
        val ids = _layouts.value[profile].orEmpty().filter { it.appKey == appKey }.map { it.id }.toSet()
        replace(profile) { list -> list.filterNot { it.id in ids } }
        EventLog.log(Tag.LAYOUT, "home[$profile]: removed app $appKey")
    }

    // ---- Editing ----

    fun updateStyle(id: Long, style: WidgetStyle?) = transform("style $id") { if (it.id == id) it.copy(style = style) else it }

    fun updateOptions(id: Long, change: (Map<String, String>) -> Map<String, String>) =
        transform("options $id") { if (it.id == id) it.copy(options = change(it.options)) else it }

    /** Can [id] sit at x,y with size w,h in [profile]? Honours the overlap setting. */
    fun fits(profile: HomeProfile, id: Long, x: Int, y: Int, w: Int, h: Int): Boolean {
        val grid = grid(profile)
        if (x < 0 || y < 0 || w < 1 || h < 1 || x + w > grid.columns || y + h > grid.rows) return false
        if (settings.allowOverlap.value) return true
        val items = _layouts.value[profile].orEmpty()
        val page = items.firstOrNull { it.id == id }?.page ?: currentPage(profile)
        return items.none { it.id != id && it.page == page && it.overlaps(x, y, w, h) }
    }

    /** Moves an item; dropping exactly onto a same-size item swaps the two. */
    fun move(profile: HomeProfile, id: Long, x: Int, y: Int): Boolean {
        val items = _layouts.value[profile].orEmpty()
        val item = items.firstOrNull { it.id == id } ?: return false
        if (item.x == x && item.y == y) return true
        if (fits(profile, id, x, y, item.w, item.h)) {
            replace(profile) { list -> list.map { if (it.id == id) it.copy(x = x, y = y) else it } }
            EventLog.log(Tag.LAYOUT, "home[$profile]: moved $id to $x,$y")
            return true
        }
        val other = items.filter { it.id != id && it.page == item.page && it.overlaps(x, y, item.w, item.h) }.singleOrNull()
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
        EventLog.log(Tag.LAYOUT, "home[$profile]: resized $id to ${w}x$h half-cells")
        return true
    }

    /** Draw order is list order; the last item is on top. */
    fun bringToFront(profile: HomeProfile, id: Long) = replace(profile) { list ->
        list.filterNot { it.id == id } + list.filter { it.id == id }
    }

    fun sendToBack(profile: HomeProfile, id: Long) = replace(profile) { list ->
        list.filter { it.id == id } + list.filterNot { it.id == id }
    }

    /**
     * Replaces [to] with a copy of [from], scaled to [to]'s grid. Items keep their ids, so a
     * widget copied this way is the same widget on both screens.
     */
    fun copyLayout(from: HomeProfile, to: HomeProfile) {
        val src = grid(from)
        val dst = grid(to)
        val sx = dst.columns.toFloat() / src.columns
        val sy = dst.rows.toFloat() / src.rows
        val scaled = _layouts.value[from].orEmpty().map {
            it.copy(
                x = (it.x * sx).roundToInt(),
                y = (it.y * sy).roundToInt(),
                w = if (it.type == ItemType.APP) SUB else (it.w * sx).roundToInt().coerceAtLeast(SUB),
                h = if (it.type == ItemType.APP) SUB else (it.h * sy).roundToInt().coerceAtLeast(SUB),
            )
        }
        replace(to) { scaled }
        normalize(to)
        EventLog.log(Tag.LAYOUT, "home: copied ${from.label} layout to ${to.label} (${scaled.size} items)")
    }

    /**
     * After a grid size change: shrink anything too big and re-place anything that no longer
     * fits. Items with no room left stay on the other home only.
     */
    fun normalize(profile: HomeProfile) {
        val grid = grid(profile)
        val items = _layouts.value[profile].orEmpty()
        val overlap = settings.allowOverlap.value
        val kept = ArrayList<HomeItem>()
        var changed = false
        for (item in items) {
            var c = item.copy(w = item.w.coerceAtMost(grid.columns), h = item.h.coerceAtMost(grid.rows))
            val inBounds = c.x + c.w <= grid.columns && c.y + c.h <= grid.rows
            val samePage = kept.filter { it.page == c.page }
            val free = inBounds && (overlap || samePage.none { it.overlaps(c.x, c.y, c.w, c.h) })
            if (!free) {
                val spot = firstFree(samePage, grid, c.w, c.h)
                if (spot == null) {
                    changed = true
                    EventLog.log(Tag.LAYOUT, "home[$profile]: no room for ${item.id} after grid change; dropped from this home")
                    continue
                }
                c = c.copy(x = spot.first, y = spot.second)
            }
            if (c != item) changed = true
            kept += c
        }
        if (changed) replace(profile) { kept }
    }

    // ---- Pages ----

    private val _current = MutableStateFlow(HomeProfile.entries.associateWith { 0 })
    /** The page each home is showing, set by the screen. New items go here first. */
    val current: StateFlow<Map<HomeProfile, Int>> = _current

    fun currentPage(profile: HomeProfile): Int = _current.value[profile] ?: 0

    fun setCurrentPage(profile: HomeProfile, page: Int) {
        if (currentPage(profile) != page) _current.value = _current.value + (profile to page)
    }

    /** Pages a home has: at least one, every page with something on it, and any named ones. */
    fun pageCount(profile: HomeProfile, items: List<HomeItem> = _layouts.value[profile].orEmpty()): Int =
        maxOf(1, (items.maxOfOrNull { it.page } ?: 0) + 1, HomePages.read(settings, profile).size)

    private fun ensurePages(profile: HomeProfile, count: Int) {
        val pages = HomePages.read(settings, profile)
        if (pages.size < count) HomePages.write(settings, profile, pages + List(count - pages.size) { HomePage() })
    }

    fun itemsOn(profile: HomeProfile, page: Int): List<HomeItem> = _layouts.value[profile].orEmpty().filter { it.page == page }

    /**
     * Moves an item to another page, keeping its spot if it's free there, otherwise the first
     * free spot. Returns false when that page is full.
     */
    fun moveToPage(profile: HomeProfile, id: Long, page: Int): Boolean {
        val items = _layouts.value[profile].orEmpty()
        val item = items.firstOrNull { it.id == id } ?: return false
        if (item.page == page) return true
        val others = items.filter { it.page == page && it.id != id }
        val keep = settings.allowOverlap.value || others.none { it.overlaps(item.x, item.y, item.w, item.h) }
        val spot = if (keep) item.x to item.y else firstFree(others, grid(profile), item.w, item.h) ?: return false
        ensurePages(profile, page + 1)
        replace(profile) { list -> list.map { if (it.id == id) it.copy(page = page, x = spot.first, y = spot.second) else it } }
        EventLog.log(Tag.LAYOUT, "home[$profile]: moved $id to page ${page + 1}")
        return true
    }

    fun addPage(profile: HomeProfile): Int {
        val count = pageCount(profile)
        ensurePages(profile, count + 1)
        EventLog.log(Tag.LAYOUT, "home[$profile]: added page ${count + 1}")
        return count
    }

    /**
     * Removes a page. What was on it moves to the page before it (or after, for the first page)
     * where it fits; anything that doesn't fit goes to the end of that page's list order.
     */
    fun removePage(profile: HomeProfile, page: Int) {
        val count = pageCount(profile)
        if (count <= 1) return
        val into = if (page == 0) 0 else page - 1
        val grid = grid(profile)
        val items = _layouts.value[profile].orEmpty()
        val moved = ArrayList<HomeItem>()
        val target = items.filter { it.page == (if (page == 0) 1 else into) }.toMutableList()
        for (item in items) {
            when {
                item.page < page -> moved += item
                item.page > page -> moved += item.copy(page = item.page - 1)
                else -> {
                    val spot = if (settings.allowOverlap.value) item.x to item.y else firstFree(target, grid, item.w, item.h)
                    val placed = if (spot != null) item.copy(page = into, x = spot.first, y = spot.second) else item.copy(page = into)
                    target += placed
                    moved += placed
                }
            }
        }
        // Items from page 1 joined page 2, which is now page 1.
        replace(profile) { moved.map { if (page == 0 && it.page < 0) it.copy(page = 0) else it } }
        val pages = HomePages.read(settings, profile).toMutableList()
        if (page < pages.size) pages.removeAt(page)
        HomePages.write(settings, profile, pages)
        setCurrentPage(profile, (currentPage(profile)).coerceAtMost(pageCount(profile) - 1))
        EventLog.log(Tag.LAYOUT, "home[$profile]: removed page ${page + 1}")
    }

    /** Swaps a page with its neighbour (delta -1 or +1). */
    fun movePage(profile: HomeProfile, page: Int, delta: Int) {
        val other = page + delta
        if (other < 0 || other >= pageCount(profile)) return
        replace(profile) { list ->
            list.map {
                when (it.page) {
                    page -> it.copy(page = other)
                    other -> it.copy(page = page)
                    else -> it
                }
            }
        }
        val pages = HomePages.read(settings, profile).toMutableList()
        while (pages.size <= maxOf(page, other)) pages += HomePage()
        val t = pages[page]; pages[page] = pages[other]; pages[other] = t
        HomePages.write(settings, profile, pages)
    }

    // ---- Internals ----

    private fun newId(): Long {
        val id = nextId++
        prefs.edit().putLong(KEY_NEXT_ID, nextId).apply()
        return id
    }

    private fun add(what: String, profiles: Set<HomeProfile>, proto: HomeItem) {
        val next = _layouts.value.toMutableMap()
        for (profile in profiles) {
            val grid = grid(profile)
            val items = next[profile].orEmpty()
            val w = proto.w.coerceAtMost(grid.columns)
            val h = proto.h.coerceAtMost(grid.rows)
            // The page on screen first, then the ones after it, then a fresh page at the end.
            val start = currentPage(profile).coerceIn(0, pageCount(profile, items) - 1)
            val order = (start until pageCount(profile, items)) + (0 until start)
            var placed = false
            for (page in order) {
                val spot = firstFree(items.filter { it.page == page }, grid, w, h) ?: continue
                next[profile] = items + proto.copy(x = spot.first, y = spot.second, w = w, h = h, page = page)
                placed = true
                break
            }
            if (!placed) {
                val page = pageCount(profile, items)
                ensurePages(profile, page + 1)
                next[profile] = items + proto.copy(x = 0, y = 0, w = w, h = h, page = page)
                EventLog.log(Tag.LAYOUT, "home[$profile]: no room for $what; started page ${page + 1}")
            }
        }
        commit(next)
        EventLog.log(Tag.LAYOUT, "home: added $what as ${proto.id} to ${profiles.joinToString { it.label }}")
    }

    /** First free spot, scanning whole cells top to bottom, left to right. */
    private fun firstFree(items: List<HomeItem>, grid: GridSize, w: Int, h: Int): Pair<Int, Int>? {
        if (w > grid.columns || h > grid.rows) return null
        for (y in 0..grid.rows - h step SUB) for (x in 0..grid.columns - w step SUB) {
            if (items.none { it.overlaps(x, y, w, h) }) return x to y
        }
        return null
    }

    /** Applies [change] to every item at every level, in both homes. */
    private fun transform(what: String, change: (HomeItem) -> HomeItem) {
        fun deep(item: HomeItem): HomeItem {
            val changed = change(item)
            return if (changed.children.isEmpty()) changed else changed.copy(children = changed.children.map(::deep))
        }
        commit(_layouts.value.mapValues { (_, items) -> items.map(::deep) })
        EventLog.log(Tag.LAYOUT, "home: $what")
    }

    /** Puts back a snapshot of [layouts] (for undo). */
    fun restore(snapshot: Map<HomeProfile, List<HomeItem>>) {
        commit(snapshot)
        EventLog.log(Tag.LAYOUT, "home: restored (undo)")
    }

    private fun replace(profile: HomeProfile, change: (List<HomeItem>) -> List<HomeItem>) {
        val next = _layouts.value.toMutableMap()
        next[profile] = change(next[profile].orEmpty())
        commit(next)
    }

    private fun commit(next: Map<HomeProfile, List<HomeItem>>) {
        _layouts.value = next
        write(next)
    }

    // ---- Persistence (JSON in SharedPreferences) ----

    private fun itemToJson(item: HomeItem): JSONObject = JSONObject().apply {
        put("id", item.id)
        put("type", item.type.name)
        put("x", item.x); put("y", item.y); put("w", item.w); put("h", item.h)
        item.appKey?.let { put("app", it) }
        if (item.widgetId >= 0) put("widget", item.widgetId)
        item.builtin?.let { put("builtin", it.name) }
        if (item.page != 0) put("page", item.page)
        item.style?.let { put("style", it.toJson()) }
        if (item.options.isNotEmpty()) put("options", JSONObject(item.options as Map<*, *>))
        if (item.children.isNotEmpty()) put("children", JSONArray().apply { item.children.forEach { put(itemToJson(it)) } })
    }

    private fun itemFromJson(o: JSONObject, scale: Int): HomeItem? = runCatching {
        val options = o.optJSONObject("options")?.let { opts -> opts.keys().asSequence().associateWith { opts.getString(it) } }.orEmpty()
        val children = o.optJSONArray("children")?.let { arr ->
            (0 until arr.length()).mapNotNull { itemFromJson(arr.getJSONObject(it), 1) }
        }.orEmpty()
        HomeItem(
            id = o.getLong("id"),
            type = ItemType.valueOf(o.getString("type")),
            x = o.getInt("x") * scale, y = o.getInt("y") * scale, w = o.getInt("w") * scale, h = o.getInt("h") * scale,
            appKey = o.optString("app").ifEmpty { null },
            widgetId = o.optInt("widget", -1),
            builtin = o.optString("builtin").ifEmpty { null }?.let { Builtin.valueOf(it) },
            style = WidgetStyle.fromJson(o.optJSONObject("style")),
            options = options,
            children = children,
            page = o.optInt("page", 0).coerceAtLeast(0),
        )
    }.getOrNull()

    private fun write(layouts: Map<HomeProfile, List<HomeItem>>) {
        val root = JSONObject().put("version", VERSION)
        layouts.forEach { (profile, items) ->
            root.put(profile.name, JSONArray().apply { items.forEach { put(itemToJson(it)) } })
        }
        prefs.edit().putString(KEY_LAYOUTS, root.toString()).apply()
    }

    private fun read(): Map<HomeProfile, List<HomeItem>>? {
        val json = prefs.getString(KEY_LAYOUTS, null) ?: return null
        return runCatching {
            val root = JSONObject(json)
            // Version 1 stored whole cells; version 2 stores half cells.
            val scale = if (root.optInt("version", 1) < 2) SUB else 1
            val layouts = HomeProfile.entries.associateWith { profile ->
                val array = root.optJSONArray(profile.name) ?: JSONArray()
                (0 until array.length()).mapNotNull { itemFromJson(array.getJSONObject(it), scale) }
            }
            if (scale != 1) {
                write(layouts)
                EventLog.log(Tag.LAYOUT, "home: upgraded layouts to half-cell positions")
            }
            layouts
        }.onFailure { EventLog.log(Tag.ERR, "home layout unreadable, starting fresh: $it") }.getOrNull()
    }

    /** Very first run: a clock up top and any apps pinned in v0.1. */
    private fun migrateFromPinned(context: Context): Map<HomeProfile, List<HomeItem>> {
        val oldKeys = context.getSharedPreferences("home", Context.MODE_PRIVATE)
            .getString("pinned_keys", null)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
        val start = HomeProfile.entries.associateWith { emptyList<HomeItem>() }.toMutableMap()
        fun place(proto: HomeItem) {
            for (profile in HomeProfile.entries) {
                val grid = grid(profile)
                val w = proto.w.coerceAtMost(grid.columns)
                val h = proto.h.coerceAtMost(grid.rows)
                val spot = firstFree(start.getValue(profile), grid, w, h) ?: continue
                start[profile] = start.getValue(profile) + proto.copy(x = spot.first, y = spot.second, w = w, h = h)
            }
        }
        place(HomeItem(newId(), ItemType.BUILTIN, w = Builtin.CLOCK.defaultW * SUB, h = Builtin.CLOCK.defaultH * SUB, builtin = Builtin.CLOCK))
        oldKeys.forEach { key -> place(HomeItem(newId(), ItemType.APP, appKey = key)) }
        write(start)
        EventLog.log(Tag.LAYOUT, "home: created layouts (clock + ${oldKeys.size} pinned apps)")
        return start
    }

    private companion object {
        const val KEY_LAYOUTS = "layouts"
        const val KEY_NEXT_ID = "next_id"
        const val VERSION = 2
    }
}
