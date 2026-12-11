package com.example.ava.services

import android.content.Context
import android.content.Intent
import timber.log.Timber

/*
 * WP5: starting the satellite must not crash the app. From the background Android refuses a foreground service
 * (ForegroundServiceStartNotAllowedException on 12+, an IllegalStateException) and the microphone type
 * (SecurityException on 14+); a refused start is logged and leaves the satellite stopped, so the user can tap Start.
 */

/** `context.startForegroundService(intent)`; false (logged) when Android refuses it. */
fun startForegroundServiceSafely(context: Context, intent: Intent): Boolean = try {
    context.startForegroundService(intent)
    true
} catch (e: RuntimeException) {
    Timber.w(e, "Android refused to start the satellite service")
    false
}

/** Runs [startForeground] (the service's `startForeground` call); false (logged) when Android refuses it. */
inline fun tryStartForeground(startForeground: () -> Unit): Boolean = try {
    startForeground()
    true
} catch (e: RuntimeException) {
    Timber.w(e, "Android refused the foreground service (microphone)")
    false
}

/**
 * The start of the satellite in the service is single-flight: it suspends (settings, building), so a second start
 * intent (double tap on Start, autostart racing a tap) would otherwise build a second satellite. [begin] gives a
 * ticket, or null while a start runs; a stop [cancel]s the running start, which then sees with [isCurrent] that it
 * must close what it built; [finish] ends the attempt (success or failure), so the next start works. Call from one
 * thread (the main thread).
 */
class StartFlight {
    private var next = 0L
    private var running = 0L // the ticket of the running start, 0 = none

    /** True while a start runs that no stop has cancelled. */
    val starting: Boolean get() = running != 0L

    /** A ticket for a new start, or null while one runs. */
    fun begin(): Long? = if (running != 0L) null else (++next).also { running = it }

    /** Whether the start with [ticket] may still go on (not cancelled by a stop, not finished). */
    fun isCurrent(ticket: Long): Boolean = running == ticket

    /** Ends the start with [ticket]; a stale ticket (cancelled, a newer start runs) changes nothing. */
    fun finish(ticket: Long) {
        if (running == ticket) running = 0L
    }

    /** A stop: cancels the running start. @return whether a start was running */
    fun cancel(): Boolean = (running != 0L).also { running = 0L }
}

/**
 * The autostart of the satellite when the app opens: at most one successful start per view model (a recreate, e.g.
 * after a language change, must not start it again, nor a Stop of the user be undone), but a refused start does not
 * block a later attempt. One attempt at a time. Call from one thread (the main thread).
 */
class AutoStartGate {
    private var done = false
    private var running = false

    /** True once an attempt has succeeded or found autostart off. */
    val finished: Boolean get() = done

    /**
     * Starts with [start] when [enabled]; [start] returns whether the satellite runs afterwards.
     * @return what happened: null = nothing to do (finished or an attempt runs), else the outcome of this attempt
     */
    suspend fun run(enabled: suspend () -> Boolean, start: suspend () -> Boolean): Boolean? {
        if (done || running) return null
        running = true
        try {
            if (!enabled()) {
                done = true
                return false
            }
            val started = start()
            done = started
            if (!started) Timber.w("Autostart failed; a later opening of the app tries again")
            return started
        } finally {
            running = false
        }
    }
}
