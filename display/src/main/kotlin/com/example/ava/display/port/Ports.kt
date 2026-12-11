package com.example.ava.display.port

/**
 * Ports of the display core. The core knows nothing about ESPHome, protobuf or Android: the app
 * adapts these to its service registry, its event sender and its storage (docs/ARCHITECTURE.md §6.3).
 */

/** Argument types of an action, in the order of ESPHome's `ServiceArgType`. */
enum class ArgType { BOOL, INT, FLOAT, STRING, BOOL_ARRAY, INT_ARRAY, FLOAT_ARRAY, STRING_ARRAY }

/** One declared argument of an action. ESPHome actions have no optional arguments. */
data class ActionArg(val name: String, val type: ArgType)

/**
 * The arguments of one call, by name. A missing argument or one of another type reads as the
 * zero value of the asked type, as the firmware would see an unset variable.
 */
class ActionCall(private val values: Map<String, Any?>) {
    fun bool(name: String): Boolean = values[name] as? Boolean ?: false

    fun int(name: String): Int = (values[name] as? Number)?.toInt() ?: 0

    fun float(name: String): Float = (values[name] as? Number)?.toFloat() ?: 0f

    fun string(name: String): String = values[name] as? String ?: ""

    fun bools(name: String): List<Boolean> = list(name).filterIsInstance<Boolean>()

    fun ints(name: String): List<Int> = list(name).filterIsInstance<Number>().map { it.toInt() }

    fun floats(name: String): List<Float> = list(name).filterIsInstance<Number>().map { it.toFloat() }

    fun strings(name: String): List<String> = list(name).filterIsInstance<String>()

    private fun list(name: String): List<*> = values[name] as? List<*> ?: emptyList<Any?>()
}

/**
 * An action the device offers to its API clients (`api: actions:` of the firmware).
 * [args] are announced in this order; [handler] must not block.
 */
data class ActionSpec(
    val name: String,
    val args: List<ActionArg>,
    val handler: (ActionCall) -> Unit
)

/** Sends a Home Assistant event (`homeassistant.event` of the firmware); every value is a string. */
fun interface EventEmitter {
    fun emit(event: String, data: Map<String, String>)
}

/** Time source, replaceable in tests. */
fun interface Clock {
    fun nowMs(): Long
}

/** Small persistent store for what the firmware keeps in flash (the screen lock). */
interface KeyValueStore {
    fun get(key: String): String?

    /** A null [value] removes the key. */
    fun put(key: String, value: String?)
}
