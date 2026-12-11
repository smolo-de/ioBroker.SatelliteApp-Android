package com.example.ava.display

import com.example.ava.display.port.ArgType
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TileActionsTest {
    @Test
    fun `the catalogue has the firmware names, argument names, types and order`() = runTest {
        val h = Harness(this)
        val names = h.core.actions.map { it.name }
        assertEquals(
            listOf(
                "tile_set", "tile_value", "tile_text", "tile_state", "tile_color", "tile_background", "tile_toggle",
                "tile_setpoint", "tile_history", "tile_clear", "tile_item", "tile_item_value", "tile_item_text",
                "tile_item_color", "lock_config", "lock_set", "display_brightness",
                "overlay_text", "overlay_ask", "overlay_hide", "page_title",
            ),
            names,
        )
        fun sig(name: String) = h.core.actions.first { it.name == name }.args.joinToString { "${it.name}:${it.type}" }
        assertEquals(
            "page:INT, slot:INT, col:INT, row:INT, size:STRING, type:STRING, label:STRING, unit:STRING, " +
                "icon:STRING, decimals:INT, min:FLOAT, max:FLOAT",
            sig("tile_set"),
        )
        assertEquals("page:INT, slot:INT, value:FLOAT", sig("tile_value"))
        assertEquals("page:INT, slot:INT, value:STRING", sig("tile_text"))
        assertEquals("page:INT, slot:INT, on:BOOL", sig("tile_state"))
        assertEquals("page:INT, slot:INT, color:INT", sig("tile_color"))
        assertEquals("page:INT, slot:INT, color:INT", sig("tile_background"))
        assertEquals("page:INT, slot:INT, show:BOOL", sig("tile_toggle"))
        assertEquals("page:INT, slot:INT, value:FLOAT, step:FLOAT", sig("tile_setpoint"))
        assertEquals("page:INT, slot:INT, points:FLOAT_ARRAY", sig("tile_history"))
        assertEquals("page:INT", sig("tile_clear"))
        assertEquals("page:INT, slot:INT, index:INT, label:STRING, unit:STRING, decimals:INT", sig("tile_item"))
        assertEquals("page:INT, slot:INT, index:INT, value:FLOAT", sig("tile_item_value"))
        assertEquals("page:INT, slot:INT, index:INT, value:STRING", sig("tile_item_text"))
        assertEquals("page:INT, slot:INT, index:INT, color:INT", sig("tile_item_color"))
        assertEquals("enabled:BOOL, pin_hash:STRING, length:INT, mode:INT, minutes:INT", sig("lock_config"))
        assertEquals("locked:BOOL", sig("lock_set"))
        assertEquals("brightness:INT", sig("display_brightness"))
        assertEquals("id:STRING, title:STRING, text:STRING, severity:INT, seconds:INT", sig("overlay_text"))
        assertEquals("id:STRING, title:STRING, text:STRING, answers:STRING_ARRAY, seconds:INT", sig("overlay_ask"))
        assertEquals("id:STRING", sig("overlay_hide"))
        assertEquals("page:INT, title:STRING", sig("page_title"))
        assertTrue(h.core.actions.none { it.args.any { a -> a.type == ArgType.INT_ARRAY } })
    }

    @Test
    fun `a tile is placed with its geometry and the board knows its pages`() = runTest {
        val h = Harness(this)
        h.set(2, 3, 1, 2, "q", "gauge", label = "Temp", unit = "°C", decimals = 1, min = -10f, max = 40f)
        val t = assertNotNull(h.tile(2, 3))
        assertEquals(listOf(2, 3, 1, 2, 1, 2), listOf(t.page, t.slot, t.col, t.row, t.cols, t.rows))
        assertEquals(TileSize.Q, t.size)
        assertEquals(TileType.GAUGE, t.type)
        assertEquals("Temp", t.label)
        assertEquals("°C", t.unit)
        assertEquals(-10f, t.min)
        assertEquals(40f, t.max)
        assertEquals("–", t.valueText)
        val board = h.core.board.value
        assertEquals(listOf(2), board.usedPages)
        assertEquals(2, board.nextPage(0, 1))
        assertEquals(0, board.nextPage(2, 1))
        assertEquals(0, board.nextPage(2, -1))
        assertEquals(1, board.tilesOf(2).size)
        assertNull(board.tile(5, 0))
    }

    @Test
    fun `a tile that leaves the grid is refused`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 1, 0, "w", "value")
        h.set(1, 1, 0, 3, "q", "value")
        h.set(1, 2, 0, 1, "t", "thermostat")
        h.set(1, 3, -1, 0, "s", "value")
        h.set(1, 4, 0, 4, "s", "value")
        h.set(1, 5, 2, 0, "s", "value")
        assertTrue(h.core.board.value.tiles.isEmpty())
        assertEquals(6, h.logs.count { it.contains("does not fit the grid") })
        // the edges fit
        h.set(1, 0, 1, 3, "s", "value")
        h.set(1, 1, 0, 0, "f", "thermostat")
        assertNull(h.tile(1, 1)) // covers 1/0
        h.set(2, 1, 0, 0, "f", "thermostat")
        h.set(3, 1, 1, 0, "t", "thermostat")
        assertNotNull(h.tile(1, 0))
        assertNotNull(h.tile(2, 1))
        assertNotNull(h.tile(3, 1))
    }

    @Test
    fun `a tile that covers another is refused, its own slot may move`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 0, 0, "l", "chart")
        h.set(1, 1, 1, 1, "s", "value")
        assertNull(h.tile(1, 1))
        assertTrue(h.logs.last().contains("covers tile 1/0"))
        h.set(1, 1, 0, 2, "w", "value")
        assertNotNull(h.tile(1, 1))
        // the same slot again, overlapping where it was: allowed (it replaces itself)
        h.set(1, 0, 1, 0, "q", "value")
        assertEquals(1, h.tile(1, 0)!!.col)
        // other pages are independent
        h.set(2, 0, 0, 0, "f", "thermostat")
        assertNotNull(h.tile(2, 0))
    }

    @Test
    fun `type and size must go together, and page, slot, size and type must exist`() = runTest {
        val h = Harness(this)
        val refused = listOf(
            "gauge" to "s", "gauge" to "w", "dimmer" to "s", "dimmer" to "q", "chart" to "q", "switch" to "l",
            "button" to "l", "status" to "l", "level" to "s", "value" to "t", "value" to "f", "thermostat" to "s",
            "thermostat" to "w", "group" to "f", "battery" to "t", "value" to "x", "slider" to "s",
        )
        for ((type, size) in refused) {
            h.call("tile_clear", "page" to 0)
            h.set(1, 0, 0, 0, size, type)
            assertNull(h.tile(1, 0), "$type $size")
        }
        val allowed = listOf(
            "value" to "s", "value" to "q", "value" to "w", "value" to "l", "gauge" to "q", "gauge" to "l",
            "bar" to "s", "chart" to "s", "chart" to "w", "chart" to "l", "switch" to "s", "switch" to "q",
            "switch" to "w", "dimmer" to "w", "dimmer" to "l", "button" to "s", "button" to "q", "button" to "w",
            "thermostat" to "q", "thermostat" to "t", "thermostat" to "l", "thermostat" to "f", "group" to "s",
            "group" to "l", "level" to "q", "level" to "l", "battery" to "s", "battery" to "l", "status" to "s",
            "status" to "q", "status" to "w",
        )
        for ((type, size) in allowed) {
            h.call("tile_clear", "page" to 0)
            h.set(1, 0, 0, 0, size, type)
            assertNotNull(h.tile(1, 0), "$type $size")
        }
        h.call("tile_clear", "page" to 0)
        h.set(0, 0, 0, 0, "s", "value")
        h.set(5, 0, 0, 0, "s", "value")
        h.set(1, 8, 0, 0, "s", "value")
        h.set(1, -1, 0, 0, "s", "value")
        assertTrue(h.core.board.value.tiles.isEmpty())
    }

    @Test
    fun `tile_set cuts label and unit at characters, clamps decimals, takes known icons only`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 0, 0, "s", "value", label = "Wohnzimmer Fußbodenheizung Süd", unit = "Kilowätter", decimals = 7, icon = "mdi:lamp")
        val t = h.tile(1, 0)!!
        assertEquals("Wohnzimmer Fußbodenheizu", t.label)
        assertEquals(24, t.label.length)
        assertEquals("Kilowätt", t.unit)
        assertEquals(3, t.decimals)
        assertEquals("lamp", t.icon)
        h.set(1, 1, 1, 0, "s", "value", icon = "rocket", decimals = -2)
        assertNull(h.tile(1, 1)!!.icon)
        assertEquals(0, h.tile(1, 1)!!.decimals)
        assertTrue(h.logs.any { it.contains("Unknown icon \"rocket\"") })
        h.set(1, 2, 0, 1, "s", "value", icon = "weather-night")
        assertEquals("weather-night", h.tile(1, 2)!!.icon)
    }

    @Test
    fun `tile_set clears value, text, state, colours, history and items of the slot`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 0, 0, "l", "group")
        h.call("tile_item", "page" to 1, "slot" to 0, "index" to 0, "label" to "A", "unit" to "", "decimals" to 0)
        h.call("tile_color", "page" to 1, "slot" to 0, "color" to 0xFF0000)
        h.set(1, 0, 0, 0, "l", "group")
        val t = h.tile(1, 0)!!
        assertTrue(t.items.all { it == null })
        assertEquals(0, t.color)
        h.set(1, 1, 0, 2, "w", "chart")
        h.call("tile_value", "page" to 1, "slot" to 1, "value" to 5f)
        h.call("tile_state", "page" to 1, "slot" to 1, "on" to true)
        h.set(1, 1, 0, 2, "w", "chart")
        assertNull(h.tile(1, 1)!!.value)
        assertTrue(h.tile(1, 1)!!.history.isEmpty())
    }

    @Test
    fun `tile_value goes to the types with a number, formatted with decimals and unit`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 0, 0, "s", "value", unit = "°C", decimals = 1)
        h.set(1, 1, 1, 0, "s", "switch")
        h.set(1, 2, 0, 1, "s", "button")
        h.set(1, 3, 1, 1, "s", "group")
        h.set(1, 4, 0, 2, "w", "dimmer")
        h.set(1, 5, 0, 3, "w", "status", unit = "W", decimals = 0)
        for (slot in 0..5) h.call("tile_value", "page" to 1, "slot" to slot, "value" to 21.46f)
        h.call("tile_value", "page" to 1, "slot" to 7, "value" to 1f) // empty slot: ignored
        assertEquals(21.46f, h.tile(1, 0)!!.value)
        assertEquals("21.5 °C", h.tile(1, 0)!!.valueText)
        assertNull(h.tile(1, 1)!!.value)
        assertNull(h.tile(1, 2)!!.value)
        assertNull(h.tile(1, 3)!!.value)
        assertEquals("21 %", h.tile(1, 4)!!.valueText)
        assertEquals("21 W", h.tile(1, 5)!!.valueText)
        h.call("tile_value", "page" to 1, "slot" to 4, "value" to 250f)
        assertEquals(100f, h.tile(1, 4)!!.value)
        assertEquals(100, h.tile(1, 4)!!.sliderLevel)
        h.call("tile_value", "page" to 1, "slot" to 4, "value" to 56.5f)
        assertEquals("57 %", h.tile(1, 4)!!.valueText)
        h.call("tile_value", "page" to 1, "slot" to 0, "value" to Float.NaN)
        assertEquals("–", h.tile(1, 0)!!.valueText)
    }

    @Test
    fun `tile_text shows a text on value and status until the next number`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 0, 0, "s", "value")
        h.set(1, 1, 1, 0, "s", "status")
        h.set(1, 2, 0, 1, "q", "gauge")
        h.call("tile_value", "page" to 1, "slot" to 0, "value" to 3f)
        h.call("tile_text", "page" to 1, "slot" to 0, "value" to "Offen".repeat(10))
        h.call("tile_text", "page" to 1, "slot" to 1, "value" to "x".repeat(60))
        h.call("tile_text", "page" to 1, "slot" to 2, "value" to "nope")
        assertEquals("Offen".repeat(10).take(32), h.tile(1, 0)!!.valueText)
        assertEquals(3f, h.tile(1, 0)!!.value)
        assertEquals(48, h.tile(1, 1)!!.valueText.length)
        assertNull(h.tile(1, 2)!!.text)
        h.call("tile_value", "page" to 1, "slot" to 0, "value" to 4f)
        assertEquals("4.0", h.tile(1, 0)!!.valueText)
    }

    @Test
    fun `tile_state sets on and shows the relay dot and the bolt only after the first state`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 0, 0, "q", "thermostat")
        h.set(1, 1, 1, 0, "q", "battery")
        h.set(1, 2, 0, 2, "s", "status")
        h.set(1, 3, 1, 2, "s", "value")
        h.set(1, 4, 0, 3, "s", "switch")
        assertFalse(h.tile(1, 0)!!.relayDotShown)
        assertFalse(h.tile(1, 1)!!.boltShown)
        h.call("tile_state", "page" to 1, "slot" to 0, "on" to false)
        h.call("tile_state", "page" to 1, "slot" to 1, "on" to true)
        h.call("tile_state", "page" to 1, "slot" to 2, "on" to true)
        h.call("tile_state", "page" to 1, "slot" to 3, "on" to true)
        h.call("tile_state", "page" to 1, "slot" to 4, "on" to true)
        assertTrue(h.tile(1, 0)!!.relayDotShown)
        assertFalse(h.tile(1, 0)!!.on)
        assertTrue(h.tile(1, 1)!!.boltShown)
        assertTrue(h.tile(1, 2)!!.lit)
        assertFalse(h.tile(1, 3)!!.on)
        assertTrue(h.tile(1, 4)!!.lit)
    }

    @Test
    fun `colours are masked to 24 bit, toggle only for switches`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 0, 0, "s", "switch")
        h.set(1, 1, 1, 0, "s", "value")
        h.call("tile_color", "page" to 1, "slot" to 0, "color" to 0x7FFF0000)
        h.call("tile_background", "page" to 1, "slot" to 1, "color" to 0x123456)
        h.call("tile_color", "page" to 1, "slot" to 5, "color" to 0x123456)
        assertEquals(0xFF0000, h.tile(1, 0)!!.color)
        assertEquals(0x123456, h.tile(1, 1)!!.background)
        assertTrue(h.tile(1, 0)!!.showToggle)
        h.call("tile_toggle", "page" to 1, "slot" to 0, "show" to false)
        assertTrue(h.tile(1, 0)!!.wholeTileSwitch)
        assertFalse(h.tile(1, 0)!!.showToggle)
        h.call("tile_toggle", "page" to 1, "slot" to 1, "show" to false)
        assertFalse(h.tile(1, 1)!!.wholeTileSwitch)
    }

    @Test
    fun `a small or wide switch with icon and name is a whole-tile switch until tile_toggle`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 0, 0, "s", "switch", icon = "lamp")
        h.set(1, 1, 1, 0, "s", "switch", icon = "lamp", label = "")
        h.set(1, 2, 0, 1, "q", "switch", icon = "lamp")
        h.set(1, 3, 1, 1, "s", "switch")
        assertTrue(h.tile(1, 0)!!.wholeTileSwitch)
        assertFalse(h.tile(1, 1)!!.wholeTileSwitch)
        assertFalse(h.tile(1, 2)!!.wholeTileSwitch)
        assertFalse(h.tile(1, 3)!!.wholeTileSwitch)
        h.call("tile_toggle", "page" to 1, "slot" to 0, "show" to true)
        assertTrue(h.tile(1, 0)!!.showToggle)
    }

    @Test
    fun `a chart keeps its last 60 values, tile_history replaces them`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 0, 0, "w", "chart", min = 0f, max = 0f)
        for (i in 1..70) h.call("tile_value", "page" to 1, "slot" to 0, "value" to i.toFloat())
        h.call("tile_value", "page" to 1, "slot" to 0, "value" to Float.NaN)
        val t = h.tile(1, 0)!!
        assertEquals(60, t.history.size)
        assertEquals(11f, t.history.first())
        assertEquals(70f, t.history.last())
        assertEquals(11f..70f, t.chartScale)
        val points = (1..65).map { if (it == 64) Float.NaN else it.toFloat() }
        h.call("tile_history", "page" to 1, "slot" to 0, "points" to points)
        assertEquals((6..65).filter { it != 64 }.map { it.toFloat() }, h.tile(1, 0)!!.history)
        h.call("tile_history", "page" to 1, "slot" to 0, "points" to listOf(5f, 5f))
        assertEquals(4f..6f, h.tile(1, 0)!!.chartScale)
        h.set(1, 1, 0, 1, "w", "value")
        h.call("tile_history", "page" to 1, "slot" to 1, "points" to listOf(1f, 2f))
        assertTrue(h.tile(1, 1)!!.history.isEmpty())
    }

    @Test
    fun `tile_clear removes a page or all`() = runTest {
        val h = Harness(this)
        for (p in 1..4) h.set(p, 0, 0, 0, "s", "value")
        h.call("tile_clear", "page" to 2)
        assertEquals(listOf(1, 3, 4), h.core.board.value.usedPages)
        h.call("tile_clear", "page" to 9)
        assertEquals(listOf(1, 3, 4), h.core.board.value.usedPages)
        h.call("tile_clear", "page" to 0)
        assertTrue(h.core.board.value.usedPages.isEmpty())
    }

    @Test
    fun `items exist for group rows, the second amount of level and battery`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 0, 0, "l", "group")
        h.set(1, 1, 0, 2, "q", "level")
        h.set(1, 2, 1, 2, "s", "battery")
        h.set(1, 3, 1, 3, "s", "value")
        fun item(slot: Int, index: Int, label: String = "Zeile", unit: String = "kWh", decimals: Int = 2) =
            h.call("tile_item", "page" to 1, "slot" to slot, "index" to index, "label" to label, "unit" to unit, "decimals" to decimals)
        for (i in 0..4) item(0, i)
        item(1, 0)
        item(1, 1, unit = "l", decimals = 0)
        item(2, 1)
        item(3, 0)
        val group = h.tile(1, 0)!!
        assertEquals(4, group.items.size)
        assertTrue(group.items.all { it != null })
        assertEquals("–", group.items[2]!!.valueText)
        assertNull(h.tile(1, 1)!!.items[0])
        assertNotNull(h.tile(1, 1)!!.items[1])
        assertTrue(h.tile(1, 2)!!.items.all { it == null })
        assertTrue(h.tile(1, 3)!!.items.all { it == null })

        h.call("tile_item_value", "page" to 1, "slot" to 0, "index" to 1, "value" to 3.14159f)
        h.call("tile_item_text", "page" to 1, "slot" to 0, "index" to 2, "value" to "an")
        h.call("tile_item_color", "page" to 1, "slot" to 0, "index" to 3, "color" to -1)
        h.call("tile_item_value", "page" to 1, "slot" to 1, "index" to 1, "value" to 512f)
        h.call("tile_item_value", "page" to 1, "slot" to 1, "index" to 0, "value" to 1f) // never configured
        val g = h.tile(1, 0)!!
        assertEquals("3.14 kWh", g.items[1]!!.valueText)
        assertEquals("an", g.items[2]!!.valueText)
        assertEquals(0xFFFFFF, g.items[3]!!.color)
        assertEquals("512 l", h.tile(1, 1)!!.items[1]!!.valueText)
        assertNull(h.tile(1, 1)!!.items[0])
        // a new value replaces the text; configuring again resets value and colour
        h.call("tile_item_value", "page" to 1, "slot" to 0, "index" to 2, "value" to 1f)
        assertEquals("1.00 kWh", h.tile(1, 0)!!.items[2]!!.valueText)
        item(0, 3, label = "Neu", unit = "W", decimals = 9)
        val reset = h.tile(1, 0)!!.items[3]!!
        assertEquals(listOf("Neu", "W", "3", "0", "–"), listOf(reset.label, reset.unit, "${reset.decimals}", "${reset.color}", reset.valueText))
        // a wide battery takes its power
        h.set(2, 0, 0, 0, "w", "battery")
        h.call("tile_item", "page" to 2, "slot" to 0, "index" to 1, "label" to "", "unit" to "W", "decimals" to 0)
        assertNotNull(h.tile(2, 0)!!.items[1])
    }

    @Test
    fun `fraction and setpoint text follow the firmware`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 0, 0, "q", "gauge", min = 10f, max = 30f)
        h.call("tile_value", "page" to 1, "slot" to 0, "value" to 25f)
        assertEquals(0.75f, h.tile(1, 0)!!.fraction)
        h.call("tile_value", "page" to 1, "slot" to 0, "value" to 99f)
        assertEquals(1f, h.tile(1, 0)!!.fraction)
        h.set(1, 1, 1, 0, "q", "level", min = 0f, max = 0f)
        h.call("tile_value", "page" to 1, "slot" to 1, "value" to 40f)
        assertEquals(0.4f, h.tile(1, 1)!!.fraction)

        h.set(2, 0, 0, 0, "q", "thermostat", unit = "°C", decimals = 0, min = 5f, max = 30f)
        assertEquals("–", h.tile(2, 0)!!.setpointText)
        h.call("tile_setpoint", "page" to 2, "slot" to 0, "value" to 21f, "step" to 0.5f)
        assertEquals("21.0 °C", h.tile(2, 0)!!.setpointText)
        h.call("tile_setpoint", "page" to 2, "slot" to 0, "value" to 21f, "step" to 0.05f)
        assertEquals("21.00 °C", h.tile(2, 0)!!.setpointText)
        h.call("tile_setpoint", "page" to 2, "slot" to 0, "value" to 21f, "step" to 1f)
        assertEquals("21 °C", h.tile(2, 0)!!.setpointText)
        // a step of 0 or less keeps the old one
        h.call("tile_setpoint", "page" to 2, "slot" to 0, "value" to 22f, "step" to 0f)
        assertEquals(1f, h.tile(2, 0)!!.step)
        assertEquals(22f, h.tile(2, 0)!!.setpoint)
    }

    @Test
    fun `brightness and page titles`() = runTest {
        val h = Harness(this)
        assertNull(h.core.brightness.value)
        h.call("display_brightness", "brightness" to 50)
        assertEquals(50, h.core.brightness.value)
        h.call("display_brightness", "brightness" to 2)
        assertEquals(5, h.core.brightness.value)
        h.call("display_brightness", "brightness" to 300)
        assertEquals(100, h.core.brightness.value)
        h.call("display_brightness", "brightness" to -1)
        assertEquals(0, h.core.brightness.value)

        h.call("page_title", "page" to 1, "title" to "Wohnzimmer")
        h.call("page_title", "page" to 2, "title" to "x".repeat(40))
        h.call("page_title", "page" to 5, "title" to "nope")
        assertEquals(mapOf(1 to "Wohnzimmer", 2 to "x".repeat(32)), h.core.pageTitles.value)
        h.call("page_title", "page" to 1, "title" to "")
        assertEquals(setOf(2), h.core.pageTitles.value.keys)
        assertTrue(h.events.isEmpty())
    }
}
