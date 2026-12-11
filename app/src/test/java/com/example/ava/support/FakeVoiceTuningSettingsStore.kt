package com.example.ava.support

import com.example.ava.satellite.VoiceTuningSettings
import com.example.ava.satellite.VoiceTuningSettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** [VoiceTuningSettingsStore] in memory. */
class FakeVoiceTuningSettingsStore(initial: VoiceTuningSettings = VoiceTuningSettings()) : VoiceTuningSettingsStore {
    val state = MutableStateFlow(initial)

    override fun <R> getFlow(transform: VoiceTuningSettings.() -> R): Flow<R> =
        state.map { it.transform() }.distinctUntilChanged()

    override suspend fun get(): VoiceTuningSettings = state.value

    override suspend fun update(transform: suspend (VoiceTuningSettings) -> VoiceTuningSettings) {
        state.value = transform(state.value)
    }
}
