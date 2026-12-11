package com.example.ava.satellite

import android.content.Context
import com.example.ava.display.DisplayCore
import com.example.ava.display.port.Clock
import com.example.ava.display.port.KeyValueStore
import com.example.ava.esphome.EspHomeDevice
import com.example.ava.esphome.android.appVersionName
import com.example.ava.esphome.nodeName
import com.example.ava.services.DeviceBuilder
import com.example.ava.settings.VoiceSatelliteSettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.job
import timber.log.Timber
import javax.inject.Inject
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
) {
    suspend fun build(coroutineContext: CoroutineContext, restart: () -> Unit): Satellite {
        val device = deviceBuilder.buildVoiceSatellite(coroutineContext)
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
        )
    }
}

/**
 * Wires the display core into a built (not yet started) [device], in the order WP2 asks for: the core with an
 * emitter to `device.events`, its actions into `device.services`, then the caller starts the device.
 * Also: the screen lock silences the wake word, the day brightness is remembered, and the UI state holder is made.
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
): Satellite {
    val scope = CoroutineScope(parentContext + SupervisorJob(parentContext.job) + CoroutineName("SatelliteDisplay"))
    val emitter = OrderedEventEmitter(scope) { event, data -> device.events.fire(event, data) }
    val display = DisplayCore(emitter, clock, store, scope, log = { Timber.w("Display: %s", it) })
    val actions = registerDisplayActions(display.actions, device.services, offerOverlayAsk)
    Timber.d("Display actions: %s", actions)

    // While the screen is locked the wake word is ignored (docs/TILES.md "Screen lock"); the rest of voice is not.
    device.voiceAssistant.wakeWordBlocked = { display.lock.value.locked }

    // display_brightness 0 replaces the day value in DisplayCore.brightness: remember the last real one.
    display.brightness.filterNotNull().filter { it > 0 }.distinctUntilChanged()
        .onEach { displaySettings.dayBrightness.set(it) }
        .launchIn(scope)

    val voiceAssistant = device.voiceAssistant
    val timers = voiceAssistant.allTimers.stateIn(scope, SharingStarted.Eagerly, emptyList())
    val voice = combine(voiceAssistant.state, voiceAssistant.voiceInput.muted, timers) { state, muted, t ->
        voiceUiState(state, muted, t)
    }.stateIn(scope, SharingStarted.Eagerly, VoiceUiState())

    val state = SatelliteState(
        display = display,
        clock = clock,
        voice = voice,
        timers = timers,
        sessions = device.sessions,
        settings = displaySettings,
        info = info,
        restart = restart,
    )
    return Satellite(device, state, scope)
}
