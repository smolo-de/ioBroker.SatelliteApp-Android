package com.example.ava

import com.example.ava.esphome.EspHomeDevice
import com.example.ava.esphome.buildDeviceInfo
import com.example.ava.esphome.voiceassistant.VoiceAssistant
import com.example.ava.server.ServerImpl
import com.example.ava.stubs.StubVoiceInput
import com.example.ava.stubs.StubVoiceOutput
import com.example.ava.support.freePort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.test.assertTrue

/**
 * After a `DisconnectRequest` the device answers and ends the connection gracefully: the client reads the
 * `DisconnectResponse` and then end of stream, never a reset — whether it closes its own side right after asking
 * (as ioBroker.assistant's voice client: write, then `socket.end()`) or waits for the device.
 */
class GracefulDisconnectTest {
    private val uncaught = java.util.concurrent.CopyOnWriteArrayList<Throwable>()
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + kotlinx.coroutines.CoroutineExceptionHandler { _, e -> uncaught += e }
    )
    private val port = freePort()
    private val device = EspHomeDevice(
        coroutineContext = scope.coroutineContext,
        port = port,
        server = ServerImpl(),
        deviceInfo = buildDeviceInfo("Test", "02:00:00:00:00:02", "JVM", "test", "app.iobsat.satellite", "0.0.0"),
        voiceAssistant = VoiceAssistant(scope.coroutineContext, StubVoiceInput(), StubVoiceOutput()),
    ).also { it.start() }

    @After
    fun tearDown() {
        device.close()
        scope.cancel()
        Thread.sleep(100)
        assertTrue(uncaught.isEmpty(), "Uncaught: " + uncaught.joinToString("\n") { it.stackTraceToString() })
    }

    /** HelloRequest{client_info="t", api 1.10}, then DisconnectRequest (empty), as plaintext frames. */
    private val helloAndBye = byteArrayOf(
        0, 7, 1, 0x0A, 1, 't'.code.toByte(), 0x10, 1, 0x18, 10,
        0, 0, 5,
    )

    /** Message types of the plaintext frames in [bytes]. */
    private fun types(bytes: ByteArray): List<Int> {
        val out = mutableListOf<Int>()
        var i = 0
        fun varint(): Int {
            var v = 0; var shift = 0
            while (true) {
                val b = bytes[i++].toInt() and 0xFF
                v = v or ((b and 0x7F) shl shift)
                if (b and 0x80 == 0) return v
                shift += 7
            }
        }
        while (i < bytes.size) {
            check(bytes[i++].toInt() == 0) { "bad preamble" }
            val len = varint()
            out += varint()
            i += len
        }
        return out
    }

    private fun exchange(closeOwnSideFirst: Boolean): List<Int> = Socket().use { s ->
        s.connect(InetSocketAddress("127.0.0.1", port), 5000)
        s.soTimeout = 5000
        s.getOutputStream().apply { write(helloAndBye); flush() }
        if (closeOwnSideFirst) s.shutdownOutput()
        val all = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (true) {
            val n = s.getInputStream().read(buf) // a reset would throw here
            if (n < 0) break
            all.write(buf, 0, n)
        }
        types(all.toByteArray())
    }

    @Test
    fun the_answer_then_end_of_stream_when_the_client_closes_right_after_asking() = runBlocking {
        repeat(20) {
            val types = exchange(closeOwnSideFirst = true)
            assertTrue(types.contains(6), "no DisconnectResponse in $types (round $it)")
        }
        withTimeout(5000) { device.sessions.first { it.isEmpty() } }
        Unit
    }

    @Test
    fun the_answer_then_end_of_stream_when_the_client_waits_for_the_device() = runBlocking {
        repeat(20) {
            val types = exchange(closeOwnSideFirst = false)
            assertTrue(types.last() == 6, "DisconnectResponse is not the last message: $types (round $it)")
        }
        withTimeout(5000) { device.sessions.first { it.isEmpty() } }
        Unit
    }
}
