package com.example.ava.settings

import android.content.Context
import android.os.Build
import android.provider.Settings

/** The friendly name Ava gives every install; kept by installs that never changed it. */
const val AVA_DEFAULT_NAME = "Android Voice Assistant"

/** Longest default name taken from the device (ESPHome allows 120 characters for a friendly name). */
private const val MAX_DEFAULT_NAME = 64

/**
 * The default friendly name of a fresh install (docs/ARCHITECTURE.md §7.2): the name the user gave the device
 * ([globalDeviceName], `Settings.Global` `device_name`), else its [model], else Ava's name.
 */
fun defaultDeviceName(globalDeviceName: String?, model: String?): String =
    sequenceOf(globalDeviceName, model)
        .mapNotNull { it?.trim()?.take(MAX_DEFAULT_NAME)?.trim()?.ifEmpty { null } }
        .firstOrNull() ?: AVA_DEFAULT_NAME

/** [defaultDeviceName] of this device. */
fun Context.deviceName(): String = defaultDeviceName(
    runCatching { Settings.Global.getString(contentResolver, "device_name") }.getOrNull(),
    Build.MODEL,
)

/**
 * The defaults of the satellite settings, as `microphoneDefaults` does for the wake word: Ava's settings file does
 * not store a value equal to its default (kotlinx.serialization leaves defaults out), so an existing install that
 * kept "Android Voice Assistant" has no `name` in its file and changing the class default would rename it silently.
 * Instead only a fresh install (no settings file yet) starts with [deviceName]; since it differs from the class
 * default, it is written with the first change of any satellite setting (the service writes the MAC address on its
 * first start) and stays.
 */
fun voiceSatelliteDefaults(settingsFileExists: Boolean, deviceName: () -> String): VoiceSatelliteSettings =
    if (settingsFileExists) VoiceSatelliteSettings() else VoiceSatelliteSettings(name = deviceName())
