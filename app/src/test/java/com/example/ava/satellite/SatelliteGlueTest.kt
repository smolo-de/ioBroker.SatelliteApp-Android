package com.example.ava.satellite

import com.example.ava.display.LockState
import com.example.ava.display.TileType
import com.example.ava.display.port.ActionArg
import com.example.ava.display.port.ActionCall
import com.example.ava.display.port.ActionSpec
import com.example.ava.esphome.Connected
import com.example.ava.esphome.Disconnected
import com.example.ava.esphome.EspHomeDevice
import com.example.ava.esphome.buildDeviceInfo
import com.example.ava.esphome.services.ArgType
import com.example.ava.esphome.services.ServiceCall
import com.example.ava.esphome.services.UserServiceRegistry
import com.example.ava.esphome.voiceassistant.Listening
import com.example.ava.esphome.voiceassistant.Processing
import com.example.ava.esphome.voiceassistant.Responding
import com.example.ava.esphome.voiceassistant.VoiceAssistant
import com.example.ava.esphome.voiceassistant.VoiceTimer
import com.example.ava.stubs.StubVoiceInput
import com.example.ava.stubs.StubVoiceOutput
import com.example.ava.support.FakeDisplaySettingsStore
import com.example.ava.ui.satellite.PAGE_CLOCK
import com.example.ava.ui.satellite.PAGE_SYSTEM
import com.example.ava.ui.satellite.SatelliteStrings
import com.example.ava.ui.satellite.formatUptime
import com.example.ava.ui.satellite.keypadLine
import com.example.ava.ui.satellite.satellitePages
import com.example.ava.ui.tiles.SampleTiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import java.security.MessageDigest
import java.time.LocalDate
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import com.example.ava.display.port.ArgType as DisplayArgType

class SatelliteGlueTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun tearDown() = scope.cancel()

    // ---- ports ----------------------------------------------------------------------------------------------

    @Test
    fun every_display_arg_type_has_the_service_arg_type_of_the_same_name() {
        for (t in DisplayArgType.entries) assertEquals(t.name, t.toServiceArgType().name)
        assertEquals(ArgType.FLOAT_ARRAY, DisplayArgType.FLOAT_ARRAY.toServiceArgType())
    }

    @Test
    fun an_action_spec_becomes_a_user_service_with_the_same_arguments_and_handler() = runBlocking {
        var got: ActionCall? = null
        val spec = ActionSpec(
            "tile_value",
            listOf(ActionArg("page", DisplayArgType.INT), ActionArg("value", DisplayArgType.FLOAT)),
        ) { got = it }
        val service = spec.toUserService()
        assertEquals("tile_value", service.name)
        assertEquals(listOf("page" to ArgType.INT, "value" to ArgType.FLOAT), service.args.map { it.name to it.type })
        service.handler(ServiceCall(mapOf("page" to 2, "value" to 21.5f)))
        assertEquals(2, got!!.int("page"))
        assertEquals(21.5f, got!!.float("value"))
    }

    @Test
    fun overlay_ask_is_announced_only_with_the_experimental_setting() {
        val core = SampleTiles.core(scope)
        val without = UserServiceRegistry()
        val names = registerDisplayActions(core.actions, without, offerOverlayAsk = false)
        assertFalse(ExperimentalActions.OVERLAY_ASK in names)
        assertEquals(core.actions.size - 1, without.all.size)
        assertEquals(names, without.all.map { it.name })
        for (n in listOf("tile_set", "tile_value", "tile_clear", "lock_config", "lock_set", "display_brightness", "overlay_text", "overlay_hide", "page_title")) {
            assertTrue(n in names, n)
        }

        val with = UserServiceRegistry()
        assertTrue(ExperimentalActions.OVERLAY_ASK in registerDisplayActions(core.actions, with, offerOverlayAsk = true))
        assertEquals(core.actions.size, with.all.size)
    }

    @Test
    fun events_are_sent_one_after_the_other_in_emit_order_and_a_failure_does_not_stop_them() = runBlocking {
        val sent = Channel<String>(Channel.UNLIMITED)
        val emitter = OrderedEventEmitter(scope) { event, data ->
            if (data["n"] == "3") throw IllegalStateException("send failed")
            delay(if (data["n"]!!.toInt() % 2 == 0) 5 else 0)
            sent.send("$event:${data["n"]}")
        }
        for (i in 1..6) emitter.emit("esphome.tile_input", mapOf("n" to "$i"))
        val got = withTimeout(5000) { (1..5).map { sent.receive() } }
        assertEquals(listOf(1, 2, 4, 5, 6).map { "esphome.tile_input:$it" }, got)
    }

    @Test
    fun the_memory_store_keeps_and_removes_values() {
        val store = MemoryKeyValueStore(mapOf("a" to "1"))
        assertEquals("1", store.get("a"))
        store.put("b", "2"); store.put("a", null)
        assertNull(store.get("a")); assertEquals("2", store.get("b"))
    }

    // ---- wiring into a real device -------------------------------------------------------------------------

    private fun wired(settings: FakeDisplaySettingsStore = FakeDisplaySettingsStore(), voiceInput: StubVoiceInput = StubVoiceInput()): Triple<Satellite, UserServiceRegistry, FakeDisplaySettingsStore> {
        val registry = UserServiceRegistry()
        val device = EspHomeDevice(
            coroutineContext = scope.coroutineContext,
            port = 0,
            deviceInfo = buildDeviceInfo("Test", "02:00:00:00:00:01", "JVM", "test", "app.iobsat.satellite", "0.0.0"),
            voiceAssistant = VoiceAssistant(scope.coroutineContext, voiceInput, StubVoiceOutput()),
            serviceRegistry = registry,
        )
        val satellite = wireSatellite(
            device = device,
            parentContext = scope.coroutineContext,
            store = MemoryKeyValueStore(),
            clock = MonotonicClock,
            displaySettings = settings,
            offerOverlayAsk = false,
            info = SatelliteInfo("Test", "test-000001", 6053, "1.0", 0),
            restart = {},
        )
        return Triple(satellite, registry, settings)
    }

    /** The hash the adapter sends in lock_config (docs/TILES.md "Screen lock"). */
    private fun pinHash(pin: String): String = MessageDigest.getInstance("SHA-256")
        .digest("satellite-display:$pin".toByteArray()).joinToString("") { "%02x".format(it) }

    private suspend fun UserServiceRegistry.call(name: String, vararg values: Pair<String, Any?>) =
        all.single { it.name == name }.handler(ServiceCall(mapOf(*values)))

    @Test
    fun the_actions_of_the_device_drive_the_display_core() = runBlocking {
        val (satellite, registry) = wired()
        val display = satellite.state.display
        assertFalse(ExperimentalActions.OVERLAY_ASK in registry.all.map { it.name })
        registry.call(
            "tile_set", "page" to 2, "slot" to 1, "col" to 0, "row" to 0, "size" to "s", "type" to "value",
            "label" to "Bad", "unit" to "°C", "icon" to "thermometer", "decimals" to 1, "min" to 0f, "max" to 40f,
        )
        registry.call("tile_value", "page" to 2, "slot" to 1, "value" to 21.5f)
        val tile = assertNotNull(display.board.value.tile(2, 1))
        assertEquals(TileType.VALUE, tile.type)
        assertEquals(21.5f, tile.value)
        assertEquals(listOf(PAGE_SYSTEM, PAGE_CLOCK, 2), satellitePages(display.board.value))
        satellite.close()
    }

    @Test
    fun the_locked_screen_blocks_the_wake_word_and_unlocking_frees_it() = runBlocking {
        val (satellite, registry) = wired()
        val voice = satellite.device.voiceAssistant
        assertFalse(voice.wakeWordBlocked())
        registry.call(
            "lock_config", "enabled" to true, "pin_hash" to pinHash("1234"), "length" to 4,
            "mode" to 0, "minutes" to 5,
        )
        registry.call("lock_set", "locked" to true)
        assertTrue(satellite.state.display.lock.value.locked)
        assertTrue(voice.wakeWordBlocked())
        satellite.state.display.enterPin("1234")
        assertFalse(voice.wakeWordBlocked())
        satellite.close()
    }

    @Test
    fun the_day_brightness_is_remembered_but_not_the_dark_screen() = runBlocking {
        val (satellite, registry, settings) = wired()
        registry.call("display_brightness", "brightness" to 60)
        withTimeout(5000) { settings.state.first { it.dayBrightness == 60 } }
        registry.call("display_brightness", "brightness" to 0)
        delay(200)
        assertEquals(60, settings.state.value.dayBrightness)
        assertEquals(0, satellite.state.display.brightness.value)
        satellite.close()
    }

    @Test
    fun after_a_reset_to_the_system_brightness_the_same_value_from_the_adapter_counts_again() = runBlocking {
        val (satellite, registry, settings) = wired()
        registry.call("display_brightness", "brightness" to 60)
        withTimeout(5000) { settings.state.first { it.dayBrightness == 60 } }
        // the user resets the day brightness in the settings (WP5)
        settings.dayBrightness.set(null)
        assertNull(settings.state.value.dayBrightness)
        // the core still holds 60, but the screen follows the system now
        assertEquals(60, satellite.state.display.brightness.value)
        assertEquals(ScreenLight.SystemDefault, screenLight(coreForScreen(60), settings.state.value.dayBrightness, awake = false))
        // the adapter sends the same value again: it is the day brightness again
        registry.call("display_brightness", "brightness" to 60)
        withTimeout(5000) { settings.state.first { it.dayBrightness == 60 } }
        assertEquals(ScreenLight.Level(60), screenLight(coreForScreen(60), settings.state.value.dayBrightness, awake = false))
        satellite.close()
    }

    @Test
    fun the_screen_takes_only_the_dark_screen_from_the_core() {
        assertNull(coreForScreen(null))
        assertNull(coreForScreen(5))
        assertNull(coreForScreen(80))
        assertEquals(0, coreForScreen(0))
        // dark from the adapter stays dark, a touch lights it at the day brightness or the system's
        assertEquals(ScreenLight.Dark, screenLight(coreForScreen(0), day = 70, awake = false))
        assertEquals(ScreenLight.Level(70), screenLight(coreForScreen(0), day = 70, awake = true))
        assertEquals(ScreenLight.SystemDefault, screenLight(coreForScreen(0), day = null, awake = true))
        assertEquals(ScreenLight.Level(70), screenLight(coreForScreen(40), day = 70, awake = false))
    }

    // ---- pure helpers of the screen ------------------------------------------------------------------------

    @Test
    fun the_voice_phase_follows_the_assistant_and_the_mute_switch() {
        assertEquals(VoiceUiState.Phase.Idle, voicePhase(Connected, micMuted = false))
        assertEquals(VoiceUiState.Phase.MicOff, voicePhase(Connected, micMuted = true))
        assertEquals(VoiceUiState.Phase.Listening, voicePhase(Listening, false))
        assertEquals(VoiceUiState.Phase.Thinking, voicePhase(Processing, false))
        assertEquals(VoiceUiState.Phase.Replying, voicePhase(Responding, false))
        assertEquals(VoiceUiState.Phase.NotConnected, voicePhase(Disconnected, false))
        val ringing = VoiceTimer.Ringing("t", "Tee", 60.seconds)
        assertTrue(voiceUiState(Connected, false, listOf(ringing)).ringing)
        assertFalse(voiceUiState(Connected, false, emptyList()).ringing)
    }

    @Test
    fun the_screen_light_follows_display_brightness_and_the_day_value() {
        assertEquals(ScreenLight.SystemDefault, screenLight(core = null, day = null, awake = false))
        assertEquals(ScreenLight.Level(70), screenLight(core = null, day = 70, awake = false))
        assertEquals(ScreenLight.Level(40), screenLight(core = 40, day = 70, awake = false))
        assertEquals(ScreenLight.Dark, screenLight(core = 0, day = 70, awake = false))
        assertEquals(ScreenLight.Level(70), screenLight(core = 0, day = 70, awake = true))
        assertEquals(ScreenLight.SystemDefault, screenLight(core = 0, day = null, awake = true))
    }

    @Test
    fun the_keypad_line_shows_stars_the_wrong_pin_and_the_wait() {
        val de = SatelliteStrings.of(DisplayLanguage.DE)
        val lock = LockState(enabled = true, locked = true, pinLength = 4)
        assertEquals("* * _ _", keypadLine("12", lock, 1000, 0, de).text)
        val wrong = keypadLine("", lock, 1000, 2000, de)
        assertTrue(wrong.error); assertEquals(de.wrongPin, wrong.text)
        val wait = keypadLine("", lock.copy(waitUntilMs = 60_500), 1000, 0, de)
        assertTrue(wait.error); assertEquals(de.lockout(60), wait.text)
    }

    @Test
    fun uptime_language_and_date_formats() {
        assertEquals("1d 02:03", formatUptime(((26 * 60 + 3) * 60 + 7) * 1000L))
        assertEquals("0d 00:00", formatUptime(-5))
        assertEquals(DisplayLanguage.DE, DisplayLanguage.fromLocale(Locale.GERMANY))
        // WP5: Русский is not offered (docs/ARCHITECTURE.md §1): a Russian system and a stored "ru" get the rule
        assertEquals(DisplayLanguage.EN, DisplayLanguage.fromLocale(Locale("ru", "RU")))
        assertEquals(DisplayLanguage.EN, DisplayLanguage.fromLocale(Locale.FRANCE))
        assertEquals(DisplayLanguage.resolve(null), DisplaySettings(language = "ru").displayLanguage)
        val day = LocalDate.of(2026, 12, 10)
        for (l in DisplayLanguage.entries) assertTrue(SatelliteStrings.of(l).date(day, l).contains("10"), l.name)
    }
}
