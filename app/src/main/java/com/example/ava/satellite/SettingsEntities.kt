package com.example.ava.satellite

import com.example.ava.esphome.entities.ButtonEntity
import com.example.ava.esphome.entities.Entity
import com.example.ava.esphome.entities.NumberEntity
import com.example.ava.esphome.entities.SelectEntity
import com.example.ava.esphome.entities.SensorEntity
import com.example.ava.esphome.entities.SwitchEntity
import com.example.ava.esphome.entities.TextSensorEntity
import com.example.ava.esphome.voiceassistant.VoiceTimer
import com.example.esphomeproto.api.EntityCategory
import com.example.esphomeproto.api.NumberMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import timber.log.Timber
import kotlin.time.Clock

/**
 * The settings entities of the satellite (docs/ARCHITECTURE.md §6.5), with the names, object ids, ranges and options
 * of the firmware (base/core.yaml, base/display.yaml); ioBroker.assistant mirrors them as
 * `satellites.<room>.controls.<object id>`. Microphone mute and wake sound are Ava's switches (keys 1, 2, built in
 * `DeviceBuilder`).
 *
 * Created before the device ([all] goes into its entity list); [attach] binds the parts that need the running
 * satellite (timers, the display core) once it is built.
 *
 * @param offerDisplayLanguage announce `display_language` ([DisplaySettings.languageFromAssistant] at start)
 * @param restart restarts the satellite service (the `restart` button)
 */
