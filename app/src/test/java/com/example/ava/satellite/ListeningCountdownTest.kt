package com.example.ava.satellite

import com.example.ava.display.port.Clock
import com.example.ava.esphome.voiceassistant.AudioResult
import com.example.ava.esphome.voiceassistant.VoiceAssistant
import com.example.ava.satellite.CountdownPhase.NoCountdown
import com.example.ava.satellite.CountdownPhase.SpeechHeard
import com.example.ava.satellite.CountdownPhase.WaitingForSpeech
import com.example.ava.stubs.StubVoiceInput
import com.example.ava.stubs.StubVoiceOutput
import com.example.ava.ui.satellite.statusIcon
import com.example.ava.ui.voice.VoiceColors
import com.example.ava.ui.voice.VoiceStrings
import com.example.ava.ui.voice.ringLook
import com.example.esphomeproto.api.VoiceAssistantEvent
import com.example.esphomeproto.api.voiceAssistantEventData
import com.example.esphomeproto.api.voiceAssistantEventResponse
import com.google.protobuf.ByteString
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** WP8 (docs/ARCHITECTURE.md §7.4): the audio time, the speech estimate, the countdown and its wiring. */
class ListeningCountdownTest {
    /** [ms] of a sine at RMS [rms] (16 kHz, 16 bit LE). */
    private fun tone(ms: Long, rms: Double): ByteString {
        val n = (ms * 16).toInt()
        val b = ByteBuffer.allocate(n * 2).order(ByteOrder.LITTLE_ENDIAN)
        val peak = rms * sqrt(2.0)
        for (i in 0 until n) b.putShort((peak * sin(2 * PI * 440 * i / 16_000)).toInt().toShort())
        return ByteString.copyFrom(b.array())
    }

    private fun silence(ms: Long) = ByteString.copyFrom(ByteArray((ms * 32).toInt()))

    /** Feeds [audio] in 32 ms chunks, as a phone microphone delivers it. */
    private fun SpeechEstimate.feed(audio: ByteString): Boolean {
        var i = 0
        while (i < audio.size()) {
            val end = minOf(audio.size(), i + 1024)
            push(audio.substring(i, end))
            i = end
        }
        return speech
    }

    // ---- audio time ----------------------------------------------------------------------------------------------

    @Test
    fun audio_time_counts_samples_at_16_khz() {
        val t = AudioTime()
        assertEquals(0, t.ms)
        t.add(32_000)
        assertEquals(1_000, t.ms)
        repeat(10) { t.add(640) }
        assertEquals(1_200, t.ms)
        t.add(1) // half a sample is no sample
        assertEquals(1_200, t.ms)
    }

    // ---- speech estimate -----------------------------------------------------------------------------------------

    @Test
    fun silence_and_a_click_are_no_speech() {
        val e = SpeechEstimate()
        assertFalse(e.feed(silence(3_000)))
        // a 100 ms knock well above the gate, then quiet: forgotten after the gap
        assertFalse(e.feed(tone(100, 5_000.0)))
        assertFalse(e.feed(silence(1_000)))
        // room noise just below the gate
        assertFalse(e.feed(tone(2_000, 220.0)))
    }

    @Test
    fun speech_after_the_chirp_counts_but_not_inside_it() {
        val inChirp = SpeechEstimate()
        // the wake chirp (and anything said in its 600 ms) is not analysed, as in the adapter
        assertFalse(inChirp.feed(tone(600, 8_000.0)))
        assertFalse(inChirp.feed(silence(500)))

        val e = SpeechEstimate()
        assertFalse(e.feed(silence(800)))
        assertFalse(e.feed(tone(150, 600.0)), "150 ms are not enough")
        assertTrue(e.feed(tone(90, 600.0)), "200 ms of sound make speech")
    }

    @Test
    fun a_quiet_voice_counts_only_with_the_gain() {
        val quiet = tone(1_000, 120.0)
        assertFalse(SpeechEstimate().apply { feed(silence(800)) }.feed(quiet))
        // the bar sees what the adapter gets: the audio after the microphone gain (12 dB ≈ ×4)
        val amplified = applyGain(quiet, gainFactor(12f))
        assertTrue(SpeechEstimate().apply { feed(silence(800)) }.feed(amplified))
    }

    // ---- the countdown -------------------------------------------------------------------------------------------

    private fun meter(followUp: Boolean = false, phrase: Boolean = true) = ListeningMeter(followUp, phrase)

    private fun ListeningMeter.feed(audio: ByteString) {
        var i = 0
        while (i < audio.size()) {
            val end = minOf(audio.size(), i + 1024)
            push(audio.substring(i, end))
            i = end
        }
    }

