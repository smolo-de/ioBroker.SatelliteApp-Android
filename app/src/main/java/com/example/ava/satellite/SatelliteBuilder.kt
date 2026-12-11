package com.example.ava.satellite

import android.content.Context
import com.example.ava.display.DisplayCore
import com.example.ava.display.port.ActionCall
import com.example.ava.display.port.Clock
import com.example.ava.display.port.KeyValueStore
import com.example.ava.esphome.EspHomeDevice
import com.example.ava.esphome.android.appVersionName
import com.example.ava.esphome.mediaplayer.MediaPlayer
import com.example.ava.esphome.nodeName
import com.example.ava.esphome.voiceassistant.VoiceError
import com.example.ava.services.DeviceBuilder
import com.example.ava.settings.PlayerSettingsStore
import com.example.ava.settings.VoiceSatelliteSettingsStore
import com.example.esphomeproto.api.MediaPlayerState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.File
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlin.coroutines.CoroutineContext

/**
 * The running satellite: the ESPHome device and the display state of the UI. Lives as long as the satellite in
 * `VoiceSatelliteService`: [start] after building, [close] when it stops.
 */
class Satellite(
    val device: EspHomeDevice,
    val state: SatelliteState,
    private val scope: CoroutineScope,
) : AutoCloseable {
    @androidx.annotation.RequiresPermission(android.Manifest.permission.RECORD_AUDIO)
    fun start() = device.start()

    override fun close() {
        device.close()
        scope.cancel()
    }
}

/** Builds the satellite: Ava's device (via [DeviceBuilder]) plus the display core and the UI state holder. */
class SatelliteBuilder @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val deviceBuilder: DeviceBuilder,
    private val satelliteSettingsStore: VoiceSatelliteSettingsStore,
    private val displaySettingsStore: DisplaySettingsStore,
    private val playerSettingsStore: PlayerSettingsStore,
    private val voiceTuningSettingsStore: VoiceTuningSettingsStore,
) {
    suspend fun build(coroutineContext: CoroutineContext, restart: () -> Unit): Satellite {
        val voiceEntities = VoiceEntities()
        val settingsEntities = SettingsEntities(
            displaySettings = displaySettingsStore,
            voiceTuning = voiceTuningSettingsStore,
            offerDisplayLanguage = displaySettingsStore.get().languageFromAssistant,
            restart = restart,
        )
        val device = deviceBuilder.buildVoiceSatellite(
            coroutineContext,
            extraEntities = voiceEntities.all + settingsEntities.all,
        )
        // VoiceOutputImpl is also the music player (Ava's media_player entity plays through it)
        val player = device.voiceAssistant.voiceOutput as? MediaPlayer
        val media = if (player == null) SatelliteMedia.None else SatelliteMedia(
            state = player.state,
            volume = playerSettingsStore.volume,
            currentVolume = { player.volume },
            setPaused = { player.setPaused(it) },
            stop = { player.stop() },
            // as MediaPlayerEntity does for a volume command, so the adapter sees the new volume
            setVolume = {
                player.volume = it
                playerSettingsStore.volume.set(it)
            },
        )
        val satelliteSettings = satelliteSettingsStore.get()
        val displaySettings = displaySettingsStore.get()
        return wireSatellite(
            device = device,
            parentContext = coroutineContext,
            store = PrefsKeyValueStore(context),
            clock = MonotonicClock,
            displaySettings = displaySettingsStore,
            offerOverlayAsk = displaySettings.experimentalOverlayAsk,
            info = SatelliteInfo(
                friendlyName = satelliteSettings.name,
                nodeName = nodeName(satelliteSettings.name, satelliteSettings.macAddress),
                port = satelliteSettings.serverPort,
                appVersion = context.appVersionName(),
                startedAtMs = MonotonicClock.nowMs(),
            ),
            restart = restart,
            voiceEntities = voiceEntities,
            settingsEntities = settingsEntities,
            media = media,
            history = VoiceHistoryStore(File(context.noBackupFilesDir, VoiceHistoryStore.DIR_NAME)),
        )
    }
}

