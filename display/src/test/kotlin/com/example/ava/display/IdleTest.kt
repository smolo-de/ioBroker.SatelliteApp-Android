package com.example.ava.display

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * WP6: the display core does no periodic work. The firmware polls the lock every 250 ms; the core only wakes at
 * the next deadline (relock of mode 0 / 1, end of the PIN wait) and not at all while there is none. The core reads
 * its clock whenever it runs, so "no clock reads" means "nothing ran".
 */
@OptIn(ExperimentalCoroutinesApi::class)
class IdleTest {
    private val hash1234 = "99c0a75a0cb2831b528227a07847fbbb481a401f567abcfef8b48ae3befe06c1"

    private fun Harness.configure(mode: Int, minutes: Int = 5) =
        call("lock_config", "enabled" to true, "pin_hash" to hash1234, "length" to 4, "mode" to mode, "minutes" to minutes)

    @Test
    fun `without a lock nothing runs, however long it is idle, also with tiles shown`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 0, 0, "s", "value")
        h.call("tile_value", "page" to 1, "slot" to 0, "value" to 21.5f)
        runCurrent()
        val reads = h.clockReads
        advanceTimeBy(24 * 3600_000L)
        assertEquals(reads, h.clockReads)
    }

    @Test
    fun `a locked screen and the lock of mode 2 plan nothing`() = runTest {
        val h = Harness(this)
        h.configure(mode = 0)
        runCurrent()
        assertTrue(h.core.lock.value.locked)
        var reads = h.clockReads
        advanceTimeBy(3600_000L)
        assertEquals(reads, h.clockReads, "locked: nothing to wait for")

        h.configure(mode = 2)
        h.core.enterPin("1234")
        runCurrent()
        reads = h.clockReads
        advanceTimeBy(3600_000L)
        assertEquals(reads, h.clockReads, "mode 2 locks only by hand")
        assertFalse(h.core.lock.value.locked)
    }

    @Test
    fun `mode 0 wakes once, exactly when the minutes without a touch are over`() = runTest {
        val h = Harness(this)
        h.configure(mode = 0, minutes = 2)
        h.core.enterPin("1234")
        h.take()
        runCurrent()
        val reads = h.clockReads
        advanceTimeBy(120_000L)
        assertFalse(h.core.lock.value.locked)
        assertEquals(reads, h.clockReads, "nothing ran before the deadline")
        // more than the minutes since the touch: locked (the firmware's ScreenLock::tick uses ">")
        advanceTimeBy(2)
        assertTrue(h.core.lock.value.locked)
        assertEquals(listOf(h.lockEvent(true, 0)), h.take())
        // one wake-up: the delay is computed with one read, the tick reads once more
        assertTrue(h.clockReads - reads <= 2, "reads: ${h.clockReads - reads}")
        // locked now: nothing planned any more
        val after = h.clockReads
        advanceTimeBy(3600_000L)
        assertEquals(after, h.clockReads)
    }

    @Test
    fun `a touch moves the deadline instead of adding one`() = runTest {
        val h = Harness(this)
        h.configure(mode = 0, minutes = 1)
        h.core.enterPin("1234")
        repeat(10) {
            advanceTimeBy(50_000)
            h.core.userActivity()
        }
        assertFalse(h.core.lock.value.locked)
        h.take()
        advanceTimeBy(60_000)
        assertFalse(h.core.lock.value.locked)
        advanceTimeBy(2)
        assertTrue(h.core.lock.value.locked)
        assertEquals(listOf(h.lockEvent(true, 0)), h.take(), "one relock, not one per touch")
    }

    @Test
    fun `mode 1 falls back to a minute without a touch`() = runTest {
        val h = Harness(this)
        h.configure(mode = 1)
        h.core.enterPin("1234")
        advanceTimeBy(60_000)
        assertFalse(h.core.lock.value.locked)
        advanceTimeBy(2)
        assertTrue(h.core.lock.value.locked)
    }

    @Test
    fun `the PIN wait ends at its time without polling`() = runTest {
        val h = Harness(this)
        h.configure(mode = 2)
        repeat(5) { h.core.enterPin("0000") }
        val until = h.core.lock.value.waitUntilMs!!
        runCurrent()
        val reads = h.clockReads
        advanceTimeBy(until - h.now - 1)
        assertEquals(until, h.core.lock.value.waitUntilMs)
        assertEquals(reads, h.clockReads)
        advanceTimeBy(2)
        assertNull(h.core.lock.value.waitUntilMs)
        // locked, mode 2, no wait: idle again
        val after = h.clockReads
        advanceTimeBy(3600_000L)
        assertEquals(after, h.clockReads)
    }

    @Test
    fun `a relock planned from the past happens at once`() = runTest {
        val h = Harness(this)
        h.configure(mode = 2)
        h.core.enterPin("1234")
        advanceTimeBy(10 * 60_000L)
        h.take()
        // switched to mode 0 (5 minutes) long after the last touch: the deadline is past, so it locks at once
        h.configure(mode = 0)
        assertFalse(h.core.lock.value.locked)
        advanceTimeBy(2)
        assertTrue(h.core.lock.value.locked)
    }
}
