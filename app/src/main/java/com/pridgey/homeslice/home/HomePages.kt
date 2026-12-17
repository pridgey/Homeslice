package com.pridgey.homeslice.home

import com.pridgey.homeslice.settings.LauncherSettings
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * A home page's name and, optionally, when it should be the page Home opens to: [days] is a
 * bitmask Monday (bit 0) to Sunday (bit 6); [start] and [end] are minutes after midnight (an
 * end before the start runs past midnight). No days means no schedule.
 */
data class HomePage(
    val name: String = "",
    val days: Int = 0,
    val start: Int = 9 * 60,
    val end: Int = 17 * 60,
) {
    val scheduled: Boolean get() = days != 0

    fun activeAt(cal: Calendar): Boolean {
        if (!scheduled) return false
        val dow = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 // Monday = 0
        val minute = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return if (start <= end) {
            days and (1 shl dow) != 0 && minute in start until end
        } else {
            // Overnight: the part after midnight belongs to the day before.
            val yesterday = (dow + 6) % 7
            (days and (1 shl dow) != 0 && minute >= start) || (days and (1 shl yesterday) != 0 && minute < end)
        }
    }

    /** "Weekdays 9:00–17:00", "Sat, Sun all day"… */
    fun scheduleText(is24: Boolean): String {
        if (!scheduled) return "No schedule"
        val names = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        val dayText = when (days) {
            0b0011111 -> "Weekdays"
            0b1100000 -> "Weekends"
            0b1111111 -> "Every day"
            else -> names.filterIndexed { i, _ -> days and (1 shl i) != 0 }.joinToString(", ")
        }
        return if (start == end) "$dayText, all day" else "$dayText ${time(start, is24)}–${time(end, is24)}"
    }

    private fun toJson() = JSONObject().put("name", name).put("days", days).put("start", start).put("end", end)

    companion object {
        fun time(minutes: Int, is24: Boolean): String {
            val h = minutes / 60
            val m = minutes % 60
            return if (is24) "%d:%02d".format(h, m) else "%d:%02d %s".format(if (h % 12 == 0) 12 else h % 12, m, if (h < 12) "am" else "pm")
        }

        internal fun encode(pages: List<HomePage>): String = JSONArray().apply { pages.forEach { put(it.toJson()) } }.toString()

        internal fun decode(json: String): List<HomePage> = runCatching {
            val a = JSONArray(json)
            List(a.length()) { i ->
                val o = a.getJSONObject(i)
                HomePage(o.optString("name"), o.optInt("days"), o.optInt("start", 9 * 60), o.optInt("end", 17 * 60))
            }
        }.getOrDefault(emptyList())
    }
}

/** Reads and writes each home's page list (names and schedules). */
object HomePages {
    fun pref(settings: LauncherSettings, profile: HomeProfile) =
        if (profile == HomeProfile.WIDE) settings.pagesWide else settings.pagesNarrow

    fun read(settings: LauncherSettings, profile: HomeProfile): List<HomePage> = HomePage.decode(pref(settings, profile).value)

    fun write(settings: LauncherSettings, profile: HomeProfile, pages: List<HomePage>) =
        pref(settings, profile).set(HomePage.encode(pages))

    fun decode(json: String) = HomePage.decode(json)

    /** A page's display name: its own, or "Home" for the first and "Page 2"… for the rest. */
    fun name(pages: List<HomePage>, index: Int): String =
        pages.getOrNull(index)?.name?.takeIf { it.isNotBlank() } ?: if (index == 0) "Home" else "Page ${index + 1}"

    /**
     * The page Home should open: with "Smart", the first page whose schedule covers now (or
     * the first page); with "First", always the first; with "Stay", whatever is showing.
     */
    fun homeTarget(mode: String, pages: List<HomePage>, showing: Int, count: Int, now: Calendar = Calendar.getInstance()): Int = when (mode) {
        "STAY" -> showing
        "FIRST" -> 0
        else -> pages.take(count).indexOfFirst { it.activeAt(now) }.takeIf { it >= 0 } ?: 0
    }
}
