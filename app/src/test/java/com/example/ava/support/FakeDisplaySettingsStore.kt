package com.example.ava.support

import com.example.ava.satellite.DisplaySettings
import com.example.ava.satellite.DisplaySettingsStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** [DisplaySettingsStore] in memory. */
class FakeDisplaySettingsStore(initial: DisplaySettings = DisplaySettings()) : DisplaySettingsStore {
    val state = MutableStateFlow(initial)

    override fun <R> getFlow(transform: DisplaySettings.() -> R): Flow<R> =
        state.map { it.transform() }.distinctUntilChanged()

    override suspend fun get(): DisplaySettings = state.value

    override suspend fun update(transform: suspend (DisplaySettings) -> DisplaySettings) {
        state.value = transform(state.value)
    }
}
