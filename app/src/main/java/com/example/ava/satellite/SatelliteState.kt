package com.example.ava.satellite

import com.example.ava.display.DisplayCore
import com.example.ava.display.port.Clock
import com.example.ava.esphome.SessionInfo
import com.example.ava.esphome.voiceassistant.VoiceTimer
import kotlinx.coroutines.flow.StateFlow
import java.net.Inet4Address
import java.net.NetworkInterface

/** Fixed facts about the running satellite, for the system page. */
data class SatelliteInfo(
    /** The name the user gave the device (`friendly_name`). */
    val friendlyName: String,
    /** The ESPHome node name (`name` of the device info), e.g. "android-voice-assistant-abcdef". */
    val nodeName: String,
    val port: Int,
    val appVersion: String,
    /** When the satellite started, on [SatelliteState.clock]. */
    val startedAtMs: Long,
)

/**
 * The one source of the device UI (docs/ARCHITECTURE.md §6.4): owned by `VoiceSatelliteService`, exposed through
 * its binder as `satelliteState`, created and dropped with the satellite.
 *
 * Keep new members flows or plain functions so that the UI stays a pure reader.
 *
 * @property display tiles, lock, adapter overlay, brightness; UI intents go straight to it
 * @property clock the clock of [display] (`LockState.waitUntilMs` is on it)
 * @property voice the state of the assistant for the status icon and the voice overlays
 * @property timers Ava's timers (ringing first)
 * @property sessions the connected API clients
 * @property settings display language, experimental overlay_ask, the remembered day brightness
 * @property restart stops and starts the satellite service (the "restart" of the system page)
 * @property voiceControls the talk ring, Abbrechen, Ja / Nein, the ringing screen, the now-playing bar (WP4)
 * @property history the last requests (§7.1); null = none kept
 * @property listeningAudio WP8: the audio time of the listening bar, read only by the bar
 * @property setDayBrightness sets the day brightness as the `display_brightness` entity does (WP5: the settings
 *   screen, so the running screen follows); null = write the setting only
 */
class SatelliteState(
    val display: DisplayCore,
    val clock: Clock,
    val voice: StateFlow<VoiceUiState>,
    val timers: StateFlow<List<VoiceTimer>>,
    val sessions: StateFlow<List<SessionInfo>>,
    val settings: DisplaySettingsStore,
    val info: SatelliteInfo,
    val restart: () -> Unit,
    val voiceControls: VoiceControls = VoiceControls.None,
    val history: VoiceHistoryStore? = null,
    val setDayBrightness: (suspend (Int) -> Unit)? = null,
    /** WP8: the audio time of the listening bar (§7.4), about ten updates a second while the microphone streams. */
    val listeningAudio: StateFlow<ListeningAudio> = kotlinx.coroutines.flow.MutableStateFlow(ListeningAudio()),
)

/** The IPv4 addresses of the device (Wi-Fi, Ethernet), site-local first; empty when there is no network. */
fun localIpv4Addresses(): List<String> = try {
    NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
        .flatMap { it.inetAddresses.toList() }
        .filterIsInstance<Inet4Address>()
        .sortedByDescending { it.isSiteLocalAddress }
        .mapNotNull { it.hostAddress }
        .distinct()
} catch (e: Exception) {
    emptyList()
}
