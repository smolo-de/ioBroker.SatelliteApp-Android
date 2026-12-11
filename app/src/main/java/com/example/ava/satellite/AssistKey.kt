package com.example.ava.satellite

import android.content.Intent

/** What an assist launch does (docs/ARCHITECTURE.md §7.3); the screen always comes to the front. */
enum class AssistAction {
    /** The satellite is stopped: start it, then ask again once the voice session is there (bounded wait). */
    START_SATELLITE,

    /** Start a request, the same call as the talk ring's start (`VoiceAssistant.wakeAssistant()`), never a cancel. */
    REQUEST,

    /** A timer rings: stop it, as the wake word does. */
    STOP_TIMER,

    /** Nothing more: no voice session, muted or locked (the screen shows why), or a request listens / thinks. */
    SHOW,
}

/**
 * The assist key behaves as if the wake word had been heard (docs/ARCHITECTURE.md §7.3):
 *
 * | state | action |
 * |---|---|
 * | satellite not running | [AssistAction.START_SATELLITE] |
 * | no voice session | [AssistAction.SHOW] (the "no assistant connected" hint) |
 * | microphone muted, or locked by the PIN lock | [AssistAction.SHOW] (the ring shows why) |
 * | a timer rings | [AssistAction.STOP_TIMER] |
 * | listening or thinking | [AssistAction.SHOW] (a wake word does nothing then) |
 * | idle, replying, error | [AssistAction.REQUEST] (a wake word interrupts a reply and listens) |
 *
 * @param running the satellite service runs (there is a [SatelliteState])
 * @param voice the voice state of the running satellite (ignored when not [running])
 * @param locked the PIN lock of the display is locked
 */
fun assistAction(running: Boolean, voice: VoiceUiState, locked: Boolean): AssistAction = when {
    !running -> AssistAction.START_SATELLITE
    talkBlock(voice, locked) != null -> AssistAction.SHOW
    voice.ringing -> AssistAction.STOP_TIMER
    voice.phase == VoiceUiState.Phase.Listening || voice.phase == VoiceUiState.Phase.Thinking -> AssistAction.SHOW
    else -> AssistAction.REQUEST
}

/**
 * Whether an intent that reached `MainActivity` is a new assist launch to act on: `ACTION_ASSIST`, not a recreate
 * of the activity ([restored], a configuration or language change keeps the old intent) and not a launch from the
 * recents screen (it repeats the intent that created the task).
 */
fun isAssistLaunch(action: String?, flags: Int, restored: Boolean): Boolean =
    action == Intent.ACTION_ASSIST && !restored && (flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0
