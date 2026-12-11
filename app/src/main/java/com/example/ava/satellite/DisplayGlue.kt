package com.example.ava.satellite

import com.example.ava.display.port.ActionCall
import com.example.ava.display.port.ActionSpec
import com.example.ava.display.port.Clock
import com.example.ava.display.port.EventEmitter
import com.example.ava.display.port.KeyValueStore
import com.example.ava.esphome.services.ArgType
import com.example.ava.esphome.services.ServiceArg
import com.example.ava.esphome.services.ServiceRegistry
import com.example.ava.esphome.services.UserService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import com.example.ava.display.port.ArgType as DisplayArgType

/*
 * The ports of :display (com.example.ava.display.port) adapted to :app (docs/ARCHITECTURE.md §6.3).
 */

/** Actions that are only announced when the user switches on an experimental setting (findings box of §6.3). */
object ExperimentalActions {
    /**
     * satellite-display 0.5.0 has no parser for the answer of a *satellite* to `overlay_ask`: a question would be
     * shown and its answer lost. Announced only with [DisplaySettings.experimentalOverlayAsk].
     */
    const val OVERLAY_ASK = "overlay_ask"
}

/** The argument types of both sides have the same names and order (ESPHome's `ServiceArgType`). */
fun DisplayArgType.toServiceArgType(): ArgType = ArgType.valueOf(name)

/** An action of the display core as a user-defined action of the device. */
fun ActionSpec.toUserService(): UserService = UserService(
    name = name,
    args = args.map { ServiceArg(it.name, it.type.toServiceArgType()) },
    handler = { call -> handler(ActionCall(call.values)) },
)

/**
 * Registers the actions of the display core with the device; call before the device starts.
 * `overlay_ask` is left out unless [offerOverlayAsk].
 * @return the names of the registered actions, in order
 */
fun registerDisplayActions(
    actions: List<ActionSpec>,
    registry: ServiceRegistry,
    offerOverlayAsk: Boolean,
): List<String> {
    val offered = actions.filter { offerOverlayAsk || it.name != ExperimentalActions.OVERLAY_ASK }
    for (action in offered) registry.register(action.toUserService())
    return offered.map { it.name }
}

/**
 * Sends the events of the display core with [fire] (`device.events.fire`), one after the other in the order they
 * were emitted. [emit] never blocks: `DisplayCore` calls it on the thread of an action or a touch.
 */
class OrderedEventEmitter(
    scope: CoroutineScope,
    private val fire: suspend (String, Map<String, String>) -> Unit,
) : EventEmitter {
    private val queue = Channel<Pair<String, Map<String, String>>>(Channel.UNLIMITED)

    init {
        scope.launch {
            for ((event, data) in queue) {
                try {
                    fire(event, data)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "Sending $event failed")
                }
            }
        }
    }

    override fun emit(event: String, data: Map<String, String>) {
        queue.trySend(event to data)
    }
}

/** Monotonic milliseconds (not wall time: a clock change must not end a PIN wait early). */
object MonotonicClock : Clock {
    override fun nowMs(): Long = System.nanoTime() / 1_000_000
}

/** A [KeyValueStore] in memory, for tests and previews. */
class MemoryKeyValueStore(initial: Map<String, String> = emptyMap()) : KeyValueStore {
    private val values = ConcurrentHashMap(initial)
    override fun get(key: String): String? = values[key]
    override fun put(key: String, value: String?) {
        if (value == null) values.remove(key) else values[key] = value
    }
}
