package com.example.ava.wakewords

import com.example.ava.settings.MicrophoneSettings

/**
 * The ioBroker wake words bundled in `assets/wakeWords` next to Ava's (from the Waveshare firmware's
 * `wakewords/`, MIT): "ioBroker" (de, en), "Hey Bro" (en), "Alisa" (ru).
 */
val IOBROKER_WAKE_WORDS = listOf("iobroker", "hey_bro", "alisa")

/** The active wake word of a fresh install. */
const val DEFAULT_WAKE_WORD = "iobroker"

/**
 * The defaults of the microphone settings. Ava's settings file does not store a value equal to its default
 * (kotlinx.serialization leaves defaults out), so an existing install that kept Ava's `okay_nabu` has no
 * `wakeWord` in its file: changing the data class default would silently switch it. Instead only a fresh
 * install (no settings file yet) starts with [DEFAULT_WAKE_WORD]; since it differs from the class default, it is
 * written with the first change of any microphone setting and stays.
 */
fun microphoneDefaults(settingsFileExists: Boolean): MicrophoneSettings =
    if (settingsFileExists) MicrophoneSettings() else MicrophoneSettings(wakeWord = DEFAULT_WAKE_WORD)
