package com.example.ava.esphome

import android.Manifest
import androidx.annotation.RequiresPermission
import com.example.ava.esphome.entities.Entity
import com.example.ava.esphome.logger.Logger
import com.example.ava.esphome.services.HomeAssistantEventSender
import com.example.ava.esphome.services.HomeAssistantEvents
import com.example.ava.esphome.services.ServiceRegistry
import com.example.ava.esphome.services.UserServiceRegistry
import com.example.ava.esphome.voiceassistant.VoiceAssistant
import com.example.ava.server.ClientConnected
import com.example.ava.server.ClientDisconnected
import com.example.ava.server.ClientId
import com.example.ava.server.ClientMessage
import com.example.ava.server.DEFAULT_SERVER_PORT
import com.example.ava.server.Server
import com.example.ava.server.ServerException
import com.example.ava.server.ServerImpl
import com.example.esphomeproto.api.AuthenticationRequest
import com.example.esphomeproto.api.DeviceInfoRequest
import com.example.esphomeproto.api.DeviceInfoResponse
import com.example.esphomeproto.api.DisconnectRequest
import com.example.esphomeproto.api.DisconnectResponse
import com.example.esphomeproto.api.ExecuteServiceRequest
import com.example.esphomeproto.api.GetTimeResponse
import com.example.esphomeproto.api.HelloRequest
import com.example.esphomeproto.api.ListEntitiesRequest
import com.example.esphomeproto.api.LogLevel
import com.example.esphomeproto.api.PingRequest
import com.example.esphomeproto.api.PingResponse
import com.example.esphomeproto.api.SubscribeHomeAssistantStatesRequest
import com.example.esphomeproto.api.SubscribeHomeassistantServicesRequest
import com.example.esphomeproto.api.SubscribeLogsRequest
import com.example.esphomeproto.api.SubscribeLogsResponse
import com.example.esphomeproto.api.SubscribeStatesRequest
import com.example.esphomeproto.api.SubscribeVoiceAssistantRequest
import com.example.esphomeproto.api.VoiceAssistantAnnounceRequest
import com.example.esphomeproto.api.VoiceAssistantConfigurationRequest
import com.example.esphomeproto.api.VoiceAssistantEventResponse
import com.example.esphomeproto.api.VoiceAssistantSetConfiguration
import com.example.esphomeproto.api.VoiceAssistantTimerEventResponse
import com.example.esphomeproto.api.authenticationResponse
import com.example.esphomeproto.api.disconnectResponse
import com.example.esphomeproto.api.helloResponse
import com.example.esphomeproto.api.listEntitiesDoneResponse
import com.example.esphomeproto.api.pingResponse
import com.google.protobuf.MessageLite
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.example.ava.logging.AppLog
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.CoroutineContext

interface EspHomeState
data object Connected : EspHomeState
data object Disconnected : EspHomeState
data object Stopped : EspHomeState
data class ServerError(val message: String) : EspHomeState

/** What the device knows about one connected client (for the system page). */
data class SessionInfo(
    val client: ClientId,
    /** "host:port" of the peer, if known. */
    val remoteAddress: String?,
    /** `HelloRequest.client_info`, e.g. "ioBroker.assistant"; "" before Hello. */
    val clientInfo: String,
    /** API version from `HelloRequest`, e.g. "1.10"; "" before Hello. */
    val apiVersion: String,
    val statesSubscribed: Boolean,
    val eventsSubscribed: Boolean,
    /** Sent `SubscribeVoiceAssistantRequest{subscribe=true}` and has not unsubscribed. */
    val voiceSubscribed: Boolean,
    /** This client is the voice session: the voice pipeline talks to it. At most one. */
    val isVoiceSession: Boolean,
    val logLevel: LogLevel,
)

/**
 * The ESPHome device: serves any number of API clients at the same time, one session each
 * (docs/ARCHITECTURE.md §6.1).
 *
 * Routing: replies go to the asking client; entity states to every client that subscribed to
 * states (each gets the current state of every entity first); events ([events]) to every client
 * that subscribed to Home Assistant services; voice messages to the voice session only; log lines
 * to clients with a log level.
 *
 * The voice session is the latest client that sent `SubscribeVoiceAssistantRequest{subscribe=true}`.
 * [VoiceAssistant.onConnected] runs when a voice session appears (or another client takes it over),
 * [VoiceAssistant.onDisconnected] when it unsubscribes or drops. Other clients never touch the
 * voice pipeline; voice messages from them are ignored.
 */
