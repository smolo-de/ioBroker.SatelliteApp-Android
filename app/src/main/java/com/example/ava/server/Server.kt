package com.example.ava.server

import com.example.ava.utils.acceptAsync
import com.google.protobuf.MessageLite
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.net.InetSocketAddress
import java.nio.channels.AsynchronousServerSocketChannel
import java.nio.channels.AsynchronousSocketChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

const val DEFAULT_SERVER_PORT = 6053

class ServerException(message: String?, cause: Throwable? = null) :
    Throwable(message, cause)

/** Identifies one client connection for the lifetime of the server. Never reused. */
@JvmInline
value class ClientId(val value: Int) {
    override fun toString() = "client#$value"
}

sealed interface ServerEvent {
    val client: ClientId
}

/** A client connected. [remoteAddress] is "host:port" of the peer, if known. */
data class ClientConnected(
    override val client: ClientId,
    val remoteAddress: String? = null
) : ServerEvent

/** A client is gone (closed by the peer, by [Server.disconnect], by an error, or by [Server.close]). */
data class ClientDisconnected(override val client: ClientId) : ServerEvent

/** A message from a client. For one client, messages arrive in the order they were sent. */
data class ClientMessage(override val client: ClientId, val message: MessageLite) : ServerEvent

interface Server : AutoCloseable {
    /** The clients connected right now. */
    val clients: StateFlow<Set<ClientId>>

    /**
     * Starts listening and returns the events of all clients. Any number of clients is served
     * concurrently; per client, [ClientConnected] comes first, then its messages in order, then
     * [ClientDisconnected]. Failing to listen (port in use …) ends the flow with a [ServerException].
     * The server stops when the collection of the flow is cancelled.
     */
    fun start(port: Int = DEFAULT_SERVER_PORT): Flow<ServerEvent>

    /**
     * Queues [message] for [client] and returns without waiting for the network. A client that is
     * gone is ignored. A client that does not read (its queue overflows) is disconnected, so a slow
     * or dead client never blocks the others.
     */
    suspend fun send(client: ClientId, message: MessageLite)

    /** Closes the connection of [client] once the messages already queued for it are written. */
    fun disconnect(client: ClientId)
}

/**
 * [Server] over [AsynchronousServerSocketChannel]: one reader and one writer coroutine per client,
 * each client with its own bounded send queue.
 *
 * @param outboxCapacity messages that may wait for one client before it counts as dead
 * @param disconnectGraceMs how long [disconnect] waits for the queued messages to be written
 */
class ServerImpl(
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val outboxCapacity: Int = DEFAULT_OUTBOX_CAPACITY,
    private val disconnectGraceMs: Long = DEFAULT_DISCONNECT_GRACE_MS,
) : Server {
    private class Client(
        val id: ClientId,
        val connection: ClientConnection,
        val outbox: Channel<MessageLite>,
    ) {
        val closing = AtomicBoolean(false)

        /** Completed by [disconnect]: the outbox is closed, the writer finishes what is queued. */
        val disconnectRequested = CompletableDeferred<Unit>()
    }

    private val serverRef = AtomicReference<AsynchronousServerSocketChannel?>(null)
    private val connected = ConcurrentHashMap<ClientId, Client>()
    private val nextId = AtomicInteger(0)
    private val closed = AtomicBoolean(false)
    private val timers = CoroutineScope(SupervisorJob() + dispatcher)
    private val _clients = MutableStateFlow<Set<ClientId>>(emptySet())
    override val clients: StateFlow<Set<ClientId>> = _clients.asStateFlow()

    override fun start(port: Int): Flow<ServerEvent> = channelFlow {
        val server = try {
            AsynchronousServerSocketChannel.open().also {
                if (!serverRef.compareAndSet(null, it)) {
                    it.close()
                    error("Server already started")
                }
                it.bind(InetSocketAddress(port))
            }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            serverRef.set(null)
            throw ServerException(e.message, e)
        }
        try {
            while (true) {
                val socket = try {
                    server.acceptAsync()
                } catch (e: Throwable) {
                    if (e is CancellationException) throw e
                    if (closed.get()) break
                    throw ServerException(e.message, e)
                }
                launch { serveClient(socket) }
            }
        } finally {
            runCatching { server.close() }
            serverRef.compareAndSet(server, null)
            connected.values.forEach { it.connection.close() }
        }
    }.flowOn(dispatcher)

    private suspend fun ProducerScope<ServerEvent>.serveClient(socket: AsynchronousSocketChannel) {
        val id = ClientId(nextId.incrementAndGet())
        val remote = runCatching { (socket.remoteAddress as? InetSocketAddress)?.let { "${it.hostString}:${it.port}" } }
            .getOrNull()
        val connection = ClientConnection(socket)
        val client = Client(id, connection, Channel(outboxCapacity))
        connected[id] = client
        _clients.update { it + id }
        Timber.d("Client connected: $id ($remote)")
        send(ClientConnected(id, remote))

        val writer = launch {
            for (message in client.outbox) {
                connection.sendMessage(message)
            }
            // Outbox closed by disconnect(): everything queued is written. End our side gracefully; the reader
            // closes the socket when the peer has closed its side (or the grace timer of disconnect() does).
            connection.shutdownOutput()
        }
        try {
            connection.readMessages().collect { send(ClientMessage(id, it)) }
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            // A protocol error (encrypted client, garbage) ends this client only.
            Timber.w(e, "Client $id: closing after read error")
        } finally {
            // A peer may end its side right after a DisconnectRequest, before that message was handled: give the
            // handler a moment to answer, and the writer the time to send the answer, before closing.
            if (currentCoroutineContext().isActive) {
                withContext(NonCancellable) {
                    if (withTimeoutOrNull(PEER_END_LINGER_MS) { client.disconnectRequested.await() } != null) {
                        withTimeoutOrNull(disconnectGraceMs) { writer.join() }
                    }
                }
            }
            connected.remove(id)
            _clients.update { it - id }
            client.outbox.cancel()
            writer.cancel()
            connection.close()
            Timber.d("Client disconnected: $id")
            withContext(NonCancellable) {
                // The collector may be gone already (server stopping): then nobody needs the event.
                trySend(ClientDisconnected(id))
            }
        }
    }

    override suspend fun send(client: ClientId, message: MessageLite) {
        val target = connected[client] ?: return
        if (target.closing.get()) return
        val result = target.outbox.trySend(message)
        if (result.isFailure && !result.isClosed) {
            Timber.w("Client $client does not read, its queue is full: disconnecting")
            target.closing.set(true)
            target.outbox.close()
            target.connection.close()
        }
    }

    override fun disconnect(client: ClientId) {
        val target = connected[client] ?: return
        if (!target.closing.compareAndSet(false, true)) return
        // Let the writer drain what is queued (e.g. a DisconnectResponse), then it ends the connection.
        target.outbox.close()
        target.disconnectRequested.complete(Unit)
        // A writer stuck on a peer that does not read must not keep the connection forever.
        timers.launch {
            delay(disconnectGraceMs)
            target.connection.close()
        }
    }

    override fun close() {
        closed.set(true)
        timers.cancel()
        serverRef.getAndSet(null)?.close()
        connected.values.forEach { it.connection.close() }
    }

    companion object {
        const val DEFAULT_OUTBOX_CAPACITY = 2048
        const val DEFAULT_DISCONNECT_GRACE_MS = 2000L

        /** After the peer ended its side: how long a [disconnect] (the answer to its goodbye) may still come. */
        const val PEER_END_LINGER_MS = 250L
    }
}
