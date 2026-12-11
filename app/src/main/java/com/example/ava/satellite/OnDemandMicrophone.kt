package com.example.ava.satellite

import com.example.ava.esphome.voiceassistant.AudioResult
import com.example.ava.esphome.voiceassistant.Listening
import com.example.ava.esphome.voiceassistant.Processing
import com.example.ava.esphome.voiceassistant.Responding
import com.example.ava.esphome.voiceassistant.VoiceActivity
import com.example.ava.esphome.voiceassistant.VoiceError
import com.example.ava.esphome.voiceassistant.VoiceInput
import com.example.ava.esphome.voiceassistant.VoiceTimer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

/**
 * How long the microphone stays open after the assistant became idle in the mode without the wake word. Covers the
 * moment between the end of a reply and the follow-up question it asks for (the voice layer passes through idle
 * there), so a follow-up never waits for the microphone to start again. One delay per request, nothing periodic.
 */
const val MIC_CLOSE_DELAY_MS = 1_000L

/**
 * Whether the assistant is busy after [activity], given it was [busy] before: the "active" signal of the on-demand
 * microphone (docs/ARCHITECTURE.md §7.3), without the ringing timer (see [followAssistant]).
 *
 * - [VoiceActivity.Woken] (talk ring, assist key, wake word, follow-up): busy at once. It is emitted by
 *   `VoiceAssistant.wakeAssistant()` before the wake sound plays and before the pipeline asks the adapter for a run,
 *   so the microphone starts while the wake sound plays.
 * - [VoiceActivity.Announcement] (ioBroker speaks, possibly with `start_conversation`): busy.
 * - [VoiceActivity.StateChanged]: busy while listening, thinking, replying or in an error (its sound ends the run);
 *   idle on `Connected` / `Disconnected` (the run ended, was cancelled, or the voice session dropped).
 * - Everything else (events, audio, cancel) changes nothing: a cancel is always followed by `StateChanged`.
 */
fun assistantBusyAfter(busy: Boolean, activity: VoiceActivity): Boolean = when (activity) {
    is VoiceActivity.Woken -> true
    is VoiceActivity.Announcement -> true
    is VoiceActivity.StateChanged -> activity.state.let {
        it is Listening || it is Processing || it is Responding || it is VoiceError
    }
    else -> busy
}

/**
 * The setting "Listen for the wake word" (docs/ARCHITECTURE.md §7.3) around Ava's [VoiceInput]: the capture flow of
 * [inner] (microphone, feature extraction, wake and stop word models) is collected only while it is needed.
 *
 * - [listenForWakeWord] on (the default): the capture of [inner] runs all the time, as in version 0.1.0.
 * - off: [inner] is collected only while [active] (fed by [followAssistant]): from the moment a request starts
 *   until the assistant is idle again plus [closeDelayMs]. While idle nothing is captured: the microphone is
 *   released and the models are cleared, exactly as when muted (the completion of `inner.start()` does that).
 * - A change of the setting applies at once: on opens the microphone; off closes it when the assistant is idle
 *   (after [closeDelayMs]), or after the activity that runs.
 * - The mute switch is applied by [inner] and wins over everything. Wake words stay configured and reported.
 */
class OnDemandVoiceInput(
    private val inner: VoiceInput,
    /** The setting; also shown by the UI (the hint under the talk ring). */
    val listenForWakeWord: Flow<Boolean>,
    private val closeDelayMs: Long = MIC_CLOSE_DELAY_MS,
) : VoiceInput by inner {
    private val _active = MutableStateFlow(false)

    /** The assistant is busy (see [followAssistant]); the microphone runs while this is true. */
    val active: StateFlow<Boolean> = _active.asStateFlow()

    fun setActive(active: Boolean) {
        _active.value = active
    }

    override fun start(): Flow<AudioResult> = combine(listenForWakeWord, _active) { listen, active -> listen || active }
        .transformLatest { open ->
            // closing waits a moment (a follow-up passes through idle); opening never waits
            if (!open) delay(closeDelayMs)
            emit(open)
        }
        .distinctUntilChanged()
        .flatMapLatest { open -> if (open) inner.start() else emptyFlow() }
}

/**
 * Feeds [input]'s [OnDemandVoiceInput.active] from the voice layer until [this] scope ends: busy by
 * [assistantBusyAfter] over [activity], or a timer rings (in [timers]; the ringing needs the stop word and the wake
 * word that stops it). Subscribes before it returns, so call it before the device starts. Nothing runs while
 * nothing happens: both are suspended collectors.
 */
fun CoroutineScope.followAssistant(
    input: OnDemandVoiceInput,
    activity: Flow<VoiceActivity>,
    timers: Flow<List<VoiceTimer>>,
) {
    val busy = MutableStateFlow(false)
    launch(start = CoroutineStart.UNDISPATCHED) {
        activity.collect { busy.value = assistantBusyAfter(busy.value, it) }
    }
    launch(start = CoroutineStart.UNDISPATCHED) {
        combine(busy, timers) { b, t -> b || t.any { it is VoiceTimer.Ringing } }
            .collect { input.setActive(it) }
    }
}
