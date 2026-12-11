package com.example.ava.satellite

import com.example.ava.esphome.EspHomeDevice
import com.example.ava.esphome.buildDeviceInfo
import com.example.ava.esphome.entities.Entity
import com.example.ava.esphome.services.ServiceCall
import com.example.ava.esphome.services.UserServiceRegistry
import com.example.ava.esphome.voiceassistant.AudioResult
import com.example.ava.esphome.voiceassistant.VoiceAssistant
import com.example.ava.esphome.voiceassistant.VoiceTimer
import com.example.ava.stubs.StubVoiceInput
import com.example.ava.stubs.StubVoiceOutput
import com.example.ava.support.FakeDisplaySettingsStore
import com.example.ava.support.FakeVoiceTuningSettingsStore
import com.example.ava.wakewords.ExternalWakeWordsTest
import com.example.esphomeproto.api.ListEntitiesButtonResponse
import com.example.esphomeproto.api.ListEntitiesNumberResponse
import com.example.esphomeproto.api.ListEntitiesSelectResponse
import com.example.esphomeproto.api.ListEntitiesSensorResponse
import com.example.esphomeproto.api.ListEntitiesSwitchResponse
import com.example.esphomeproto.api.ListEntitiesTextSensorResponse
import com.example.esphomeproto.api.NumberStateResponse
import com.example.esphomeproto.api.SelectStateResponse
import com.example.esphomeproto.api.SensorStateResponse
import com.example.esphomeproto.api.SwitchStateResponse
import com.example.esphomeproto.api.TextSensorStateResponse
import com.example.esphomeproto.api.VoiceAssistantTimerEvent
import com.example.esphomeproto.api.buttonCommandRequest
import com.example.esphomeproto.api.listEntitiesRequest
import com.example.esphomeproto.api.numberCommandRequest
import com.example.esphomeproto.api.selectCommandRequest
import com.example.esphomeproto.api.switchCommandRequest
import com.example.esphomeproto.api.voiceAssistantTimerEventResponse
import com.google.protobuf.ByteString
import com.google.protobuf.MessageLite
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class SettingsEntitiesTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun tearDown() = scope.cancel()

    private val display = FakeDisplaySettingsStore()
    private val tuning = FakeVoiceTuningSettingsStore()
    private var restarts = 0

    private fun entities(offerLanguage: Boolean = false, clock: Clock = Clock.System) =
        SettingsEntities(display, tuning, offerLanguage, restart = { restarts++ }, clock = clock)

    private suspend fun Entity.list(): MessageLite = handleMessage(listEntitiesRequest { }).toList().single()
    private suspend fun Entity.command(message: MessageLite) = handleMessage(message).toList()
    private suspend fun Entity.state(): MessageLite = subscribe().first()

    // ---- the announcement ----------------------------------------------------------------------------------

    @Test
    fun the_entities_carry_the_firmware_names_object_ids_and_ranges() = runBlocking {
        val all = entities().all.map { it.list() }
        val ids = all.map {
            when (it) {
                is ListEntitiesSwitchResponse -> it.objectId to it.key
                is ListEntitiesNumberResponse -> it.objectId to it.key
                is ListEntitiesSelectResponse -> it.objectId to it.key
                is ListEntitiesSensorResponse -> it.objectId to it.key
                is ListEntitiesTextSensorResponse -> it.objectId to it.key
                is ListEntitiesButtonResponse -> it.objectId to it.key
                else -> error("unexpected $it")
            }
        }
        assertEquals(
            listOf(
                "night_mode", "display_brightness", "display_night_brightness", "mic_gain", "wake_word_sensitivity",
                "wake_word_threshold", "timer_ringing", "next_timer", "next_timer_name", "restart",
            ),
            ids.map { it.first },
        )
        // keys unique and clear of Ava's 0..3 and the voice UI's 20, 21
        val keys = ids.map { it.second } + listOf(0, 1, 2, 3, VoiceEntities.CONFIRM_ANSWER_KEY, VoiceEntities.MEDIA_TITLE_KEY)
        assertEquals(keys.size, keys.toSet().size)

        val night = all[0] as ListEntitiesSwitchResponse
        assertEquals("Night mode", night.name)
        val day = all[1] as ListEntitiesNumberResponse
        assertEquals("Display brightness", day.name)
        assertEquals(listOf(5f, 100f, 5f), listOf(day.minValue, day.maxValue, day.step))
        assertEquals("%", day.unitOfMeasurement)
        val nightLevel = all[2] as ListEntitiesNumberResponse
        assertEquals(listOf(0f, 100f, 5f), listOf(nightLevel.minValue, nightLevel.maxValue, nightLevel.step))
        val gain = all[3] as ListEntitiesNumberResponse
        assertEquals(listOf(0f, 30f, 3f), listOf(gain.minValue, gain.maxValue, gain.step))
        assertEquals("dB", gain.unitOfMeasurement)
        val sensitivity = all[4] as ListEntitiesSelectResponse
        assertEquals("Wake word sensitivity", sensitivity.name)
        assertEquals(
            listOf("Slightly sensitive", "Moderately sensitive", "Very sensitive", "Custom"),
            sensitivity.optionsList,
        )
        val threshold = all[5] as ListEntitiesNumberResponse
        assertEquals(listOf(0.5f, 0.99f, 0.01f), listOf(threshold.minValue, threshold.maxValue, threshold.step))
        assertEquals("Timer ringing", (all[6] as ListEntitiesSwitchResponse).name)
        val next = all[7] as ListEntitiesSensorResponse
        assertEquals("s", next.unitOfMeasurement)
        assertEquals("duration", next.deviceClass)
        assertEquals("Restart", (all[9] as ListEntitiesButtonResponse).name)
    }

    @Test
    fun display_language_is_announced_only_when_the_assistant_may_choose_it() = runBlocking {
        assertNull(entities(offerLanguage = false).displayLanguage)
        val language = assertNotNull(entities(offerLanguage = true).displayLanguage)
        val list = language.list() as ListEntitiesSelectResponse
        assertEquals("display_language", list.objectId)
        assertEquals(listOf("Deutsch", "English"), list.optionsList)
        assertTrue(entities(offerLanguage = true).all.any { (it.list() as? ListEntitiesSelectResponse)?.objectId == "display_language" })

        display.state.value = display.state.value.copy(language = "de")
        assertEquals("Deutsch", (language.state() as SelectStateResponse).state)
        language.command(selectCommandRequest { key = list.key; state = "English" })
        assertEquals("en", display.state.value.language)
        assertEquals("English", (language.state() as SelectStateResponse).state)
        language.command(selectCommandRequest { key = list.key; state = "Русский" }) // not offered
        assertEquals("en", display.state.value.language)
    }

    // ---- night mode and brightness -------------------------------------------------------------------------

    @Test
    fun night_mode_dims_the_idle_screen_to_the_night_brightness() = runBlocking {
        val e = entities()
        e.nightMode.command(switchCommandRequest { key = SettingsEntities.NIGHT_MODE_KEY; state = true })
        e.displayNightBrightness.command(numberCommandRequest { key = SettingsEntities.DISPLAY_NIGHT_BRIGHTNESS_KEY; state = 20f })
        assertTrue(display.state.value.nightMode)
        assertEquals(20, display.state.value.nightLevel)
        assertTrue((e.nightMode.state() as SwitchStateResponse).state)
        assertEquals(20f, (e.displayNightBrightness.state() as NumberStateResponse).state)

        val s = display.state.value
        assertEquals(ScreenLight.Level(20), screenLight(core = 80, day = 80, awake = false, night = s.nightLevel))
        assertEquals(ScreenLight.Level(80), screenLight(core = 80, day = 80, awake = true, night = s.nightLevel))
        assertEquals(ScreenLight.Dark, screenLight(core = 80, day = 80, awake = false, night = 0))
        assertEquals(ScreenLight.Level(20), screenLight(core = null, day = null, awake = false, night = 20))
        // the adapter's dark screen stays dark at night
        assertEquals(ScreenLight.Dark, screenLight(core = 0, day = 80, awake = false, night = 20))
        // night mode off: as before
        assertEquals(ScreenLight.Level(80), screenLight(core = 80, day = 80, awake = false, night = null))

        e.nightMode.command(switchCommandRequest { key = SettingsEntities.NIGHT_MODE_KEY; state = false })
        assertNull(display.state.value.nightLevel)
    }

    @Test
    fun the_day_brightness_entity_drives_the_screen_like_the_action() = runBlocking {
        val (satellite, registry, e) = wired()
        val core = satellite.state.display
        val entity = e.displayBrightness
        assertTrue((entity.state() as NumberStateResponse).missingState, "never set: unknown")

        entity.command(numberCommandRequest { key = SettingsEntities.DISPLAY_BRIGHTNESS_KEY; state = 40f })
        assertEquals(40, core.brightness.value)
        withTimeout(5000) { display.state.first { it.dayBrightness == 40 } }
        assertEquals(40f, (entity.state() as NumberStateResponse).state)

        // the adapter's action still works and shows in the entity
        registry.call("display_brightness", "brightness" to 70)
        withTimeout(5000) { display.state.first { it.dayBrightness == 70 } }

        // dark from the adapter: the entity changes the day value, the screen stays dark
        registry.call("display_brightness", "brightness" to 0)
        entity.command(numberCommandRequest { key = SettingsEntities.DISPLAY_BRIGHTNESS_KEY; state = 55f })
        assertEquals(0, core.brightness.value)
        assertEquals(55, display.state.value.dayBrightness)
        // out of range: ignored
        entity.command(numberCommandRequest { key = SettingsEntities.DISPLAY_BRIGHTNESS_KEY; state = 2f })
        assertEquals(55, display.state.value.dayBrightness)
        satellite.close()
    }

    @Test
    fun a_reset_day_brightness_is_unknown_in_the_entity_and_a_later_value_from_iobroker_still_works() = runBlocking {
        val (satellite, registry, e) = wired()
        val entity = e.displayBrightness
        registry.call("display_brightness", "brightness" to 70)
        withTimeout(5000) { display.state.first { it.dayBrightness == 70 } }
        assertEquals(70f, (entity.state() as NumberStateResponse).state)

        // "Reset" in the app settings (WP5): as the system, the entity reports an unknown state
        display.dayBrightness.set(null)
        assertTrue((entity.state() as NumberStateResponse).missingState, "reset: unknown")

        // the same value from ioBroker again (the core still holds 70): remembered and reported again
        registry.call("display_brightness", "brightness" to 70)
        withTimeout(5000) { display.state.first { it.dayBrightness == 70 } }
        val reported = entity.state() as NumberStateResponse
        assertFalse(reported.missingState)
        assertEquals(70f, reported.state)

        // and through the entity after another reset
        display.dayBrightness.set(null)
        entity.command(numberCommandRequest { key = SettingsEntities.DISPLAY_BRIGHTNESS_KEY; state = 70f })
        withTimeout(5000) { display.state.first { it.dayBrightness == 70 } }
        satellite.close()
    }

    // ---- microphone gain and wake word sensitivity ---------------------------------------------------------

    @Test
    fun the_mic_gain_amplifies_the_streamed_audio_only() = runBlocking {
        val e = entities()
        e.micGain.command(numberCommandRequest { key = SettingsEntities.MIC_GAIN_KEY; state = 12f })
        assertEquals(12f, tuning.state.value.micGainDb)
        assertEquals(12f, (e.micGain.state() as NumberStateResponse).state)

        val stub = StubVoiceInput()
        val input = GainVoiceInput(stub, tuning.micGainDb)
        val got = scope.async { input.start().take(2).toList() }
        // let the gain collector and the stub subscribe
        withTimeout(5000) { while (stub.audioResults.subscriptionCount.value == 0) kotlinx.coroutines.delay(5) }
        kotlinx.coroutines.delay(50)
        stub.audioResults.emit(AudioResult.Audio(pcm(1000, -1000, 20000)))
        stub.audioResults.emit(AudioResult.WakeDetected("ioBroker"))
        val (audio, wake) = got.await()
        val samples = samples((audio as AudioResult.Audio).audio)
        val factor = gainFactor(12f) // ~3.98
        assertTrue(abs(samples[0] - 1000 * factor) <= 1, "${samples[0]}")
        assertTrue(abs(samples[1] + 1000 * factor) <= 1, "${samples[1]}")
        assertEquals(Short.MAX_VALUE.toInt(), samples[2], "clipped")
        assertEquals(AudioResult.WakeDetected("ioBroker"), wake)

        // 0 dB: unchanged
        assertEquals(pcm(123, -4), applyGain(pcm(123, -4), gainFactor(0f)))
    }

    @Test
    fun at_0_dB_the_streamed_chunks_pass_unchanged_and_uncopied() = runBlocking {
        tuning.micGainDb.set(0f)
        val stub = StubVoiceInput()
        val input = GainVoiceInput(stub, tuning.micGainDb)
        val got = scope.async { input.start().take(1).toList() }
        withTimeout(5000) { while (stub.audioResults.subscriptionCount.value == 0) kotlinx.coroutines.delay(5) }
        kotlinx.coroutines.delay(50)
        val chunk = AudioResult.Audio(pcm(1000, -1000, 20000))
        stub.audioResults.emit(chunk)
        // WP6: the very same result object, no copy of the audio and no new wrapper per chunk
        assertSame(chunk, got.await().single())
    }

    @Test
    fun the_wake_word_sensitivity_lowers_the_cutoffs_as_the_firmware() = runBlocking {
        val e = entities()
        val words = listOf(ExternalWakeWordsTest.fakeWord("iobroker", "ioBroker")) // cutoff 0.97
        fun cutoff() = words.withSensitivity(tuning.state.value.sensitivity, tuning.state.value.wakeWordThreshold)
            .single().wakeWord.micro.probability_cutoff

        assertEquals("Slightly sensitive", (e.wakeWordSensitivity.state() as SelectStateResponse).state)
        assertEquals(0.97f, cutoff())
        e.wakeWordSensitivity.command(selectCommandRequest { key = SettingsEntities.WAKE_WORD_SENSITIVITY_KEY; state = "Moderately sensitive" })
        assertEquals(WakeWordSensitivity.MODERATELY, tuning.state.value.sensitivity)
        assertEquals((247 - 40) / 255f, cutoff())
        e.wakeWordSensitivity.command(selectCommandRequest { key = SettingsEntities.WAKE_WORD_SENSITIVITY_KEY; state = "Very sensitive" })
        assertEquals((247 - 75) / 255f, cutoff())
        e.wakeWordThreshold.command(numberCommandRequest { key = SettingsEntities.WAKE_WORD_THRESHOLD_KEY; state = 0.8f })
        e.wakeWordSensitivity.command(selectCommandRequest { key = SettingsEntities.WAKE_WORD_SENSITIVITY_KEY; state = "Custom" })
        assertEquals(0.8f, cutoff())
        e.wakeWordSensitivity.command(selectCommandRequest { key = SettingsEntities.WAKE_WORD_SENSITIVITY_KEY; state = "Loud" })
        assertEquals(WakeWordSensitivity.CUSTOM, tuning.state.value.sensitivity)
        // the floor of the presets
        assertEquals(64 / 255f, wakeWordCutoff(0.3f, WakeWordSensitivity.VERY, 0.9f))
    }

    // ---- timers and restart --------------------------------------------------------------------------------

    @Test
    fun timer_ringing_reports_the_ring_and_switching_it_off_stops_it() = runBlocking {
        val (satellite, _, e) = wired()
        val voice = satellite.device.voiceAssistant
        val ringing = e.timerRinging
        assertFalse((ringing.state() as SwitchStateResponse).state)
        voice.handleMessage(voiceAssistantTimerEventResponse {
            eventType = VoiceAssistantTimerEvent.VOICE_ASSISTANT_TIMER_FINISHED
            timerId = "t1"; name = "Tee"; totalSeconds = 60; secondsLeft = 0; isActive = false
        })
        withTimeout(5000) { ringing.subscribe().first { (it as SwitchStateResponse).state } }

        ringing.command(switchCommandRequest { key = SettingsEntities.TIMER_RINGING_KEY; state = false })
        withTimeout(5000) { ringing.subscribe().first { !(it as SwitchStateResponse).state } }
        assertTrue(voice.allTimers.first().none { it is VoiceTimer.Ringing })
        satellite.close()
    }

    @Test
    fun next_timer_counts_down_every_5_s_and_reports_minus_one_without_a_timer() = runTest {
        val now = Instant.fromEpochSeconds(1_000_000)
        var t = now
        val clock = object : Clock { override fun now() = t }
        val e = entities(clock = clock)
        val timers = MutableStateFlow<List<VoiceTimer>>(emptyList())
        val attached = CoroutineScope(coroutineContext + SupervisorJob())
        e.attach(attached, timers, stopRinging = {}, setDayBrightness = {})
        val seconds = mutableListOf<Float>()
        val names = mutableListOf<String>()
        val job = attached.launch { e.nextTimerSeconds.subscribe().collect { seconds += (it as SensorStateResponse).state } }
        val job2 = attached.launch { e.nextTimerName.subscribe().collect { names += (it as TextSensorStateResponse).state } }
        runCurrent()
        assertEquals(listOf(-1f), seconds)
        assertEquals(listOf("-"), names)

        timers.value = listOf(
            VoiceTimer.Paused("p", "Pause", 10.minutes, 30.seconds),
            VoiceTimer.Running("a", "Nudeln", 10.minutes, now + 65.seconds),
            VoiceTimer.Running("b", "Tee", 5.minutes, now + 200.seconds),
        )
        runCurrent()
        assertEquals(65f, seconds.last())
        assertEquals("Nudeln", names.last())
        t = now + 5.seconds
        advanceTimeBy(SettingsEntities.NEXT_TIMER_INTERVAL_MS + 1)
        assertEquals(60f, seconds.last())

        timers.value = emptyList()
        runCurrent()
        assertEquals(-1f, seconds.last())
        assertEquals("-", names.last())
        // WP6: without a running timer (none, or only a paused one) nothing counts down
        timers.value = listOf(VoiceTimer.Paused("p", "Pause", 10.minutes, 30.seconds))
        runCurrent()
        val reported = seconds.size
        advanceTimeBy(3600_000L)
        assertEquals(reported, seconds.size)
        job.cancel(); job2.cancel(); attached.cancel()
    }

    @Test
    fun the_restart_button_restarts_the_satellite() = runBlocking {
        val e = entities()
        e.restartButton.command(buttonCommandRequest { key = SettingsEntities.RESTART_KEY })
        assertEquals(1, restarts)
    }

    // ---- helpers -------------------------------------------------------------------------------------------

    private fun wired(): Triple<Satellite, UserServiceRegistry, SettingsEntities> {
        val registry = UserServiceRegistry()
        val entities = entities()
        val device = EspHomeDevice(
            coroutineContext = scope.coroutineContext,
            port = 0,
            deviceInfo = buildDeviceInfo("Test", "02:00:00:00:00:01", "JVM", "test", "app.iobsat.satellite", "0.0.0"),
            voiceAssistant = VoiceAssistant(scope.coroutineContext, StubVoiceInput(), StubVoiceOutput()),
            serviceRegistry = registry,
            entities = entities.all,
        )
        val satellite = wireSatellite(
            device = device,
            parentContext = scope.coroutineContext,
            store = MemoryKeyValueStore(),
            clock = MonotonicClock,
            displaySettings = display,
            offerOverlayAsk = false,
            info = SatelliteInfo("Test", "test-000001", 6053, "1.0", 0),
            restart = {},
            settingsEntities = entities,
        )
        return Triple(satellite, registry, entities)
    }

    private suspend fun UserServiceRegistry.call(name: String, vararg values: Pair<String, Any?>) =
        all.single { it.name == name }.handler(ServiceCall(mapOf(*values)))

    private fun pcm(vararg samples: Int): ByteString {
        val b = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { b.putShort(it.toShort()) }
        return ByteString.copyFrom(b.array())
    }

    private fun samples(audio: ByteString): List<Int> {
        val b = audio.asReadOnlyByteBuffer().order(ByteOrder.LITTLE_ENDIAN)
        return List(audio.size() / 2) { b.short.toInt() }
    }
}
