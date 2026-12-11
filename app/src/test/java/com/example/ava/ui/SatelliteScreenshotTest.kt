package com.example.ava.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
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
import com.example.ava.satellite.VoiceUiState
import com.example.ava.server.ClientId
import com.example.ava.support.FakeDisplaySettingsStore
import com.example.ava.ui.satellite.LocalScreenMetrics
import com.example.ava.ui.satellite.SatelliteColors
import com.example.ava.ui.satellite.SatelliteScreen
import com.example.ava.ui.satellite.ScreenMetrics
import com.example.ava.ui.satellite.StatusIcon
import com.example.ava.ui.tiles.SampleTiles
import com.example.ava.ui.tiles.TileActions
import com.example.ava.ui.tiles.TileGrid
import com.example.esphomeproto.api.LogLevel
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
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

    private data class Screen(override val name: String, val state: SatelliteState) : Scene
    private data class Page(override val name: String, val fill: (DisplayCore) -> Unit) : Scene

    private fun renderAll(prefix: String) {
        var scene by mutableStateOf<Scene>(Screen("clock", state()))
        compose.setContent {
            key(scene) {
                when (val s = scene) {
                    is Screen -> SatelliteScreen(s.state, onOpenApp = {}, now = { time })
                    is Page -> TilePage(s.fill)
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
        // the clock in Russian, locked, assistant not connected
        scene = Screen("clock_locked_ru", state(language = DisplayLanguage.RU, locked = true, phase = VoiceUiState.Phase.NotConnected))
        shot("clock_locked_ru")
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
            voice = MutableStateFlow(VoiceUiState(phase = phase)),
            timers = MutableStateFlow(emptyList<VoiceTimer>()),
            sessions = MutableStateFlow(clients),
            settings = FakeDisplaySettingsStore(DisplaySettings(language = language.code)),
            info = SatelliteInfo("Küche", "kueche-abcdef", 6053, "0.3.0", MonotonicClock.nowMs() - 93_780_000L),
            restart = {},
        )
    }

    private fun session(id: Int, info: String, voice: Boolean) = SessionInfo(
        ClientId(id), "192.168.1.10:5${id}000", info, "1.10", statesSubscribed = true, eventsSubscribed = !voice,
        voiceSubscribed = voice, isVoiceSession = voice, logLevel = LogLevel.LOG_LEVEL_NONE,
    )

    private fun sha(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
        .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
}
