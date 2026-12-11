package com.example.ava.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import com.example.ava.display.DisplayCore
import com.example.ava.display.port.ActionCall
import com.example.ava.esphome.SessionInfo
import com.example.ava.esphome.voiceassistant.VoiceTimer
import com.example.ava.satellite.DisplayLanguage
import com.example.ava.satellite.DisplaySettings
import com.example.ava.satellite.MonotonicClock
import com.example.ava.satellite.SatelliteInfo
import com.example.ava.satellite.SatelliteState
import com.example.ava.satellite.NowPlaying
import com.example.ava.satellite.RequestTiming
import com.example.ava.satellite.TalkBlock
import com.example.ava.satellite.VoiceControls
import com.example.ava.satellite.VoiceHistoryEntry
import com.example.ava.satellite.VoiceHistoryStore
import com.example.ava.satellite.VoiceTrigger
import com.example.ava.satellite.VoiceUiState
import com.example.ava.satellite.VoiceUiState.Phase
import com.example.ava.esphome.Connected
import com.example.ava.esphome.Stopped
import com.example.ava.server.ClientId
import com.example.ava.support.FakeDisplaySettingsStore
import com.example.ava.ui.satellite.LocalDisplayLanguage
import com.example.ava.ui.satellite.LocalSatelliteStrings
import com.example.ava.ui.satellite.LocalScreenMetrics
import com.example.ava.ui.satellite.SatelliteColors
import com.example.ava.ui.satellite.SatelliteScreen
import com.example.ava.ui.satellite.SatelliteStrings
import com.example.ava.ui.satellite.ScreenMetrics
import com.example.ava.ui.satellite.StatusIcon
import com.example.ava.ui.screens.home.HomeLayout
import com.example.ava.ui.services.ServiceToggleView
import com.example.ava.ui.services.components.TimerState
import com.example.ava.ui.theme.AvaTheme
import com.example.ava.ui.voice.HistoryPage
import com.example.ava.ui.voice.HomeTalkView
import com.example.ava.ui.voice.VoiceOverlays
import com.example.ava.ui.voice.ringLabel
import com.example.ava.ui.tiles.SampleTiles
import com.example.ava.ui.tiles.TileActions
import com.example.ava.ui.tiles.TileGrid
import com.example.esphomeproto.api.LogLevel
import com.github.takahirom.roborazzi.captureRoboImage
import com.example.ava.satellite.AssistantLimits
import com.example.ava.satellite.CountdownPhase
import com.example.ava.satellite.ListeningAudio
import com.example.ava.satellite.ListeningBar
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * JVM screenshots of the device UI (Robolectric native graphics + Roborazzi), because there is no device to look
 * at on the build machine. Opt-in: runs only with `SAT_SCREENSHOTS=1`; the PNG files go to
 * `app/build/satellite-screenshots/` (portrait phone `phone_*`, 10" landscape tablet `tablet_*`).
 *
 * ```
 * SAT_SCREENSHOTS=1 ./gradlew :app:testDebugUnitTest --tests com.example.ava.ui.SatelliteScreenshotTest
 * ```
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class SatelliteScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val dir = File(System.getProperty("sat.screenshotDir") ?: "build/satellite-screenshots")
    private val data: File by lazy { kotlin.io.path.createTempDirectory("sat-history").toFile().apply { deleteOnExit() } }
    private val time = LocalDateTime.of(2026, 12, 10, 7, 42, 0)

    @Before
    fun enabled() {
        assumeTrue("SAT_SCREENSHOTS is not 1: screenshots skipped", System.getenv("SAT_SCREENSHOTS") == "1")
        dir.mkdirs()
    }

    @After
    fun tearDown() = scope.cancel()

    @Test
    @Config(qualifiers = "w411dp-h891dp-port-xhdpi")
    fun phone_portrait() = renderAll("phone")

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    fun tablet_landscape() = renderAll("tablet")

    private sealed interface Scene {
        val name: String
    }

    private data class Screen(override val name: String, val state: SatelliteState, val overlays: Boolean = true) : Scene
    private data class Page(override val name: String, val fill: (DisplayCore) -> Unit) : Scene
    private data class History(override val name: String, val store: VoiceHistoryStore, val language: DisplayLanguage) : Scene
    private data class Home(override val name: String, val phase: Phase, val block: TalkBlock?, val started: Boolean, val timers: Boolean) : Scene

    private fun renderAll(prefix: String) {
        var scene by mutableStateOf<Scene>(Screen("clock", state()))
        compose.setContent {
            key(scene) {
                when (val s = scene) {
                    is Screen -> SatelliteScreen(
                        s.state, onOpenApp = {}, now = { time },
                        voiceOverlays = { if (s.overlays) VoiceOverlays(s.state) },
                        requestCard = s.overlays,
                    )
                    is Page -> TilePage(s.fill)
                    is History -> HistoryScene(s.store, s.language)
                    is Home -> HomeScene(s)
                }
            }
        }
        fun shot(name: String) {
            compose.waitForIdle()
            compose.onRoot().captureRoboImage(File(dir, "${prefix}_$name.png").path)
        }

        // the clock: gear and open lock (the lock is on but open), the assistant listening
        scene = Screen("clock", state(lockOn = true, phase = VoiceUiState.Phase.Listening))
        shot("clock")
        // the clock in English, locked, assistant not connected (WP5: Русский is not offered any more)
        scene = Screen("clock_locked_en", state(language = DisplayLanguage.EN, locked = true, phase = VoiceUiState.Phase.NotConnected))
        shot("clock_locked_en")
        // a touch on the locked clock opens the keypad, a key types a digit
        compose.onRoot().performTouchInput { click(center) }
        compose.onRoot().performTouchInput { click(center) }
        shot("keypad")

        // swipe right from the clock: the system page
        scene = Screen("system", state(sessions = true))
        compose.waitForIdle()
        compose.onRoot().performTouchInput { swipeRight() }
        shot("system")

        // swipe left from the clock: tile page 1 of the real screen
        scene = Screen("tiles", state(fill = SampleTiles.pages.first { it.first == "mixed" }.second))
        compose.waitForIdle()
        compose.onRoot().performTouchInput { swipeLeft() }
        shot("screen_tiles")

        // an adapter overlay over the clock
        scene = Screen("overlay", state(overlay = true))
        shot("overlay_text")

        for ((name, fill) in SampleTiles.pages) {
            scene = Page(name, fill)
            shot("tiles_$name")
        }

        // ---- WP4: the talk ring on the clock in each phase (no overlays, so the ring is seen) ----------------
        for (phase in listOf(Phase.Idle, Phase.Listening, Phase.Thinking, Phase.Replying, Phase.NotConnected)) {
            scene = Screen("ring", state(voice = VoiceUiState(phase = phase)), overlays = false)
            shot("ring_${phase.name.lowercase()}")
        }
        scene = Screen("ring", state(voice = VoiceUiState(phase = Phase.MicOff, micMuted = true)), overlays = false)
        shot("ring_micoff")
        // WP7: without the wake word the idle hint says that only the ring (and the assist key) starts a request
        scene = Screen("ring", state(voice = VoiceUiState(phase = Phase.Idle, wakeWordListening = false)), overlays = false)
        shot("ring_no_wake_word")
        scene = Screen(
            "ring_en",
            state(language = DisplayLanguage.EN, voice = VoiceUiState(phase = Phase.Idle, wakeWordListening = false)),
            overlays = false,
        )
        shot("ring_no_wake_word_en")
        // the clock with running timers and music (English)
        scene = Screen(
            "clock_media",
            state(
                language = DisplayLanguage.EN,
                voice = VoiceUiState(phase = Phase.Idle, nowPlaying = NowPlaying("Radio Bob - Rock", playing = true)),
                timers = true,
            ),
        )
        shot("clock_timers_media")

        // ---- WP4: the voice overlays --------------------------------------------------------------------------
        val now = MonotonicClock.nowMs()
        // WP8: the listening bar of a first request (wake word: 5 s) at a few points of its audio time
        val waiting = ListeningBar(followUp = false, CountdownPhase.WaitingForSpeech, 0, 5_000)
        for ((name, audio) in listOf("voice_listening" to 0L, "voice_listening_half" to 2_500L, "voice_listening_amber" to 3_600L)) {
            scene = Screen(
                name,
                state(
                    voice = VoiceUiState(phase = Phase.Listening, request = RequestTiming(now - audio - 300), listening = waiting),
                    audioMs = audio,
                ),
            )
            shot(name)
        }
        scene = Screen(
            "listening_speech",
            state(
                voice = VoiceUiState(
                    phase = Phase.Listening, request = RequestTiming(now - 4_300),
                    listening = ListeningBar(false, CountdownPhase.SpeechHeard, 1_800, AssistantLimits.HARD_STOP_MS),
                ),
                audioMs = 4_000,
            ),
        )
        shot("voice_listening_speech")
        scene = Screen(
            "thinking",
            state(
                voice = VoiceUiState(
                    phase = Phase.Thinking, heard = "Wie wird das Wetter morgen in Berlin?", conversationShown = true,
                    request = RequestTiming(now - 4_000, speechEndedAtMs = now - 800),
                ),
            ),
        )
        shot("voice_thinking")
        scene = Screen(
            "answer",
            state(
                voice = VoiceUiState(
                    phase = Phase.Replying, heard = "Wie wird das Wetter morgen in Berlin?",
                    answer = "Morgen wird es in Berlin bewölkt mit Schauern am Nachmittag, bei Höchstwerten um 7 Grad. " +
                        "Der Wind weht mäßig aus Südwest.",
                    conversationShown = true,
                    request = RequestTiming(now - 7_000, now - 4_800, now - 3_100),
                ),
            ),
        )
        shot("voice_answer")
        scene = Screen(
            "answer_done",
            state(
                language = DisplayLanguage.EN,
                voice = VoiceUiState(
                    phase = Phase.Idle, heard = "Turn on the kitchen light", answer = "The kitchen light is on.",
                    conversationShown = true, request = RequestTiming(0, 2_100, 3_400, 5_200, 5_300),
                ),
            ),
        )
        shot("voice_answer_done_en")
        scene = Screen(
            "yes_no",
            state(
                voice = VoiceUiState(
                    phase = Phase.Listening, answer = "testLamp ausschalten? Sag ja oder nein.", askYesNo = true,
                    conversationShown = true, request = RequestTiming(now - 2_700),
                    // WP8: the follow-up listens (8 s), 2.4 s of audio streamed
                    listening = ListeningBar(followUp = true, CountdownPhase.WaitingForSpeech, 0, 8_000),
                ),
                audioMs = 2_400,
            ),
        )
        shot("voice_yes_no")
        scene = Screen(
            "yes_no_en",
            state(
                language = DisplayLanguage.EN,
                voice = VoiceUiState(
                    phase = Phase.Listening, answer = "Switch off the test lamp? Say yes or no.", askYesNo = true,
                    conversationShown = true, request = RequestTiming(now - 6_700),
                    listening = ListeningBar(followUp = true, CountdownPhase.WaitingForSpeech, 0, 8_000),
                ),
                audioMs = 6_400,
            ),
        )
        shot("voice_yes_no_amber_en")
        scene = Screen("ringing", state(voice = VoiceUiState(phase = Phase.Idle, ringing = true, ringingName = "Tee")))
        shot("voice_ringing")
        scene = Screen("volume", state(voice = VoiceUiState(phase = Phase.Idle, volume = 0.65f, volumeShown = true)))
        shot("voice_volume")

        // ---- WP4: the history page ----------------------------------------------------------------------------
        scene = History("history", historyStore(), DisplayLanguage.DE)
        shot("history")
        scene = History("history_empty", VoiceHistoryStore(File(data, "history_empty_$prefix").apply { deleteRecursively() }), DisplayLanguage.EN)
        shot("history_empty_en")

        // ---- WP4: Ava's home screen with the ring -------------------------------------------------------------
        scene = Home("home", Phase.Idle, null, started = true, timers = false)
        shot("home_idle")
        scene = Home("home", Phase.Listening, null, started = true, timers = true)
        shot("home_listening_timers")
        scene = Home("home", Phase.NotConnected, TalkBlock.NotConnected, started = false, timers = false)
        shot("home_stopped")
    }

    private fun historyStore(): VoiceHistoryStore {
        val d = File(data, "history_data").apply { deleteRecursively(); mkdirs() }
        val store = VoiceHistoryStore(d)
        val base = java.time.LocalDateTime.of(2026, 12, 10, 7, 40, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val entries = listOf(
            VoiceHistoryEntry(base, "ioBroker", "Schalte das Licht in der Küche an", "Das Licht in der Küche ist an.", 2_100, 1_300, 1_900, 5_300),
            VoiceHistoryEntry(base + 60_000, VoiceTrigger.BUTTON, "Wie wird das Wetter morgen?", "Morgen wird es bewölkt mit Schauern am Nachmittag, bei Höchstwerten um 7 Grad.", 2_600, 2_400, 6_200, 11_200),
            VoiceHistoryEntry(base + 90_000, "ioBroker", "Schalte die Testlampe aus", "testLamp ausschalten? Sag ja oder nein.", 1_800, 1_100, 2_700, 5_600),
            VoiceHistoryEntry(base + 100_000, VoiceTrigger.FOLLOW_UP, "", "", 1_400, null, null, 1_400, cancelled = true, confirmed = true),
            VoiceHistoryEntry(base + 120_000, VoiceTrigger.ASSIST, "", "", 900, null, null, 900, cancelled = true),
        )
        runBlocking { for (e in entries) store.add(e, if (e.cancelled && e.confirmed == null) null else ByteArray(3200)) }
        return store
    }

    @Composable
    private fun HistoryScene(store: VoiceHistoryStore, language: DisplayLanguage) {
        val entries by store.entries.collectAsState()
        BoxWithConstraints(Modifier.fillMaxSize().background(SatelliteColors.Background)) {
            CompositionLocalProvider(
                LocalScreenMetrics provides ScreenMetrics.of(maxWidth, maxHeight, LocalDensity.current),
                LocalSatelliteStrings provides SatelliteStrings.of(language),
                LocalDisplayLanguage provides language,
            ) {
                HistoryPage(entries, keepAudio = true, audioFile = { store.audioFile(it) }, onKeepAudio = {}, onClear = {}, onClose = {})
            }
        }
    }

    @Composable
    private fun HomeScene(h: Home) {
        // the default resources of this test are English: the English table, as MainActivity provides it on a device
        val t = SatelliteStrings.EN.voice
        val timers = if (!h.timers) emptyList() else listOf(
            VoiceTimer.Running("a", "Tee", 5.minutes, kotlin.time.Clock.System.now() + 3.minutes + 12.seconds),
            VoiceTimer.Paused("b", "Pizza", 12.minutes, 7.minutes),
        )
        AvaTheme(darkTheme = false, dynamicColor = false) {
            HomeLayout(
                timerState = TimerState(timers, kotlin.time.Clock.System.now()),
                onSettings = {},
                talk = {
                    val label = if (!h.started) t.notRunning else ringLabel(h.phase, h.block, t)
                    HomeTalkView(h.phase, h.block, label) {}
                },
                serviceControl = { ServiceToggleView(if (h.started) Connected else Stopped, available = true, onStart = {}, onStop = {}) },
            )
        }
    }

    @Composable
    private fun TilePage(fill: (DisplayCore) -> Unit) {
        val tiles = SampleTiles.tiles(scope, fill)
        BoxWithConstraints(Modifier.fillMaxSize().background(SatelliteColors.Background)) {
            CompositionLocalProvider(LocalScreenMetrics provides ScreenMetrics.of(maxWidth, maxHeight, LocalDensity.current)) {
                TileGrid(tiles, TileActions.None, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize()) { StatusIcon(VoiceUiState.Phase.Idle, showIdle = false) }
            }
        }
    }

    private fun state(
        language: DisplayLanguage = DisplayLanguage.DE,
        lockOn: Boolean = false,
        locked: Boolean = false,
        phase: VoiceUiState.Phase = VoiceUiState.Phase.Idle,
        sessions: Boolean = false,
        overlay: Boolean = false,
        fill: ((DisplayCore) -> Unit)? = null,
        voice: VoiceUiState = VoiceUiState(phase = phase),
        timers: Boolean = false,
        audioMs: Long = 0,
    ): SatelliteState {
        val core = SampleTiles.core(scope)
        fun call(name: String, vararg args: Pair<String, Any?>) =
            core.actions.first { it.name == name }.handler(ActionCall(mapOf(*args)))
        if (lockOn || locked) {
            call("lock_config", "enabled" to true, "pin_hash" to sha("satellite-display:1234"), "length" to 4, "mode" to 2, "minutes" to 5)
            if (!locked) call("lock_set", "locked" to false)
        }
        if (overlay) {
            call(
                "overlay_text", "id" to "wash", "title" to "Waschmaschine fertig",
                "text" to "Die Wäsche kann aufgehängt werden.", "severity" to 1, "seconds" to 0,
            )
        }
        fill?.invoke(core)
        val clients = if (!sessions) emptyList() else listOf(
            session(1, "ioBroker.assistant", voice = true),
            session(2, "ioBroker.satellite-display", voice = false),
        )
        return SatelliteState(
            display = core,
            clock = MonotonicClock,
            voice = MutableStateFlow(voice),
            timers = MutableStateFlow(
                if (!timers) emptyList() else listOf(
                    VoiceTimer.Running("a", "", 5.minutes, kotlin.time.Clock.System.now() + 4.minutes + 59.seconds),
                    VoiceTimer.Running("b", "", 15.minutes, kotlin.time.Clock.System.now() + 12.minutes + 0.5.seconds),
                ),
            ),
            sessions = MutableStateFlow(clients),
            settings = FakeDisplaySettingsStore(DisplaySettings(language = language.code)),
            info = SatelliteInfo("Küche", "kueche-abcdef", 6053, "0.3.0", MonotonicClock.nowMs() - 93_780_000L),
            restart = {},
            voiceControls = VoiceControls.None,
            history = VoiceHistoryStore(File(data, "history_screen")),
            listeningAudio = MutableStateFlow(ListeningAudio(audioMs)),
        )
    }

    private fun session(id: Int, info: String, voice: Boolean) = SessionInfo(
        ClientId(id), "192.168.1.10:5${id}000", info, "1.10", statesSubscribed = true, eventsSubscribed = !voice,
        voiceSubscribed = voice, isVoiceSession = voice, logLevel = LogLevel.LOG_LEVEL_NONE,
    )

    private fun sha(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}
