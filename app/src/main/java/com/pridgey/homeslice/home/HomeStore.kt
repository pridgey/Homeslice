package com.pridgey.homeslice.home

import android.content.Context
import com.pridgey.homeslice.log.EventLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The home grid is an ordered list of app keys that flows into however many columns
 * fit. That keeps it sensible when the space changes (fold, unfold, reflow), where a
 * fixed row/column position would not.
 */
class HomeStore(context: Context) {
    private val prefs = context.getSharedPreferences("home", Context.MODE_PRIVATE)

    private val _pinned = MutableStateFlow(read())
    val pinned: StateFlow<List<String>> = _pinned

    fun isPinned(key: String): Boolean = key in _pinned.value

    fun pin(key: String) {
        if (isPinned(key)) return
        save(_pinned.value + key)
        EventLog.log(EventLog.Tag.APPS, "pinned to home: $key")
    }

    fun unpin(key: String) {
        if (!isPinned(key)) return
        save(_pinned.value - key)
        EventLog.log(EventLog.Tag.APPS, "removed from home: $key")
    }

    private fun read(): List<String> =
        prefs.getString(KEY, null)?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()

    private fun save(list: List<String>) {
        prefs.edit().putString(KEY, list.joinToString("\n")).apply()
        _pinned.value = list
    }

    private companion object {
        const val KEY = "pinned_keys"
    }
}
