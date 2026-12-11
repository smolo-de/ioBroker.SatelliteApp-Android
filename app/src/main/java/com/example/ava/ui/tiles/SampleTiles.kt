package com.example.ava.ui.tiles

import com.example.ava.display.DisplayCore
import com.example.ava.display.Tile
import com.example.ava.display.port.ActionCall
import com.example.ava.display.port.EventEmitter
import com.example.ava.satellite.MemoryKeyValueStore
import com.example.ava.satellite.MonotonicClock
import kotlinx.coroutines.CoroutineScope

/**
 * Sample tile pages for previews and the JVM screenshots: every type in every size the model allows, with and
 * without icon, on and off. Built through the real actions of [DisplayCore] (as satellite-display would send them),
 * so what is drawn is exactly what the model makes of it.
 */
object SampleTiles {
    /** A display core that sends its events nowhere. */
    fun core(scope: CoroutineScope): DisplayCore =
        DisplayCore(EventEmitter { _, _ -> }, MonotonicClock, MemoryKeyValueStore(), scope)

    /** Calls the action [name] of [core] with [args] (argument name → Boolean / Int / Float / String / List). */
    fun call(core: DisplayCore, name: String, vararg args: Pair<String, Any?>) {
        core.actions.first { it.name == name }.handler(ActionCall(mapOf(*args)))
    }

