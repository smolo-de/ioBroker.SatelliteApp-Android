package com.example.ava.satellite

import android.content.Context
import androidx.datastore.dataStoreFile
import com.example.ava.settings.SettingState
import com.example.ava.settings.SettingsStore
import com.example.ava.settings.SettingsStoreImpl
import com.example.ava.settings.setting
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.Serializable
import java.util.Locale
import javax.inject.Singleton

/**
 * The languages of the device UI. [label] is the option of the `display_language` select entity of the firmware
 * (ioBroker.assistant sets it to the voice language on connect), so it must stay exactly as it is.
 */
enum class DisplayLanguage(val code: String, val label: String) {
    DE("de", "Deutsch"),
    EN("en", "English"),
    RU("ru", "Русский");

    companion object {
        fun ofLabel(label: String): DisplayLanguage? = entries.firstOrNull { it.label == label }

        fun ofCode(code: String?): DisplayLanguage? = entries.firstOrNull { it.code == code }

        /** The languages the user can choose (docs/ARCHITECTURE.md §1); Русский is not offered for now. */
        val OFFERED = listOf(DE, EN)

        /** The language of a system in [locale]: German → Deutsch, every other language → English. */
        fun fromLocale(locale: Locale = Locale.getDefault()): DisplayLanguage =
            if (locale.language == DE.code) DE else EN

        /**
         * The language of the UI (docs/ARCHITECTURE.md §7.2): the explicit choice [code] if it is an offered one,
         * otherwise the language of the system ([fromLocale]). A stored code that is not offered (an earlier
         * "ru") counts as "System".
         */
        fun resolve(code: String?, system: Locale = Locale.getDefault()): DisplayLanguage =
            ofCode(code)?.takeIf { it in OFFERED } ?: fromLocale(system)
    }
}

/** When the screen is kept on while the satellite screen is shown. [code] is stored. */
enum class KeepScreenOn(val code: String) {
    NEVER("never"),
    CHARGING("charging"),
    ALWAYS("always");

    /** Whether the screen stays on now, with the device [charging] or not. */
    fun keepOn(charging: Boolean): Boolean = when (this) {
        NEVER -> false
        CHARGING -> charging
        ALWAYS -> true
    }

    companion object {
        fun ofCode(code: String?): KeepScreenOn = entries.firstOrNull { it.code == code } ?: CHARGING
    }
}

/**
 * Settings of the device display (WP3). Persisted like Ava's settings (DataStore, JSON).
 *
 * @property language the display language; null = from the system locale ([DisplayLanguage.fromLocale])
 * @property experimentalOverlayAsk announce `overlay_ask` (see [ExperimentalActions.OVERLAY_ASK]); read when the
 *   satellite starts
 * @property dayBrightness the last day brightness 5..100 the adapter sent with `display_brightness`, kept because
 *   `display_brightness 0` replaces it in `DisplayCore.brightness`; null = never sent (window default)
 * @property recordHistory keep the microphone audio of the last requests in the history (docs/ARCHITECTURE.md §7.1);
 *   off = the history keeps texts and times only. Switched on the history page.
 * @property nightMode the firmware's `night_mode` switch: the display at [nightBrightness] while nothing happens,
 *   no wake sound
 * @property nightBrightness the firmware's `display_night_brightness`, 0..100 %, 0 = dark
 * @property languageFromAssistant announce the `display_language` select, so ioBroker.assistant sets the display
 *   language to its voice language on connect (docs/ARCHITECTURE.md §1); read when the satellite starts
 * @property keepScreenOn a [KeepScreenOn] code: keep the screen on while the satellite screen is shown (WP5)
 * @property fullScreen hide the system bars while the satellite screen is shown (WP5)
 */
@Serializable
data class DisplaySettings(
    val language: String? = null,
    val experimentalOverlayAsk: Boolean = false,
    val dayBrightness: Int? = null,
    val recordHistory: Boolean = true,
    val nightMode: Boolean = false,
    val nightBrightness: Int = 0,
    val languageFromAssistant: Boolean = false,
    val keepScreenOn: String = "charging",
    val fullScreen: Boolean = false,
) {
    /** The resolved UI language (see [DisplayLanguage.resolve]). */
    val displayLanguage: DisplayLanguage get() = DisplayLanguage.resolve(language)

    val keepScreenOnMode: KeepScreenOn get() = KeepScreenOn.ofCode(keepScreenOn)

    /** The brightness while nothing happens at night, null = night mode off (see [screenLight]). */
    val nightLevel: Int? get() = if (nightMode) nightBrightness else null
}

interface DisplaySettingsStore : SettingsStore<DisplaySettings> {
    /**
     * The explicit display language; null = the system's (see [DisplayLanguage.resolve]). The settings screen and
     * the `display_language` entity write it; the UI follows it at once (`AppLanguage`).
     */
    val language: SettingState<DisplayLanguage?>
        get() = setting(get = { DisplayLanguage.ofCode(language) }, set = { copy(language = it?.code) })

    val experimentalOverlayAsk: SettingState<Boolean>
        get() = setting(get = { experimentalOverlayAsk }, set = { copy(experimentalOverlayAsk = it) })

    /** The remembered day brightness (see [DisplaySettings.dayBrightness]). */
    val dayBrightness: SettingState<Int?>
        get() = setting(get = { dayBrightness }, set = { copy(dayBrightness = it) })

    /** Keep the recordings of the history (see [DisplaySettings.recordHistory]). */
    val recordHistory: SettingState<Boolean>
        get() = setting(get = { recordHistory }, set = { copy(recordHistory = it) })

    /** Night mode (see [DisplaySettings.nightMode]). */
    val nightMode: SettingState<Boolean>
        get() = setting(get = { nightMode }, set = { copy(nightMode = it) })

    /** The night brightness 0..100 (see [DisplaySettings.nightBrightness]). */
    val nightBrightness: SettingState<Int>
        get() = setting(get = { nightBrightness }, set = { copy(nightBrightness = it.coerceIn(0, 100)) })

    /** "Take the display language from the assistant" (see [DisplaySettings.languageFromAssistant]). */
    val languageFromAssistant: SettingState<Boolean>
        get() = setting(get = { languageFromAssistant }, set = { copy(languageFromAssistant = it) })

    /** Keep the screen on (see [DisplaySettings.keepScreenOn]). */
    val keepScreenOn: SettingState<KeepScreenOn>
        get() = setting(get = { keepScreenOnMode }, set = { copy(keepScreenOn = it.code) })

    /** Hide the system bars (see [DisplaySettings.fullScreen]). */
    val fullScreen: SettingState<Boolean>
        get() = setting(get = { fullScreen }, set = { copy(fullScreen = it) })
}

@Suppress("unused")
@Module
@InstallIn(SingletonComponent::class)
object DisplaySettingsModule {
    private const val FILE_NAME = "satellite_display_settings.json"

    @Provides
    @Singleton
    fun provideDisplaySettingsStore(@ApplicationContext context: Context): DisplaySettingsStore =
        object : DisplaySettingsStore,
            SettingsStore<DisplaySettings> by SettingsStoreImpl(
                default = DisplaySettings(),
                produceFile = { context.dataStoreFile(FILE_NAME) },
                serializer = DisplaySettings.serializer()
            ) {}
}
