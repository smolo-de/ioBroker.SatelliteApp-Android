package com.example.ava.ui.screens.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.example.ava.R
import com.example.ava.satellite.DisplayLanguage
import com.example.ava.satellite.KeepScreenOn
import com.example.ava.satellite.MAX_MIC_GAIN_DB
import com.example.ava.satellite.MIC_GAIN_STEP_DB
import com.example.ava.satellite.WakeWordSensitivity
import com.example.ava.ui.screens.settings.components.SectionTitle
import com.example.ava.ui.screens.settings.components.SelectSetting
import com.example.ava.ui.screens.settings.components.SliderSetting
import com.example.ava.ui.screens.settings.components.SwitchSetting
import kotlin.math.roundToInt

/** What the satellite groups of the settings screen do; [SatelliteSettingsViewModel] in the app. */
interface SatelliteSettingsActions {
    fun language(language: DisplayLanguage?)
    fun dayBrightness(percent: Int)

    /** The day brightness back to "as the system" (null). */
    fun resetDayBrightness()
    fun nightMode(on: Boolean)
    fun nightBrightness(percent: Int)
    fun keepScreenOn(mode: KeepScreenOn)
    fun fullScreen(on: Boolean)
    fun micGain(db: Float)
    fun sensitivity(sensitivity: WakeWordSensitivity)
    fun threshold(threshold: Float)
    fun recordHistory(on: Boolean)
    fun languageFromAssistant(on: Boolean)
    fun overlayAsk(on: Boolean)
    fun autoStart(on: Boolean)
    fun allowOverlay()
    fun homeAlias(on: Boolean)

    /** WP7: "Listen for the wake word". */
    fun listenForWakeWord(on: Boolean)

    /** WP7: "Offer as digital assistant" (the assist alias). */
    fun assistAlias(on: Boolean)

    /** WP7: the system page where the digital assistant app is chosen. */
    fun openAssistantSettings()

    companion object {
        /** For screenshots. */
        val None = object : SatelliteSettingsActions {
            override fun language(language: DisplayLanguage?) {}
            override fun dayBrightness(percent: Int) {}
            override fun resetDayBrightness() {}
            override fun nightMode(on: Boolean) {}
            override fun nightBrightness(percent: Int) {}
            override fun keepScreenOn(mode: KeepScreenOn) {}
            override fun fullScreen(on: Boolean) {}
            override fun micGain(db: Float) {}
            override fun sensitivity(sensitivity: WakeWordSensitivity) {}
            override fun threshold(threshold: Float) {}
            override fun recordHistory(on: Boolean) {}
            override fun languageFromAssistant(on: Boolean) {}
            override fun overlayAsk(on: Boolean) {}
            override fun autoStart(on: Boolean) {}
            override fun allowOverlay() {}
            override fun homeAlias(on: Boolean) {}
            override fun listenForWakeWord(on: Boolean) {}
            override fun assistAlias(on: Boolean) {}
            override fun openAssistantSettings() {}
        }
    }
}

/** The choices of the language picker: System, Deutsch, English (Русский is not offered, §1). */
enum class LanguageChoice(val language: DisplayLanguage?) {
    SYSTEM(null), DE(DisplayLanguage.DE), EN(DisplayLanguage.EN);

    companion object {
        /** The choice for a stored code; a code that is not offered counts as System (as the resolution does). */
        fun of(code: String?): LanguageChoice = entries.firstOrNull { it.language?.code == code } ?: SYSTEM
    }
}

@Composable
private fun LanguageChoice.label(): String = language?.label ?: stringResource(R.string.language_system)

@Composable
private fun KeepScreenOn.label(): String = stringResource(
    when (this) {
        KeepScreenOn.NEVER -> R.string.keep_screen_on_never
        KeepScreenOn.CHARGING -> R.string.keep_screen_on_charging
        KeepScreenOn.ALWAYS -> R.string.keep_screen_on_always
    }
)

@Composable
private fun WakeWordSensitivity.label(): String = stringResource(
    when (this) {
        WakeWordSensitivity.SLIGHTLY -> R.string.sensitivity_slightly
        WakeWordSensitivity.MODERATELY -> R.string.sensitivity_moderately
        WakeWordSensitivity.VERY -> R.string.sensitivity_very
        WakeWordSensitivity.CUSTOM -> R.string.sensitivity_custom
    }
)