class EspHomeDevice(
    coroutineContext: CoroutineContext,
    private val port: Int = DEFAULT_SERVER_PORT,
    private val server: Server = ServerImpl(),
    private val deviceInfo: DeviceInfoResponse,
    val voiceAssistant: VoiceAssistant,
    private val logger: Logger? = null,
    entities: Iterable<Entity> = emptyList(),
    private val serviceRegistry: UserServiceRegistry = UserServiceRegistry(),
) : AutoCloseable {
    private val entities = entities.toList()
    private val _state = MutableStateFlow<EspHomeState>(Disconnected)

    /** [Connected] while a voice session exists, else [Disconnected] (or [ServerError]). */
    val state = _state.asStateFlow()

    private val _sessions = MutableStateFlow<List<SessionInfo>>(emptyList())

    /** The connected clients, ordered by connection time. */
    val sessions: StateFlow<List<SessionInfo>> = _sessions.asStateFlow()

    /** User-defined actions; register before [start]. */
    val services: ServiceRegistry get() = serviceRegistry

    /** Home Assistant events to every client subscribed to them. */
    val events: HomeAssistantEvents = HomeAssistantEventSender(
        targets = { clientSessions.values.filter { it.eventsSubscribed }.map { it.id } },
        send = { client, message -> sendTo(client, message) }
    )

    private inner class ClientSession(val id: ClientId, val remoteAddress: String?) {
        val inbox = Channel<MessageLite>(Channel.UNLIMITED)

        @Volatile
        var clientInfo = ""

        @Volatile
        var apiVersion = ""

        @Volatile
        var statesJob: Job? = null

        @Volatile
        var eventsSubscribed = false

        @Volatile
        var voiceSubscribed = false

        @Volatile
        var logLevel = LogLevel.LOG_LEVEL_NONE

        fun info() = SessionInfo(
            client = id,
            remoteAddress = remoteAddress,
            clientInfo = clientInfo,
            apiVersion = apiVersion,
            statesSubscribed = statesJob != null,
            eventsSubscribed = eventsSubscribed,
            voiceSubscribed = voiceSubscribed,
            isVoiceSession = voiceSession.value == id,
            logLevel = logLevel,
        )
    }

    private val clientSessions = ConcurrentHashMap<ClientId, ClientSession>()
    private val voiceSession = MutableStateFlow<ClientId?>(null)
    private val voiceMutex = Mutex()

    private val scope = CoroutineScope(
        coroutineContext + Job(coroutineContext.job) + CoroutineName("${this.javaClass.simpleName} Scope")
    )

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun start() {
        startServer()
        voiceAssistant.start()
        listenForVoiceAssistantResponses()
        if (logger != null)
            listenForLogResponses(logger)
    }

    private fun startServer() {
        server.start(port)
            .onEach { event ->
                when (event) {
                    is ClientConnected -> openSession(event.client, event.remoteAddress)
                    is ClientMessage -> clientSessions[event.client]?.inbox?.trySend(event.message)
                    is ClientDisconnected -> clientSessions[event.client]?.inbox?.close()
                }
            }
            .catch { e ->
                if (e !is ServerException) throw e
                _state.value = ServerError(e.message ?: "Unknown error")
            }
            .launchIn(scope)
    }

    /** Each session handles its messages in order in its own coroutine, so a slow one never holds up another. */
    private fun openSession(id: ClientId, remoteAddress: String?) {
        val session = ClientSession(id, remoteAddress)
        clientSessions[id] = session
        publishSessions()
        scope.launch(CoroutineName("Session $id")) {
            try {
                for (message in session.inbox) {
                    handleMessageInternal(session, message)
                }
            } finally {
                withContext(NonCancellable) { closeSession(session) }
            }
        }
    }

    private suspend fun closeSession(session: ClientSession) {
        session.statesJob?.cancel()
        clientSessions.remove(session.id)
        if (scope.isActive) {
            voiceMutex.withLock {
                if (voiceSession.value == session.id) {
                    voiceSession.value = null
                    _state.value = Disconnected
                    voiceAssistant.onDisconnected()
                }
            }
            updateLoggerLevel()
        }
        publishSessions()
    }

    private fun listenForVoiceAssistantResponses() = voiceAssistant.subscribe()
        .onEach { message -> voiceSession.value?.let { sendTo(it, message) } }
        .launchIn(scope)

    private fun listenForLogResponses(logger: Logger) = logger.subscribe()
        .onEach { line ->
            val rank = line.level.rank()
            for (session in clientSessions.values) {
                val level = session.logLevel.rank()
                if (level > 0 && rank <= level) server.send(session.id, line)
            }
        }
        .launchIn(scope)

    private suspend fun handleMessageInternal(session: ClientSession, message: MessageLite) {
        // WP6: the message as text (protobuf-lite reflection) only when someone reads debug lines
        if (AppLog.debugEnabled) Timber.d("Received message from ${session.id}: ${message.javaClass.simpleName} $message")
        try {
            handleMessage(session, message)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // One bad message must not end the session.
            Timber.e(e, "Error handling ${message.javaClass.simpleName} from ${session.id}")
        }
    }

    private suspend fun handleMessage(session: ClientSession, message: MessageLite) {
        when (message) {
            is HelloRequest -> {
                session.clientInfo = message.clientInfo
                session.apiVersion = "${message.apiVersionMajor}.${message.apiVersionMinor}"
                publishSessions()
                sendTo(session.id, helloResponse {
                    name = deviceInfo.name
                    serverInfo = listOf(deviceInfo.projectName, deviceInfo.projectVersion)
                        .filter { it.isNotEmpty() }.joinToString(" ")
                    apiVersionMajor = 1
                    apiVersionMinor = 10
                })
            }

            // Plain-text clients that think in API < 1.12 (ioBroker.assistant always, and
            // @2colors/esphome-native-api for a device that answers Hello with 1.10) wait for this.
            is AuthenticationRequest -> sendTo(session.id, authenticationResponse {
                invalidPassword = false
            })

            is DisconnectRequest -> {
                sendTo(session.id, disconnectResponse { })
                server.disconnect(session.id)
            }

            is DeviceInfoRequest -> sendTo(session.id, deviceInfo)

            is PingRequest -> sendTo(session.id, pingResponse { })

            // Answers to requests we never send (clients send GetTimeResponse unasked): ignore quietly.
            is PingResponse, is GetTimeResponse, is DisconnectResponse -> {}

            is SubscribeLogsRequest -> {
                session.logLevel = message.level
                updateLoggerLevel()
                publishSessions()
            }

            // id 20 is what ESPHome clients send (ioBroker.assistant, Home Assistant); id 38 is
            // Ava's original trigger, kept for Home Assistant.
            is SubscribeStatesRequest,
            is SubscribeHomeAssistantStatesRequest -> subscribeStates(session)

            is SubscribeHomeassistantServicesRequest -> {
                session.eventsSubscribed = true
                publishSessions()
            }

            is ListEntitiesRequest -> {
                for (entity in entities) {
                    entity.handleMessage(message).collect { sendTo(session.id, it) }
                }
                for (service in serviceRegistry.listEntities()) {
                    sendTo(session.id, service)
                }
                sendTo(session.id, listEntitiesDoneResponse { })
            }

            is ExecuteServiceRequest -> serviceRegistry.execute(message)

            is SubscribeVoiceAssistantRequest -> subscribeVoice(session, message.subscribe)

            // Answered to whoever asked, voice session or not.
            is VoiceAssistantConfigurationRequest ->
                sendTo(session.id, voiceAssistant.configurationResponse(message))

            is VoiceAssistantSetConfiguration,
            is VoiceAssistantAnnounceRequest,
            is VoiceAssistantEventResponse,
            is VoiceAssistantTimerEventResponse -> {
                if (voiceSession.value == session.id)
                    voiceAssistant.handleMessage(message)
                else
                    Timber.d("Ignoring ${message.javaClass.simpleName} from ${session.id}: not the voice session")
            }

            else -> {
                for (entity in entities) {
                    entity.handleMessage(message).collect { sendTo(session.id, it) }
                }
            }
        }
    }

    /** Starts the state stream of one client: the current state of every entity, then every change. */
    private fun subscribeStates(session: ClientSession) {
        if (session.statesJob != null) return
        session.statesJob = scope.launch(CoroutineName("States ${session.id}")) {
            entities.map { it.subscribe() }.merge().collect { sendTo(session.id, it) }
        }
        publishSessions()
    }

    private suspend fun subscribeVoice(session: ClientSession, subscribe: Boolean) {
        voiceMutex.withLock {
            session.voiceSubscribed = subscribe
            if (subscribe) {
                val previous = voiceSession.value
                voiceSession.value = session.id
                if (previous != null && previous != session.id)
                    Timber.i("Voice session moves from $previous to ${session.id}")
                _state.value = Connected
                // Also when taking over from another client: whatever ran for that one is reset.
                voiceAssistant.onConnected()
            } else if (voiceSession.value == session.id) {
                voiceSession.value = null
                _state.value = Disconnected
                voiceAssistant.onDisconnected()
            }
        }
        publishSessions()
    }

    // Synchronized: two sessions changing their level at once could otherwise each compute the highest level and the
    // older result be set last (seen as a flaky test: the logger stayed at ERROR with a DEBUG session).
    @Synchronized
    private fun updateLoggerLevel() {
        val logger = logger ?: return
        val highest = clientSessions.values.maxByOrNull { it.logLevel.rank() }?.logLevel
        logger.setLogLevel(highest?.takeIf { it.rank() > 0 } ?: LogLevel.LOG_LEVEL_NONE)
    }

    @Synchronized
    private fun publishSessions() {
        // Copy through the iterator: Kotlin's toList() trusts size(), which a concurrent removal breaks.
        val current = ArrayList<ClientSession>()
        clientSessions.values.forEach { current += it }
        _sessions.value = current.sortedBy { it.id.value }.map { it.info() }
    }

    private suspend fun sendTo(client: ClientId, message: MessageLite) {
        // Don't log sending a log response, it will trigger
        // another log response causing an infinite loop
        // WP6: every microphone chunk passes here while streaming; build the text only when someone reads it
        if (message !is SubscribeLogsResponse && AppLog.debugEnabled) {
            Timber.d("Sending message to $client: ${message.javaClass.simpleName} $message")
        }
        server.send(client, message)
    }

    override fun close() {
        scope.cancel()
        voiceAssistant.close()
        server.close()
    }
}

private fun LogLevel.rank(): Int = if (this == LogLevel.UNRECOGNIZED) 0 else number
