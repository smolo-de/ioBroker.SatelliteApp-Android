package com.example.ava.logging

import android.util.Log
import timber.log.Timber

/**
 * WP6: logging that costs nothing where nobody reads it.
 *
 * A debuggable build plants Timber's `DebugTree` as before (every line in logcat, the tag from the stack). A release
 * build plants [ReleaseTree]: only warnings and errors reach logcat, and the debug and info lines are dropped before
 * a tag is looked up (a `DebugTree` builds a stack trace for every line to find its tag, even for lines it drops).
 * Ava's log forwarding to API clients (`TimberLogger`, planted while a client subscribes the log) is unchanged.
 */
object AppLog {
    @Volatile
    private var debuggable = false

    /** Plants the tree for this build; call once from `Application.onCreate`. */
    fun install(debuggable: Boolean) {
        this.debuggable = debuggable
        Timber.plant(if (debuggable) Timber.DebugTree() else ReleaseTree())
    }

    /**
     * Whether a debug line reaches anyone: a debuggable build (logcat), or a client that subscribed the log
     * (`TimberLogger` plants a tree of its own then, next to the one of [install]). Guard debug lines whose message
     * is expensive to build (a protobuf message as text) with it.
     */
    val debugEnabled: Boolean
        get() = debuggable || Timber.treeCount > 1
}

/**
 * The tree of a release build: warnings and errors (and asserts) to logcat with the tag of the calling class, nothing
 * else. [sink] is `Log.println` (replaceable in tests).
 */
class ReleaseTree(
    private val sink: (priority: Int, tag: String, message: String) -> Unit = { p, t, m -> Log.println(p, t, m) },
) : Timber.Tree() {
    override fun isLoggable(tag: String?, priority: Int): Boolean = priority >= Log.WARN

    override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
        // only warnings and errors get here: the stack walk for the tag is rare
        sink(priority, tag ?: callerTag(), message)
    }

    private fun callerTag(): String {
        val caller = Throwable().stackTrace.firstOrNull { it.className !in IGNORED && !it.className.startsWith(TIMBER) }
            ?: return DEFAULT_TAG
        // as Timber's DebugTree: the simple class name without anonymous class suffixes
        val name = caller.className.substringAfterLast('.').substringBefore('$')
        return name.ifEmpty { DEFAULT_TAG }
    }

    companion object {
        const val DEFAULT_TAG = "ioBrokerSatellite"
        private const val TIMBER = "timber.log.Timber"
        private val IGNORED = setOf(ReleaseTree::class.java.name)
    }
}
