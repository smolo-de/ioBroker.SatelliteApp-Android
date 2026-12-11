package com.example.ava.satellite

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.example.ava.display.port.KeyValueStore

/**
 * The flash of the firmware for the display core (the screen lock): SharedPreferences, because `DisplayCore` reads
 * and writes synchronously under its lock. A write is visible at once and reaches the disk in the background.
 */
class PrefsKeyValueStore(private val prefs: SharedPreferences) : KeyValueStore {
    constructor(context: Context) : this(context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE))

    override fun get(key: String): String? = prefs.getString(key, null)

    override fun put(key: String, value: String?) = prefs.edit {
        if (value == null) remove(key) else putString(key, value)
    }

    companion object {
        const val FILE_NAME = "satellite_display"
    }
}
