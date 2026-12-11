package com.example.ava.wakelocks

import android.app.Application
import android.net.wifi.WifiManager
import android.os.PowerManager
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * WP6: the wake lock and the Wi-Fi lock of the satellite are released by one release(), also after a second
 * acquire() (two quick starts of the service): a lock left held keeps the CPU and the Wi-Fi radio awake for good.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WifiWakeLockTest {
    private fun WifiWakeLock.locks(): Pair<PowerManager.WakeLock, WifiManager.WifiLock> {
        fun field(name: String) = WifiWakeLock::class.java.getDeclaredField(name).apply { isAccessible = true }.get(this)
        return field("wakeLock") as PowerManager.WakeLock to field("wifiLock") as WifiManager.WifiLock
    }

    @Test
    fun one_release_frees_both_locks_after_two_acquires() {
        val lock = WifiWakeLock().apply { create(RuntimeEnvironment.getApplication(), "test") }
        val (wake, wifi) = lock.locks()
        lock.acquire()
        lock.acquire()
        assertTrue(wake.isHeld)
        assertTrue(wifi.isHeld)
        lock.release()
        assertFalse(wake.isHeld, "wake lock still held")
        assertFalse(wifi.isHeld, "Wi-Fi lock still held")
    }

    @Test
    fun release_without_acquire_and_twice_is_harmless() {
        val lock = WifiWakeLock().apply { create(RuntimeEnvironment.getApplication(), "test") }
        val (wake, wifi) = lock.locks()
        lock.release()
        lock.acquire()
        lock.release()
        lock.release()
        assertFalse(wake.isHeld)
        assertFalse(wifi.isHeld)
    }
}
