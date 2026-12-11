package com.example.ava.esphome.services

import com.example.esphomeproto.api.ExecuteServiceArgument
import com.example.esphomeproto.api.ServiceArgType

/** Argument types of an ESPHome user-defined action (`ServiceArgType` of api.proto, same order). */
enum class ArgType(val proto: ServiceArgType) {
    BOOL(ServiceArgType.SERVICE_ARG_TYPE_BOOL),
    INT(ServiceArgType.SERVICE_ARG_TYPE_INT),
    FLOAT(ServiceArgType.SERVICE_ARG_TYPE_FLOAT),
    STRING(ServiceArgType.SERVICE_ARG_TYPE_STRING),
    BOOL_ARRAY(ServiceArgType.SERVICE_ARG_TYPE_BOOL_ARRAY),
    INT_ARRAY(ServiceArgType.SERVICE_ARG_TYPE_INT_ARRAY),
    FLOAT_ARRAY(ServiceArgType.SERVICE_ARG_TYPE_FLOAT_ARRAY),
    STRING_ARRAY(ServiceArgType.SERVICE_ARG_TYPE_STRING_ARRAY);
}

data class ServiceArg(val name: String, val type: ArgType)

/**
 * Typed access to the arguments of one call. A missing argument, or one of another type, yields the
 * zero value of the requested type (false, 0, 0f, "", empty list).
 *
 * Values are Boolean, Int, Float, String, or List of those, keyed by argument name.
 */
class ServiceCall(val values: Map<String, Any?>) {
    fun bool(name: String): Boolean = values[name] as? Boolean ?: false
    fun int(name: String): Int = values[name] as? Int ?: 0
    fun float(name: String): Float = values[name] as? Float ?: 0f
    fun string(name: String): String = values[name] as? String ?: ""
    fun bools(name: String): List<Boolean> = listArg(name)
    fun ints(name: String): List<Int> = listArg(name)
    fun floats(name: String): List<Float> = listArg(name)
    fun strings(name: String): List<String> = listArg(name)

    private inline fun <reified T> listArg(name: String): List<T> =
        (values[name] as? List<*>)?.filterIsInstance<T>() ?: emptyList()

    override fun toString() = "ServiceCall($values)"

    companion object {
        /**
         * Decodes the arguments of an `ExecuteServiceRequest`, matched to [args] by position (as the
         * ESPHome firmware does). Accepts both encodings of an int: `int_` (sint32, field 5, API 1.3+)
         * and `legacy_int` (int32, field 2). `@2colors/esphome-native-api` sets both, Home Assistant
         * sets `int_` only, very old clients `legacy_int` only. Arrays are read whether packed or not
         * (protobuf parsers accept both).
         */
        fun decode(args: List<ServiceArg>, values: List<ExecuteServiceArgument>): ServiceCall {
            val map = LinkedHashMap<String, Any?>()
            args.forEachIndexed { i, arg ->
                val v = values.getOrNull(i) ?: ExecuteServiceArgument.getDefaultInstance()
                map[arg.name] = when (arg.type) {
                    ArgType.BOOL -> v.bool
                    ArgType.INT -> if (v.int != 0) v.int else v.legacyInt
                    ArgType.FLOAT -> v.float
                    ArgType.STRING -> v.string
                    ArgType.BOOL_ARRAY -> v.boolArrayList.toList()
                    ArgType.INT_ARRAY -> v.intArrayList.toList()
                    ArgType.FLOAT_ARRAY -> v.floatArrayList.toList()
                    ArgType.STRING_ARRAY -> v.stringArrayList.toList()
                }
            }
            return ServiceCall(map)
        }
    }
}

/**
 * A user-defined action ("API action" in ESPHome YAML). [handler] runs in the session of the
 * client that called it; a handler that throws is logged and the connection stays up.
 */
class UserService(
    val name: String,
    val args: List<ServiceArg>,
    val handler: suspend (ServiceCall) -> Unit
) {
    /** The key the action is announced and called with: ESPHome's `fnv1_hash(name)`. */
    val key: Int = fnv1Hash(name)
}

/**
 * ESPHome's `fnv1_hash` (FNV-1, 32 bit: multiply, then xor) over the UTF-8 bytes of [text].
 * The firmware keys user-defined actions with it.
 */
fun fnv1Hash(text: String): Int {
    var hash = 2166136261u
    for (b in text.encodeToByteArray()) {
        hash *= 16777619u
        hash = hash xor (b.toUInt() and 0xFFu)
    }
    return hash.toInt()
}