    @Test
    fun a_first_request_by_wake_word_waits_5_s_for_speech_and_is_amber_at_the_end() {
        val m = meter()
        assertEquals(ListeningBar(false, WaitingForSpeech, 0, 5_000), m.bar)
        assertEquals(1f, m.bar.fraction(0))
        assertEquals(5, m.bar.secondsLeft(0))
        m.feed(silence(2_000))
        assertEquals(0.6f, m.bar.fraction(m.audioMs), 0.01f)
        assertEquals(3, m.bar.secondsLeft(m.audioMs))
        assertFalse(m.bar.warning(m.audioMs))
        m.feed(silence(1_100))
        assertTrue(m.bar.warning(m.audioMs), "the last two seconds")
        assertEquals(2, m.bar.secondsLeft(m.audioMs))
    }

    @Test
    fun the_talk_ring_the_assist_key_and_a_follow_up_wait_8_s() {
        assertEquals(8_000, meter(phrase = false).bar.limitMs)
        val f = meter(followUp = true, phrase = false)
        assertTrue(f.bar.followUp)
        assertEquals(8_000, f.bar.limitMs)
    }

    @Test
    fun speech_heard_early_refills_the_bar_towards_the_hard_stop() {
        val m = meter()
        m.feed(silence(1_000))
        m.feed(tone(400, 1_000.0))
        assertEquals(SpeechHeard, m.bar.phase)
        assertEquals(AssistantLimits.HARD_STOP_MS, m.bar.limitMs)
        assertTrue(m.bar.fromMs in 1_000..1_400)
        assertEquals(1f, m.bar.fraction(m.bar.fromMs))
        // the hard stop: 0.6 s chirp + 12 s
        assertEquals(12_600, AssistantLimits.HARD_STOP_MS)
        m.feed(tone(11_000, 1_000.0))
        assertEquals(0, m.bar.remainingMs(12_600))
        assertEquals(0f, m.bar.fraction(12_600))
    }

    @Test
    fun nobody_speaks_the_bar_reaches_zero_and_stays_there_until_the_adapter_ends_it() {
        val m = meter()
        m.feed(silence(5_000))
        assertEquals(WaitingForSpeech, m.bar.phase)
        assertEquals(0, m.bar.remainingMs(m.audioMs))
        m.feed(silence(900))
        assertEquals(WaitingForSpeech, m.bar.phase, "the adapter's STT_VAD_END is on its way")
        assertEquals(0, m.bar.remainingMs(m.audioMs), "never negative")
    }

    @Test
    fun self_correction_the_adapter_listens_on_past_both_limits() {
        // dialog mode as the device sees it: a follow-up whose microphone the adapter keeps open in silence
        val m = meter(followUp = true, phrase = false)
        var lastLeft = Long.MAX_VALUE
        var phase = m.bar.phase
        repeat(30_000 / 32) {
            m.push(silence(32))
            val left = m.bar.remainingMs(m.audioMs)
            if (left != null) assertTrue(left >= 0)
            if (m.bar.phase == phase && left != null) assertTrue(left <= lastLeft, "counts down within a phase")
            phase = m.bar.phase
            lastLeft = left ?: Long.MAX_VALUE
            if (m.audioMs in 9_000..12_000) assertEquals(SpeechHeard, m.bar.phase)
        }
        assertEquals(NoCountdown, m.bar.phase)
        assertNull(m.bar.remainingMs(m.audioMs))
        assertNull(m.bar.secondsLeft(m.audioMs))
        assertEquals(1f, m.bar.fraction(m.audioMs), "a running light without a countdown")
    }

    @Test
    fun the_pure_step_covers_every_case() {
        val waiting = ListeningBar(false, WaitingForSpeech, 0, 5_000)
        assertEquals(waiting, ListeningMeter.nextBar(waiting, 4_000, speech = false))
        assertEquals(SpeechHeard, ListeningMeter.nextBar(waiting, 4_000, speech = true).phase)
        assertEquals(waiting, ListeningMeter.nextBar(waiting, 5_999, speech = false))
        assertEquals(SpeechHeard, ListeningMeter.nextBar(waiting, 6_000, speech = false).phase)
        // late: past the hard stop already, no countdown at all
        assertEquals(NoCountdown, ListeningMeter.nextBar(waiting, 13_600, speech = true).phase)
        val heard = ListeningBar(false, SpeechHeard, 1_000, 12_600)
        assertEquals(heard, ListeningMeter.nextBar(heard, 13_000, speech = false))
        assertEquals(NoCountdown, ListeningMeter.nextBar(heard, 13_600, speech = false).phase)
        val none = ListeningBar(false, NoCountdown, 13_600, 12_600)
        assertEquals(none, ListeningMeter.nextBar(none, 99_000, speech = true))
    }

