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

/** The music the media player plays, for the now-playing bar: [title] of the `media_title` entity ("" = none). */
data class NowPlaying(val title: String, val playing: Boolean)

/**
 * What the device UI shows of the voice assistant (docs/ARCHITECTURE.md §6.4, §7.1). The UI never parses protocol
 * messages; it reads this. Built in [wireSatellite] from [VoiceUiController] (the conversation and the timing), Ava's
 * voice state, the microphone mute, the timers and the media player.
 */
data class VoiceUiState(
    val phase: Phase = Phase.NotConnected,
    /** STT_END text of the current turn ("" = nothing heard yet or a new turn). */
    val heard: String = "",
    /** TTS_START text, or the text of an announcement; cut as the firmware cuts it. */
    val answer: String = "",
    /** The firmware's rule for showing Ja / Nein (base/display.yaml `on_listening`): a question listens for its answer. */
    val askYesNo: Boolean = false,
    val ringing: Boolean = false,
    val nowPlaying: NowPlaying? = null,
    /** 0..1. */
    val volume: Float = 1f,
    /** The conversation box is up (`dialog_box` of the firmware): what was heard, the answer, Ja / Nein. */
    val conversationShown: Boolean = false,
    /** The last Ja / Nein touch, shown in place of what was heard (true = Ja); null = none. */
    val confirmed: Boolean? = null,
    /** The name of the ringing timer ("" = none or unnamed). */
    val ringingName: String = "",
    /** The volume bar is up: the volume changed within the last 2 s. */
    val volumeShown: Boolean = false,
    /** The microphone is muted (also while a request runs, unlike [Phase.MicOff]). */
    val micMuted: Boolean = false,
    /** The timing of the current request, or of the last one when none runs; null = none since the start. */
    val request: RequestTiming? = null,
    /** WP7: the satellite listens for the wake word; false = only the talk ring and the assist key start a request. */
    val wakeWordListening: Boolean = true,
    /**
     * WP8: the listening bar while the microphone streams to the adapter (§7.4), null = not listening. Its audio time
     * is [SatelliteState.listeningAudio] (updated often, kept out of this state).
     */
    val listening: ListeningBar? = null,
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

/** Why the talk ring cannot start a request now (docs/ARCHITECTURE.md §7.1); null = it can. */
enum class TalkBlock { NotConnected, MicOff, Locked }

/** The talk ring is disabled without a voice session, with the microphone muted or the screen locked. */
fun talkBlock(voice: VoiceUiState, locked: Boolean): TalkBlock? = when {
    voice.phase == VoiceUiState.Phase.NotConnected -> TalkBlock.NotConnected
    voice.micMuted || voice.phase == VoiceUiState.Phase.MicOff -> TalkBlock.MicOff
    locked -> TalkBlock.Locked
    else -> null
}

/** The part of [VoiceUiState] that follows from Ava's state, the mute switch and the timers. */
fun voiceUiState(state: EspHomeState, micMuted: Boolean, timers: List<VoiceTimer>): VoiceUiState {
    val ringing = timers.firstOrNull { it is VoiceTimer.Ringing }
    return VoiceUiState(
        phase = voicePhase(state, micMuted),
        ringing = ringing != null,
        ringingName = ringing?.name.orEmpty(),
        micMuted = micMuted,
    )
}
