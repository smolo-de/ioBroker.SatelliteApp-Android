package com.example.ava.satellite

import com.example.ava.esphome.EspHomeDevice
import com.example.ava.esphome.buildDeviceInfo
import com.example.ava.esphome.voiceassistant.VoiceAssistant
import com.example.ava.esphome.voiceassistant.VoiceTimer
import com.example.ava.stubs.StubVoiceInput
import com.example.ava.stubs.StubVoiceOutput
import com.example.ava.support.FakeDisplaySettingsStore
import com.example.ava.ui.voice.VoiceStrings
import com.example.ava.ui.voice.clockTimersLine
import com.example.ava.ui.voice.heardLine
import com.example.ava.ui.voice.historyTimes
import com.example.ava.ui.voice.ringLabel
import com.example.ava.ui.voice.ringLook
import com.example.ava.ui.voice.timerClock
import com.example.ava.ui.voice.timingLine
import com.example.esphomeproto.api.EventResponse
import com.example.esphomeproto.api.ListEntitiesEventResponse
import com.example.esphomeproto.api.ListEntitiesRequest
import com.example.esphomeproto.api.ListEntitiesTextResponse
import com.example.esphomeproto.api.MediaPlayerState
import com.example.esphomeproto.api.VoiceAssistantTimerEvent
import com.example.esphomeproto.api.textCommandRequest
import com.example.esphomeproto.api.voiceAssistantTimerEventResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/** The voice UI wired into a device: the ringing timer, confirm_answer, media_title, the now-playing bar; helpers. */
class VoiceUiWiringTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun tearDown() = scope.cancel()

    private fun wired(entities: VoiceEntities = VoiceEntities(), media: SatelliteMedia = SatelliteMedia.None): Satellite {
        val device = EspHomeDevice(
            coroutineContext = scope.coroutineContext,
            port = 0,
            deviceInfo = buildDeviceInfo("Test", "02:00:00:00:00:01", "JVM", "test", "app.iobsat.satellite", "0.0.0"),
            voiceAssistant = VoiceAssistant(scope.coroutineContext, StubVoiceInput(), StubVoiceOutput()),
            entities = entities.all,
        )
        return wireSatellite(
            device = device,
            parentContext = scope.coroutineContext,
            store = MemoryKeyValueStore(),
            clock = MonotonicClock,
            displaySettings = FakeDisplaySettingsStore(),
            offerOverlayAsk = false,
            info = SatelliteInfo("Test", "test-000001", 6053, "1.0", 0),
            restart = {},
            voiceEntities = entities,
            media = media,
        )
    }

    @Test
    fun a_finished_timer_rings_with_its_name_and_a_touch_stops_it() = runBlocking {
        val satellite = wired()
        val va = satellite.device.voiceAssistant
        va.onConnected()
        va.handleMessage(voiceAssistantTimerEventResponse {
            eventType = VoiceAssistantTimerEvent.VOICE_ASSISTANT_TIMER_FINISHED
            timerId = "t1"
            name = "Tee"
            totalSeconds = 180
        })
        val ringing = withTimeout(5000) { satellite.state.voice.first { it.ringing } }
        assertEquals("Tee", ringing.ringingName)
        satellite.state.voiceControls.stopRinging()
        withTimeout(5000) { satellite.state.voice.first { !it.ringing } }
        satellite.close()
    }

    @Test
    fun confirm_answer_and_media_title_are_announced_and_work() = runBlocking {
        val entities = VoiceEntities()
        val list = entities.all.flatMap { it.handleMessage(ListEntitiesRequest.getDefaultInstance()).toList() }
        val event = list.filterIsInstance<ListEntitiesEventResponse>().single()
        assertEquals("confirm_answer", event.objectId)
        assertEquals(listOf("yes", "no"), event.eventTypesList)
        val text = list.filterIsInstance<ListEntitiesTextResponse>().single()
        assertEquals("media_title", text.objectId)
        assertEquals(48, text.maxLength)

        // UNDISPATCHED: subscribed before the trigger (an event has no replay)
        val fired = scope.async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            entities.confirmAnswer.subscribe().first() as EventResponse
        }
        assertTrue(entities.confirmAnswer.trigger("yes"))
        val got = withTimeout(5000) { fired.await() }
        assertEquals(VoiceEntities.CONFIRM_ANSWER_KEY, got.key)
        assertEquals("yes", got.eventType)
        assertFalse(entities.confirmAnswer.trigger("maybe"))

        entities.mediaTitleEntity.handleMessage(textCommandRequest { key = VoiceEntities.MEDIA_TITLE_KEY; state = "Radio Bob" }).toList()
        assertEquals("Radio Bob", entities.mediaTitle.value)
    }

    @Test
    fun the_now_playing_bar_follows_the_player_and_the_title_and_the_volume_bar_its_changes() = runBlocking {
        val entities = VoiceEntities()
        val player = MutableStateFlow(MediaPlayerState.MEDIA_PLAYER_STATE_IDLE)
        val volume = MutableStateFlow(0.5f)
        var paused: Boolean? = null
        val media = SatelliteMedia(
            state = player, volume = volume, currentVolume = { volume.value },
            setPaused = { paused = it }, stop = { player.value = MediaPlayerState.MEDIA_PLAYER_STATE_IDLE },
            setVolume = { volume.value = it },
        )
        val satellite = wired(entities, media)
        val voice = satellite.state.voice
        kotlinx.coroutines.delay(100)
        assertNull(voice.value.nowPlaying)
        assertFalse(voice.value.volumeShown, "not at the start")
        entities.mediaTitleEntity.handleMessage(textCommandRequest { key = VoiceEntities.MEDIA_TITLE_KEY; state = "Radio Bob" }).toList()
        player.value = MediaPlayerState.MEDIA_PLAYER_STATE_PLAYING
        assertEquals(NowPlaying("Radio Bob", true), withTimeout(5000) { voice.first { it.nowPlaying != null } }.nowPlaying)
        satellite.state.voiceControls.mediaPlayPause()
        assertEquals(true, paused)
        satellite.state.voiceControls.volumeStep(up = true)
        val louder = withTimeout(5000) { voice.first { it.volumeShown } }
        assertEquals(0.55f, louder.volume, 0.001f)
        withTimeout(5000) { voice.first { !it.volumeShown } }
        satellite.state.voiceControls.mediaStop()
        withTimeout(5000) { voice.first { it.nowPlaying == null } }
        satellite.close()
    }

    // ---- pure helpers ----------------------------------------------------------------------------------------

    @Test
    fun the_talk_ring_is_disabled_without_session_with_the_mic_muted_or_locked() {
        val idle = VoiceUiState(phase = VoiceUiState.Phase.Idle)
        assertNull(talkBlock(idle, locked = false))
        assertEquals(TalkBlock.Locked, talkBlock(idle, locked = true))
        assertEquals(TalkBlock.NotConnected, talkBlock(VoiceUiState(), locked = false))
        assertEquals(TalkBlock.MicOff, talkBlock(idle.copy(phase = VoiceUiState.Phase.MicOff, micMuted = true), false))
        assertFalse(ringLook(VoiceUiState.Phase.Idle, TalkBlock.Locked).enabled)
        assertTrue(ringLook(VoiceUiState.Phase.Listening, TalkBlock.Locked).enabled, "a running request can always be cancelled")
        assertTrue(ringLook(VoiceUiState.Phase.Idle, null).enabled)
        val de = VoiceStrings.DE
        assertEquals(de.listening, ringLabel(VoiceUiState.Phase.Listening, null, de))
        assertEquals(de.micOff, ringLabel(VoiceUiState.Phase.MicOff, TalkBlock.MicOff, de))
        assertEquals(de.talkHint, ringLabel(VoiceUiState.Phase.Idle, null, de))
    }

    @Test
    fun timing_lines_in_both_languages() {
        val running = RequestTiming(startedAtMs = 1_000)
        assertEquals("Aufnahme 2,5 s", timingLine(running, 3_500, VoiceStrings.DE))
        val waiting = running.speechEnded(3_000)
        assertEquals("Waiting 0.4 s", timingLine(waiting, 3_400, VoiceStrings.EN))
        val done = waiting.replyPlaying(true, 4_000).replyPlaying(false, 6_500).ended(6_600)
        assertEquals(2_000, done.recordingMs)
        assertEquals(1_000, done.waitingMs)
        assertEquals(2_500, done.replyMs)
        assertEquals(5_600, done.totalMs)
        assertEquals("Aufnahme 2,0 s · Warten 1,0 s · Antwort 2,5 s", timingLine(done, 99_999, VoiceStrings.DE))
        assertEquals("", timingLine(null, 0, VoiceStrings.DE))
        // the wake sound before the end of speech is no reply
        assertNull(RequestTiming(0).replyPlaying(true, 100).replyStartedAtMs)
        val cancelled = RequestTiming(0).ended(1_200)
        assertEquals(1_200, cancelled.recordingMs)
        assertNull(cancelled.waitingMs)
        assertEquals("Aufnahme 1,2 s", timingLine(cancelled, 5_000, VoiceStrings.DE))
        val entry = VoiceHistoryEntry(1, "button", recordingMs = 2_000, waitingMs = 1_000, replyMs = 2_500, totalMs = 5_600)
        assertEquals("Recording 2.0 s · Waiting 1.0 s · Reply 2.5 s · Total 5.6 s", historyTimes(entry, VoiceStrings.EN))
    }

    @Test
    fun the_clock_shows_running_timers_as_the_firmware() {
        val now = Instant.fromEpochSeconds(1_000_000)
        val tea = VoiceTimer.Running("a", "Tee", 5.minutes, now + 299.seconds)
        val eggs = VoiceTimer.Running("b", "", 10.minutes, now + 12.minutes)
        val paused = VoiceTimer.Paused("c", "Pause", 1.minutes, 30.seconds)
        assertEquals("", clockTimersLine(listOf(paused), now))
        assertEquals("Tee  4:59", clockTimersLine(listOf(tea, paused), now))
        assertEquals("12:00", clockTimersLine(listOf(eggs), now))
        assertEquals("T1 4:59   T2 12:00", clockTimersLine(listOf(eggs, tea), now))
        assertEquals("1:02:03", timerClock(3723))
    }

    @Test
    fun heard_line_and_now_playing() {
        assertEquals("«Licht an»", heardLine(VoiceUiState(heard = "Licht an"), "Ja", "Nein"))
        assertEquals("«Nein»", heardLine(VoiceUiState(heard = "x", confirmed = false), "Ja", "Nein"))
        assertEquals("", heardLine(VoiceUiState(), "Ja", "Nein"))
        assertEquals(NowPlaying("", false), nowPlaying(MediaPlayerState.MEDIA_PLAYER_STATE_PAUSED, ""))
        assertNull(nowPlaying(MediaPlayerState.MEDIA_PLAYER_STATE_IDLE, "x"))
    }
}
