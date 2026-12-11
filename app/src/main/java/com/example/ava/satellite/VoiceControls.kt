package com.example.ava.satellite

import com.example.esphomeproto.api.MediaPlayerState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * What the device UI can do with the voice layer and the music (docs/ARCHITECTURE.md §7, §7.1). The UI calls these;
 * it never talks to Ava's classes itself.
 */
interface VoiceControls {
    /** A tap on the talk ring: starts a request without the wake word, or stops the one that runs. */
    fun talk()

    /**
     * WP7: the assist key of the system (docs/ARCHITECTURE.md §7.3): as if the wake word had been heard, decided by
     * [assistAction]; a request it starts is named "assist key" in the history.
     */
    fun assist()

    /** "Abbrechen": stops the request at once (recording, waiting, the spoken reply) and closes the box. */
    fun cancel()

    /** A touch on the answer: stops it and closes the box (not while Ja / Nein wait). */
    fun dismissAnswer()

    /** A touch on Ja / Nein: fires `confirm_answer` and stops listening, as the firmware does. */
    fun confirm(yes: Boolean)

    /** A touch on the ringing screen. */
    fun stopRinging()

    fun mediaPlayPause()
    fun mediaStop()

    /** One volume step (5 %) up or down, as the firmware's buttons. */
    fun volumeStep(up: Boolean)

    /** Does nothing (screenshots, a satellite without voice). */
    object None : VoiceControls {
        override fun talk() {}
        override fun assist() {}
        override fun cancel() {}
        override fun dismissAnswer() {}
        override fun confirm(yes: Boolean) {}
        override fun stopRinging() {}
        override fun mediaPlayPause() {}
        override fun mediaStop() {}
        override fun volumeStep(up: Boolean) {}
    }
}

/**
 * The music player of the satellite (Ava's media player, the `media_player` entity) as the now-playing bar and the
 * volume bar need it. [setVolume] must do what the entity does for a volume command (player and stored setting).
 */
class SatelliteMedia(
    val state: Flow<MediaPlayerState>,
    val volume: Flow<Float>,
    val currentVolume: () -> Float,
    val setPaused: (Boolean) -> Unit,
    val stop: () -> Unit,
    val setVolume: suspend (Float) -> Unit,
) {
    companion object {
        const val VOLUME_STEP = 0.05f

        val None = SatelliteMedia(
            state = emptyFlow(), volume = emptyFlow(), currentVolume = { 1f },
            setPaused = {}, stop = {}, setVolume = {},
        )
    }
}

/** The now-playing bar shows while music plays or is paused (base/display.yaml `media_bar`). */
fun nowPlaying(state: MediaPlayerState, title: String): NowPlaying? = when (state) {
    MediaPlayerState.MEDIA_PLAYER_STATE_PLAYING -> NowPlaying(title, playing = true)
    MediaPlayerState.MEDIA_PLAYER_STATE_PAUSED -> NowPlaying(title, playing = false)
    else -> null
}