    /** Named sample pages; each fits one 2 × 4 page. */
    val pages: List<Pair<String, (DisplayCore) -> Unit>> = listOf(
        "value-1" to { c ->
            c.set(0, 0, 0, "l", "value", "Wohnzimmer", "°C", "thermometer", 1, 0f, 40f); c.value(0, 21.5f)
            c.set(1, 0, 2, "w", "value", "Strom", "W", "flash", 0, 0f, 0f); c.value(1, 1234f)
            c.set(2, 0, 3, "s", "value", "Feuchte", "%", "", 0, 0f, 0f); c.value(2, 48f)
            c.set(3, 1, 3, "s", "value", "Haustür", "", "door", 0, 0f, 0f); c.text(3, "Offen")
        },
        "value-2" to { c ->
            c.set(0, 0, 0, "q", "value", "Außen", "°C", "", 1, 0f, 0f); c.value(0, -3.2f); c.color(0, 0x60A5FA)
            c.set(1, 1, 0, "q", "value", "Noch kein Wert", "", "", 0, 0f, 0f)
            c.set(2, 0, 2, "w", "value", "Garage", "", "", 0, 0f, 0f); c.text(2, "Zu")
            c.set(3, 0, 3, "w", "value", "", "kWh", "solar-power", 2, 0f, 0f); c.value(3, 12.34f); c.background(3, 0x3B2F0B)
        },
        "gauge" to { c ->
            c.set(0, 0, 0, "q", "gauge", "CPU", "%", "", 0, 0f, 100f); c.value(0, 63f)
            c.set(1, 1, 0, "q", "gauge", "Server", "°C", "", 0, 0f, 100f); c.value(1, 91f); c.color(1, 0xEF4444)
            c.set(2, 0, 2, "l", "gauge", "Luftdruck", "hPa", "weather-sunny", 0, 950f, 1050f); c.value(2, 1013f)
        },
        "bar-1" to { c ->
            c.set(0, 0, 0, "s", "bar", "Akku", "%", "", 0, 0f, 100f); c.value(0, 80f)
            c.set(1, 1, 0, "s", "bar", "Pool", "°C", "water-percent", 1, 10f, 35f); c.value(1, 26.5f)
            c.set(2, 0, 1, "w", "bar", "Wasser", "l", "shower", 0, 0f, 500f); c.value(2, 350f)
            c.set(3, 0, 2, "q", "bar", "Speicher", "%", "", 0, 0f, 100f); c.value(3, 35f)
            c.set(4, 1, 2, "q", "bar", "Last", "kW", "", 1, 0f, 10f); c.value(4, 8.7f); c.color(4, 0xF59E0B)
        },
        "bar-2" to { c ->
            c.set(0, 0, 0, "l", "bar", "Heizöl", "l", "radiator", 0, 0f, 3000f); c.value(0, 1840f)
            c.set(1, 0, 2, "l", "bar", "Waschgang", "%", "", 0, 0f, 100f); c.value(1, 12f)
        },
        "chart" to { c ->
            val h = listOf(18f, 18.5f, 19.2f, 20f, 21.4f, 22f, 21.2f, 20.5f, 20.9f, 21.5f)
            c.set(0, 0, 0, "s", "chart", "Temp", "°C", "", 1, 0f, 0f); c.history(0, h); c.value(0, 21.5f)
            c.set(1, 1, 0, "s", "chart", "Wind", "km/h", "fan", 0, 0f, 0f); c.history(1, h.map { it * 2 })
            c.set(2, 0, 1, "w", "chart", "Leistung", "W", "", 0, 0f, 3000f); c.history(2, h.map { it * 100 }); c.value(2, 2150f)
            c.set(3, 0, 2, "l", "chart", "Außen 24 h", "°C", "thermometer", 1, 0f, 0f); c.history(3, h + h.reversed())
        },
        "switch" to { c ->
            c.set(0, 0, 0, "s", "switch", "Licht", "", "", 0, 0f, 0f); c.state(0, true)
            c.set(1, 1, 0, "s", "switch", "Lampe", "", "lamp", 0, 0f, 0f); c.state(1, true)
            c.set(2, 0, 1, "w", "switch", "Kaffeemaschine", "", "", 0, 0f, 0f)
            c.set(3, 0, 2, "q", "switch", "Ventilator", "", "fan", 0, 0f, 0f); c.state(3, true)
            c.set(4, 1, 2, "q", "switch", "Steckdose", "", "", 0, 0f, 0f)
            c.set(5, 0, 1, "w", "switch", "x", "", "", 0, 0f, 0f) // refused: covers slot 2
        },
        "dimmer" to { c ->
            c.set(0, 0, 0, "w", "dimmer", "Decke", "", "", 0, 0f, 0f); c.value(0, 57f); c.state(0, true)
            c.set(1, 0, 1, "w", "dimmer", "Flur", "", "ceiling-light", 0, 0f, 0f); c.value(1, 0f)
            c.set(2, 0, 2, "l", "dimmer", "Esstisch", "", "lightbulb", 0, 0f, 0f); c.value(2, 30f); c.state(2, true)
            c.color(2, 0xFBBF24)
        },
        "button" to { c ->
            c.set(0, 0, 0, "s", "button", "Klingel", "", "", 0, 0f, 0f)
            c.set(1, 1, 0, "s", "button", "Garage", "", "garage", 0, 0f, 0f)
            c.set(2, 0, 1, "w", "button", "Alles aus", "", "power", 0, 0f, 0f)
            c.set(3, 0, 2, "q", "button", "Film", "", "movie", 0, 0f, 0f)
            c.set(4, 1, 2, "q", "button", "Szene Abend", "", "", 0, 0f, 0f)
        },
        "thermostat-1" to { c ->
            c.set(0, 0, 0, "q", "thermostat", "Bad", "°C", "", 1, 5f, 30f); c.value(0, 21.5f); c.setpoint(0, 22f, 0.5f)
            c.state(0, true)
            c.set(1, 1, 0, "t", "thermostat", "Kinderzimmer", "°C", "", 1, 5f, 30f); c.value(1, 19.8f)
            c.setpoint(1, 20f, 0.5f); c.state(1, false)
            c.set(2, 0, 2, "q", "thermostat", "Küche", "°C", "", 0, 5f, 30f)
        },
        "thermostat-2" to { c ->
            c.set(0, 0, 0, "l", "thermostat", "Wohnzimmer", "°C", "", 1, 5f, 30f); c.value(0, 21.5f)
            c.setpoint(0, 22.5f, 0.5f); c.state(0, true)
            c.set(1, 0, 2, "l", "thermostat", "Büro", "°C", "radiator", 1, 5f, 30f); c.value(1, 23.4f)
            c.setpoint(1, 21f, 0.5f); c.color(1, 0xF97316)
        },
        "thermostat-3" to { c ->
            c.set(0, 0, 0, "f", "thermostat", "Schlafzimmer", "°C", "", 1, 5f, 30f); c.value(0, 18.5f)
            c.setpoint(0, 19f, 0.5f); c.state(0, true)
        },
        "group" to { c ->
            c.set(0, 0, 0, "l", "group", "Fenster", "", "", 0, 0f, 0f)
            c.item(0, 0, "Küche", "", 0); c.itemText(0, 0, "zu")
            c.item(0, 1, "Bad", "", 0); c.itemText(0, 1, "offen"); c.itemColor(0, 1, 0xF59E0B)
            c.item(0, 2, "Schlafzimmer", "", 0); c.itemText(0, 2, "gekippt")
            c.item(0, 3, "Büro", "", 0); c.itemText(0, 3, "zu")
            c.set(1, 0, 2, "q", "group", "Strom", "", "", 0, 0f, 0f); c.color(1, 0x38BDF8)
            c.item(1, 0, "Netz", "W", 0); c.itemValue(1, 0, 420f)
            c.item(1, 1, "PV", "W", 0); c.itemValue(1, 1, 2310f)
            c.item(1, 2, "Akku", "%", 0); c.itemValue(1, 2, 76f)
            c.set(2, 1, 2, "s", "group", "", "", "", 0, 0f, 0f)
            c.item(2, 0, "In", "°C", 1); c.itemValue(2, 0, 21.5f); c.item(2, 1, "Out", "°C", 1); c.itemValue(2, 1, 4f)
            c.set(3, 1, 3, "s", "group", "", "", "", 0, 0f, 0f)
            c.item(3, 0, "CO₂", "ppm", 0); c.itemValue(3, 0, 812f)
        },
        "group-w" to { c ->
            c.set(0, 0, 0, "w", "group", "", "", "", 0, 0f, 0f)
            c.item(0, 0, "Netz", "W", 0); c.itemValue(0, 0, 420f)
            c.item(0, 1, "PV", "W", 0); c.itemValue(0, 1, 2310f)
            c.item(0, 2, "Haus", "W", 0); c.itemValue(0, 2, 1890f)
            c.set(1, 0, 1, "w", "group", "", "", "", 0, 0f, 0f)
            c.item(1, 0, "Min", "°C", 1); c.itemValue(1, 0, -2.5f); c.item(1, 1, "Max", "°C", 1); c.itemValue(1, 1, 7f)
        },
        "level" to { c ->
            c.set(0, 0, 0, "q", "level", "Zisterne", "%", "", 0, 0f, 0f); c.value(0, 62f)
            c.item(0, 1, "", "l", 0); c.itemValue(0, 1, 3720f)
            c.set(1, 1, 0, "q", "level", "Pellets", "kg", "", 0, 0f, 1000f); c.value(1, 180f); c.color(1, 0xF59E0B)
            c.set(2, 0, 2, "l", "level", "Heizöltank", "l", "radiator", 0, 0f, 3000f); c.value(2, 1840f)
            c.item(2, 1, "", "%", 0); c.itemValue(2, 1, 61f)
        },
        "battery-1" to { c ->
            c.set(0, 0, 0, "s", "battery", "Handy", "%", "", 0, 0f, 0f); c.value(0, 84f); c.state(0, true)
            c.set(1, 1, 0, "s", "battery", "Rauchm.", "%", "", 0, 0f, 0f); c.value(1, 12f); c.color(1, 0xEF4444)
            c.set(2, 0, 1, "w", "battery", "Hausakku", "%", "", 0, 0f, 0f); c.value(2, 67f); c.state(2, false)
            c.item(2, 1, "", "W", 0); c.itemValue(2, 1, -850f)
            c.set(3, 0, 2, "q", "battery", "Auto", "%", "", 0, 0f, 0f); c.value(3, 45f); c.state(3, true)
            c.item(3, 1, "", "kW", 1); c.itemValue(3, 1, 11f)
            c.set(4, 1, 2, "q", "battery", "Roller", "%", "", 0, 0f, 0f)
        },
        "battery-2" to { c ->
            c.set(0, 0, 0, "l", "battery", "Speicher", "%", "battery", 0, 0f, 0f); c.value(0, 93f); c.state(0, true)
            c.item(0, 1, "", "W", 0); c.itemValue(0, 1, 2450f)
            c.set(1, 0, 2, "l", "battery", "E-Bike", "%", "", 0, 0f, 0f); c.value(1, 31f)
        },
        "status" to { c ->
            c.set(0, 0, 0, "s", "status", "Waschmaschine", "", "washing-machine", 0, 0f, 0f); c.state(0, true)
            c.text(0, "läuft")
            c.set(1, 1, 0, "s", "status", "Alarm", "", "", 0, 0f, 0f); c.text(1, "aus")
            c.set(2, 0, 1, "w", "status", "Fernseher", "", "television", 0, 0f, 0f); c.state(2, true)
            c.text(2, "Tagesschau"); c.color(2, 0xA78BFA)
            c.set(3, 0, 2, "q", "status", "Musik", "", "music", 0, 0f, 0f); c.state(3, true)
            c.text(3, "Pink Floyd – Shine On You Crazy Diamond")
            c.set(4, 1, 2, "q", "status", "Spülmaschine", "", "dishwasher", 0, 0f, 0f); c.text(4, "fertig")
        },
        "mixed" to { c ->
            c.set(0, 0, 0, "s", "switch", "Licht", "", "lightbulb", 0, 0f, 0f); c.state(0, true)
            c.set(1, 1, 0, "s", "value", "Innen", "°C", "", 1, 0f, 0f); c.value(1, 21.5f)
            c.set(2, 0, 1, "w", "dimmer", "Decke", "", "", 0, 0f, 0f); c.value(2, 57f); c.state(2, true)
            c.set(3, 0, 2, "q", "gauge", "Feuchte", "%", "", 0, 0f, 100f); c.value(3, 48f)
            c.set(4, 1, 2, "q", "thermostat", "Bad", "°C", "", 1, 5f, 30f); c.value(4, 21.5f); c.setpoint(4, 22f, 0.5f)
        },
    )

