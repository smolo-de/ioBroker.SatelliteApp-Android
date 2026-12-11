package com.example.ava.support

import com.example.ava.settings.MicrophoneSettings
import com.example.ava.settings.MicrophoneSettingsStore
import com.example.ava.settings.PlayerSettings
import com.example.ava.settings.PlayerSettingsStore
import com.example.ava.settings.SettingsStore
import com.example.ava.settings.VoiceSatelliteSettings
import com.example.ava.settings.VoiceSatelliteSettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Any [SettingsStore] in memory. */
class FakeSettingsStore<T>(initial: T) : SettingsStore<T> {
    val state = MutableStateFlow(initial)

    override fun <R> getFlow(transform: T.() -> R): Flow<R> = state.map { it.transform() }.distinctUntilChanged()

    override suspend fun get(): T = state.value

    override suspend fun update(transform: suspend (T) -> T) {
        state.value = transform(state.value)
    }
}

fun fakeSatelliteSettings(initial: VoiceSatelliteSettings = VoiceSatelliteSettings()): VoiceSatelliteSettingsStore =
    object : VoiceSatelliteSettingsStore, SettingsStore<VoiceSatelliteSettings> by FakeSettingsStore(initial) {}

fun fakePlayerSettings(initial: PlayerSettings = PlayerSettings()): PlayerSettingsStore =
    object : PlayerSettingsStore, SettingsStore<PlayerSettings> by FakeSettingsStore(initial) {}

fun fakeMicrophoneSettings(initial: MicrophoneSettings = MicrophoneSettings()): MicrophoneSettingsStore =
    object : MicrophoneSettingsStore, SettingsStore<MicrophoneSettings> by FakeSettingsStore(initial) {}
