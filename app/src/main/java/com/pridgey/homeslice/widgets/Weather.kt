package com.pridgey.homeslice.widgets

import android.content.Context
import com.pridgey.homeslice.log.EventLog
import com.pridgey.homeslice.log.EventLog.Tag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate

/**
 * Weather from Open-Meteo: free, no account or API key, and only the coordinates you choose
 * are sent. Results are cached so the widget draws instantly and refreshes at most every
 * 30 minutes.
 */
object Weather {
    data class Day(val date: LocalDate, val code: Int, val max: Double, val min: Double)
    data class Report(val temperature: Double, val code: Int, val days: List<Day>, val fetchedAt: Long)
    data class Place(val name: String, val latitude: Double, val longitude: Double)

    private const val MAX_AGE_MS = 30 * 60 * 1000L

    fun cached(context: Context, lat: Double, lon: Double, fahrenheit: Boolean): Report? {
        val json = prefs(context).getString(key(lat, lon, fahrenheit), null) ?: return null
        return runCatching { parse(JSONObject(json), JSONObject(json).optLong("fetchedAt")) }.getOrNull()
    }

    fun isFresh(report: Report?) = report != null && System.currentTimeMillis() - report.fetchedAt < MAX_AGE_MS

    suspend fun fetch(context: Context, lat: Double, lon: Double, fahrenheit: Boolean): Report? = withContext(Dispatchers.IO) {
        val unit = if (fahrenheit) "&temperature_unit=fahrenheit" else ""
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,weather_code&daily=weather_code,temperature_2m_max,temperature_2m_min" +
            "&forecast_days=6&timezone=auto$unit"
        runCatching {
            val json = JSONObject(get(url))
            val now = System.currentTimeMillis()
            json.put("fetchedAt", now)
            prefs(context).edit().putString(key(lat, lon, fahrenheit), json.toString()).apply()
            parse(json, now)
        }.onFailure { EventLog.log(Tag.ERR, "weather fetch failed: $it") }.getOrNull()
    }

    suspend fun geocode(name: String): Place? = withContext(Dispatchers.IO) {
        runCatching {
            val q = URLEncoder.encode(name.trim(), "UTF-8")
            val json = JSONObject(get("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=1&language=en&format=json"))
            val first = json.optJSONArray("results")?.optJSONObject(0) ?: return@runCatching null
            val region = first.optString("admin1").takeIf { it.isNotBlank() }
            Place(
                name = listOfNotNull(first.optString("name"), region).joinToString(", "),
                latitude = first.getDouble("latitude"),
                longitude = first.getDouble("longitude"),
            )
        }.onFailure { EventLog.log(Tag.ERR, "place search failed: $it") }.getOrNull()
    }

    /** WMO weather codes, as Open-Meteo reports them, in plain words. */
    fun describe(code: Int): String = when (code) {
        0 -> "Clear"
        1 -> "Mostly clear"
        2 -> "Partly cloudy"
        3 -> "Cloudy"
        45, 48 -> "Fog"
        in 51..57 -> "Drizzle"
        in 61..67 -> "Rain"
        in 71..77 -> "Snow"
        in 80..82 -> "Showers"
        85, 86 -> "Snow showers"
        in 95..99 -> "Thunderstorm"
        else -> "—"
    }

    private fun parse(json: JSONObject, fetchedAt: Long): Report {
        val current = json.getJSONObject("current")
        val daily = json.getJSONObject("daily")
        val dates = daily.getJSONArray("time")
        val codes = daily.getJSONArray("weather_code")
        val max = daily.getJSONArray("temperature_2m_max")
        val min = daily.getJSONArray("temperature_2m_min")
        val days = (0 until dates.length()).map {
            Day(LocalDate.parse(dates.getString(it)), codes.getInt(it), max.getDouble(it), min.getDouble(it))
        }
        return Report(current.getDouble("temperature_2m"), current.getInt("weather_code"), days, fetchedAt)
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        return try {
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences("weather_cache", Context.MODE_PRIVATE)
    private fun key(lat: Double, lon: Double, f: Boolean) = "%.2f,%.2f,%s".format(lat, lon, if (f) "F" else "C")
}