class SettingsEntities(
    private val displaySettings: DisplaySettingsStore,
    private val voiceTuning: VoiceTuningSettingsStore,
    offerDisplayLanguage: Boolean,
    private val restart: () -> Unit,
    private val clock: Clock = Clock.System,
) {
    private val timers = MutableStateFlow<List<VoiceTimer>>(emptyList())

    @Volatile
    private var stopRinging: () -> Unit = {}

    @Volatile
    private var setDayBrightness: suspend (Int) -> Unit = { displaySettings.dayBrightness.set(it) }

    val nightMode = SwitchEntity(
        key = NIGHT_MODE_KEY,
        name = "Night mode",
        objectId = "night_mode",
        getState = displaySettings.nightMode,
        setState = { displaySettings.nightMode.set(it) },
    )

    val displayBrightness = NumberEntity(
        key = DISPLAY_BRIGHTNESS_KEY,
        name = "Display brightness",
        objectId = "display_brightness",
        minValue = 5f, maxValue = 100f, step = 5f, unitOfMeasurement = "%",
        mode = NumberMode.NUMBER_MODE_SLIDER,
        icon = "mdi:brightness-6",
        // null = never set: the window keeps the system brightness, reported as unknown
        getState = displaySettings.dayBrightness.map { it?.toFloat() ?: Float.NaN },
        setState = { setDayBrightness(it.toInt()) },
    )

    val displayNightBrightness = NumberEntity(
        key = DISPLAY_NIGHT_BRIGHTNESS_KEY,
        name = "Display night brightness",
        objectId = "display_night_brightness",
        minValue = 0f, maxValue = 100f, step = 5f, unitOfMeasurement = "%",
        mode = NumberMode.NUMBER_MODE_SLIDER,
        icon = "mdi:brightness-4",
        getState = displaySettings.nightBrightness.map { it.toFloat() },
        setState = { displaySettings.nightBrightness.set(it.toInt()) },
    )

    val micGain = NumberEntity(
        key = MIC_GAIN_KEY,
        name = "Mic gain",
        objectId = "mic_gain",
        minValue = 0f, maxValue = MAX_MIC_GAIN_DB, step = MIC_GAIN_STEP_DB, unitOfMeasurement = "dB",
        mode = NumberMode.NUMBER_MODE_SLIDER,
        icon = "mdi:microphone-settings",
        getState = voiceTuning.micGainDb,
        setState = { voiceTuning.micGainDb.set(it) },
    )

    val wakeWordSensitivity = SelectEntity(
        key = WAKE_WORD_SENSITIVITY_KEY,
        name = "Wake word sensitivity",
        objectId = "wake_word_sensitivity",
        options = WakeWordSensitivity.entries.map { it.label },
        getState = voiceTuning.wakeWordSensitivity.map { it.label },
        setState = { label -> WakeWordSensitivity.ofLabel(label)?.let { voiceTuning.wakeWordSensitivity.set(it) } },
    )

    val wakeWordThreshold = NumberEntity(
        key = WAKE_WORD_THRESHOLD_KEY,
        name = "Wake word threshold",
        objectId = "wake_word_threshold",
        minValue = 0.5f, maxValue = 0.99f, step = 0.01f,
        mode = NumberMode.NUMBER_MODE_SLIDER,
        icon = "mdi:tune-vertical",
        getState = voiceTuning.wakeWordThreshold,
        setState = { voiceTuning.wakeWordThreshold.set(it) },
    )

    /** On while a timer rings; switching it off stops the ring (switching it on does nothing: no timer to ring). */
    val timerRinging = SwitchEntity(
        key = TIMER_RINGING_KEY,
        name = "Timer ringing",
        objectId = "timer_ringing",
        entityCategory = EntityCategory.ENTITY_CATEGORY_NONE,
        getState = timers.map { list -> list.any { it is VoiceTimer.Ringing } }.distinctUntilChanged(),
        setState = { on ->
            if (!on) stopRinging() else Timber.d("timer_ringing on: ignored, the assistant starts a ring")
        },
    )

    /** The running timer that ends first: seconds left, -1 = none (as the firmware), every 5 s while it runs. */
    private val nextTimer: Flow<VoiceTimer.Running?> = timers.map { list ->
        list.filterIsInstance<VoiceTimer.Running>().minByOrNull { it.endsAt }
    }.distinctUntilChanged()

    val nextTimerSeconds = SensorEntity(
        key = NEXT_TIMER_KEY,
        name = "Next timer",
        objectId = "next_timer",
        unitOfMeasurement = "s",
        accuracyDecimals = 0,
        deviceClass = "duration",
        icon = "mdi:timer",
        getState = nextTimer.flatMapLatest { timer ->
            if (timer == null) flowOf(-1f) else flow {
                while (true) {
                    emit(timer.remainingDuration(clock.now()).inWholeSeconds.toFloat())
                    delay(NEXT_TIMER_INTERVAL_MS)
                }
            }
        },
    )

    val nextTimerName = TextSensorEntity(
        key = NEXT_TIMER_NAME_KEY,
        name = "Next timer name",
        objectId = "next_timer_name",
        icon = "mdi:timer",
        getState = nextTimer.map { it?.name?.ifEmpty { null } ?: "-" },
    )

    val restartButton = ButtonEntity(
        key = RESTART_KEY,
        name = "Restart",
        objectId = "restart",
        icon = "mdi:restart",
        entityCategory = EntityCategory.ENTITY_CATEGORY_CONFIG,
        onPress = { restart() },
    )

    /** Only when the user lets the assistant choose the display language (docs/ARCHITECTURE.md §1). */
    val displayLanguage: SelectEntity? = if (!offerDisplayLanguage) null else SelectEntity(
        key = DISPLAY_LANGUAGE_KEY,
        name = "Display language",
        objectId = "display_language",
        options = DISPLAY_LANGUAGE_OPTIONS.map { it.label },
        icon = "mdi:translate",
        getState = displaySettings.getFlow { displayLanguage }
            .map { if (it in DISPLAY_LANGUAGE_OPTIONS) it.label else "" },
        setState = { label -> DisplayLanguage.ofLabel(label)?.let { displaySettings.language.set(it) } },
    )

    val all: List<Entity>
        get() = listOfNotNull(
            nightMode, displayBrightness, displayNightBrightness, micGain, wakeWordSensitivity, wakeWordThreshold,
            timerRinging, nextTimerSeconds, nextTimerName, restartButton, displayLanguage,
        )

    /**
     * Binds the running satellite: its [timers] feed `timer_ringing` and `next_timer`, [stopRinging] stops a ring,
     * [setDayBrightness] applies a day brightness to the screen (as the `display_brightness` action does).
     */
    fun attach(
        scope: CoroutineScope,
        timers: Flow<List<VoiceTimer>>,
        stopRinging: () -> Unit,
        setDayBrightness: suspend (Int) -> Unit,
    ) {
        this.stopRinging = stopRinging
        this.setDayBrightness = setDayBrightness
        timers.onEach { this.timers.value = it }.launchIn(scope)
    }

    companion object {
        // Ava's entities use 0..3, the voice UI 20..21 (VoiceEntities); stable, although the adapters match by id
        const val NIGHT_MODE_KEY = 22
        const val DISPLAY_BRIGHTNESS_KEY = 23
        const val DISPLAY_NIGHT_BRIGHTNESS_KEY = 24
        const val MIC_GAIN_KEY = 25
        const val WAKE_WORD_SENSITIVITY_KEY = 26
        const val WAKE_WORD_THRESHOLD_KEY = 27
        const val TIMER_RINGING_KEY = 28
        const val NEXT_TIMER_KEY = 29
        const val NEXT_TIMER_NAME_KEY = 30
        const val RESTART_KEY = 31
        const val DISPLAY_LANGUAGE_KEY = 32

        /** The firmware publishes the countdown every 5 s (`on_timer_tick`). */
        const val NEXT_TIMER_INTERVAL_MS = 5_000L

        /** Русский stays in the string table but is not offered for now (docs/ARCHITECTURE.md §1). */
        val DISPLAY_LANGUAGE_OPTIONS = listOf(DisplayLanguage.DE, DisplayLanguage.EN)
    }
}
