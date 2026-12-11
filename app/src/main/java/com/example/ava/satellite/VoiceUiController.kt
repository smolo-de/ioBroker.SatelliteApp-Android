package com.example.ava.satellite

import com.example.ava.display.port.Clock
import com.example.ava.esphome.Connected
import com.example.ava.esphome.EspHomeState
import com.example.ava.esphome.voiceassistant.Listening
import com.example.ava.esphome.voiceassistant.Processing
import com.example.ava.esphome.voiceassistant.Responding
import com.example.ava.esphome.voiceassistant.VoiceActivity
import com.example.ava.esphome.voiceassistant.VoiceError
import com.example.esphomeproto.api.VoiceAssistantEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.io.ByteArrayOutputStream

/**
 * The conversation box of the device UI and the timing of the current request, as [VoiceUiController] keeps them.
 * Mirrors `dialog_box`, `lbl_heard`, `lbl_answer`, `dlg_question` and the Ja/Nein buttons of base/display.yaml.
 */
data class Conversation(
    val heard: String = "",
    val answer: String = "",
    /** The answer asks something (contains "?"): when the microphone opens again it waits for Ja / Nein. */
    val question: Boolean = false,
    val askYesNo: Boolean = false,
    val confirmed: Boolean? = null,
    val shown: Boolean = false,
    val request: RequestTiming? = null,
    /** WP8: the listening bar while the microphone streams to the adapter (§7.4); null = not listening. */
    val listening: ListeningBar? = null,
)

/**
 * Reduces the [VoiceActivity] of the voice layer (and the reply player) to [conversation], by the rules of the
 * firmware's display (base/display.yaml, `voice_assistant:` triggers and the `dialog_hide` / `confirm_by_touch`
 * scripts), times every request (docs/ARCHITECTURE.md §7.1) and writes the history.
 *
 * Every input is handled in order on one coroutine, so the state needs no lock.
 *
 * @param clock the satellite clock (ms) for the timing
 * @param activity [com.example.ava.esphome.voiceassistant.VoiceAssistant.activity]
 * @param replyPlaying the reply player plays (VoiceOutput.replyState == PLAYING)
 * @param cancelVoice stops the voice layer at once (VoiceAssistant.cancelAssistant)
 * @param fireConfirm triggers the `confirm_answer` event entity with "yes" / "no"
 * @param history where finished requests go; null = no history
 * @param recordAudio whether the microphone audio of a request is kept with it (the history setting)
 * @param wallClock ms since 1970 for the history entries
 */
