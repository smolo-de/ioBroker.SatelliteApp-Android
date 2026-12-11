package com.example.ava.display

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class InputTest {
    @Test
    fun `a switch flips at once and sends switch 1 then 0`() = runTest {
        val h = Harness(this)
        h.set(1, 2, 0, 0, "s", "switch")
        h.core.toggle(1, 2)
        assertTrue(h.tile(1, 2)!!.on)
        assertEquals(listOf(h.input(1, 2, "switch", "1")), h.take())
        h.core.toggle(1, 2)
        assertFalse(h.tile(1, 2)!!.on)
        assertEquals(listOf(h.input(1, 2, "switch", "0")), h.take())
        // the exact payload, in the order of the firmware
        h.core.toggle(1, 2)
        val e = h.take().single()
        assertEquals("esphome.tile_input", e.name)
        assertEquals(listOf("page" to "1", "slot" to "2", "input" to "switch", "value" to "1"), e.data.toList())
        // the adapter confirms or corrects with tile_state
        h.call("tile_state", "page" to 1, "slot" to 2, "on" to false)
        assertFalse(h.tile(1, 2)!!.on)
    }

    @Test
    fun `a dimmer toggles and sends its level on release`() = runTest {
        val h = Harness(this)
        h.set(3, 7, 0, 0, "w", "dimmer")
        h.core.toggle(3, 7)
        assertEquals(listOf(h.input(3, 7, "switch", "1")), h.take())
        h.core.setLevel(3, 7, 57)
        assertEquals(57f, h.tile(3, 7)!!.value)
        assertTrue(h.tile(3, 7)!!.on)
        assertEquals("57 %", h.tile(3, 7)!!.valueText)
        assertEquals(listOf(h.input(3, 7, "level", "57")), h.take())
        h.core.setLevel(3, 7, 0)
        assertFalse(h.tile(3, 7)!!.on)
        assertEquals(listOf(h.input(3, 7, "level", "0")), h.take())
        h.core.setLevel(3, 7, 140)
        assertEquals(listOf(h.input(3, 7, "level", "100")), h.take())
        assertTrue(h.tile(3, 7)!!.on)
    }

    @Test
    fun `a button sends press 1, other tiles send nothing`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 0, 0, "s", "button")
        h.set(1, 1, 1, 0, "s", "value")
        h.set(1, 2, 0, 1, "s", "switch")
        h.core.press(1, 0)
        assertEquals(listOf(h.input(1, 0, "press", "1")), h.take())
        h.core.press(1, 1)
        h.core.press(1, 2)
        h.core.toggle(1, 1)
        h.core.toggle(1, 0)
        h.core.setLevel(1, 2, 50)
        h.core.toggle(4, 7)
        h.core.stepSetpoint(1, 1, 1)
        assertTrue(h.take().isEmpty())
        assertFalse(h.tile(1, 2)!!.on)
    }

    @Test
    fun `thermostat steps at once and sends the setpoint once, a second after the last press`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 0, 0, "q", "thermostat", unit = "°C", min = 5f, max = 23f)
        // no target yet: nothing to step
        h.core.stepSetpoint(1, 0, 1)
        assertEquals(null, h.tile(1, 0)!!.setpoint)
        h.call("tile_setpoint", "page" to 1, "slot" to 0, "value" to 21f, "step" to 0.5f)
        h.core.stepSetpoint(1, 0, 1)
        assertEquals(21.5f, h.tile(1, 0)!!.setpoint)
        advanceTimeBy(600)
        h.core.stepSetpoint(1, 0, 1)
        advanceTimeBy(600)
        h.core.stepSetpoint(1, 0, 1)
        assertEquals(22.5f, h.tile(1, 0)!!.setpoint)
        advanceTimeBy(999)
        runCurrent()
        assertTrue(h.events.isEmpty())
        advanceTimeBy(2)
        assertEquals(listOf(h.input(1, 0, "setpoint", "22.5")), h.take())
        // clamped at max
        repeat(5) { h.core.stepSetpoint(1, 0, 1) }
        assertEquals(23f, h.tile(1, 0)!!.setpoint)
        advanceTimeBy(1001)
        assertEquals(listOf(h.input(1, 0, "setpoint", "23")), h.take())
        advanceTimeBy(5000)
        assertTrue(h.events.isEmpty())
    }

    @Test
    fun `a step lands on the grid of the step`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 0, 0, "q", "thermostat", min = 0f, max = 0f)
        h.call("tile_setpoint", "page" to 1, "slot" to 0, "value" to 21.3f, "step" to 0.5f)
        h.core.stepSetpoint(1, 0, 1)
        assertEquals(22f, h.tile(1, 0)!!.setpoint)
        h.call("tile_setpoint", "page" to 1, "slot" to 0, "value" to 20f, "step" to 0.1f)
        advanceTimeBy(1001)
        h.take()
        h.call("tile_setpoint", "page" to 1, "slot" to 0, "value" to 20f, "step" to 0.1f)
        h.core.stepSetpoint(1, 0, -1)
        advanceTimeBy(1001)
        assertEquals(listOf(h.input(1, 0, "setpoint", "19.9")), h.take())
        // min = max: no limits
        h.call("tile_setpoint", "page" to 1, "slot" to 0, "value" to -0.25f, "step" to 0.5f)
        h.core.stepSetpoint(1, 0, -1)
        assertEquals(-1f, h.tile(1, 0)!!.setpoint)
    }

    @Test
    fun `an adapter setpoint does not overwrite the screen while the buttons are pressed`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 0, 0, "q", "thermostat", min = 5f, max = 30f)
        h.call("tile_setpoint", "page" to 1, "slot" to 0, "value" to 20f, "step" to 0.5f)
        h.core.stepSetpoint(1, 0, -1)
        advanceTimeBy(300)
        // the adapter still reports the old target, and a new step
        h.call("tile_setpoint", "page" to 1, "slot" to 0, "value" to 20f, "step" to 1f)
        assertEquals(19.5f, h.tile(1, 0)!!.setpoint)
        assertEquals(1f, h.tile(1, 0)!!.step)
        advanceTimeBy(701)
        assertEquals(listOf(h.input(1, 0, "setpoint", "19.5")), h.take())
        // after the send the adapter has the last word again
        h.call("tile_setpoint", "page" to 1, "slot" to 0, "value" to 20f, "step" to 1f)
        assertEquals(20f, h.tile(1, 0)!!.setpoint)
    }

    @Test
    fun `a new tile_set or tile_clear drops a pending setpoint`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 0, 0, "q", "thermostat")
        h.call("tile_setpoint", "page" to 1, "slot" to 0, "value" to 20f, "step" to 0.5f)
        h.core.stepSetpoint(1, 0, 1)
        h.call("tile_clear", "page" to 0)
        advanceTimeBy(2000)
        assertTrue(h.events.isEmpty())
    }

    @Test
    fun `touches on tiles do nothing while locked`() = runTest {
        val h = Harness(this)
        h.set(1, 0, 0, 0, "s", "switch")
        h.call("lock_config", "enabled" to true, "pin_hash" to ScreenLock.sha256Hex("satellite-display:1234"), "length" to 4, "mode" to 2, "minutes" to 5)
        h.take()
        h.core.toggle(1, 0)
        assertFalse(h.tile(1, 0)!!.on)
        assertTrue(h.events.isEmpty())
    }
}