/**
 * Wires the display core into a built (not yet started) [device], in the order WP2 asks for: the core with an
 * emitter to `device.events`, its actions into `device.services`, then the caller starts the device.
 * Also: the screen lock silences the wake word, the day brightness is remembered, and the UI state holder is made.
 *
 * Voice UI (WP4): [voiceEntities] must already be in the device's entity list (`confirm_answer`, `media_title`);
 * [media] is the music player for the now-playing and volume bars; [history] keeps the last requests.
 */
fun wireSatellite(
    device: EspHomeDevice,
    parentContext: CoroutineContext,
    store: KeyValueStore,
    clock: Clock,
    displaySettings: DisplaySettingsStore,
    offerOverlayAsk: Boolean,
    info: SatelliteInfo,
    restart: () -> Unit,
    voiceEntities: VoiceEntities = VoiceEntities(),
    settingsEntities: SettingsEntities? = null,
    media: SatelliteMedia = SatelliteMedia.None,
    history: VoiceHistoryStore? = null,
): Satellite {
    val scope = CoroutineScope(parentContext + SupervisorJob(parentContext.job) + CoroutineName("SatelliteDisplay"))
    val emitter = OrderedEventEmitter(scope) { event, data -> device.events.fire(event, data) }
    val display = DisplayCore(emitter, clock, store, scope, log = { Timber.w("Display: %s", it) })
    // WP5: every display_brightness 5..100 is remembered as the day brightness, also a repeated value (the core's
    // StateFlow would not emit it again after the user reset the day brightness to "as the system"). In order.
    val dayWrites = Channel<Int>(Channel.UNLIMITED)
    scope.launch { for (value in dayWrites) displaySettings.dayBrightness.set(value) }
    val displayActions = display.actions.map { spec ->
        if (spec.name != "display_brightness") spec else spec.copy(handler = { call ->
            spec.handler(call)
            display.brightness.value?.takeIf { it > 0 }?.let { dayWrites.trySend(it) }
        })
    }
    val actions = registerDisplayActions(displayActions, device.services, offerOverlayAsk)
    Timber.d("Display actions: %s", actions)

    // While the screen is locked the wake word is ignored (docs/TILES.md "Screen lock"); the rest of voice is not.
    device.voiceAssistant.wakeWordBlocked = { display.lock.value.locked }

    // display_brightness 0 replaces the day value in DisplayCore.brightness: remember the last real one.
    // (Not distinct: 50, 0, 50 must write 50 again, the day brightness entity may have changed it in between.)
    // (WP5: done by the wrapped display_brightness above, so that a repeated value is written again.)

    val voiceAssistant = device.voiceAssistant
    val timers = voiceAssistant.allTimers.stateIn(scope, SharingStarted.Eagerly, emptyList())

    // WP7: the microphone without the wake word follows the assistant (§7.3); subscribed before the device starts
    val onDemand = voiceAssistant.voiceInput as? OnDemandVoiceInput
    onDemand?.let { scope.followAssistant(it, voiceAssistant.activity, timers) }
    val wakeWordListening = onDemand?.listenForWakeWord?.stateIn(scope, SharingStarted.Eagerly, true)
        ?: MutableStateFlow(true)

    // the settings entities (WP4): timers, and the day brightness applied as the display_brightness action does
    val brightnessAction = displayActions.firstOrNull { it.name == "display_brightness" }
    val setDayBrightness: suspend (Int) -> Unit = { value ->
        // as the firmware's number: a screen the adapter darkened stays dark, the value applies when it lights
        if (display.brightness.value == 0 || brightnessAction == null) displaySettings.dayBrightness.set(value)
        else brightnessAction.handler(ActionCall(mapOf("brightness" to value)))
    }
    settingsEntities?.attach(
        scope = scope,
        timers = timers,
        stopRinging = { voiceAssistant.stopTimer() },
        setDayBrightness = setDayBrightness,
    )

    // the conversation box, the timing and the history (§7.1)
    val recordHistory = displaySettings.getFlow { recordHistory }.stateIn(scope, SharingStarted.Eagerly, true)
    val controller = VoiceUiController(
        scope = scope,
        clock = clock,
        activity = voiceAssistant.activity,
        replyPlaying = voiceAssistant.voiceOutput.replyState.map { it == MediaPlayerState.MEDIA_PLAYER_STATE_PLAYING }
            .distinctUntilChanged(),
        cancelVoice = { voiceAssistant.cancelAssistant() },
        fireConfirm = { voiceEntities.confirmAnswer.trigger(it) },
        history = history,
        recordAudio = { recordHistory.value },
    )

    // the music: now playing, the volume and its bar (2 s after a change, not at the start)
    val mediaState = media.state.stateIn(scope, SharingStarted.Eagerly, MediaPlayerState.MEDIA_PLAYER_STATE_IDLE)
    val volume = media.volume.stateIn(scope, SharingStarted.Eagerly, media.currentVolume())
    val volumeShown = MutableStateFlow(false)
    scope.launch {
        media.volume.distinctUntilChanged().drop(1).collectLatest {
            volumeShown.value = true
            delay(VOLUME_BAR_MS)
            volumeShown.value = false
        }
    }
    val nowPlaying = combine(mediaState, voiceEntities.mediaTitle) { s, title -> nowPlaying(s, title) }

    val base = combine(voiceAssistant.state, voiceAssistant.voiceInput.muted, timers, wakeWordListening) { state, muted, t, w ->
        voiceUiState(state, muted, t).copy(wakeWordListening = w)
    }
    val voice = combine(base, controller.conversation, nowPlaying, volume, volumeShown) { b, c, np, v, vs ->
        b.copy(
            heard = c.heard, answer = c.answer, askYesNo = c.askYesNo, conversationShown = c.shown,
            confirmed = c.confirmed, request = c.request, nowPlaying = np, volume = v, volumeShown = vs,
            listening = c.listening,
        )
    }.stateIn(scope, SharingStarted.Eagerly, VoiceUiState())

    val controls = object : VoiceControls {
        override fun talk() {
            val v = voice.value
            when {
                v.phase.active || v.phase == VoiceUiState.Phase.Error ||
                    voiceAssistant.state.value is VoiceError -> controller.cancel()
                talkBlock(v, display.lock.value.locked) == null -> voiceAssistant.wakeAssistant()
            }
        }

        override fun assist() {
            // WP7: the assist key (§7.3); the satellite runs here, ServiceViewModel starts a stopped one first
            when (assistAction(running = true, voice = voice.value, locked = display.lock.value.locked)) {
                AssistAction.REQUEST -> {
                    controller.markAssist()
                    voiceAssistant.wakeAssistant()
                }
                AssistAction.STOP_TIMER -> voiceAssistant.stopTimer()
                AssistAction.SHOW, AssistAction.START_SATELLITE -> {}
            }
        }

        override fun cancel() = controller.cancel()
        override fun dismissAnswer() = controller.dismiss()
        override fun confirm(yes: Boolean) = controller.confirm(yes)
        override fun stopRinging() = voiceAssistant.stopTimer()
        override fun mediaPlayPause() = media.setPaused(mediaState.value == MediaPlayerState.MEDIA_PLAYER_STATE_PLAYING)
        override fun mediaStop() = media.stop()
        override fun volumeStep(up: Boolean) {
            val step = if (up) SatelliteMedia.VOLUME_STEP else -SatelliteMedia.VOLUME_STEP
            val next = ((media.currentVolume() + step) * 100).roundToInt().coerceIn(0, 100) / 100f
            scope.launch { media.setVolume(next) }
        }
    }

    val state = SatelliteState(
        display = display,
        clock = clock,
        voice = voice,
        timers = timers,
        sessions = device.sessions,
        settings = displaySettings,
        info = info,
        restart = restart,
        voiceControls = controls,
        history = history,
        setDayBrightness = setDayBrightness,
        listeningAudio = controller.listeningAudio,
    )
    return Satellite(device, state, scope)
}

/** How long the volume bar stays after the last change (base/display.yaml). */
const val VOLUME_BAR_MS = 2_000L
