package com.example.ava.ui

import android.app.Application
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import com.example.ava.satellite.DisplaySettings
import com.example.ava.satellite.DisplaySettingsStore
import com.example.ava.satellite.MonotonicClock
import com.example.ava.satellite.SatelliteInfo
import com.example.ava.satellite.SatelliteState
import com.example.ava.satellite.VoiceUiState
import com.example.ava.satellite.VoiceUiState.Phase
import com.example.ava.support.FakeDisplaySettingsStore
import com.example.ava.ui.satellite.SatelliteScreen
import com.example.ava.ui.satellite.nextWallTickMs
import com.example.ava.ui.satellite.rememberWallTime
import com.example.ava.ui.tiles.SampleTiles
import com.example.ava.ui.voice.ringAnimates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** WP6: what the device screen wakes for while nothing happens. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class IdleUiTest {
    @get:Rule
    val compose = createComposeRule()

    private class Owner : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this)
        override val lifecycle: Lifecycle get() = registry
    }

    @Test
    fun the_clock_wakes_at_the_minute_and_every_second_only_for_a_running_timer() {
        // 12:34:56.789
        val wall = ((12 * 60 + 34) * 60 + 56) * 1000L + 789
        assertEquals(211L, nextWallTickMs(wall, everySecond = true))
        assertEquals(3_211L, nextWallTickMs(wall, everySecond = false))
        // the uptime minute comes first: 59.5 s up → its minute changes in 0.5 s
        assertEquals(500L, nextWallTickMs(wall, everySecond = false, uptimeMs = 59_500L))
        assertEquals(3_211L, nextWallTickMs(wall, everySecond = false, uptimeMs = 10_000L))
        // on a boundary: a whole minute / second
        assertEquals(60_000L, nextWallTickMs(120_000L, everySecond = false))
        assertEquals(1_000L, nextWallTickMs(120_000L, everySecond = true))
        // never zero or negative (no busy loop)
        for (ms in listOf(0L, 1L, 59_999L, 60_000L, 61_234L)) {
            assertTrue(nextWallTickMs(ms, false, ms) in 1..60_000)
            assertTrue(nextWallTickMs(ms, true) in 1..1_000)
        }
    }

    @Test
    fun the_talk_ring_animates_only_while_listening_or_thinking() {
        assertEquals(setOf(Phase.Listening, Phase.Thinking), Phase.entries.filter { ringAnimates(it) }.toSet())
    }

    /** Counts the settings flows the screen asks for: each one is a new subscription of the store. */
    private class CountingStore(private val inner: FakeDisplaySettingsStore) : DisplaySettingsStore by inner {
        var flows = 0

        override fun getFlow(): Flow<DisplaySettings> = getFlow { this }

        override fun <R> getFlow(transform: DisplaySettings.() -> R): Flow<R> {
            flows++
            return inner.getFlow(transform)
        }
    }

    @Test
    fun tile_values_and_touches_do_not_subscribe_the_settings_again() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val core = SampleTiles.core(scope)
            SampleTiles.call(core, "tile_set", "page" to 1, "slot" to 0, "col" to 0, "row" to 0, "size" to "s",
                "type" to "value", "label" to "T", "unit" to "", "icon" to "", "decimals" to 0, "min" to 0f, "max" to 0f)
            val store = CountingStore(FakeDisplaySettingsStore())
            val state = SatelliteState(
                display = core, clock = MonotonicClock, voice = MutableStateFlow(VoiceUiState()),
                timers = MutableStateFlow(emptyList()), sessions = MutableStateFlow(emptyList()), settings = store,
                info = SatelliteInfo("Test", "test-abcdef", 6053, "0", MonotonicClock.nowMs()), restart = {},
            )
            compose.setContent { SatelliteScreen(state, onOpenApp = {}, now = { LocalDateTime.of(2026, 12, 11, 7, 42) }) }
            compose.waitForIdle()
            val flows = store.flows
            for (v in 1..20) {
                SampleTiles.call(core, "tile_value", "page" to 1, "slot" to 0, "value" to v.toFloat())
                compose.waitForIdle()
            }
            compose.onRoot().performTouchInput { click(center) }
            compose.waitForIdle()
            assertEquals(20f, core.board.value.tile(1, 0)?.value)
            assertEquals(flows, store.flows, "settings flows asked for again")
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun the_wall_time_is_not_read_while_the_activity_is_stopped_or_the_screen_dark() {
        val owner = Owner().apply { registry.currentState = Lifecycle.State.CREATED }
        var reads = 0
        val now = { reads++; LocalDateTime.of(2026, 12, 11, 7, 42) }
        var active by mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                rememberWallTime(now, everySecond = true, active = active)
            }
        }
        compose.waitForIdle()
        // the first value only, however long it is stopped
        assertEquals(1, reads)
        compose.mainClock.advanceTimeBy(30_000)
        compose.waitForIdle()
        assertEquals(1, reads)

        // started (screen on, app in front): read at once, then it ticks
        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.STARTED }
        compose.mainClock.advanceTimeBy(5_000)
        compose.waitForIdle()
        val started = reads
        // once at the start and about once a second (the test clock drives the delays)
        assertTrue(started >= 5, "reads: $started")

        // stopped again: nothing more
        compose.runOnIdle { owner.registry.currentState = Lifecycle.State.CREATED }
        compose.waitForIdle()
        val stopped = reads
        compose.mainClock.advanceTimeBy(30_000)
        compose.waitForIdle()
        assertEquals(stopped, reads)

        // started but dark: nothing either
        compose.runOnIdle {
            active = false
            owner.registry.currentState = Lifecycle.State.RESUMED
        }
        compose.waitForIdle()
        val dark = reads
        compose.mainClock.advanceTimeBy(30_000)
        compose.waitForIdle()
        assertEquals(dark, reads)
        assertFalse(active)

        // lit again: read at once
        compose.runOnIdle { active = true }
        compose.waitForIdle()
        assertTrue(reads > dark)
    }
}
