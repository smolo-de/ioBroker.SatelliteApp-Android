package com.example.ava.support

import com.example.esphomeproto.AsynchronousCodedChannel
import com.example.esphomeproto.api.helloRequest
import com.google.protobuf.MessageLite
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.nio.channels.AsynchronousSocketChannel
import java.util.concurrent.TimeUnit

/** A free TCP port on localhost (closed again, so there is a tiny race; fine for tests). */
fun freePort(): Int = ServerSocket(0).use { it.localPort }

/**
 * A minimal ESPHome native API client over a real localhost socket, for tests.
 * Every received message goes to [received]; [expect] waits for one of a type.
 */
class TestApiClient private constructor(
    private val socket: AsynchronousSocketChannel
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val channel = AsynchronousCodedChannel(socket)
    private val received = Channel<MessageLite>(Channel.UNLIMITED)

    /** Every message taken from the stream while waiting in [expect], in order. */
    val seen = mutableListOf<MessageLite>()

    /** True once the server closed the connection (EOF or error on read). */
    @Volatile
    var closedByPeer = false
        private set

    init {
        scope.launch {
            try {
                while (true) received.send(channel.readMessage())
            } catch (_: Throwable) {
                closedByPeer = true
                received.close()
            }
        }
    }

    suspend fun send(message: MessageLite) = channel.writeMessage(message)

    suspend fun hello(clientInfo: String) = send(helloRequest {
        this.clientInfo = clientInfo
        apiVersionMajor = 1
        apiVersionMinor = 10
    })

    /** Received but not yet taken by [expect]. */
    val pending = ArrayDeque<MessageLite>()

    /**
     * Waits for the first message of type [T] that matches [predicate], looking at [pending] messages
     * first. Messages that do not match stay pending for a later [expect], so the order in which
     * unrelated messages arrive does not matter.
     */
    suspend inline fun <reified T : MessageLite> expect(
        timeoutMs: Long = 5000,
        crossinline predicate: (T) -> Boolean = { true }
    ): T {
        val match = pending.firstOrNull { it is T && predicate(it) }
        if (match != null) {
            pending.remove(match)
            return match as T
        }
        return withTimeout(timeoutMs) {
            while (true) {
                val m = receive()
                    ?: error("Connection closed while waiting for ${T::class.simpleName}; seen ${seen.map { it.javaClass.simpleName }}")
                if (m is T && predicate(m)) return@withTimeout m
                pending.addLast(m)
            }
            @Suppress("UNREACHABLE_CODE")
            error("unreachable")
        }
    }

    /** Next message from the socket (not from [pending]), or null when the connection is closed. */
    suspend fun receive(): MessageLite? {
        val r = received.receiveCatching()
        return r.getOrNull()?.also { seen += it }
    }

    /** Next message, pending ones first, or null when the connection is closed. */
    suspend fun next(): MessageLite? = pending.removeFirstOrNull() ?: receive()

    /** Returns the pending messages plus what arrives within [ms]. */
    suspend fun drain(ms: Long): List<MessageLite> {
        val out = mutableListOf<MessageLite>()
        while (pending.isNotEmpty()) out += pending.removeFirst()
        withTimeoutOrNull(ms) {
            while (true) out += receive() ?: break
        }
        return out
    }

    /** Waits until the server closed the connection. */
    suspend fun awaitClosed(timeoutMs: Long = 5000) = withTimeout(timeoutMs) {
        while (receive() != null) { /* skip */ }
    }

    override fun close() {
        runCatching { socket.close() }
        scope.cancel()
    }

    companion object {
        /** Connects, retrying while the server is not listening yet. */
        suspend fun connect(port: Int, timeoutMs: Long = 5000): TestApiClient = withTimeout(timeoutMs) {
            while (true) {
                val socket = AsynchronousSocketChannel.open()
                try {
                    socket.connect(InetSocketAddress("127.0.0.1", port)).get(2, TimeUnit.SECONDS)
                    return@withTimeout TestApiClient(socket)
                } catch (_: Exception) {
                    runCatching { socket.close() }
                    delay(50)
                }
            }
            @Suppress("UNREACHABLE_CODE")
            error("unreachable")
        }
    }
}
