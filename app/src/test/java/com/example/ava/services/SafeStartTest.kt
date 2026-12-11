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
}
