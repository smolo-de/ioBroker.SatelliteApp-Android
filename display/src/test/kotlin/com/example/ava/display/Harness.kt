package com.example.ava.display

import com.example.ava.display.port.ActionCall
import com.example.ava.display.port.Clock
import com.example.ava.display.port.KeyValueStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope

class MemoryStore : KeyValueStore {
    val map = HashMap<String, String>()
    var writes = 0

    override fun get(key: String): String? = map[key]

    override fun put(key: String, value: String?) {
        writes++
        if (value == null) map.remove(key) else map[key] = value
    }
}

data class Event(val name: String, val data: Map<String, String>)

/** A DisplayCore on the virtual time of a [TestScope]. */
@OptIn(ExperimentalCoroutinesApi::class)
class Harness(val test: TestScope, val store: MemoryStore = MemoryStore()) {
    val events = mutableListOf<Event>()
    val logs = mutableListOf<String>()

    /** How often the core read the clock: it reads it whenever it does anything, so idle = no reads. */
    var clockReads = 0
    val core = DisplayCore(
        { name, data -> events += Event(name, data) },
        Clock { clockReads++; test.testScheduler.currentTime },
        store,
        test.backgroundScope,
    ) { logs += it }

    val now: Long get() = test.testScheduler.currentTime

    fun call(name: String, vararg args: Pair<String, Any?>) {
        val spec = core.actions.firstOrNull { it.name == name } ?: error("no action $name")
        spec.handler(ActionCall(mapOf(*args)))
    }

    fun tile(page: Int, slot: Int) = core.board.value.tile(page, slot)

    /** tile_set with every argument, as the adapter sends it. */
    fun set(
        page: Int, slot: Int, col: Int, row: Int, size: String, type: String, label: String = "Name",
        unit: String = "", icon: String = "", decimals: Int = 1, min: Float = 0f, max: Float = 100f,
    ) = call(
        "tile_set", "page" to page, "slot" to slot, "col" to col, "row" to row, "size" to size, "type" to type,
        "label" to label, "unit" to unit, "icon" to icon, "decimals" to decimals, "min" to min, "max" to max,
    )

    fun take(): List<Event> = events.toList().also { events.clear() }

    fun input(page: Int, slot: Int, input: String, value: String) =
        Event(DisplayEvents.TILE_INPUT, mapOf("page" to "$page", "slot" to "$slot", "input" to input, "value" to value))

    fun lockEvent(locked: Boolean, failed: Int) =
        Event(DisplayEvents.SCREEN_LOCK, mapOf("locked" to if (locked) "1" else "0", "failed" to "$failed"))
}