    @Test
    fun between_updates_the_audio_runs_on_but_not_away() {
        val a = ListeningAudio(audioMs = 2_000, atClockMs = 10_000, live = true)
        assertEquals(2_000, a.at(9_000))
        assertEquals(2_080, a.at(10_080))
        assertEquals(2_200, a.at(60_000), "a stalled stream does not run on")
        assertEquals(2_000, a.copy(live = false).at(60_000))
    }

    @Test
    fun the_texts() {
        assertEquals("noch 4 s", VoiceStrings.DE.secondsLeft(4))
        assertEquals("4 s left", VoiceStrings.EN.secondsLeft(4))
        assertEquals("Sprache erkannt", VoiceStrings.DE.speechHeard)
        assertEquals("speech heard", VoiceStrings.EN.speechHeard)
    }

    // ---- wired into the voice layer ------------------------------------------------------------------------------

    @Test
    fun the_controller_counts_the_streamed_audio_and_the_bar_goes_with_the_recording() = runTest {
        val input = StubVoiceInput()
        val va = VoiceAssistant(backgroundScope.coroutineContext, input, StubVoiceOutput())
        val controller = VoiceUiController(
            scope = backgroundScope,
            clock = Clock { testScheduler.currentTime },
            activity = va.activity,
            replyPlaying = flowOf(false),
            cancelVoice = { va.cancelAssistant() },
            fireConfirm = {},
        )
        va.start()
        va.onConnected()
        runCurrent()
        suspend fun event(type: VoiceAssistantEvent, vararg data: Pair<String, String>) {
            va.handleMessage(voiceAssistantEventResponse {
                eventType = type
                for ((k, v) in data) this.data += voiceAssistantEventData { name = k; value = v }
            })
        }

        // a wake word: 5 s; the bar is there before the adapter starts the run
        input.audioResults.emit(AudioResult.WakeDetected("ioBroker"))
        runCurrent()
        val first = assertNotNull(controller.conversation.value.listening)
        assertEquals(ListeningBar(false, WaitingForSpeech, 0, 5_000), first)
        event(VoiceAssistantEvent.VOICE_ASSISTANT_RUN_START, "url" to "http://adapter/r.flac")
        repeat(10) { input.audioResults.emit(AudioResult.Audio(silence(100))) } // 1 s
        runCurrent()
        assertEquals(1_000, controller.listeningAudio.value.audioMs)
        assertTrue(controller.listeningAudio.value.live)
        input.audioResults.emit(AudioResult.Audio(tone(400, 2_000.0)))
        runCurrent()
        assertEquals(SpeechHeard, controller.conversation.value.listening?.phase)

        // the adapter ends the recording: the bar goes
        event(VoiceAssistantEvent.VOICE_ASSISTANT_STT_VAD_END)
        runCurrent()
        assertNull(controller.conversation.value.listening)
        assertFalse(controller.listeningAudio.value.live)

        // the reply asks back: the follow-up listens with 8 s and counts afresh
        event(VoiceAssistantEvent.VOICE_ASSISTANT_STT_END, "text" to "Schalte die Lampe aus")
        event(VoiceAssistantEvent.VOICE_ASSISTANT_INTENT_END, "continue_conversation" to "1")
        event(VoiceAssistantEvent.VOICE_ASSISTANT_TTS_START, "text" to "Lampe ausschalten? Sag ja oder nein.")
        // (the stub player ends the reply at once; continue_conversation opens the microphone again)
        event(VoiceAssistantEvent.VOICE_ASSISTANT_TTS_END, "url" to "http://adapter/r.flac")
        runCurrent()
        val followUp = assertNotNull(controller.conversation.value.listening)
        assertEquals(ListeningBar(true, WaitingForSpeech, 0, 8_000), followUp)
        assertTrue(controller.conversation.value.askYesNo, "the question and Ja / Nein stay")
        assertEquals(0, controller.listeningAudio.value.audioMs)

        // the talk ring on the clock and the state icon top right say "listening" during the follow-up
        val phase = voicePhase(va.state.value, micMuted = false)
        assertEquals(VoiceUiState.Phase.Listening, phase)
        assertEquals(VoiceColors.Listening, ringLook(phase, null).color)
        assertEquals(VoiceColors.Listening, statusIcon(phase)?.second)

        // cancelled: the bar goes
        va.cancelAssistant()
        runCurrent()
        assertNull(controller.conversation.value.listening)
        va.close()
    }
}
