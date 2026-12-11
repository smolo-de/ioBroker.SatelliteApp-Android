package com.example.ava.satellite

import com.example.ava.esphome.Connected
import com.example.ava.esphome.Disconnected
import com.example.ava.esphome.buildDeviceInfo
import com.example.ava.esphome.EspHomeDevice
import com.example.ava.esphome.microphone.Microphone
import com.example.ava.esphome.voiceassistant.Listening
import com.example.ava.esphome.voiceassistant.Processing
import com.example.ava.esphome.voiceassistant.Responding
import com.example.ava.esphome.voiceassistant.VoiceActivity
import com.example.ava.esphome.voiceassistant.VoiceAssistant
import com.example.ava.esphome.voiceassistant.VoiceError
import com.example.ava.esphome.voiceassistant.VoiceInputImpl
import com.example.ava.settings.SettingState
import com.example.ava.stubs.StubVoiceOutput
import com.example.ava.stubs.StubWakeWord
import com.example.ava.stubs.stubSettingState
import com.example.ava.support.FakeDisplaySettingsStore
import com.example.esphomeproto.api.VoiceAssistantEvent
import com.example.esphomeproto.api.VoiceAssistantTimerEvent
import com.example.esphomeproto.api.voiceAssistantAnnounceRequest
import com.example.esphomeproto.api.voiceAssistantEventResponse
import com.example.esphomeproto.api.voiceAssistantTimerEventResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * WP7 (docs/ARCHITECTURE.md §7.3): "Listen for the wake word" off = the microphone runs only while the assistant is
 * active. A fake microphone counts its starts and stops; Ava's real [VoiceInputImpl] and [VoiceAssistant] run.
 */
class OnDemandMicrophoneTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun tearDown() = scope.cancel()

    /** Counts starts and stops; [open] while started. Reads pace at 2 ms with silence. */
    private class CountingMicrophone : Microphone {
        val starts = MutableStateFlow(0)
        val stops = MutableStateFlow(0)
        val open = MutableStateFlow(false)
        private val silence = ByteBuffer.allocate(64)

        override fun start() {
            starts.update { it + 1 }
            open.value = true
        }

        override fun read(): ByteBuffer {
            Thread.sleep(2)
            silence.clear()
            return silence
        }

        override fun stop() {
            if (open.value) stops.update { it + 1 }
            open.value = false
        }

        override fun close() = stop()
    }

    private class Rig(
        val mic: CountingMicrophone,
        val listen: MutableStateFlow<Boolean>,
        val muted: SettingState<Boolean>,
        val input: OnDemandVoiceInput,
        val assistant: VoiceAssistant,
    )

    private fun rig(listen: Boolean, muted: Boolean = false, follow: Boolean = true): Rig {
        val mic = CountingMicrophone()
        val listenFlow = MutableStateFlow(listen)
        val mutedState = stubSettingState(muted)
        val input = OnDemandVoiceInput(
            inner = GainVoiceInput(
                VoiceInputImpl(
                    microphone = kotlinx.coroutines.flow.flowOf(mic),
                    wakeWord = StubWakeWord(),
                    availableWakeWords = { emptyList() },
                    availableStopWords = { emptyList() },
                    activeWakeWords = stubSettingState(emptyList()),
                    activeStopWords = stubSettingState(emptyList()),
                    muted = mutedState,
                ),
                gainDb = MutableStateFlow(0f),
            ),
            listenForWakeWord = listenFlow,
            closeDelayMs = CLOSE_MS,
        )
        val assistant = VoiceAssistant(scope.coroutineContext, input, StubVoiceOutput())
        if (follow) scope.followAssistant(input, assistant.activity, assistant.allTimers)
        return Rig(mic, listenFlow, mutedState, input, assistant)
    }

    private suspend fun Rig.connect() {
        assistant.start()
        assistant.onConnected()
    }

    private suspend fun Rig.awaitOpen(open: Boolean) = withTimeout(5_000) { mic.open.first { it == open } }

    private suspend fun Rig.event(type: VoiceAssistantEvent) =
        assistant.handleMessage(voiceAssistantEventResponse { eventType = type })

    private suspend fun Rig.awaitState(state: Any) = withTimeout(5_000) { assistant.state.first { it == state } }

    @Test
    fun off_and_idle_never_starts_the_microphone() = runBlocking {
        val r = rig(listen = false)
        r.connect()
        delay(300)
        assertEquals(0, r.mic.starts.value)
        assertFalse(r.input.active.value)
        r.assistant.close()
    }

    @Test
    fun a_talk_start_opens_the_microphone_before_the_adapter_answers_and_it_closes_after_the_request() = runBlocking {
        val r = rig(listen = false)
        r.connect()
        r.assistant.wakeAssistant()
        // open before RUN_START: the adapter has not answered yet
        r.awaitOpen(true)
        r.awaitState(Listening)
        assertTrue(r.input.isStreaming, "the pipeline asked for audio, the open microphone streams it")
        r.event(VoiceAssistantEvent.VOICE_ASSISTANT_RUN_START)
        r.event(VoiceAssistantEvent.VOICE_ASSISTANT_STT_END)
        r.awaitState(Processing)
        r.event(VoiceAssistantEvent.VOICE_ASSISTANT_TTS_START)
        r.awaitState(Responding)
        delay(CLOSE_MS * 3)
        assertTrue(r.mic.open.value, "open while replying (the stop word)")
        r.event(VoiceAssistantEvent.VOICE_ASSISTANT_RUN_END)
        r.awaitState(Connected)
        r.awaitOpen(false)
        assertEquals(1, r.mic.starts.value)
        assertEquals(1, r.mic.stops.value)
        r.assistant.close()
    }

    @Test
    fun an_announcement_with_a_follow_up_from_the_adapter_opens_the_microphone_once() = runBlocking {
        val r = rig(listen = false)
        r.connect()
        // the stub player ends the announcement at once; start_conversation then listens for the answer
        r.assistant.handleMessage(voiceAssistantAnnounceRequest {
            startConversation = true
            mediaId = "http://adapter/announce.mp3"
        })
        r.awaitOpen(true)
        r.awaitState(Listening)
        delay(CLOSE_MS * 3)
        assertTrue(r.mic.open.value)
        assertEquals(1, r.mic.starts.value, "the follow-up kept the microphone open")
        assertTrue(r.input.isStreaming)
        r.assistant.cancelAssistant()
        r.awaitState(Connected)
        r.awaitOpen(false)
        r.assistant.close()
    }

    @Test
    fun a_ringing_timer_opens_the_microphone_until_it_is_stopped() = runBlocking {
        val r = rig(listen = false)
        r.connect()
        r.assistant.handleMessage(voiceAssistantTimerEventResponse {
            eventType = VoiceAssistantTimerEvent.VOICE_ASSISTANT_TIMER_FINISHED
            timerId = "t1"
            totalSeconds = 60
        })
        r.awaitOpen(true)
        r.assistant.stopTimer()
        r.awaitOpen(false)
        r.assistant.close()
    }

    @Test
    fun mute_wins_over_a_request() = runBlocking {
        val r = rig(listen = false, muted = true)
        r.connect()
        r.assistant.wakeAssistant()
        r.awaitState(Listening)
        delay(300)
        assertTrue(r.input.active.value)
        assertEquals(0, r.mic.starts.value)
        r.assistant.close()

        val on = rig(listen = true, muted = true)
        on.connect()
        delay(300)
        assertEquals(0, on.mic.starts.value)
        on.assistant.close()
    }

    @Test
    fun the_setting_applies_at_once_and_waits_for_a_running_activity() = runBlocking {
        val r = rig(listen = true)
        r.connect()
        r.awaitOpen(true)
        // off while idle: closes
        r.listen.value = false
        r.awaitOpen(false)
        // on again: opens
        r.listen.value = true
        r.awaitOpen(true)
        // a request runs, then off: stays open until the request ends
        r.assistant.wakeAssistant()
        r.awaitState(Listening)
        r.listen.value = false
        delay(CLOSE_MS * 3)
        assertTrue(r.mic.open.value)
        r.assistant.cancelAssistant()
        r.awaitState(Connected)
        r.awaitOpen(false)
        assertEquals(2, r.mic.starts.value)
        r.assistant.close()
    }

    @Test
    fun on_by_default_the_microphone_runs_all_the_time_as_before() = runBlocking {
        val r = rig(listen = true)
        r.connect()
        r.awaitOpen(true)
        r.assistant.wakeAssistant()
        r.awaitState(Listening)
        r.assistant.cancelAssistant()
        r.awaitState(Connected)
        delay(CLOSE_MS * 3)
        assertTrue(r.mic.open.value)
        assertEquals(1, r.mic.starts.value, "never restarted by the activity")
        assertEquals(0, r.mic.stops.value)
        // the voice session drops: as before, the capture stops
        r.assistant.onDisconnected()
        r.awaitOpen(false)
        r.assistant.close()
    }

    @Test
    fun the_wiring_follows_the_assistant_and_tells_the_ui() = runBlocking {
        val r = rig(listen = false, follow = false)
        val device = EspHomeDevice(
            coroutineContext = scope.coroutineContext,
            port = 0,
            deviceInfo = buildDeviceInfo("Test", "02:00:00:00:00:01", "JVM", "test", "app.iobsat.satellite", "0.0.0"),
            voiceAssistant = r.assistant,
            entities = emptyList(),
        )
        val satellite = wireSatellite(
            device = device,
            parentContext = scope.coroutineContext,
            store = MemoryKeyValueStore(),
            clock = MonotonicClock,
            displaySettings = FakeDisplaySettingsStore(),
            offerOverlayAsk = false,
            info = SatelliteInfo("Test", "test-000001", 6053, "1.0", 0),
            restart = {},
        )
        withTimeout(5_000) { satellite.state.voice.first { !it.wakeWordListening } }
        r.connect()
        withTimeout(5_000) { satellite.state.voice.first { it.phase == VoiceUiState.Phase.Idle } }
        satellite.state.voiceControls.talk()
        r.awaitOpen(true)
        r.assistant.cancelAssistant()
        r.awaitOpen(false)
        r.listen.value = true
        withTimeout(5_000) { satellite.state.voice.first { it.wakeWordListening } }
        r.awaitOpen(true)
        satellite.close()
    }

    @Test
    fun busy_follows_the_activity_of_the_voice_layer() {
        var busy = false
        fun after(a: VoiceActivity) = assistantBusyAfter(busy, a).also { busy = it }
        assertTrue(after(VoiceActivity.Woken("", followUp = false)))
        // the wake sound plays: no state change, still busy
        assertTrue(after(VoiceActivity.Event(VoiceAssistantEvent.VOICE_ASSISTANT_RUN_START, emptyMap())))
        assertTrue(after(VoiceActivity.StateChanged(Listening)))
        assertTrue(after(VoiceActivity.StateChanged(Processing)))
        assertTrue(after(VoiceActivity.StateChanged(Responding)))
        assertTrue(after(VoiceActivity.Cancelled))
        assertFalse(after(VoiceActivity.StateChanged(Connected)))
        assertTrue(after(VoiceActivity.Announcement("Hallo", startConversation = true)))
        assertTrue(after(VoiceActivity.StateChanged(VoiceError("x"))))
        assertFalse(after(VoiceActivity.StateChanged(Disconnected)))
        assertFalse(after(VoiceActivity.MicAudio(com.google.protobuf.ByteString.EMPTY)))
    }

    @Test
    fun ui_hint_without_the_wake_word() {
        val de = com.example.ava.ui.voice.VoiceStrings.DE
        val en = com.example.ava.ui.voice.VoiceStrings.EN
        assertEquals(de.talkHint, com.example.ava.ui.voice.ringLabel(VoiceUiState.Phase.Idle, null, de))
        assertEquals(
            "Nur Tippen – kein Aktivierungswort",
            com.example.ava.ui.voice.ringLabel(VoiceUiState.Phase.Idle, null, de, wakeWord = false),
        )
        assertEquals("Tap only – no wake word", com.example.ava.ui.voice.ringLabel(VoiceUiState.Phase.Idle, null, en, false))
        // a block or a phase still wins
        assertEquals(de.micOff, com.example.ava.ui.voice.ringLabel(VoiceUiState.Phase.MicOff, TalkBlock.MicOff, de, false))
        assertEquals(de.listening, com.example.ava.ui.voice.ringLabel(VoiceUiState.Phase.Listening, null, de, false))
    }

    private companion object {
        const val CLOSE_MS = 100L
    }
}
