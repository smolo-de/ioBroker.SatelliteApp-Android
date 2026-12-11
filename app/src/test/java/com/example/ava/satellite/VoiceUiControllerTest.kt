package com.example.ava.satellite

import com.example.ava.display.port.Clock
import com.example.ava.esphome.voiceassistant.AudioResult
import com.example.ava.esphome.voiceassistant.VoiceAssistant
import com.example.ava.stubs.StubVoiceInput
import com.example.ava.stubs.StubVoiceOutput
import com.example.esphomeproto.api.MediaPlayerState
import com.example.esphomeproto.api.VoiceAssistantAnnounceFinished
import com.example.esphomeproto.api.VoiceAssistantEvent
import com.example.esphomeproto.api.VoiceAssistantRequest
import com.example.esphomeproto.api.voiceAssistantAnnounceRequest
import com.example.esphomeproto.api.voiceAssistantEventData
import com.example.esphomeproto.api.voiceAssistantEventResponse
import com.google.protobuf.ByteString
import com.google.protobuf.MessageLite
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The voice UI state from event sequences (docs/ARCHITECTURE.md §6.4, §7.1): Ava's real [VoiceAssistant] with stub
 * microphone and player, its activity reduced by [VoiceUiController], on virtual time.
 */
class VoiceUiControllerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    /** A reply player that plays until [finish] (replyState PLAYING meanwhile); sounds end at once. */
    private class ReplyOutput : StubVoiceOutput() {
        val reply = MutableStateFlow(MediaPlayerState.MEDIA_PLAYER_STATE_IDLE)
        override val replyState: StateFlow<MediaPlayerState> get() = reply
        private var pending: (() -> Unit)? = null
        var stops = 0

        override fun playTTS(ttsUrl: String, onCompletion: () -> Unit) = hold(onCompletion)
        override fun playAnnouncement(preannounceUrl: String, mediaUrl: String, onCompletion: () -> Unit) =
            hold(onCompletion)

        private fun hold(onCompletion: () -> Unit) {
            pending = onCompletion
            reply.value = MediaPlayerState.MEDIA_PLAYER_STATE_PLAYING
        }

        override fun stopTTS() {
            stops++
            pending = null
            reply.value = MediaPlayerState.MEDIA_PLAYER_STATE_IDLE
        }

        fun finish() {
            val p = pending
            pending = null
            reply.value = MediaPlayerState.MEDIA_PLAYER_STATE_IDLE
            p?.invoke()
        }
    }

    private class Rig(
        val va: VoiceAssistant,
        val input: StubVoiceInput,
        val output: ReplyOutput,
        val controller: VoiceUiController,
        val sent: MutableList<MessageLite>,
        val confirms: MutableList<String>,
        val history: VoiceHistoryStore,
    ) {
        val conv get() = controller.conversation.value
    }

    private suspend fun TestScope.rig(): Rig {
        val input = StubVoiceInput()
        val output = ReplyOutput()
        val va = VoiceAssistant(backgroundScope.coroutineContext, input, output)
        val sent = mutableListOf<MessageLite>()
        val confirms = mutableListOf<String>()
        val history = VoiceHistoryStore(tmp.newFolder("history"), io = kotlinx.coroutines.Dispatchers.Unconfined)
        val controller = VoiceUiController(
            scope = backgroundScope,
            clock = Clock { testScheduler.currentTime },
            activity = va.activity,
            replyPlaying = output.reply.map { it == MediaPlayerState.MEDIA_PLAYER_STATE_PLAYING }.distinctUntilChanged(),
            cancelVoice = { va.cancelAssistant() },
            fireConfirm = { confirms += it },
            history = history,
            wallClock = { WALL + testScheduler.currentTime },
        )
        va.subscribe().onEach { sent += it }.launchIn(backgroundScope)
        va.start()
        va.onConnected()
        runCurrent()
        return Rig(va, input, output, controller, sent, confirms, history)
    }

    private suspend fun Rig.event(type: VoiceAssistantEvent, vararg data: Pair<String, String>) {
        va.handleMessage(voiceAssistantEventResponse {
            eventType = type
            for ((k, v) in data) this.data += voiceAssistantEventData { name = k; value = v }
        })
    }

    /** Wake word → RUN_START → audio for [speakMs] → STT → [waitMs] → TTS (playing). */
    private suspend fun TestScope.ask(r: Rig, heard: String, answer: String, speakMs: Long, waitMs: Long, followUp: Boolean = false) {
        if (!followUp) r.input.audioResults.emit(AudioResult.WakeDetected("Okay Nabu"))
        runCurrent()
        r.event(VoiceAssistantEvent.VOICE_ASSISTANT_RUN_START, "url" to "http://adapter/reply.flac")
        r.input.audioResults.emit(AudioResult.Audio(ByteString.copyFrom(ByteArray(640) { 1 })))
        r.input.audioResults.emit(AudioResult.Audio(ByteString.copyFrom(ByteArray(640) { 2 })))
        runCurrent()
        advanceTimeBy(speakMs)
        r.event(VoiceAssistantEvent.VOICE_ASSISTANT_STT_VAD_END)
        r.event(VoiceAssistantEvent.VOICE_ASSISTANT_STT_END, "text" to heard)
        runCurrent()
        advanceTimeBy(waitMs)
        r.event(
            VoiceAssistantEvent.VOICE_ASSISTANT_INTENT_END,
            "continue_conversation" to if (answer.contains('?')) "1" else "0",
        )
        r.event(VoiceAssistantEvent.VOICE_ASSISTANT_TTS_START, "text" to answer)
        r.event(VoiceAssistantEvent.VOICE_ASSISTANT_TTS_END, "url" to "http://adapter/reply.flac")
        r.event(VoiceAssistantEvent.VOICE_ASSISTANT_RUN_END)
        runCurrent()
    }

    @Test
    fun a_normal_request_shows_heard_and_answer_times_it_and_keeps_it_in_the_history() = runTest {
        val r = rig()
        r.input.audioResults.emit(AudioResult.WakeDetected("Okay Nabu"))
        runCurrent()
        assertFalse(r.conv.shown, "listening alone opens no box (the card shows)")
        assertNotNull(r.conv.request).let { assertFalse(it.finished); assertEquals(RequestTiming.Stage.Recording, it.stage) }

        ask(r, heard = "Mach das Licht an", answer = "Das Licht ist an. [[intent:light]]", speakMs = 2_000, waitMs = 1_200)
        assertTrue(r.conv.shown)
        assertEquals("Mach das Licht an", r.conv.heard)
        assertEquals("Das Licht ist an.", r.conv.answer, "cut at [[ and trimmed")
        assertFalse(r.conv.question)
        assertEquals(RequestTiming.Stage.Reply, r.conv.request!!.stage)

        advanceTimeBy(3_000)
        r.output.finish()
        runCurrent()
        val t = assertNotNull(r.conv.request)
        assertTrue(t.finished)
        assertEquals(2_000, t.recordingMs)
        assertEquals(1_200, t.waitingMs)
        assertEquals(3_000, t.replyMs)
        assertEquals(6_200, t.totalMs)
        assertFalse(r.conv.askYesNo)

        // the answer stays for reading (2 s + 6 s after the end), then the box closes
        advanceTimeBy(7_000)
        runCurrent()
        assertTrue(r.conv.shown)
        advanceTimeBy(2_000)
        runCurrent()
        assertFalse(r.conv.shown)
        assertEquals("", r.conv.answer)

        val entry = r.history.entries.value.single()
        assertEquals("Okay Nabu", entry.trigger)
        assertEquals("Mach das Licht an", entry.heard)
        assertEquals("Das Licht ist an.", entry.answer)
        assertEquals(WALL, entry.id)
        assertEquals(listOf(2_000L, 1_200L, 3_000L, 6_200L), listOf(entry.recordingMs, entry.waitingMs, entry.replyMs, entry.totalMs))
        val wav = assertNotNull(r.history.audioFile(entry))
        assertEquals(44L + 1280, wav.length(), "the two audio chunks the pipeline streamed")
    }

    @Test
    fun a_question_opens_the_microphone_again_with_ja_nein_and_a_touch_answers_it() = runTest {
        val r = rig()
        ask(r, "Schalte die Testlampe aus", "testLamp ausschalten? Sag ja oder nein.", 1_000, 500)
        assertTrue(r.conv.question)
        assertFalse(r.conv.askYesNo, "Ja / Nein only once the microphone listens again")

        r.output.finish()          // the reply ends; continue_conversation: a follow-up starts listening
        runCurrent()
        assertTrue(r.conv.askYesNo)
        assertTrue(r.conv.shown)
        assertEquals("", r.conv.heard)
        assertEquals("testLamp ausschalten? Sag ja oder nein.", r.conv.answer)
        assertFalse(r.conv.request!!.finished, "the follow-up is a new request")
        assertEquals(1, r.history.entries.value.size, "the question's request is kept")

        // a touch on the answer does not cancel the question
        r.controller.dismiss()
        runCurrent()
        assertTrue(r.conv.askYesNo)

        r.controller.confirm(yes = true)
        runCurrent()
        assertEquals(listOf("yes"), r.confirms)
        assertFalse(r.conv.askYesNo)
        assertEquals(true, r.conv.confirmed)
        assertFalse(r.conv.question)
        // listening stopped: the run that was asked for but not yet started is called off
        assertTrue(r.sent.filterIsInstance<VoiceAssistantRequest>().any { !it.start })
        val followUp = r.history.entries.value.first()
        assertEquals(VoiceTrigger.FOLLOW_UP, followUp.trigger)
        assertEquals(true, followUp.confirmed)
        assertTrue(followUp.cancelled)

        // the adapter announces its answer to the touch
        r.va.handleMessage(voiceAssistantAnnounceRequest { mediaId = "http://adapter/a.flac"; text = "Erledigt." })
        runCurrent()
        assertEquals("Erledigt.", r.conv.answer)
        assertTrue(r.conv.shown)
        r.output.finish()
        runCurrent()
        advanceTimeBy(8_100)
        runCurrent()
        assertFalse(r.conv.shown)

        // a second touch without a question does nothing
        r.controller.confirm(yes = false)
        runCurrent()
        assertEquals(listOf("yes"), r.confirms)
    }

    @Test
    fun an_announcement_shows_its_text_and_closes_after_it_played() = runTest {
        val r = rig()
        r.va.handleMessage(voiceAssistantAnnounceRequest { mediaId = "http://adapter/t.flac"; text = "Die Wäsche ist fertig." })
        runCurrent()
        assertTrue(r.conv.shown)
        assertEquals("Die Wäsche ist fertig.", r.conv.answer)
        assertEquals("", r.conv.heard)
        assertNull(r.conv.request, "an announcement is no request")
        // still playing after the first 2 s: the box waits
        advanceTimeBy(30_000)
        runCurrent()
        assertTrue(r.conv.shown)
        r.output.finish()
        runCurrent()
        advanceTimeBy(5_900)
        runCurrent()
        assertTrue(r.conv.shown)
        advanceTimeBy(200)
        runCurrent()
        assertFalse(r.conv.shown)
        assertTrue(r.history.entries.value.isEmpty())
    }

    @Test
    fun cancel_while_listening_stops_at_once_and_tells_the_adapter() = runTest {
        val r = rig()
        r.input.audioResults.emit(AudioResult.WakeDetected("Okay Nabu"))
        runCurrent()
        r.event(VoiceAssistantEvent.VOICE_ASSISTANT_RUN_START)
        runCurrent()
        advanceTimeBy(1_500)
        r.controller.cancel()
        runCurrent()
        assertEquals(com.example.ava.esphome.Connected, r.va.state.value)
        assertFalse(r.input.isStreaming)
        assertTrue(r.sent.filterIsInstance<VoiceAssistantRequest>().any { !it.start }, "start=false to the adapter")
        val t = assertNotNull(r.conv.request)
        assertTrue(t.finished)
        assertEquals(1_500, t.recordingMs)
        assertNull(t.waitingMs)
        assertTrue(r.history.entries.value.single().cancelled)
    }

    @Test
    fun cancel_while_the_reply_plays_stops_it_and_closes_the_box() = runTest {
        val r = rig()
        ask(r, "Wie spät ist es", "Es ist halb acht.", 1_000, 800)
        advanceTimeBy(700)
        r.controller.cancel()
        runCurrent()
        assertFalse(r.conv.shown)
        assertEquals(com.example.ava.esphome.Connected, r.va.state.value)
        assertTrue(r.output.stops > 0)
        assertTrue(r.sent.any { it is VoiceAssistantAnnounceFinished })
        assertEquals(700, r.conv.request!!.replyMs)
        // nothing reopens it
        advanceTimeBy(10_000)
        runCurrent()
        assertFalse(r.conv.shown)
    }

    @Test
    fun a_touch_on_the_answer_stops_it_like_the_firmware() = runTest {
        val r = rig()
        ask(r, "Erzähl einen Witz", "Treffen sich zwei Kerzen …", 1_000, 800)
        r.controller.dismiss()
        runCurrent()
        assertFalse(r.conv.shown)
        assertEquals(com.example.ava.esphome.Connected, r.va.state.value)
    }

    @Test
    fun the_stop_word_while_idle_and_a_new_wake_replace_the_old_box() = runTest {
        val r = rig()
        ask(r, "Licht an", "Ok.", 1_000, 500)
        r.output.finish()
        runCurrent()
        assertTrue(r.conv.shown)
        r.input.audioResults.emit(AudioResult.WakeDetected("Okay Nabu"))
        runCurrent()
        assertFalse(r.conv.shown, "a new request does not show the last answer while listening")
        assertEquals(RequestTiming.Stage.Recording, r.conv.request!!.stage)
    }

    @Test
    fun without_the_recording_setting_the_history_keeps_texts_only() = runTest {
        val input = StubVoiceInput()
        val output = ReplyOutput()
        val va = VoiceAssistant(backgroundScope.coroutineContext, input, output)
        val history = VoiceHistoryStore(tmp.newFolder("h2"), io = kotlinx.coroutines.Dispatchers.Unconfined)
        val controller = VoiceUiController(
            backgroundScope, Clock { testScheduler.currentTime }, va.activity,
            output.reply.map { it == MediaPlayerState.MEDIA_PLAYER_STATE_PLAYING }, {}, {}, history,
            recordAudio = { false },
        )
        va.start(); va.onConnected(); runCurrent()
        val r = Rig(va, input, output, controller, mutableListOf(), mutableListOf(), history)
        ask(r, "Hallo", "Hallo!", 500, 500)
        output.finish()
        runCurrent()
        val e = history.entries.value.single()
        assertEquals("Hallo", e.heard)
        assertNull(e.audio)
    }

    @Test
    fun answers_are_cut_like_the_firmware_and_a_question_mark_makes_a_question() {
        assertEquals("Ja." to false, VoiceUiController.answerText("Ja.  [[x]] y"))
        assertEquals("Wirklich?" to true, VoiceUiController.answerText("Wirklich?\n"))
        val long = "a".repeat(300)
        assertEquals("a".repeat(240) + "…", VoiceUiController.answerText(long).first)
        val q = "b".repeat(300) + "?"
        assertEquals("…" + "b".repeat(239) + "?", VoiceUiController.answerText(q).first)
    }

    companion object {
        const val WALL = 1_765_400_000_000L
    }
}
