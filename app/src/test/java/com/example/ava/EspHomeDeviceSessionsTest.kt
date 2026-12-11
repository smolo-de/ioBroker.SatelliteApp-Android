@file:Suppress("DEPRECATION")

package com.example.ava

import com.example.ava.esphome.Connected
import com.example.ava.esphome.Disconnected
import com.example.ava.esphome.EspHomeDevice
import com.example.ava.esphome.buildDeviceInfo
import com.example.ava.esphome.entities.Entity
import com.example.ava.esphome.entities.EventEntity
import com.example.ava.esphome.entities.SensorEntity
import com.example.ava.esphome.entities.SwitchEntity
import com.example.ava.esphome.services.ArgType
import com.example.ava.esphome.services.ServiceArg
import com.example.ava.esphome.services.ServiceCall
import com.example.ava.esphome.services.UserService
import com.example.ava.esphome.services.UserServiceRegistry
import com.example.ava.esphome.services.fnv1Hash
import com.example.ava.esphome.voiceassistant.Listening
import com.example.ava.esphome.voiceassistant.VoiceAssistant
import com.example.ava.server.ServerImpl
import com.example.ava.stubs.StubLogger
import com.example.ava.stubs.StubVoiceInput
import com.example.ava.stubs.StubVoiceOutput
import com.example.ava.support.TestApiClient
import com.example.ava.support.freePort
import com.example.esphomeproto.api.AuthenticationResponse
import com.example.esphomeproto.api.DeviceInfoResponse
import com.example.esphomeproto.api.DisconnectResponse
import com.example.esphomeproto.api.EventResponse
import com.example.esphomeproto.api.HelloResponse
import com.example.esphomeproto.api.HomeassistantActionRequest
import com.example.esphomeproto.api.ListEntitiesDoneResponse
import com.example.esphomeproto.api.ListEntitiesServicesResponse
import com.example.esphomeproto.api.ListEntitiesSwitchResponse
import com.example.esphomeproto.api.LogLevel
import com.example.esphomeproto.api.PingResponse
import com.example.esphomeproto.api.SensorStateResponse
import com.example.esphomeproto.api.ServiceArgType
import com.example.esphomeproto.api.SubscribeLogsResponse
import com.example.esphomeproto.api.SwitchStateResponse
import com.example.esphomeproto.api.VoiceAssistantConfigurationResponse
import com.example.esphomeproto.api.VoiceAssistantEvent
import com.example.esphomeproto.api.VoiceAssistantRequest
import com.example.esphomeproto.api.authenticationRequest
import com.example.esphomeproto.api.deviceInfoRequest
import com.example.esphomeproto.api.disconnectRequest
import com.example.esphomeproto.api.executeServiceArgument
import com.example.esphomeproto.api.executeServiceRequest
import com.example.esphomeproto.api.getTimeResponse
import com.example.esphomeproto.api.listEntitiesRequest
import com.example.esphomeproto.api.pingRequest
import com.example.esphomeproto.api.subscribeHomeAssistantStatesRequest
import com.example.esphomeproto.api.subscribeHomeassistantServicesRequest
import com.example.esphomeproto.api.subscribeLogsRequest
import com.example.esphomeproto.api.subscribeLogsResponse
import com.example.esphomeproto.api.subscribeStatesRequest
import com.example.esphomeproto.api.subscribeVoiceAssistantRequest
import com.example.esphomeproto.api.switchCommandRequest
import com.example.esphomeproto.api.voiceAssistantConfigurationRequest
import com.example.esphomeproto.api.voiceAssistantEventResponse
import com.google.protobuf.ByteString
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EspHomeDeviceSessionsTest {
    /** Uncaught coroutine exceptions of the code under test fail the test. */
    private val uncaught = java.util.concurrent.CopyOnWriteArrayList<Throwable>()
    private val handler = kotlinx.coroutines.CoroutineExceptionHandler { _, e -> uncaught += e }
    private val context = SupervisorJob() + Dispatchers.Default + handler
    private val clients = mutableListOf<TestApiClient>()
    private var device: EspHomeDevice? = null
    private val port = freePort()

    @After
    fun tearDown() {
        clients.forEach { it.close() }
        device?.close()
        context.cancel()
        Thread.sleep(100)
        assertTrue(uncaught.isEmpty(), "Uncaught: " + uncaught.joinToString("\n") { it.stackTraceToString() })
    }

    private fun startDevice(
        entities: List<Entity> = emptyList(),
        services: UserServiceRegistry = UserServiceRegistry(),
        logger: StubLogger? = null,
    ): EspHomeDevice = EspHomeDevice(
        coroutineContext = context,
        port = port,
        server = ServerImpl(),
        deviceInfo = buildDeviceInfo(
            friendlyName = "Test Tablet",
            macAddress = "AA:BB:CC:DD:EE:FF",
            model = "Model",
            manufacturer = "Maker",
            projectName = "app.iobsat.satellite",
            projectVersion = "1.0"
        ),
        voiceAssistant = VoiceAssistant(context, StubVoiceInput(), StubVoiceOutput()),
        logger = logger,
        entities = entities,
        serviceRegistry = services,
    ).also {
        device = it
        it.start()
    }

    private suspend fun connect(info: String? = null) = TestApiClient.connect(port).also {
        clients += it
        if (info != null) {
            it.hello(info)
            it.expect<HelloResponse>()
        }
    }

    private suspend fun <T> StateFlow<T>.await(predicate: (T) -> Boolean): T =
        withTimeout(5000) { first(predicate) }

    @Test
    fun two_clients_at_once_get_their_own_replies() = runBlocking<Unit> {
        val device = startDevice()
        val a = connect()
        val b = connect()
        a.hello("ioBroker.assistant")
        b.hello("ioBroker.satellite-display")
        assertEquals("test-tablet-ddeeff", a.expect<HelloResponse>().name)
        assertEquals("test-tablet-ddeeff", b.expect<HelloResponse>().name)

        // Both clients authenticate the plain-text way and get an answer.
        a.send(authenticationRequest { password = "" })
        b.send(authenticationRequest { })
        assertFalse(a.expect<AuthenticationResponse>().invalidPassword)
        assertFalse(b.expect<AuthenticationResponse>().invalidPassword)

        b.send(deviceInfoRequest { })
        val info = b.expect<DeviceInfoResponse>()
        assertEquals("Test Tablet", info.friendlyName)
        assertTrue(a.drain(200).none { it is DeviceInfoResponse })

        // An unsolicited GetTimeResponse is ignored quietly, the session goes on.
        a.send(getTimeResponse { epochSeconds = 1 })
        a.send(pingRequest { })
        a.expect<PingResponse>()

        val sessions = device.sessions.await { it.size == 2 }
        assertEquals(listOf("ioBroker.assistant", "ioBroker.satellite-display"), sessions.map { it.clientInfo })
        assertEquals("1.10", sessions[0].apiVersion)
    }

    @Test
    fun states_are_replayed_on_subscribe_and_fanned_out() = runBlocking<Unit> {
        val switchState = MutableStateFlow(true)
        val sensorState = MutableStateFlow<Float?>(null)
        val device = startDevice(
            entities = listOf(
                SwitchEntity(key = 1, name = "Mute", objectId = "mute", getState = switchState) { switchState.value = it },
                SensorEntity(key = 2, name = "Next timer", objectId = "next_timer", getState = sensorState),
            )
        )
        val a = connect("ioBroker.assistant")
        val b = connect("Home Assistant")
        val c = connect("probe")

        // Like ioBroker.assistant: list first, then subscribe (id 20).
        a.send(listEntitiesRequest { })
        a.expect<ListEntitiesSwitchResponse>()
        a.expect<ListEntitiesDoneResponse>()
        a.send(subscribeStatesRequest { })
        assertTrue(a.expect<SwitchStateResponse>().state)
        assertTrue(a.expect<SensorStateResponse>().missingState)

        // A command from one client changes the state for every subscriber.
        b.send(subscribeHomeAssistantStatesRequest { }) // id 38, Ava's original trigger
        assertTrue(b.expect<SwitchStateResponse>().state)
        b.send(switchCommandRequest { key = 1; state = false })
        assertFalse(a.expect<SwitchStateResponse>().state)
        assertFalse(b.expect<SwitchStateResponse>().state)

        sensorState.value = 42f
        assertEquals(42f, a.expect<SensorStateResponse> { !it.missingState }.state)
        assertEquals(42f, b.expect<SensorStateResponse> { !it.missingState }.state)

        // A late subscriber gets the current state first.
        val d = connect("late")
        d.send(subscribeStatesRequest { })
        assertFalse(d.expect<SwitchStateResponse>().state)
        assertEquals(42f, d.expect<SensorStateResponse>().state)

        // A client that never subscribed gets no states.
        assertTrue(c.drain(300).none { it is SwitchStateResponse || it is SensorStateResponse })
        assertEquals(3, device.sessions.value.count { it.statesSubscribed })
    }

    @Test
    fun voice_session_is_the_latest_subscriber_and_others_never_disturb_it() = runBlocking<Unit> {
        val device = startDevice()
        val voice = device.voiceAssistant
        val assistant = connect("ioBroker.assistant")
        assistant.send(subscribeVoiceAssistantRequest { subscribe = true; flags = 1 })
        device.state.await { it == Connected }
        voice.state.await { it == Connected }

        // A display client and a discovery probe come and go: the voice pipeline stays.
        val display = connect("ioBroker.satellite-display")
        display.send(listEntitiesRequest { })
        display.expect<ListEntitiesDoneResponse>()
        val probe = connect("ioBroker.assistant (search)")
        probe.send(deviceInfoRequest { })
        probe.expect<DeviceInfoResponse>()
        probe.send(disconnectRequest { })
        probe.expect<DisconnectResponse>()
        probe.awaitClosed()
        device.sessions.await { it.size == 2 }
        assertEquals(Connected, voice.state.value)
        assertEquals(Connected, device.state.value)

        // Voice messages go to the voice session only.
        voice.wakeAssistant()
        assertTrue(assistant.expect<VoiceAssistantRequest>().start)
        voice.state.await { it == Listening }
        assertTrue(display.drain(300).none { it is VoiceAssistantRequest })

        // Voice messages from a non-voice session are ignored.
        display.send(voiceAssistantEventResponse { eventType = VoiceAssistantEvent.VOICE_ASSISTANT_RUN_END })
        display.send(pingRequest { })
        display.expect<PingResponse>()
        assertEquals(Listening, voice.state.value)
        assistant.send(voiceAssistantEventResponse { eventType = VoiceAssistantEvent.VOICE_ASSISTANT_RUN_END })
        voice.state.await { it == Connected }

        // The configuration is answered to whoever asks.
        display.send(voiceAssistantConfigurationRequest { })
        display.expect<VoiceAssistantConfigurationResponse>()

        // The display client dropping leaves the voice session alone.
        display.close()
        device.sessions.await { it.size == 1 }
        assertEquals(Connected, voice.state.value)

        // A newer subscriber takes the voice session over.
        val second = connect("ioBroker.assistant (restarted)")
        second.send(subscribeVoiceAssistantRequest { subscribe = true })
        device.sessions.await { s -> s.any { it.clientInfo == "ioBroker.assistant (restarted)" && it.isVoiceSession } }
        assertEquals(1, device.sessions.value.count { it.isVoiceSession })
        voice.wakeAssistant()
        assertTrue(second.expect<VoiceAssistantRequest>().start)
        assertTrue(assistant.drain(300).none { it is VoiceAssistantRequest })

        // It drops: the voice pipeline is disconnected.
        second.close()
        voice.state.await { it == Disconnected }
        device.state.await { it == Disconnected }
        assertTrue(device.sessions.value.none { it.isVoiceSession })
    }

    @Test
    fun unsubscribing_ends_the_voice_session() = runBlocking<Unit> {
        val device = startDevice()
        val a = connect("a")
        val b = connect("b")
        a.send(subscribeVoiceAssistantRequest { subscribe = true })
        device.voiceAssistant.state.await { it == Connected }
        // Unsubscribing from a client that is not the voice session changes nothing.
        b.send(subscribeVoiceAssistantRequest { subscribe = false })
        b.send(pingRequest { }); b.expect<PingResponse>()
        assertEquals(Connected, device.voiceAssistant.state.value)
        a.send(subscribeVoiceAssistantRequest { subscribe = false })
        device.voiceAssistant.state.await { it == Disconnected }
        device.state.await { it == Disconnected }
    }

    @Test
    fun actions_are_announced_and_dispatched_with_every_argument_type() = runBlocking<Unit> {
        val calls = kotlinx.coroutines.channels.Channel<ServiceCall>(10)
        val registry = UserServiceRegistry()
        val allArgs = listOf(
            ServiceArg("b", ArgType.BOOL),
            ServiceArg("i", ArgType.INT),
            ServiceArg("f", ArgType.FLOAT),
            ServiceArg("s", ArgType.STRING),
            ServiceArg("bs", ArgType.BOOL_ARRAY),
            ServiceArg("is", ArgType.INT_ARRAY),
            ServiceArg("fs", ArgType.FLOAT_ARRAY),
            ServiceArg("ss", ArgType.STRING_ARRAY),
        )
        registry.register(UserService("all_types", allArgs) { calls.send(it) })
        registry.register(UserService("explode", emptyList()) { error("boom") })
        startDevice(services = registry)
        val client = connect("ioBroker.satellite-display")

        client.send(listEntitiesRequest { })
        val listed = mutableListOf<ListEntitiesServicesResponse>()
        withTimeout(5000) {
            while (true) {
                when (val m = client.next()) {
                    is ListEntitiesServicesResponse -> listed += m
                    is ListEntitiesDoneResponse -> break
                    null -> error("closed")
                    else -> {}
                }
            }
        }
        assertEquals(listOf("all_types", "explode"), listed.map { it.name })
        val announced = listed[0]
        assertEquals(fnv1Hash("all_types"), announced.key)
        assertEquals(allArgs.map { it.name }, announced.argsList.map { it.name })
        assertEquals(
            listOf(
                ServiceArgType.SERVICE_ARG_TYPE_BOOL, ServiceArgType.SERVICE_ARG_TYPE_INT,
                ServiceArgType.SERVICE_ARG_TYPE_FLOAT, ServiceArgType.SERVICE_ARG_TYPE_STRING,
                ServiceArgType.SERVICE_ARG_TYPE_BOOL_ARRAY, ServiceArgType.SERVICE_ARG_TYPE_INT_ARRAY,
                ServiceArgType.SERVICE_ARG_TYPE_FLOAT_ARRAY, ServiceArgType.SERVICE_ARG_TYPE_STRING_ARRAY,
            ),
            announced.argsList.map { it.type }
        )

        // Encoded like @2colors/esphome-native-api: int_ and legacy_int both set.
        client.send(executeServiceRequest {
            key = announced.key
            args += executeServiceArgument { bool = true }
            args += executeServiceArgument { int = -7; legacyInt = -7 }
            args += executeServiceArgument { float = 2.5f }
            args += executeServiceArgument { string = "Wohnzimmer" }
            args += executeServiceArgument { boolArray += listOf(true, false) }
            args += executeServiceArgument { intArray += listOf(1, -2, 3) }
            args += executeServiceArgument { floatArray += listOf(1.5f, 2.5f) }
            args += executeServiceArgument { stringArray += listOf("x", "y") }
        })
        val call = withTimeout(5000) { calls.receive() }
        assertEquals(true, call.bool("b"))
        assertEquals(-7, call.int("i"))
        assertEquals(2.5f, call.float("f"))
        assertEquals("Wohnzimmer", call.string("s"))
        assertEquals(listOf(true, false), call.bools("bs"))
        assertEquals(listOf(1, -2, 3), call.ints("is"))
        assertContentEquals(listOf(1.5f, 2.5f), call.floats("fs"))
        assertEquals(listOf("x", "y"), call.strings("ss"))

        // Legacy encoding (legacy_int only) and missing arguments → zero values.
        client.send(executeServiceRequest {
            key = announced.key
            args += executeServiceArgument { }
            args += executeServiceArgument { legacyInt = 12 }
        })
        val legacy = withTimeout(5000) { calls.receive() }
        assertEquals(12, legacy.int("i"))
        assertEquals("", legacy.string("s"))
        assertEquals(emptyList(), legacy.floats("fs"))

        // A throwing handler and an unknown key leave the connection up.
        client.send(executeServiceRequest { key = fnv1Hash("explode") })
        client.send(executeServiceRequest { key = 12345 })
        client.send(pingRequest { })
        client.expect<PingResponse>()
        assertFalse(client.closedByPeer)
    }

    @Test
    fun events_fan_out_to_subscribed_clients_only() = runBlocking<Unit> {
        val confirm = EventEntity(key = 9, name = "Confirm answer", objectId = "confirm_answer", eventTypes = listOf("yes", "no"))
        val device = startDevice(entities = listOf(confirm))
        val display = connect("ioBroker.satellite-display")
        val second = connect("second display")
        val assistant = connect("ioBroker.assistant")
        display.send(subscribeHomeassistantServicesRequest { })
        second.send(subscribeHomeassistantServicesRequest { })
        assistant.send(subscribeStatesRequest { })
        device.sessions.await { s -> s.count { it.eventsSubscribed } == 2 && s.count { it.statesSubscribed } == 1 }

        device.events.fire("esphome.tile_input", mapOf("page" to "1", "slot" to "2", "input" to "switch", "value" to "1"))
        for (c in listOf(display, second)) {
            val e = c.expect<HomeassistantActionRequest>()
            assertEquals("esphome.tile_input", e.service)
            assertTrue(e.isEvent)
            assertEquals(
                mapOf("page" to "1", "slot" to "2", "input" to "switch", "value" to "1"),
                e.dataList.associate { it.key to it.value }
            )
        }
        assertTrue(assistant.drain(300).none { it is HomeassistantActionRequest })

        // Event entities: no replay on subscribe, a trigger reaches state subscribers.
        assertTrue(confirm.trigger("yes"))
        assertEquals("yes", assistant.expect<EventResponse>().eventType)
        assertFalse(confirm.trigger("maybe"))
        assertTrue(display.drain(200).none { it is EventResponse })
    }

    @Test
    fun a_client_dropping_mid_stream_does_not_disturb_the_others() = runBlocking<Unit> {
        val level = MutableStateFlow<Float?>(0f)
        val device = startDevice(entities = listOf(SensorEntity(key = 3, name = "Level", objectId = "level", getState = level)))
        val a = connect("a")
        val b = connect("b")
        a.send(subscribeStatesRequest { })
        b.send(subscribeStatesRequest { })
        a.expect<SensorStateResponse>()
        b.expect<SensorStateResponse>()

        val writer = launch(Dispatchers.Default) {
            for (i in 1..2000) {
                level.value = i.toFloat()
                if (i % 100 == 0) delay(2)
            }
        }
        delay(20)
        a.close() // gone mid-stream, without a goodbye
        writer.join()
        b.expect<SensorStateResponse>(timeoutMs = 10_000) { it.state == 2000f }
        device.sessions.await { it.size == 1 }
        b.send(pingRequest { })
        b.expect<PingResponse>()
    }

    @Test
    fun disconnect_request_is_answered_then_closed() = runBlocking<Unit> {
        val device = startDevice()
        val a = connect("a")
        val b = connect("b")
        a.send(disconnectRequest { })
        a.expect<DisconnectResponse>()
        a.awaitClosed()
        device.sessions.await { it.size == 1 }
        b.send(pingRequest { })
        b.expect<PingResponse>()
    }

    @Test
    fun log_lines_follow_the_level_of_each_session() = runBlocking<Unit> {
        val logger = StubLogger()
        val device = startDevice(logger = logger)
        val debug = connect("debug")
        val errors = connect("errors")
        debug.send(subscribeLogsRequest { this.level = LogLevel.LOG_LEVEL_DEBUG })
        errors.send(subscribeLogsRequest { this.level = LogLevel.LOG_LEVEL_ERROR })
        logger.level.await { it == LogLevel.LOG_LEVEL_DEBUG }
        // WP5: both sessions must have their level before a line is emitted. Waiting for the logger level (the
        // highest one, the debug session's) said nothing about the errors session, and a fixed delay is a race.
        device.sessions.await { list -> list.count { it.logLevel != LogLevel.LOG_LEVEL_NONE } == 2 }

        logger.lines.emit(subscribeLogsResponse { level = LogLevel.LOG_LEVEL_INFO; message = ByteString.copyFromUtf8("info") })
        logger.lines.emit(subscribeLogsResponse { level = LogLevel.LOG_LEVEL_ERROR; message = ByteString.copyFromUtf8("error") })
        assertEquals("info", debug.expect<SubscribeLogsResponse>().message.toStringUtf8())
        assertEquals("error", debug.expect<SubscribeLogsResponse>().message.toStringUtf8())
        assertEquals("error", errors.expect<SubscribeLogsResponse>().message.toStringUtf8())
        assertTrue(errors.drain(200).none { it is SubscribeLogsResponse })

        debug.close()
        logger.level.await { it == LogLevel.LOG_LEVEL_ERROR }
    }
}
