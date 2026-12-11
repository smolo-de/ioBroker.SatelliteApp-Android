package com.example.ava.display

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LockTest {
    private val hash1234 = "99c0a75a0cb2831b528227a07847fbbb481a401f567abcfef8b48ae3befe06c1"

    private fun Harness.configure(enabled: Boolean = true, hash: String = hash1234, length: Int = 4, mode: Int = 2, minutes: Int = 5) =
        call("lock_config", "enabled" to enabled, "pin_hash" to hash, "length" to length, "mode" to mode, "minutes" to minutes)

    @Test
    fun `the PIN hash is the one of the adapter`() {
        // test/unit/layout.test.js of satellite-display
        assertEquals(hash1234, ScreenLock.sha256Hex("satellite-display:1234"))
    }

    @Test
    fun `switching the lock on locks at once and reports it, sending it again does not lock again`() = runTest {
        val h = Harness(this)
        assertFalse(h.core.lock.value.enabled)
        h.configure(length = 4, mode = 1, minutes = 7)
        val s = h.core.lock.value
        assertTrue(s.enabled)
        assertTrue(s.locked)
        assertEquals(listOf(4, 1, 7), listOf(s.pinLength, s.mode, s.minutes))
        assertEquals(listOf(h.lockEvent(true, 0)), h.take())
        assertEquals(PinResult.Ok, h.core.enterPin("1234"))
        assertEquals(listOf(h.lockEvent(false, 0)), h.take())
        // after a reconnect the adapter sends the same config: reported, not locked again
        h.configure(length = 4, mode = 1, minutes = 7)
        assertFalse(h.core.lock.value.locked)
        assertEquals(listOf(h.lockEvent(false, 0)), h.take())
    }

    @Test
    fun `an invalid PIN hash or length keeps the lock off, invalid mode and minutes fall back`() = runTest {
        val h = Harness(this)
        h.configure(hash = "abc")
        assertFalse(h.core.lock.value.enabled)
        assertEquals(listOf(h.lockEvent(false, 0)), h.take())
        h.configure(length = 7)
        assertFalse(h.core.lock.value.enabled)
        h.configure(mode = 5, minutes = 0)
        assertEquals(0, h.core.lock.value.mode)
        assertEquals(5, h.core.lock.value.minutes)
        h.configure(minutes = 1441)
        assertEquals(5, h.core.lock.value.minutes)
    }

    @Test
    fun `switching the lock off unlocks`() = runTest {
        val h = Harness(this)
        h.configure()
        h.take()
        h.configure(enabled = false)
        assertFalse(h.core.lock.value.locked)
        assertFalse(h.core.lock.value.enabled)
        assertEquals(listOf(h.lockEvent(false, 0)), h.take())
        // lock_set and lockNow do nothing while the lock is off
        h.call("lock_set", "locked" to true)
        h.core.lockNow()
        assertFalse(h.core.lock.value.locked)
        assertTrue(h.events.isEmpty())
    }

    @Test
    fun `lock_set locks and unlocks, the same state is reported again`() = runTest {
        val h = Harness(this)
        h.configure()
        h.take()
        h.call("lock_set", "locked" to false)
        assertFalse(h.core.lock.value.locked)
        h.call("lock_set", "locked" to false)
        h.core.lockNow()
        assertTrue(h.core.lock.value.locked)
        assertEquals(listOf(h.lockEvent(false, 0), h.lockEvent(false, 0), h.lockEvent(true, 0)), h.take())
    }

    @Test
    fun `wrong PINs are counted, the fifth waits 60 s, an unlock resets the count`() = runTest {
        val h = Harness(this)
        h.configure()
        h.take()
        for (i in 1..4) {
            assertEquals(PinResult.Wrong(5 - i), h.core.enterPin("0000"))
            assertEquals(listOf(h.lockEvent(true, i)), h.take())
        }
        val start = h.now
        assertEquals(PinResult.Blocked(start + 60_000), h.core.enterPin("9999"))
        assertEquals(listOf(h.lockEvent(true, 5)), h.take())
        assertEquals(start + 60_000, h.core.lock.value.waitUntilMs)
        assertEquals(5, h.core.lock.value.failed)
        // while waiting even the right PIN is not checked
        advanceTimeBy(30_000)
        assertEquals(PinResult.Blocked(start + 60_000), h.core.enterPin("1234"))
        assertTrue(h.core.lock.value.locked)
        assertTrue(h.events.isEmpty())
        advanceTimeBy(30_300)
        assertNull(h.core.lock.value.waitUntilMs)
        // the count goes on: the 10th wrong one waits again
        assertEquals(PinResult.Wrong(4), h.core.enterPin("1111"))
        h.take()
        assertEquals(PinResult.Ok, h.core.enterPin("1234"))
        assertEquals(listOf(h.lockEvent(false, 0)), h.take())
        assertEquals(0, h.core.lock.value.failed)
        // not locked: nothing to check
        assertEquals(PinResult.Ok, h.core.enterPin("0000"))
        assertTrue(h.events.isEmpty())
    }

    @Test
    fun `mode 0 locks after the minutes without a touch`() = runTest {
        val h = Harness(this)
        h.configure(mode = 0, minutes = 2)
        h.core.enterPin("1234")
        h.take()
        advanceTimeBy(100_000)
        h.core.userActivity()
        advanceTimeBy(119_000)
        assertFalse(h.core.lock.value.locked)
        advanceTimeBy(1_500)
        assertTrue(h.core.lock.value.locked)
        assertEquals(listOf(h.lockEvent(true, 0)), h.take())
    }

    @Test
    fun `mode 1 locks when the display goes back to the clock, or after a minute without a touch`() = runTest {
        val h = Harness(this)
        h.configure(mode = 1)
        h.core.enterPin("1234")
        h.take()
        h.core.clockShown()
        assertTrue(h.core.lock.value.locked)
        assertEquals(listOf(h.lockEvent(true, 0)), h.take())
        h.core.enterPin("1234")
        advanceTimeBy(59_000)
        assertFalse(h.core.lock.value.locked)
        advanceTimeBy(1_500)
        assertTrue(h.core.lock.value.locked)
    }

    @Test
    fun `mode 2 locks only by hand`() = runTest {
        val h = Harness(this)
        h.configure(mode = 2)
        h.core.enterPin("1234")
        h.core.clockShown()
        advanceTimeBy(24 * 3600_000L)
        assertFalse(h.core.lock.value.locked)
        h.core.lockNow()
        assertTrue(h.core.lock.value.locked)
    }

    @Test
    fun `the lock survives a restart through the store and is saved only when it changed`() = runTest {
        val store = MemoryStore()
        val first = Harness(this, store)
        first.configure(length = 6, mode = 1, minutes = 9)
        first.core.enterPin("1234")
        assertFalse(first.core.lock.value.locked)
        val writes = store.writes
        first.configure(length = 6, mode = 1, minutes = 9)
        assertEquals(writes, store.writes)

        val second = Harness(this, store)
        val s = second.core.lock.value
        assertTrue(s.enabled)
        assertTrue(s.locked)
        assertEquals(listOf(6, 1, 9), listOf(s.pinLength, s.mode, s.minutes))
        // a restart sends nothing by itself
        assertTrue(second.events.isEmpty())
        assertEquals(PinResult.Wrong(4), second.core.enterPin("123456"))

        second.configure(enabled = false)
        val third = Harness(this, store)
        assertFalse(third.core.lock.value.enabled)
        assertFalse(third.core.lock.value.locked)
    }

    @Test
    fun `a broken store entry is ignored`() = runTest {
        val store = MemoryStore()
        store.map[ScreenLock.STORE_KEY] = "garbage"
        assertFalse(Harness(this, store).core.lock.value.enabled)
        store.map[ScreenLock.STORE_KEY] = "1|1|4|0|5|short"
        assertFalse(Harness(this, store).core.lock.value.enabled)
    }
}
