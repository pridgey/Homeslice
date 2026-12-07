package com.pridgey.homeslice.apps

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.pow

/**
 * How much you use each app, for "Frequently used". Each launch adds 1 to a score that halves
 * every two weeks, so apps you've stopped using fade out on their own.
 */
class UsageStore(context: Context) {
    private val prefs = context.getSharedPreferences("usage", Context.MODE_PRIVATE)
    private val _version = MutableStateFlow(0)
    /** Changes whenever a launch is recorded, so lists can refresh. */
    val version: StateFlow<Int> = _version

    fun record(key: String) {
        val now = System.currentTimeMillis()
        prefs.edit()
            .putFloat("s:$key", score(key, now) + 1f)
            .putLong("t:$key", now)
            .apply()
        _version.value++
    }

    private fun score(key: String, now: Long): Float {
        val s = prefs.getFloat("s:$key", 0f)
        if (s == 0f) return 0f
        val days = (now - prefs.getLong("t:$key", now)) / 86_400_000.0
        return (s * 0.5.pow(days / 14.0)).toFloat()
    }

    /** The [n] most used of [keys], most used first. */
    fun top(keys: Collection<String>, n: Int): List<String> {
        val now = System.currentTimeMillis()
        return keys.map { it to score(it, now) }
            .filter { it.second >= 0.5f }
            .sortedByDescending { it.second }
            .take(n)
            .map { it.first }
    }
}