    /** The tiles of page 1 after running [fill] on a fresh core. */
    fun tiles(scope: CoroutineScope, fill: (DisplayCore) -> Unit): List<Tile> {
        val c = core(scope)
        fill(c)
        return c.board.value.tilesOf(1)
    }

    // shorthands for page 1
    private fun DisplayCore.set(
        slot: Int, col: Int, row: Int, size: String, type: String, label: String, unit: String, icon: String,
        decimals: Int, min: Float, max: Float,
    ) = call(
        this, "tile_set", "page" to 1, "slot" to slot, "col" to col, "row" to row, "size" to size, "type" to type,
        "label" to label, "unit" to unit, "icon" to icon, "decimals" to decimals, "min" to min, "max" to max,
    )

    private fun DisplayCore.value(slot: Int, v: Float) = call(this, "tile_value", "page" to 1, "slot" to slot, "value" to v)
    private fun DisplayCore.text(slot: Int, v: String) = call(this, "tile_text", "page" to 1, "slot" to slot, "value" to v)
    private fun DisplayCore.state(slot: Int, on: Boolean) = call(this, "tile_state", "page" to 1, "slot" to slot, "on" to on)
    private fun DisplayCore.color(slot: Int, rgb: Int) = call(this, "tile_color", "page" to 1, "slot" to slot, "color" to rgb)
    private fun DisplayCore.background(slot: Int, rgb: Int) =
        call(this, "tile_background", "page" to 1, "slot" to slot, "color" to rgb)

    private fun DisplayCore.setpoint(slot: Int, v: Float, step: Float) =
        call(this, "tile_setpoint", "page" to 1, "slot" to slot, "value" to v, "step" to step)

    private fun DisplayCore.history(slot: Int, points: List<Float>) =
        call(this, "tile_history", "page" to 1, "slot" to slot, "points" to points)

    private fun DisplayCore.item(slot: Int, index: Int, label: String, unit: String, decimals: Int) = call(
        this, "tile_item", "page" to 1, "slot" to slot, "index" to index, "label" to label, "unit" to unit,
        "decimals" to decimals,
    )

    private fun DisplayCore.itemValue(slot: Int, index: Int, v: Float) =
        call(this, "tile_item_value", "page" to 1, "slot" to slot, "index" to index, "value" to v)

    private fun DisplayCore.itemText(slot: Int, index: Int, v: String) =
        call(this, "tile_item_text", "page" to 1, "slot" to slot, "index" to index, "value" to v)

    private fun DisplayCore.itemColor(slot: Int, index: Int, rgb: Int) =
        call(this, "tile_item_color", "page" to 1, "slot" to slot, "index" to index, "color" to rgb)
}