/** The labels of [entries], read in composition (the select dialogs take plain functions). */
@Composable
private fun <T> labels(entries: List<T>, label: @Composable (T) -> String): Map<T, String> =
    entries.associateWith { label(it) }

private fun LazyListScope.divider() = item { HorizontalDivider() }

/** Group "Sprache / Language": the picker System / Deutsch / English. */
fun LazyListScope.languageSettings(ui: SatelliteSettingsUi?, actions: SatelliteSettingsActions) {
    item {
        val names = labels(LanguageChoice.entries) { it.label() }
        SelectSetting(
            name = stringResource(R.string.label_language),
            description = stringResource(R.string.description_language),
            selected = ui?.let { LanguageChoice.of(it.display.language) },
            items = LanguageChoice.entries,
            enabled = ui != null,
            key = { it.name },
            value = { it?.let { c -> names[c] } ?: "" },
            onConfirmRequest = { if (it != null) actions.language(it.language) },
        )
    }
    divider()
}

/** Group "Anzeige / Display". */
fun LazyListScope.displaySettings(ui: SatelliteSettingsUi?, actions: SatelliteSettingsActions) {
    val enabled = ui != null
    val display = ui?.display
    item { SectionTitle(stringResource(R.string.label_display)) }
    item {
        val system = stringResource(R.string.value_brightness_system)
        SliderSetting(
            name = stringResource(R.string.label_day_brightness),
            description = stringResource(R.string.description_day_brightness),
            value = display?.dayBrightness?.toFloat(),
            range = 5f..100f, step = 5f, enabled = enabled,
            valueText = { v -> if (v == null) system else "${v.roundToInt()}\u00a0%" },
            onValueChange = { actions.dayBrightness(it.roundToInt()) },
            onReset = { actions.resetDayBrightness() },
            resetLabel = stringResource(R.string.label_reset),
        )
    }
    item {
        SwitchSetting(
            name = stringResource(R.string.label_night_mode),
            description = stringResource(R.string.description_night_mode),
            value = display?.nightMode ?: false,
            enabled = enabled,
            onCheckedChange = { actions.nightMode(it) },
        )
    }
    item {
        SliderSetting(
            name = stringResource(R.string.label_night_brightness),
            description = stringResource(R.string.description_night_brightness),
            value = display?.nightBrightness?.toFloat(),
            range = 0f..100f, step = 5f, enabled = enabled,
            valueText = { v -> "${(v ?: 0f).roundToInt()}\u00a0%" },
            onValueChange = { actions.nightBrightness(it.roundToInt()) },
        )
    }
    item {
        val names = labels(KeepScreenOn.entries) { it.label() }
        SelectSetting(
            name = stringResource(R.string.label_keep_screen_on),
            description = stringResource(R.string.description_keep_screen_on),
            selected = display?.keepScreenOnMode,
            items = KeepScreenOn.entries,
            enabled = enabled,
            key = { it.code },
            value = { it?.let { m -> names[m] } ?: "" },
            onConfirmRequest = { if (it != null) actions.keepScreenOn(it) },
        )
    }
    item {
        SwitchSetting(
            name = stringResource(R.string.label_full_screen),
            description = stringResource(R.string.description_full_screen),
            value = display?.fullScreen ?: false,
            enabled = enabled,
            onCheckedChange = { actions.fullScreen(it) },
        )
    }
    divider()
}

