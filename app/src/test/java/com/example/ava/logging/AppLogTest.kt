package com.example.ava.logging

import android.util.Log
import org.junit.After
import org.junit.Test
import timber.log.Timber
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** WP6: a release build logs warnings and errors only, and debug lines that are expensive to build are skipped. */
class AppLogTest {
    private data class Line(val priority: Int, val tag: String, val message: String)

    @After
    fun uproot() = Timber.uprootAll()

    @Test
    fun the_release_tree_passes_warnings_and_errors_with_the_caller_as_tag() {
        val lines = mutableListOf<Line>()
        Timber.plant(ReleaseTree { p, t, m -> lines += Line(p, t, m) })
        Timber.v("verbose")
        Timber.d("debug %s", "formatted")
        Timber.i("info")
        Timber.w("warning %d", 1)
        Timber.e(IllegalStateException("boom"), "error")
        Timber.tag("Explicit").w("tagged")
        assertEquals(listOf(Log.WARN, Log.ERROR, Log.WARN), lines.map { it.priority })
        assertEquals("warning 1", lines[0].message)
        assertEquals("AppLogTest", lines[0].tag)
        assertTrue(lines[1].message.startsWith("error\njava.lang.IllegalStateException: boom"), lines[1].message)
        assertEquals("Explicit", lines[2].tag)
    }

    @Test
    fun the_release_tree_drops_debug_lines_before_formatting_them() {
        var formatted = 0
        val arg = object {
            override fun toString(): String {
                formatted++
                return "x"
            }
        }
        Timber.plant(ReleaseTree { _, _, _ -> })
        Timber.d("value %s", arg)
        Timber.i("value %s", arg)
        assertEquals(0, formatted)
    }

    @Test
    fun debug_lines_are_wanted_in_a_debuggable_build_or_while_a_client_reads_the_log() {
        AppLog.install(debuggable = false)
        assertFalse(AppLog.debugEnabled, "release, nobody subscribed")
        // TimberLogger plants a tree of its own while an API client subscribes the log
        val subscriber = object : Timber.Tree() {
            override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {}
        }
        Timber.plant(subscriber)
        assertTrue(AppLog.debugEnabled, "a client reads the log")
        Timber.uproot(subscriber)
        assertFalse(AppLog.debugEnabled)
        Timber.uprootAll()
        AppLog.install(debuggable = true)
        assertTrue(AppLog.debugEnabled, "debuggable build")
        Timber.uprootAll()
        AppLog.install(debuggable = false)
    }
}
