package com.example.ava.ui.screens.settings

import android.content.Context
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ava.autostart.AssistAlias
import com.example.ava.autostart.HomeScreenAlias
import com.example.ava.autostart.isAssistantRoleHeld
import com.example.ava.autostart.canDrawOverlays
import com.example.ava.autostart.needsOverlayPermission
import com.example.ava.satellite.DisplayLanguage
import com.example.ava.satellite.DisplaySettings
import com.example.ava.satellite.DisplaySettingsStore
import com.example.ava.satellite.KeepScreenOn
import com.example.ava.satellite.VoiceTuningSettings
import com.example.ava.satellite.VoiceTuningSettingsStore
import com.example.ava.satellite.WakeWordSensitivity
import com.example.ava.settings.VoiceSatelliteSettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/** What the satellite groups of the settings screen show (WP5, docs/ARCHITECTURE.md §7.2). */
data class SatelliteSettingsUi(
    val display: DisplaySettings,
    val tuning: VoiceTuningSettings,
    /** Ava's `autoStart`: "start with the device" (and when the app opens). */
    val autoStart: Boolean,
    /** The launcher alias "offer as home screen" is enabled. */
    val homeAlias: Boolean,
    /** Autostart is on but Android 10+ will not let the app open after a boot ("display over other apps"). */
    val needsOverlayPermission: Boolean,
    /** WP7: the alias "offer as digital assistant" is enabled. */
    val assistAlias: Boolean = false,
    /** WP7: the app is the digital assistant now; null = unknown (Android below 10). */
    val assistantRoleHeld: Boolean? = null,
)

/**
 * The satellite settings of the settings screen. Every value is read from and written to the store that holds it
 * (the same stores the entities of §6.5 write), so a change from ioBroker shows up at once and the other way round.
 * The two system facts (home alias, overlay permission) are read again by [refresh] when the screen resumes.
 */
@HiltViewModel
class SatelliteSettingsViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val displaySettings: DisplaySettingsStore,
    private val voiceTuning: VoiceTuningSettingsStore,
    private val satelliteSettings: VoiceSatelliteSettingsStore,
) : ViewModel() {
    private val homeAlias = MutableStateFlow(homeAliasEnabled())
    private val canDrawOverlays = MutableStateFlow(context.canDrawOverlays())
    private val assist = MutableStateFlow(assistFacts())

    val state: Flow<SatelliteSettingsUi> = combine(
        combine(displaySettings.getFlow(), voiceTuning.getFlow(), ::Pair),
        satelliteSettings.autoStart, homeAlias, canDrawOverlays, assist,
    ) { (display, tuning), autoStart, alias, overlays, assist ->
        SatelliteSettingsUi(
            display = display,
            tuning = tuning,
            autoStart = autoStart,
            homeAlias = alias,
            needsOverlayPermission = needsOverlayPermission(autoStart, Build.VERSION.SDK_INT, overlays),
            assistAlias = assist.first,
            assistantRoleHeld = assist.second,
        )
    }

    /** Reads the system facts again (the user may come back from the permission or the default apps screen). */
    fun refresh() {
        homeAlias.value = homeAliasEnabled()
        canDrawOverlays.value = context.canDrawOverlays()
        assist.value = assistFacts()
    }

    private fun homeAliasEnabled() = runCatching { HomeScreenAlias.isEnabled(context) }.getOrDefault(false)

    /** WP7: the assist alias is enabled, and whether the app holds the assistant role (null = unknown). */
    private fun assistFacts(): Pair<Boolean, Boolean?> =
        runCatching { AssistAlias.isEnabled(context) }.getOrDefault(false) to
            runCatching { context.isAssistantRoleHeld() }.getOrNull()

    /** null = the system language. The activity follows the change (MainActivity recreates itself). */
    fun setLanguage(language: DisplayLanguage?) = viewModelScope.launch { displaySettings.language.set(language) }

    /** Through the running satellite when there is one (as the entity), else into the setting. */
    fun setDayBrightness(value: Int, running: (suspend (Int) -> Unit)?) = viewModelScope.launch {
        val v = value.coerceIn(5, 100)
        if (running != null) running(v) else displaySettings.dayBrightness.set(v)
    }

    /**
     * "As the system": the window brightness is no longer set (the screen ignores the level the display core still
     * holds, see `coreForScreen`); the `display_brightness` entity reports an unknown state until a new value.
     */
    fun resetDayBrightness() = viewModelScope.launch { displaySettings.dayBrightness.set(null) }

    fun setNightMode(on: Boolean) = viewModelScope.launch { displaySettings.nightMode.set(on) }
    fun setNightBrightness(value: Int) = viewModelScope.launch { displaySettings.nightBrightness.set(value) }
    fun setKeepScreenOn(mode: KeepScreenOn) = viewModelScope.launch { displaySettings.keepScreenOn.set(mode) }
    fun setFullScreen(on: Boolean) = viewModelScope.launch { displaySettings.fullScreen.set(on) }
    fun setMicGain(db: Float) = viewModelScope.launch { voiceTuning.micGainDb.set(db) }
    fun setSensitivity(s: WakeWordSensitivity) = viewModelScope.launch { voiceTuning.wakeWordSensitivity.set(s) }
    fun setThreshold(t: Float) = viewModelScope.launch { voiceTuning.wakeWordThreshold.set(t) }

    /** WP7: applies at once, also to a running satellite (the microphone follows the store). */
    fun setListenForWakeWord(on: Boolean) = viewModelScope.launch { voiceTuning.listenForWakeWord.set(on) }
    fun setRecordHistory(on: Boolean) = viewModelScope.launch { displaySettings.recordHistory.set(on) }

    /** Read when the satellite starts: the caller restarts it after the returned job. */
    fun setLanguageFromAssistant(on: Boolean): Job =
        viewModelScope.launch { displaySettings.languageFromAssistant.set(on) }

    /** Read when the satellite starts: the caller restarts it after the returned job. */
    fun setOverlayAsk(on: Boolean): Job = viewModelScope.launch { displaySettings.experimentalOverlayAsk.set(on) }

    fun setAutoStart(on: Boolean) = viewModelScope.launch { satelliteSettings.autoStart.set(on) }

    fun setHomeAlias(on: Boolean) {
        runCatching { HomeScreenAlias.setEnabled(context, on) }.onFailure { Timber.e(it, "Home alias") }
        homeAlias.value = homeAliasEnabled()
    }

    /** WP7: "offer as digital assistant" (the alias); the role itself is chosen by the user in the system. */
    fun setAssistAlias(on: Boolean) {
        runCatching { AssistAlias.setEnabled(context, on) }.onFailure { Timber.e(it, "Assist alias") }
        assist.value = assistFacts()
    }
}