/** Group "Sprache & Mikrofon / Voice & microphone". */
fun LazyListScope.voiceSettings(ui: SatelliteSettingsUi?, actions: SatelliteSettingsActions) {
    val enabled = ui != null
    val tuning = ui?.tuning
    item { SectionTitle(stringResource(R.string.label_voice)) }
    // WP7 (docs/ARCHITECTURE.md §7.3): without the wake word, and the assist key
    item {
        SwitchSetting(
            name = stringResource(R.string.label_listen_wake_word),
            description = stringResource(R.string.description_listen_wake_word),
            value = tuning?.listenForWakeWord ?: true,
            enabled = enabled,
            onCheckedChange = { actions.listenForWakeWord(it) },
        )
    }
    item {
        SwitchSetting(
            name = stringResource(R.string.label_offer_assistant),
            description = stringResource(R.string.description_offer_assistant),
            value = ui?.assistAlias ?: false,
            enabled = enabled,
            onCheckedChange = { actions.assistAlias(it) },
        )
    }
    if (ui?.assistAlias == true) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val held = ui.assistantRoleHeld
                Text(
                    when (held) {
                        true -> stringResource(R.string.description_assistant_chosen)
                        false -> stringResource(R.string.description_assistant_not_chosen)
                        null -> stringResource(R.string.description_assistant_choose)
                    },
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (held == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { actions.openAssistantSettings() }) {
                    Text(stringResource(R.string.label_choose_assistant))
                }
            }
        }
    }
    item {
        SliderSetting(
            name = stringResource(R.string.label_mic_gain),
            description = stringResource(R.string.description_mic_gain),
            value = tuning?.micGainDb,
            range = 0f..MAX_MIC_GAIN_DB, step = MIC_GAIN_STEP_DB, enabled = enabled, unset = 0f,
            valueText = { v -> "${(v ?: 0f).roundToInt()}\u00a0dB" },
            onValueChange = { actions.micGain(it) },
        )
    }
    item {
        val names = labels(WakeWordSensitivity.entries) { it.label() }
        SelectSetting(
            name = stringResource(R.string.label_wake_word_sensitivity),
            selected = tuning?.sensitivity,
            items = WakeWordSensitivity.entries,
            enabled = enabled,
            key = { it.name },
            value = { it?.let { s -> names[s] } ?: "" },
            onConfirmRequest = { if (it != null) actions.sensitivity(it) },
        )
    }
    item {
        val locale = LocalConfiguration.current.locales[0]
        SliderSetting(
            name = stringResource(R.string.label_wake_word_threshold),
            description = stringResource(R.string.description_wake_word_threshold),
            value = tuning?.wakeWordThreshold,
            range = 0.5f..0.99f, step = 0.01f,
            enabled = enabled && tuning?.sensitivity == WakeWordSensitivity.CUSTOM,
            unset = 0.9f,
            valueText = { v -> String.format(locale, "%.2f", v ?: 0.9f) },
            onValueChange = { actions.threshold(it) },
        )
    }
    item {
        SwitchSetting(
            name = stringResource(R.string.label_keep_recordings),
            description = stringResource(R.string.description_keep_recordings),
            value = ui?.display?.recordHistory ?: true,
            enabled = enabled,
            onCheckedChange = { actions.recordHistory(it) },
        )
    }
    item {
        SwitchSetting(
            name = stringResource(R.string.label_language_from_assistant),
            description = stringResource(R.string.description_language_from_assistant),
            value = ui?.display?.languageFromAssistant ?: false,
            enabled = enabled,
            onCheckedChange = { actions.languageFromAssistant(it) },
        )
    }
    item {
        SwitchSetting(
            name = stringResource(R.string.label_overlay_ask),
            description = stringResource(R.string.description_overlay_ask),
            value = ui?.display?.experimentalOverlayAsk ?: false,
            enabled = enabled,
            onCheckedChange = { actions.overlayAsk(it) },
        )
    }
    divider()
}

/** Group "Start": start with the device (Ava's autostart), the overlay permission hint, offer as home screen. */
fun LazyListScope.startSettings(ui: SatelliteSettingsUi?, actions: SatelliteSettingsActions) {
    val enabled = ui != null
    item { SectionTitle(stringResource(R.string.label_start)) }
    item {
        SwitchSetting(
            name = stringResource(R.string.label_voice_satellite_autostart),
            description = stringResource(R.string.description_voice_satellite_autostart),
            value = ui?.autoStart ?: false,
            enabled = enabled,
            onCheckedChange = { actions.autoStart(it) },
        )
    }
    if (ui?.needsOverlayPermission == true) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.description_autostart_overlay),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                TextButton(onClick = { actions.allowOverlay() }) { Text(stringResource(R.string.label_allow)) }
            }
        }
    }
    item {
        SwitchSetting(
            name = stringResource(R.string.label_offer_home),
            description = stringResource(R.string.description_offer_home),
            value = ui?.homeAlias ?: false,
            enabled = enabled,
            onCheckedChange = { actions.homeAlias(it) },
        )
    }
    divider()
}
