package com.example.ava.esphome.voiceassistant

import com.example.ava.esphome.EspHomeState
import com.example.esphomeproto.api.VoiceAssistantEvent
import com.google.protobuf.ByteString

/**
 * What happens in the voice layer, in the order it happens, for the device UI (WP4, docs/ARCHITECTURE.md §6.4, §7.1).
 * [VoiceAssistant.activity] emits these; `satellite/VoiceUiController` reduces them to what the screen shows, so the
 * UI never reads protocol messages.
 */
sealed interface VoiceActivity {
    /** [VoiceAssistant.state] changed (also emitted when it is set to the same value again). */
    data class StateChanged(val state: EspHomeState) : VoiceActivity

    /**
     * A request starts: by the wake word ([wakeWord] = its phrase), by [VoiceAssistant.wakeAssistant] (the talk
     * button, Tasker: [wakeWord] = ""), or as a follow-up after a reply that asked for one ([followUp]).
     */
    data class Woken(val wakeWord: String, val followUp: Boolean) : VoiceActivity

    /** A `VoiceAssistantEventResponse` of the voice session, before the pipeline handles it. */
    data class Event(val type: VoiceAssistantEvent, val data: Map<String, String>) : VoiceActivity

    /** A `VoiceAssistantAnnounceRequest` starts playing; [text] is what a device with a screen shows. */
    data class Announcement(val text: String, val startConversation: Boolean) : VoiceActivity

    /** Microphone audio exactly as it was sent to the adapter (16 kHz mono s16le). */
    class MicAudio(val pcm: ByteString) : VoiceActivity

    /** The user stopped what ran (stop word, [VoiceAssistant.stopAssistant], [VoiceAssistant.cancelAssistant]). */
    data object Cancelled : VoiceActivity
}
