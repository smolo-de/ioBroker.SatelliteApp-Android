package com.example.ava.services

import android.app.Application
import android.app.ForegroundServiceStartNotAllowedException
import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** WP5: a start of the satellite that Android refuses is logged and leaves it stopped; autostart may try again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SafeStartTest {
    private val intent get() = Intent(RuntimeEnvironment.getApplication(), VoiceSatelliteService::class.java)

    private class Refusing(private val error: RuntimeException) : ContextWrapper(RuntimeEnvironment.getApplication()) {
        var calls = 0
        override fun startForegroundService(service: Intent): ComponentName? {
            calls++
            throw error
        }
    }

    @Test
    fun a_refused_foreground_service_start_returns_false_instead_of_crashing() {
        for (error in listOf(
            ForegroundServiceStartNotAllowedException("from the background"), // Android 12+
            IllegalStateException("Not allowed to start service Intent"), // Android 8..11 from the background
            SecurityException("FOREGROUND_SERVICE_MICROPHONE"), // Android 14+, microphone type
        )) {
            val context = Refusing(error)
            assertFalse(startForegroundServiceSafely(context, intent), error.toString())
            assertEquals(1, context.calls)
        }
    }

    @Test
    fun an_allowed_start_returns_true() {
        assertTrue(startForegroundServiceSafely(RuntimeEnvironment.getApplication(), intent))
    }

    @Test
    fun a_refused_start_foreground_returns_false() {
        assertTrue(tryStartForeground { })
        assertFalse(tryStartForeground { throw ForegroundServiceStartNotAllowedException("background") })
        assertFalse(tryStartForeground { throw SecurityException("microphone") })
    }

    // ---- the autostart gate of ServiceViewModel ------------------------------------------------------------

    @Test
    fun autostart_off_is_checked_once_and_starts_nothing() = runBlocking {
        val gate = AutoStartGate()
        var starts = 0
        assertEquals(false, gate.run(enabled = { false }) { starts++; true })
        assertTrue(gate.finished)
        assertNull(gate.run(enabled = { true }) { starts++; true }, "finished: a recreate does not start it")
        assertEquals(0, starts)
    }

    @Test
    fun a_successful_autostart_happens_once_also_after_a_recreate() = runBlocking {
        val gate = AutoStartGate()
        var starts = 0
        assertEquals(true, gate.run(enabled = { true }) { starts++; true })
        assertNull(gate.run(enabled = { true }) { starts++; true })
        assertEquals(1, starts)
    }

    @Test
    fun a_failed_autostart_does_not_block_a_later_attempt() = runBlocking {
        val gate = AutoStartGate()
        var starts = 0
        assertEquals(false, gate.run(enabled = { true }) { starts++; false })
        assertFalse(gate.finished)
        assertEquals(true, gate.run(enabled = { true }) { starts++; true })
        assertNull(gate.run(enabled = { true }) { starts++; true })
        assertEquals(2, starts)
    }

    @Test
    fun only_one_attempt_runs_at_a_time() = runBlocking {
        val gate = AutoStartGate()
        val release = CompletableDeferred<Boolean>()
        var starts = 0
        val first = async { gate.run(enabled = { true }) { starts++; release.await() } }
        yield()
        assertNull(gate.run(enabled = { true }) { starts++; true }, "an attempt runs")
        release.complete(true)
        assertEquals(true, first.await())
        assertEquals(1, starts)
    }

    // ---- WP6: the single-flight start of VoiceSatelliteService --------------------------------------------

    @Test
    fun a_second_start_while_one_runs_gets_no_ticket() {
        val flight = StartFlight()
        val t = flight.begin()!!
        assertTrue(flight.starting)
        assertNull(flight.begin(), "double tap / autostart racing a tap")
        assertTrue(flight.isCurrent(t))
        flight.finish(t)
        assertFalse(flight.starting)
        assertTrue(flight.begin() != null, "after the start, a later one may begin")
    }

    @Test
    fun a_failed_or_refused_start_leaves_the_next_start_free() {
        val flight = StartFlight()
        val t = flight.begin()!!
        flight.finish(t) // refused foreground or exception: the service's finally
        val next = flight.begin()
        assertTrue(next != null && next != t)
    }

    @Test
    fun a_stop_cancels_the_running_start_and_a_stale_finish_does_not_touch_a_newer_one() {
        val flight = StartFlight()
        assertFalse(flight.cancel(), "a stop with no start running")
        val old = flight.begin()!!
        assertTrue(flight.cancel())
        assertFalse(flight.isCurrent(old), "the old start must close what it built")
        val new = flight.begin()!! // the start of a restart
        flight.finish(old) // the old start ends later
        assertTrue(flight.isCurrent(new))
        assertNull(flight.begin())
    }

    /** The service's pattern (begin, suspend while building, check, finish) with fake satellites. */
    private class FakeService {
        val flight = StartFlight()
        var running: String? = null
        val built = mutableListOf<String>()
        val closed = mutableListOf<String>()
        var stops = 0

        suspend fun start(name: String, build: suspend () -> Unit) {
            if (running != null) return
            val ticket = flight.begin() ?: return
            try {
                build()
                built += name
                if (!flight.isCurrent(ticket)) {
                    closed += name
                    return
                }
                running = name
            } catch (e: IllegalStateException) {
                // logged; stays stopped
            } finally {
                flight.finish(ticket)
            }
        }

        fun stop() {
            flight.cancel()
            running?.let { closed += it }
            running = null
            stops++
        }
    }

    @Test
    fun double_start_builds_one_satellite() = runBlocking {
        val s = FakeService()
        val gate = CompletableDeferred<Unit>()
        val first = async { s.start("a") { gate.await() } }
        yield()
        s.start("b") { }
        gate.complete(Unit)
        first.await()
        assertEquals(listOf("a"), s.built)
        assertEquals("a", s.running)
    }

    @Test
    fun restart_during_a_start_ends_with_one_running_satellite() = runBlocking {
        val s = FakeService()
        val gate = CompletableDeferred<Unit>()
        val first = async { s.start("a") { gate.await() } }
        yield()
        s.stop() // restart = stop + start
        s.start("b") { }
        gate.complete(Unit)
        first.await()
        assertEquals("b", s.running)
        assertEquals(listOf("a"), s.closed, "the cancelled start's satellite is closed, never run")
    }

    @Test
    fun stop_during_a_start_leaves_nothing_running_and_the_next_start_works() = runBlocking {
        val s = FakeService()
        val gate = CompletableDeferred<Unit>()
        val first = async { s.start("a") { gate.await() } }
        yield()
        s.stop()
        gate.complete(Unit)
        first.await()
        assertNull(s.running)
        s.start("b") { error("build failed") }
        assertNull(s.running)
        s.start("c") { }
        assertEquals("c", s.running)
    }
}