class VoiceUiController(
    private val scope: CoroutineScope,
    private val clock: Clock,
    activity: Flow<VoiceActivity>,
    replyPlaying: Flow<Boolean>,
    private val cancelVoice: () -> Unit,
    private val fireConfirm: (String) -> Unit,
    private val history: VoiceHistoryStore? = null,
    private val recordAudio: () -> Boolean = { true },
    private val wallClock: () -> Long = System::currentTimeMillis,
) {
    private sealed interface Input {
        class Act(val activity: VoiceActivity) : Input
        class Playing(val playing: Boolean) : Input
        class Confirm(val yes: Boolean) : Input
        data object Dismiss : Input
        data object Cancel : Input
        data object Assist : Input
        class HideCheck(val generation: Int) : Input
    }

    private val inputs = Channel<Input>(Channel.UNLIMITED)
    private val _conversation = MutableStateFlow(Conversation())
    val conversation: StateFlow<Conversation> = _conversation.asStateFlow()

    /** The voice layer runs (`voice_assistant.is_running` or an announcement plays). */
    private val running = MutableStateFlow(false)
    private var state: EspHomeState = Connected

    // WP8: the listening bar (§7.4) of the run that listens now
    private var meter: ListeningMeter? = null
    private var wokenFollowUp = false
    private var wokenByPhrase = false
    private var publishedAudioMs = 0L
    private val _listeningAudio = MutableStateFlow(ListeningAudio())

    /** WP8: the audio time of the listening bar, about ten updates a second while it streams (see [ListeningAudio]). */
    val listeningAudio: StateFlow<ListeningAudio> = _listeningAudio.asStateFlow()
    private var hideJob: Job? = null

    /** An announcement plays (no run): its end is no `on_end`, the box goes 6 s after it played (dialog_hide). */
    private var announcing = false
    private var hideGeneration = 0

    // the open request
    private var trigger = VoiceTrigger.BUTTON

    /** WP7: when [markAssist] came last (clock ms); null = none pending. */
    private var assistMarkMs: Long? = null
    private var startedAtWallMs = 0L
    private var requestOpen = false
    private var requestHeard = ""
    private var requestAnswer = ""
    private var requestCancelled = false
    private var requestConfirmed: Boolean? = null
    private val pcm = ByteArrayOutputStream()

    init {
        // UNDISPATCHED: subscribed before the device starts, so nothing of the (non-replaying) activity is missed
        scope.launch(start = CoroutineStart.UNDISPATCHED) { activity.collect { inputs.send(Input.Act(it)) } }
        scope.launch(start = CoroutineStart.UNDISPATCHED) { replyPlaying.collect { inputs.send(Input.Playing(it)) } }
        scope.launch {
            for (input in inputs) {
                try {
                    handle(input)
                } catch (e: Exception) {
                    Timber.e(e, "Voice UI: %s failed", input)
                }
            }
        }
    }

    /** A touch on Ja / Nein: only while they are shown (`confirm_by_touch`). */
    fun confirm(yes: Boolean) {
        inputs.trySend(Input.Confirm(yes))
    }

    /** A touch on the answer: stops the reply and closes the box; ignored while Ja / Nein wait for an answer. */
    fun dismiss() {
        inputs.trySend(Input.Dismiss)
    }

    /** "Abbrechen" or a tap on the talk ring while a request runs: stops it at once and closes the box. */
    fun cancel() {
        inputs.trySend(Input.Cancel)
    }

    /**
     * WP7: the next request without a wake word comes from the assist key, not the talk ring (for the history).
     * Call right before `wakeAssistant()`; taken by the next start within [ASSIST_MARK_MS] only.
     */
    fun markAssist() {
        inputs.trySend(Input.Assist)
    }

    private val conv get() = _conversation.value
    private fun update(transform: Conversation.() -> Conversation) {
        _conversation.value = _conversation.value.transform()
    }

    private fun now() = clock.nowMs()

    private suspend fun handle(input: Input) {
        when (input) {
            is Input.Act -> onActivity(input.activity)
            is Input.Playing -> conv.request?.let { r -> update { copy(request = r.replyPlaying(input.playing, now())) } }
            is Input.Confirm -> onConfirm(input.yes)
            Input.Dismiss -> if (!conv.askYesNo) stopAndClose()
            Input.Cancel -> stopAndClose()
            Input.Assist -> assistMarkMs = now()
            is Input.HideCheck -> if (input.generation == hideGeneration && !running.value) close()
        }
    }

    private suspend fun onActivity(a: VoiceActivity) {
        when (a) {
            is VoiceActivity.StateChanged -> onState(a.state)
            is VoiceActivity.Woken -> onWoken(a)
            is VoiceActivity.Event -> onEvent(a)
            // an announcement shows its text like a reply (ESPHome fires on_tts_start for it)
            is VoiceActivity.Announcement -> {
                announcing = true
                onTtsStart(a.text)
            }
            is VoiceActivity.MicAudio -> {
                if (requestOpen && recordAudio() && pcm.size() < MAX_RECORDING_BYTES) a.pcm.writeTo(pcm)
                meter?.let { onListeningAudio(it, a.pcm) }
            }
            VoiceActivity.Cancelled -> if (requestOpen) requestCancelled = true
        }
    }

    private suspend fun onState(new: EspHomeState) {
        val old = state
        state = new
        val wasRunning = running.value
        running.value = new is Listening || new is Processing || new is Responding || new is VoiceError
        if (new is Listening && old !is Listening) startListeningBar()
        if (new !is Listening && old is Listening) stopListeningBar()
        if (new is Listening && old !is Listening) onListening()
        if (new is Processing) markSpeechEnd()
        // on_end: the run is over (a follow-up starts a new one right after); an announcement has none
        if (wasRunning && !running.value) {
            finishRequest()
            if (!announcing) startHide()
            announcing = false
        }
    }

    private suspend fun onWoken(a: VoiceActivity.Woken) {
        finishRequest()
        announcing = false
        wokenFollowUp = a.followUp
        wokenByPhrase = !a.followUp && a.wakeWord.isNotEmpty()
        val assist = assistMarkMs?.let { now() - it <= ASSIST_MARK_MS } == true
        assistMarkMs = null
        trigger = when {
            a.followUp -> VoiceTrigger.FOLLOW_UP
            a.wakeWord.isEmpty() -> if (assist) VoiceTrigger.ASSIST else VoiceTrigger.BUTTON
            else -> a.wakeWord
        }
        startedAtWallMs = wallClock()
        requestOpen = true
        requestHeard = ""
        requestAnswer = ""
        requestCancelled = false
        requestConfirmed = null
        pcm.reset()
        // A new request (not a follow-up) replaces what is still shown of the last one.
        if (!a.followUp && conv.shown) {
            stopHide()
            update { Conversation() }
        }
        update { copy(request = RequestTiming(startedAtMs = now())) }
    }

    private fun onEvent(e: VoiceActivity.Event) {
        when (e.type) {
            VoiceAssistantEvent.VOICE_ASSISTANT_STT_VAD_END -> markSpeechEnd()
            VoiceAssistantEvent.VOICE_ASSISTANT_STT_END -> {
                markSpeechEnd()
                val heard = e.data["text"].orEmpty()
                if (requestOpen) requestHeard = heard
                // on_stt_end: a new turn
                stopHide()
                update {
                    copy(
                        heard = heard, answer = "", askYesNo = false, question = false, confirmed = null,
                        shown = shown || heard.isNotEmpty(),
                    )
                }
            }

            VoiceAssistantEvent.VOICE_ASSISTANT_TTS_START -> onTtsStart(e.data["text"].orEmpty())
            else -> {}
        }
    }

    /** on_tts_start: the answer (cut at "[[", 240 characters); a "?" makes it a question; then dialog_hide. */
    private fun onTtsStart(raw: String) {
        val (text, question) = answerText(raw)
        if (requestOpen && text.isNotEmpty()) requestAnswer = text
        update {
            copy(answer = text, question = question, askYesNo = false, shown = shown || text.isNotEmpty())
        }
        startHide()
    }

    /** WP8: the microphone streams for a new run: a full bar, waiting for speech. */
    private fun startListeningBar() {
        val m = ListeningMeter(followUp = wokenFollowUp, wakeWordPhrase = wokenByPhrase)
        meter = m
        publishedAudioMs = 0
        _listeningAudio.value = ListeningAudio(0, now(), live = true)
        update { copy(listening = m.bar) }
    }

    /** WP8: the recording ended (STT_VAD_END), was aborted or cancelled: the bar goes. */
    private fun stopListeningBar() {
        val m = meter ?: return
        meter = null
        _listeningAudio.value = ListeningAudio(m.audioMs, now(), live = false)
        update { copy(listening = null) }
    }

    /** WP8: one streamed chunk: count it, estimate speech, publish the phase at once and the time ten times a second. */
    private fun onListeningAudio(m: ListeningMeter, chunk: com.google.protobuf.ByteString) {
        if (m.push(chunk)) update { copy(listening = m.bar) }
        if (m.audioMs - publishedAudioMs >= ListeningAudio.UPDATE_MS) {
            publishedAudioMs = m.audioMs
            _listeningAudio.value = ListeningAudio(m.audioMs, now(), live = true)
        }
    }

    /** on_listening: right after a question the microphone listens for its answer: Ja / Nein. */
    private fun onListening() {
        if (conv.question && conv.answer.isNotEmpty()) {
            stopHide()
            update { copy(askYesNo = true, heard = "", confirmed = null, shown = true) }
        }
    }

    private fun onConfirm(yes: Boolean) {
        if (!conv.askYesNo) return
        fireConfirm(if (yes) "yes" else "no")
        if (requestOpen) requestConfirmed = yes
        update { copy(askYesNo = false, heard = "", confirmed = yes, question = false) }
        // stop listening; the assistant announces its answer to the touch
        cancelVoice()
        startHide()
    }

    /** stop_reply and hide the box at once (a touch on the answer, "Abbrechen", the ring). */
    private fun stopAndClose() {
        stopHide()
        if (running.value) cancelVoice()
        close()
    }

    private fun close() {
        update { Conversation(request = request) }
    }

    private fun markSpeechEnd() {
        if (!requestOpen) return
        conv.request?.let { r -> update { copy(request = r.speechEnded(now())) } }
    }

    private suspend fun finishRequest() {
        if (!requestOpen) return
        requestOpen = false
        val r = (conv.request ?: return).ended(now())
        update { copy(request = r) }
        val store = history ?: return
        val entry = VoiceHistoryEntry(
            id = startedAtWallMs,
            trigger = trigger,
            heard = requestHeard,
            answer = requestAnswer,
            recordingMs = r.recordingMs,
            waitingMs = r.waitingMs,
            replyMs = r.replyMs,
            totalMs = r.totalMs,
            cancelled = requestCancelled,
            confirmed = requestConfirmed,
        )
        val audio = if (pcm.size() > 0) pcm.toByteArray() else null
        pcm.reset()
        scope.launch {
            try {
                store.add(entry, audio)
            } catch (e: Exception) {
                Timber.w(e, "History: cannot store the request")
            }
        }
    }

    /**
     * dialog_hide: 2 s, then wait until nothing runs (at most 3 min), 6 s more for reading; then hide unless a run
     * started again. Restarted by every call; [stopHide] cancels it.
     */
    private fun startHide() {
        hideJob?.cancel()
        val generation = ++hideGeneration
        hideJob = scope.launch {
            delay(HIDE_FIRST_MS)
            withTimeoutOrNull(HIDE_WAIT_MAX_MS) { running.first { !it } }
            delay(HIDE_READ_MS)
            inputs.send(Input.HideCheck(generation))
        }
    }

    private fun stopHide() {
        hideJob?.cancel()
        hideJob = null
        hideGeneration++
    }

    companion object {
        const val HIDE_FIRST_MS = 2_000L
        const val HIDE_WAIT_MAX_MS = 180_000L
        const val HIDE_READ_MS = 6_000L

        /** WP7: how long a [markAssist] waits for its request to start. */
        const val ASSIST_MARK_MS = 2_000L

        /** At most 2 minutes of microphone audio per request (16 kHz, 16 bit). */
        const val MAX_RECORDING_BYTES = 2 * 60 * MIC_SAMPLE_RATE * 2

        /** Longest answer shown, in characters (the firmware's 240 bytes). */
        const val ANSWER_MAX = 240

        /**
         * The answer as the firmware shows it: cut at "[[" (markup of the adapter), trailing blanks off, longer than
         * [ANSWER_MAX] cut (a question keeps its end, an answer its start). Second: the text asks something.
         */
        fun answerText(raw: String): Pair<String, Boolean> {
            var text = raw.substringBefore("[[").trimEnd()
            val question = text.contains('?')
            if (text.length > ANSWER_MAX) {
                text = if (question) "…" + text.takeLast(ANSWER_MAX) else text.take(ANSWER_MAX) + "…"
            }
            return text to question
        }
    }
}
