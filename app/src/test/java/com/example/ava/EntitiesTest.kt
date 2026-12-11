package com.example.ava

import com.example.ava.esphome.entities.ButtonEntity
import com.example.ava.esphome.entities.EventEntity
import com.example.ava.esphome.entities.NumberEntity
import com.example.ava.esphome.entities.SelectEntity
import com.example.ava.esphome.entities.SensorEntity
import com.example.ava.esphome.entities.TextEntity
import com.example.ava.esphome.entities.TextSensorEntity
import com.example.esphomeproto.api.EntityCategory
import com.example.esphomeproto.api.EventResponse
import com.example.esphomeproto.api.ListEntitiesButtonResponse
import com.example.esphomeproto.api.ListEntitiesEventResponse
import com.example.esphomeproto.api.ListEntitiesNumberResponse
import com.example.esphomeproto.api.ListEntitiesSelectResponse
import com.example.esphomeproto.api.ListEntitiesSensorResponse
import com.example.esphomeproto.api.ListEntitiesTextResponse
import com.example.esphomeproto.api.ListEntitiesTextSensorResponse
import com.example.esphomeproto.api.NumberMode
import com.example.esphomeproto.api.NumberStateResponse
import com.example.esphomeproto.api.SelectStateResponse
import com.example.esphomeproto.api.SensorStateClass
import com.example.esphomeproto.api.SensorStateResponse
import com.example.esphomeproto.api.TextMode
import com.example.esphomeproto.api.TextSensorStateResponse
import com.example.esphomeproto.api.TextStateResponse
import com.example.esphomeproto.api.buttonCommandRequest
import com.example.esphomeproto.api.listEntitiesRequest
import com.example.esphomeproto.api.numberCommandRequest
import com.example.esphomeproto.api.selectCommandRequest
import com.example.esphomeproto.api.textCommandRequest
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EntitiesTest {
    @Test
    fun number_announces_limits_and_accepts_commands_within_them() = runTest {
        val current = MutableStateFlow(50f)
        val entity = NumberEntity(
            key = 10, name = "Microphone gain", objectId = "mic_gain",
            minValue = 0f, maxValue = 100f, step = 5f, unitOfMeasurement = "%",
            mode = NumberMode.NUMBER_MODE_SLIDER, icon = "mdi:microphone",
            getState = current, setState = { current.value = it }
        )
        val list = entity.handleMessage(listEntitiesRequest { }).toList().single() as ListEntitiesNumberResponse
        assertEquals(10, list.key)
        assertEquals("mic_gain", list.objectId)
        assertEquals("Microphone gain", list.name)
        assertEquals(0f, list.minValue)
        assertEquals(100f, list.maxValue)
        assertEquals(5f, list.step)
        assertEquals("%", list.unitOfMeasurement)
        assertEquals(NumberMode.NUMBER_MODE_SLIDER, list.mode)
        assertEquals("mdi:microphone", list.icon)
        assertEquals(EntityCategory.ENTITY_CATEGORY_CONFIG, list.entityCategory)

        entity.handleMessage(numberCommandRequest { key = 10; state = 75f }).toList()
        assertEquals(75f, current.value)
        entity.handleMessage(numberCommandRequest { key = 10; state = 150f }).toList()
        entity.handleMessage(numberCommandRequest { key = 11; state = 20f }).toList()
        assertEquals(75f, current.value)

        val s = entity.subscribe().first() as NumberStateResponse
        assertEquals(10, s.key)
        assertEquals(75f, s.state)
    }

    @Test
    fun select_announces_options_and_ignores_unknown_values() = runTest {
        val current = MutableStateFlow("Deutsch")
        val entity = SelectEntity(
            key = 20, name = "Display language", objectId = "display_language",
            options = listOf("Deutsch", "English", "Русский"),
            getState = current, setState = { current.value = it }
        )
        val list = entity.handleMessage(listEntitiesRequest { }).toList().single() as ListEntitiesSelectResponse
        assertEquals(listOf("Deutsch", "English", "Русский"), list.optionsList)
        assertEquals("display_language", list.objectId)

        entity.handleMessage(selectCommandRequest { key = 20; state = "Русский" }).toList()
        assertEquals("Русский", current.value)
        entity.handleMessage(selectCommandRequest { key = 20; state = "Klingon" }).toList()
        assertEquals("Русский", current.value)

        val s = entity.subscribe().first() as SelectStateResponse
        assertEquals("Русский", s.state)
        assertEquals(false, s.missingState)
    }

    @Test
    fun text_announces_limits_and_checks_them() = runTest {
        val current = MutableStateFlow("")
        val entity = TextEntity(
            key = 30, name = "Media title", objectId = "media_title",
            maxLength = 8, pattern = "[a-zA-Zä ]*", mode = TextMode.TEXT_MODE_TEXT,
            getState = current, setState = { current.value = it }
        )
        val list = entity.handleMessage(listEntitiesRequest { }).toList().single() as ListEntitiesTextResponse
        assertEquals(0, list.minLength)
        assertEquals(8, list.maxLength)
        assertEquals("[a-zA-Zä ]*", list.pattern)
        assertEquals(TextMode.TEXT_MODE_TEXT, list.mode)

        entity.handleMessage(textCommandRequest { key = 30; state = "Hallo" }).toList()
        assertEquals("Hallo", current.value)
        // 9 bytes in UTF-8 (ä = 2 bytes) is over the limit of 8.
        entity.handleMessage(textCommandRequest { key = 30; state = "Hälloooo" }).toList()
        entity.handleMessage(textCommandRequest { key = 30; state = "123" }).toList()
        assertEquals("Hallo", current.value)
        assertEquals("Hallo", (entity.subscribe().first() as TextStateResponse).state)
    }

    @Test
    fun button_presses_and_has_no_state() = runTest {
        var presses = 0
        val entity = ButtonEntity(
            key = 40, name = "Restart", objectId = "restart", deviceClass = "restart",
            entityCategory = EntityCategory.ENTITY_CATEGORY_CONFIG
        ) { presses++ }
        val list = entity.handleMessage(listEntitiesRequest { }).toList().single() as ListEntitiesButtonResponse
        assertEquals("restart", list.deviceClass)
        assertEquals(EntityCategory.ENTITY_CATEGORY_CONFIG, list.entityCategory)
        entity.handleMessage(buttonCommandRequest { key = 40 }).toList()
        entity.handleMessage(buttonCommandRequest { key = 41 }).toList()
        assertEquals(1, presses)
        assertTrue(entity.subscribe().toList().isEmpty())
    }

    @Test
    fun event_announces_types_and_emits_only_known_ones() = runTest {
        val entity = EventEntity(key = 50, name = "Confirm answer", objectId = "confirm_answer", eventTypes = listOf("yes", "no"))
        val list = entity.handleMessage(listEntitiesRequest { }).toList().single() as ListEntitiesEventResponse
        assertEquals(listOf("yes", "no"), list.eventTypesList)
        assertEquals("confirm_answer", list.objectId)

        val received = async { entity.subscribe().first() as EventResponse }
        yield()
        assertEquals(false, entity.trigger("maybe"))
        assertEquals(true, entity.trigger("no"))
        val event = received.await()
        assertEquals(50, event.key)
        assertEquals("no", event.eventType)
    }

    @Test
    fun sensors_report_values_and_missing_states() = runTest {
        val value = MutableStateFlow<Float?>(null)
        val sensor = SensorEntity(
            key = 60, name = "Next timer", objectId = "next_timer", unitOfMeasurement = "s",
            accuracyDecimals = 0, deviceClass = "duration", stateClass = SensorStateClass.STATE_CLASS_MEASUREMENT,
            getState = value
        )
        val list = sensor.handleMessage(listEntitiesRequest { }).toList().single() as ListEntitiesSensorResponse
        assertEquals("s", list.unitOfMeasurement)
        assertEquals(0, list.accuracyDecimals)
        assertEquals("duration", list.deviceClass)
        assertEquals(SensorStateClass.STATE_CLASS_MEASUREMENT, list.stateClass)
        assertTrue((sensor.subscribe().first() as SensorStateResponse).missingState)
        value.value = 90f
        val s = sensor.subscribe().first() as SensorStateResponse
        assertEquals(90f, s.state)
        assertEquals(false, s.missingState)

        val text = MutableStateFlow<String?>("idle")
        val textSensor = TextSensorEntity(key = 61, name = "Status", objectId = "status", getState = text)
        val tl = textSensor.handleMessage(listEntitiesRequest { }).toList().single() as ListEntitiesTextSensorResponse
        assertEquals("status", tl.objectId)
        assertEquals("idle", (textSensor.subscribe().first() as TextSensorStateResponse).state)
        text.value = null
        assertTrue((textSensor.subscribe().first() as TextSensorStateResponse).missingState)
    }
}
