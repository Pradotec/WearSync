package com.pradotec.wearsync.bluetooth

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The only way WearSync writes logs. Callers pass technical facts: never notification text, names,
 * Bluetooth addresses or keys. Kept in memory for the diagnostics screen.
 */
object LinkLog {
    data class Entry(val atMs: Long, val text: String)

    private const val TAG = "WearSync"
    private const val LIMIT = 80
    private val mutable = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = mutable

    @Synchronized
    fun add(text: String) {
        Log.i(TAG, text)
        mutable.value = (mutable.value + Entry(System.currentTimeMillis(), text)).takeLast(LIMIT)
    }
}
