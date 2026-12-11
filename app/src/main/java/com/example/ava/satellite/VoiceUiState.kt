package com.example.ava.satellite

import com.example.ava.esphome.Connected
import com.example.ava.esphome.Disconnected
import com.example.ava.esphome.EspHomeState
import com.example.ava.esphome.ServerError
import com.example.ava.esphome.Stopped
import com.example.ava.esphome.voiceassistant.Listening
import com.example.ava.esphome.voiceassistant.Processing
import com.example.ava.esphome.voiceassistant.Responding
import com.example.ava.esphome.voiceassistant.VoiceError
import com.example.ava.esphome.voiceassistant.VoiceTimer

/** The music the media player plays, for the now-playing bar (WP4). */
data class NowPlaying(val title: String, val playing: Boolean)

/**
 * What the device UI shows of the voice assistant (docs/ARCHITECTURE.md §6.4). The UI never parses protocol
 * messages; it reads this.
 *
 * WP3 fills [phase] and [ringing]; the other fields keep their defaults until WP4 derives them from the
 * `VoiceAssistantEventResponse` stream and the media players (replace [voiceUiState] / the flow built in
 * [SatelliteBuilder] then).
 */
data class VoiceUiState(
    val phase: Phase = Phase.NotConnected,
    /** STT_END text. */
    val heard: String = "",
    /** TTS_START text, or the text of an announcement. */
    val answer: String = "",
    /** The firmware's rule for showing Ja / Nein (base/display.yaml). */
    val askYesNo: Boolean = false,
    val ringing: Boolean = false,
    val nowPlaying: NowPlaying? = null,
    /** 0..1. */
    val volume: Float = 1f,
) {
    enum class Phase {
        Idle, Listening, Thinking, Replying, Error, NotConnected, MicOff;

        /** The assistant is doing something: the screen lights up for it (brightness 0 / night). */
        val active: Boolean get() = this == Listening || this == Thinking || this == Replying
    }
}

/**
 * The phase of the status icon from Ava's voice state and the microphone mute, by the rule of the firmware
 * (`lbl_status` in base/display.yaml): muted shows only while idle.
 */
fun voicePhase(state: EspHomeState, micMuted: Boolean): VoiceUiState.Phase = when (state) {
    is Connected -> if (micMuted) VoiceUiState.Phase.MicOff else VoiceUiState.Phase.Idle
    is Listening -> VoiceUiState.Phase.Listening
    is Processing -> VoiceUiState.Phase.Thinking
    is Responding -> VoiceUiState.Phase.Replying
    is VoiceError, is ServerError -> VoiceUiState.Phase.Error
    is Disconnected, is Stopped -> VoiceUiState.Phase.NotConnected
    else -> VoiceUiState.Phase.Idle
}

/** The part of [VoiceUiState] WP3 can derive: the phase and whether a timer rings. */
fun voiceUiState(state: EspHomeState, micMuted: Boolean, timers: List<VoiceTimer>): VoiceUiState =
    VoiceUiState(phase = voicePhase(state, micMuted), ringing = timers.any { it is VoiceTimer.Ringing })
