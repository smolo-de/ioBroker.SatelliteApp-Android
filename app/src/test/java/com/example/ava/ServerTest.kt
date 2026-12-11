package com.example.ava

import com.example.ava.server.ClientConnected
import com.example.ava.server.ClientDisconnected
import com.example.ava.server.ClientId
import com.example.ava.server.ClientMessage
import com.example.ava.server.ServerEvent
import com.example.ava.server.ServerException
import com.example.ava.server.ServerImpl
import com.example.ava.support.TestApiClient
import com.example.ava.support.freePort
import com.example.esphomeproto.api.HelloRequest
import com.example.esphomeproto.api.PingResponse
import com.example.esphomeproto.api.helloRequest
import com.example.esphomeproto.api.pingResponse
import com.example.esphomeproto.api.subscribeLogsResponse
import com.google.protobuf.ByteString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import java.net.ServerSocket
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ServerTest {
    /** Uncaught coroutine exceptions of the code under test fail the test. */
    private val uncaught = java.util.concurrent.CopyOnWriteArrayList<Throwable>()
    private val handler = kotlinx.coroutines.CoroutineExceptionHandler { _, e -> uncaught += e }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + handler)
    private val clients = mutableListOf<TestApiClient>()

    @After
    fun tearDown() {
        clients.forEach { it.close() }
        scope.cancel()
        Thread.sleep(100)
        assertTrue(uncaught.isEmpty(), "Uncaught: " + uncaught.joinToString("\n") { it.stackTraceToString() })
    }

    private suspend fun connect(port: Int) = TestApiClient.connect(port).also { clients += it }

    /** Starts [server] and returns the channel its events go to. */
    private fun startServer(server: ServerImpl, port: Int): Channel<ServerEvent> {
        val events = Channel<ServerEvent>(Channel.UNLIMITED)
        scope.launch { server.start(port).collect { events.send(it) } }
        return events
    }

    private suspend inline fun <reified T : ServerEvent> Channel<ServerEvent>.expect(
        crossinline predicate: (T) -> Boolean = { true }
    ): T = withTimeout(5000) {
        while (true) {
            val e = receive()
            if (e is T && predicate(e)) return@withTimeout e
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

    @Test
    fun serves_two_clients_concurrently_in_order_per_client() = runBlocking<Unit> {
        val port = freePort()
        val server = ServerImpl()
        val events = startServer(server, port)

        val a = connect(port)
        val idA = events.expect<ClientConnected>().client
        val b = connect(port)
        val idB = events.expect<ClientConnected>().client
        assertTrue(idA != idB)
        withTimeout(5000) { server.clients.first { it == setOf(idA, idB) } }

        // Interleaved sends from both; per client the order must hold.
        repeat(50) { i ->
            a.send(helloRequest { clientInfo = "a$i" })
            b.send(helloRequest { clientInfo = "b$i" })
        }
        val fromA = mutableListOf<String>()
        val fromB = mutableListOf<String>()
        withTimeout(5000) {
            while (fromA.size < 50 || fromB.size < 50) {
                val e = events.receive()
                if (e is ClientMessage) {
                    val info = (e.message as HelloRequest).clientInfo
                    if (e.client == idA) fromA += info else fromB += info
                }
            }
        }
        assertEquals((0 until 50).map { "a$it" }, fromA)
        assertEquals((0 until 50).map { "b$it" }, fromB)

        // Replies go to the addressed client only.
        server.send(idB, pingResponse { })
        b.expect<PingResponse>()
        assertTrue(a.drain(200).isEmpty())
        server.close()
    }

    @Test
    fun a_client_dropping_does_not_disturb_another() = runBlocking<Unit> {
        val port = freePort()
        val server = ServerImpl()
        val events = startServer(server, port)

        val a = connect(port)
        val idA = events.expect<ClientConnected>().client
        val b = connect(port)
        val idB = events.expect<ClientConnected>().client

        a.close()
        assertEquals(idA, events.expect<ClientDisconnected>().client)
        withTimeout(5000) { server.clients.first { it == setOf(idB) } }

        b.send(helloRequest { clientInfo = "still here" })
        val msg = events.expect<ClientMessage>()
        assertEquals(idB, msg.client)
        server.send(idB, pingResponse { })
        b.expect<PingResponse>()
        // Sending to a client that is gone is a no-op.
        server.send(idA, pingResponse { })
        server.close()
    }

    @Test
    fun a_client_that_does_not_read_is_dropped_without_blocking_others() = runBlocking<Unit> {
        val port = freePort()
        val server = ServerImpl(outboxCapacity = 16)
        val events = startServer(server, port)

        // `stuck` connects and never reads.
        val stuck = connect(port)
        val idStuck = events.expect<ClientConnected>().client
        val ok = connect(port)
        val idOk = events.expect<ClientConnected>().client

        // Big messages, so that the socket buffers fill up quickly.
        val big = subscribeLogsResponse { message = ByteString.copyFrom(ByteArray(64 * 1024)) }
        withTimeout(10_000) {
            var i = 0
            while (idStuck in server.clients.value) {
                server.send(idStuck, big)
                // The other client is served all the time.
                if (i++ % 50 == 0) {
                    server.send(idOk, pingResponse { })
                    ok.expect<PingResponse>()
                }
                if (i % 200 == 0) delay(1)
            }
        }
        assertEquals(idStuck, events.expect<ClientDisconnected>().client)
        server.send(idOk, pingResponse { })
        ok.expect<PingResponse>()
        assertEquals(setOf(idOk), server.clients.value)
        stuck.close()
        server.close()
    }

    @Test
    fun disconnect_writes_queued_messages_first() = runBlocking<Unit> {
        val port = freePort()
        val server = ServerImpl()
        val events = startServer(server, port)
        val a = connect(port)
        val id = events.expect<ClientConnected>().client
        server.send(id, pingResponse { })
        server.disconnect(id)
        a.expect<PingResponse>()
        a.awaitClosed()
        assertEquals(id, events.expect<ClientDisconnected>().client)
        server.close()
    }

    @Test
    fun port_in_use_is_a_server_exception() = runBlocking<Unit> {
        ServerSocket(0).use { taken ->
            val server = ServerImpl()
            val error = runCatching { server.start(taken.localPort).first() }.exceptionOrNull()
            assertIs<ServerException>(error)
        }
    }

    @Test
    fun client_ids_are_unique() {
        assertTrue(ClientId(1) != ClientId(2))
        assertEquals("client#3", ClientId(3).toString())
    }
}
