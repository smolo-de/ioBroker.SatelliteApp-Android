package com.example.ava.display

import com.example.ava.display.port.KeyValueStore
import java.security.MessageDigest

/**
 * The screen lock as the UI sees it.
 *
 * @property enabled the lock is on (a valid PIN hash came with `lock_config`)
 * @property locked locked now: only the clock is reachable, the wake word is ignored
 * @property pinLength digits of the PIN (4–6): the keypad checks when this many are typed
 * @property failed wrong PINs in a row since the last unlock
 * @property waitUntilMs after every 5th wrong PIN the keypad waits until this time ([com.example.ava.display.port.Clock]);
 *   null when it does not wait
 * @property mode when it locks again: 0 = after [minutes] without a touch, 1 = when the display goes back to the
 *   clock by itself (or a minute without a touch), 2 = only by hand
 */
data class LockState(
    val enabled: Boolean = false,
    val locked: Boolean = false,
    val pinLength: Int = 4,
    val failed: Int = 0,
    val waitUntilMs: Long? = null,
    val mode: Int = 0,
    val minutes: Int = 5,
)

/** Result of [DisplayCore.enterPin]. */
sealed interface PinResult {
    /** Unlocked (or was not locked). */
    data object Ok : PinResult

    /** Wrong; [remaining] more wrong ones until the keypad waits. */
    data class Wrong(val remaining: Int) : PinResult

    /** The keypad waits until [untilMs] (also returned by the wrong PIN that started the wait). */
    data class Blocked(val untilMs: Long) : PinResult
}

/**
 * The rules of `components/screenlock/screenlock.cpp` (MIT) without the keypad drawing. Not thread-safe: [DisplayCore]
 * calls it under its lock. Every change that the firmware reports goes to [report] (`esphome.screen_lock`).
 */
internal class ScreenLock(private val store: KeyValueStore, private val report: (locked: Boolean, failed: Int) -> Unit) {
    private var enabled = false
    private var lockedFlag = false
    private var hash = ""
    private var length = 4
    private var mode = 0
    private var minutes = 5
    private var failed = 0
    private var lockoutUntil: Long? = null

    val locked: Boolean get() = enabled && lockedFlag

    init {
        load()
        // after a restart a display with the lock on starts locked
        lockedFlag = enabled
    }

    fun state() = LockState(enabled, locked, length, failed, lockoutUntil, mode, minutes)

    fun configure(enabledArg: Boolean, pinHash: String, lengthArg: Int, modeArg: Int, minutesArg: Int) {
        val valid = pinHash.length == 64 && lengthArg in 4..6
        val on = enabledArg && valid
        val m = if (modeArg in 0..2) modeArg else 0
        val min = if (minutesArg in 1..1440) minutesArg else 5
        val changed = on != enabled || (on && (pinHash != hash || lengthArg != length)) || m != mode || min != minutes
        val wasOn = enabled
        enabled = on
        if (on) {
            hash = pinHash
            length = lengthArg
        }
        mode = m
        minutes = min
        if (changed) save()
        // switched on: lock at once; switched off: no lock
        if (on && !wasOn) lockedFlag = true
        if (!on) lockedFlag = false
        report(locked, failed)
    }

    fun setLocked(value: Boolean) {
        if (!enabled) return
        if (value == lockedFlag) {
            report(locked, failed)
            return
        }
        lockedFlag = value
        if (!value) failed = 0
        report(locked, failed)
    }

    fun enterPin(pin: String, now: Long): PinResult {
        if (!locked) return PinResult.Ok
        lockoutUntil?.let { if (it - now > 0) return PinResult.Blocked(it) }
        if (sha256Hex(HASH_PREFIX + pin) == hash) {
            setLocked(false)
            return PinResult.Ok
        }
        failed++
        var result: PinResult = PinResult.Wrong(MAX_FAILED - failed % MAX_FAILED)
        if (failed % MAX_FAILED == 0) {
            val until = now + LOCKOUT_MS
            lockoutUntil = until
            result = PinResult.Blocked(until)
        }
        report(locked, failed)
        return result
    }

    /**
     * `ScreenLock::tick` of the firmware (every 250 ms there; here at [nextDeadline]): the end of a wait, and
     * relocking. Returns true when something changed.
     * [msSinceTouch]: since the last touch; [clockByItself]: the display just went back to the clock by itself.
     */
    fun tick(now: Long, msSinceTouch: Long, clockByItself: Boolean): Boolean {
        var changed = false
        lockoutUntil?.let {
            if (it - now <= 0) {
                lockoutUntil = null
                changed = true
            }
        }
        if (!enabled || lockedFlag) return changed
        val relock = when (mode) {
            0 -> msSinceTouch > minutes * 60_000L
            1 -> clockByItself || msSinceTouch > CLOCK_FALLBACK_MS
            else -> false
        }
        if (relock) {
            setLocked(true)
            changed = true
        }
        return changed
    }

    /**
     * The first time on the clock at which [tick] would change something: the end of the wait, or the relock of
     * mode 0 (more than [minutes] since [lastTouchMs]) or mode 1 (more than a minute). Null = nothing ever comes
     * by itself (lock off, locked, mode 2, no wait), so nothing needs to run until the next action or touch.
     */
    fun nextDeadline(lastTouchMs: Long): Long? {
        var due = lockoutUntil
        if (enabled && !lockedFlag) {
            val relock = when (mode) {
                0 -> lastTouchMs + minutes * 60_000L + 1
                1 -> lastTouchMs + CLOCK_FALLBACK_MS + 1
                else -> null
            }
            if (relock != null && (due == null || relock < due)) due = relock
        }
        return due
    }

    private fun load() {
        // version|enabled|length|mode|minutes|hash
        val parts = store.get(STORE_KEY)?.split('|') ?: return
        if (parts.size != 6 || parts[0] != STORE_VERSION) return
        val h = parts[5]
        enabled = parts[1] == "1" && h.length == 64
        hash = h
        length = parts[2].toIntOrNull() ?: 4
        mode = parts[3].toIntOrNull()?.takeIf { it in 0..2 } ?: 0
        minutes = parts[4].toIntOrNull()?.takeIf { it > 0 } ?: 5
    }

    private fun save() {
        store.put(STORE_KEY, listOf(STORE_VERSION, if (enabled) "1" else "0", length, mode, minutes, hash).joinToString("|"))
    }

    companion object {
        const val STORE_KEY = "display.screenlock"
        private const val STORE_VERSION = "1"
        const val MAX_FAILED = 5
        const val LOCKOUT_MS = 60_000L
        const val CLOCK_FALLBACK_MS = 60_000L
        const val HASH_PREFIX = "satellite-display:"

        /** SHA-256 of [text] (UTF-8) as 64 lower-case hex digits, as the firmware and the adapter compute it. */
        fun sha256Hex(text: String): String =
            MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }
}
