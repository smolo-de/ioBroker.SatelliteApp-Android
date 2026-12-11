package com.example.ava

import com.example.ava.esphome.ESPHOME_VERSION
import com.example.ava.esphome.VOICE_FEATURE_FLAGS
import com.example.ava.esphome.buildDeviceInfo
import com.example.ava.esphome.nodeName
import com.example.ava.esphome.services.ArgType
import com.example.ava.esphome.services.HomeAssistantEventSender
import com.example.ava.esphome.services.ServiceArg
import com.example.ava.esphome.services.ServiceCall
import com.example.ava.esphome.services.UserService
import com.example.ava.esphome.services.UserServiceRegistry
import com.example.ava.esphome.services.fnv1Hash
import com.example.ava.server.ClientId
import com.example.esphomeproto.api.ExecuteServiceArgument
import com.example.esphomeproto.api.HomeassistantActionRequest
import com.example.esphomeproto.api.executeServiceArgument
import com.example.esphomeproto.api.executeServiceRequest
import com.google.protobuf.CodedOutputStream
import com.google.protobuf.MessageLite
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ServicesAndIdentityTest {
    @Test
    fun fnv1_matches_esphome() {
        assertEquals(0x811c9dc5.toInt(), fnv1Hash(""))
        assertEquals(0x050c5d7e, fnv1Hash("a"))
        assertEquals(0x31f0b262, fnv1Hash("foobar"))
    }

    @Test
    fun registry_rejects_duplicates_and_ignores_unknown_keys() = runTest {
        val registry = UserServiceRegistry()
        registry.register(UserService("tile_clear", listOf(ServiceArg("page", ArgType.INT))) {})
        assertFailsWith<IllegalArgumentException> {
            registry.register(UserService("tile_clear", emptyList()) {})
        }
        assertFalse(registry.execute(executeServiceRequest { key = 1 }))
        assertTrue(registry.execute(executeServiceRequest { key = fnv1Hash("tile_clear") }))
        assertEquals(1, registry.listEntities().size)
    }

    @Test
    fun unpacked_arrays_and_legacy_ints_decode() {
        // Write ExecuteServiceArgument by hand, unpacked, as google-protobuf JS does for [packed=false].
        val bytes = ByteArrayOutputStream()
        CodedOutputStream.newInstance(bytes).apply {
            writeInt32(2, 99) // legacy_int only
            writeSInt32(7, -1)
            writeSInt32(7, 5)
            writeFloat(8, 0.5f)
            writeFloat(8, -1f)
            writeBool(6, true)
            flush()
        }
        val arg = ExecuteServiceArgument.parseFrom(bytes.toByteArray())
        val call = ServiceCall.decode(
            listOf(
                ServiceArg("i", ArgType.INT), ServiceArg("missing", ArgType.STRING)
            ), listOf(arg)
        )
        assertEquals(99, call.int("i"))
        assertEquals("", call.string("missing"))
        assertEquals(listOf(-1, 5), arg.intArrayList)
        assertEquals(listOf(0.5f, -1f), arg.floatArrayList)
        assertEquals(listOf(true), arg.boolArrayList)

        val arrays = ServiceCall.decode(
            listOf(ServiceArg("is", ArgType.INT_ARRAY), ServiceArg("fs", ArgType.FLOAT_ARRAY)),
            listOf(arg, arg)
        )
        assertEquals(listOf(-1, 5), arrays.ints("is"))
        assertEquals(listOf(0.5f, -1f), arrays.floats("fs"))
        // Wrong type requested → zero value.
        assertEquals(0, arrays.int("fs"))
        assertEquals(false, ServiceCall.decode(listOf(ServiceArg("b", ArgType.BOOL)), listOf(executeServiceArgument { })).bool("b"))
    }

    @Test
    fun events_go_to_all_targets() = runTest {
        val sent = mutableListOf<Pair<ClientId, MessageLite>>()
        val sender = HomeAssistantEventSender(
            targets = { listOf(ClientId(1), ClientId(3)) },
            send = { c, m -> sent += c to m }
        )
        sender.fire("esphome.screen_lock", mapOf("locked" to "1", "failed" to "0"))
        assertEquals(listOf(ClientId(1), ClientId(3)), sent.map { it.first })
        val msg = sent[0].second as HomeassistantActionRequest
        assertEquals("esphome.screen_lock", msg.service)
        assertTrue(msg.isEvent)
        assertEquals(listOf("locked" to "1", "failed" to "0"), msg.dataList.map { it.key to it.value })
    }

    @Test
    fun node_name_is_slug_plus_mac_suffix() {
        assertEquals("android-voice-assistant-ddeeff", nodeName("Android Voice Assistant", "AA:BB:CC:DD:EE:FF"))
        assertEquals("k-che-ddeeff", nodeName("Küche", "aa:bb:cc:dd:ee:ff"))
        assertEquals("satellite-ddeeff", nodeName("Кухня", "aabbccddeeff"))
        val long = nodeName("A very very long name for a wall tablet", "AA:BB:CC:DD:EE:FF")
        assertTrue(long.length <= 31, long)
        assertTrue(long.endsWith("-ddeeff"))
    }

    @Test
    fun device_info_has_what_the_adapters_read() {
        val info = buildDeviceInfo("Küche", "AA:BB:CC:DD:EE:FF", "SM-T510", "samsung", "app.iobsat.satellite", "1.2.3")
        assertEquals("k-che-ddeeff", info.name)
        assertEquals("Küche", info.friendlyName)
        assertEquals("AA:BB:CC:DD:EE:FF", info.macAddress)
        assertEquals("SM-T510", info.model)
        assertEquals("samsung", info.manufacturer)
        assertEquals(ESPHOME_VERSION, info.esphomeVersion)
        assertEquals("app.iobsat.satellite", info.projectName)
        assertEquals("1.2.3", info.projectVersion)
        // voice (1) | api audio (4) | timers (8) | announce (16) | start conversation (32)
        assertEquals(1 or 4 or 8 or 16 or 32, info.voiceAssistantFeatureFlags)
        assertEquals(VOICE_FEATURE_FLAGS, info.voiceAssistantFeatureFlags)
    }
}
