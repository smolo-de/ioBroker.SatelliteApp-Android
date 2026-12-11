package com.example.ava

import com.example.ava.display.TileSize
import com.example.ava.display.TileType
import com.example.ava.esphome.Connected
import com.example.ava.esphome.Disconnected
import com.example.ava.esphome.EspHomeDevice
import com.example.ava.esphome.buildDeviceInfo
import com.example.ava.esphome.services.UserServiceRegistry
import com.example.ava.esphome.voiceassistant.VoiceAssistant
import com.example.ava.satellite.MemoryKeyValueStore
import com.example.ava.satellite.MonotonicClock
import com.example.ava.satellite.SatelliteInfo
import com.example.ava.satellite.wireSatellite
import com.example.ava.server.ServerImpl
import com.example.ava.stubs.StubVoiceInput
import com.example.ava.stubs.StubVoiceOutput
import com.example.ava.support.FakeDisplaySettingsStore
import com.example.ava.support.freePort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Opt-in interop test (docs/ARCHITECTURE.md §9): the real [EspHomeDevice] with the real display core on localhost against
 * ioBroker.satellite-display's own `lib/satellite.js` and, at the same time, a client doing the
 * handshake of ioBroker.assistant (`tools/interop/satellite-interop.js`).
 *
 * Runs only with `SAT_INTEROP=1`. Needs Node.js on PATH (or `SAT_NODE`) and a clone of
 * ioBroker.satellite-display with its dependencies installed (`npm install --omit=dev`), given as
 * `SAT_DISPLAY_DIR`, or `SAT_REF_DIR` = the folder that contains `satellite-display`.
 */
class SatelliteInteropTest {
    /** Uncaught coroutine exceptions of the code under test fail the test. */
    private val uncaught = java.util.concurrent.CopyOnWriteArrayList<Throwable>()
    private val handler = kotlinx.coroutines.CoroutineExceptionHandler { _, e -> uncaught += e }
    private val context = SupervisorJob() + Dispatchers.Default + handler
    private var device: EspHomeDevice? = null
    private var process: Process? = null

    @After
    fun tearDown() {
        process?.destroyForcibly()
        device?.close()
        context.cancel()
        Thread.sleep(100)
        assertTrue(uncaught.isEmpty(), "Uncaught: " + uncaught.joinToString("\n") { it.stackTraceToString() })
    }

    /** The six actions satellite-display requires (TILE_ACTIONS of lib/satellite.js). */
    private val requiredActions = listOf("tile_set", "tile_value", "tile_text", "tile_state", "tile_history", "tile_clear")

    @Test
    fun satellite_display_and_assistant_handshake_against_the_real_device() = runBlocking<Unit> {
        assumeTrue("SAT_INTEROP is not 1: interop test skipped", System.getenv("SAT_INTEROP") == "1")
        val displayDir = displayDir()
        assumeTrue(
            "satellite-display clone not found (set SAT_DISPLAY_DIR or SAT_REF_DIR; needs lib/satellite.js " +
                    "and node_modules/@2colors/esphome-native-api): interop test skipped",
            displayDir != null
        )
        val script = findScript()
        assumeTrue("tools/interop/satellite-interop.js not found: interop test skipped", script != null)
        val node = System.getenv("SAT_NODE") ?: "node"

        // The device as the app builds it: Ava's device plus the real display core (WP3 glue).
        val registry = UserServiceRegistry()
        val port = freePort()
        val device = EspHomeDevice(
            coroutineContext = context,
            port = port,
            server = ServerImpl(),
            deviceInfo = buildDeviceInfo("Interop Tablet", "02:00:00:AB:CD:EF", "JVM", "test", "app.iobsat.satellite", "0.0.0"),
            voiceAssistant = VoiceAssistant(context, StubVoiceInput(), StubVoiceOutput()),
            entities = emptyList(),
            serviceRegistry = registry,
        ).also { device = it }
        val satellite = wireSatellite(
            device = device,
            parentContext = context,
            store = MemoryKeyValueStore(),
            clock = MonotonicClock,
            displaySettings = FakeDisplaySettingsStore(),
            offerOverlayAsk = false,
            info = SatelliteInfo("Interop Tablet", "interop-tablet-abcdef", port, "0.0.0", 0),
            restart = {},
        )
        val display = satellite.state.display
        device.start()

        val pb = ProcessBuilder(node, script!!.absolutePath).redirectErrorStream(true)
        pb.environment()["SAT_PORT"] = port.toString()
        pb.environment()["SAT_DISPLAY_DIR"] = displayDir!!.absolutePath
        val proc = pb.start().also { process = it }
        val lines = Channel<String>(Channel.UNLIMITED)
        val output = StringBuffer()
        Thread {
            proc.inputStream.bufferedReader().forEachLine { output.appendLine(it); lines.trySend(it) }
            lines.close()
        }.apply { isDaemon = true }.start()

        suspend fun awaitStep(step: String): String = withTimeout(30_000) {
            for (line in lines) {
                if (line.contains("\"step\":\"fail\"")) fail("Interop script failed: $line\n$output")
                if (line.contains("\"step\":\"$step\"")) return@withTimeout line
            }
            fail("Interop script ended before step $step:\n$output")
        }

        val info = awaitStep("device-info")
        assertTrue(info.contains("\"name\":\"interop-tablet-abcdef\""), info)
        assertTrue(info.contains("\"voiceFlags\":61"), info)
        awaitStep("voice-ready")
        withTimeout(5000) { device.state.first { it == Connected } }

        // satellite-display sees the real actions of the display core, overlay_ask only with the experimental setting.
        val ready = awaitStep("display-ready")
        for (name in requiredActions + listOf("lock_config", "lock_set", "display_brightness", "overlay_text", "page_title")) {
            assertTrue(ready.contains("\"name\":\"$name\""), "$name missing: $ready")
        }
        assertFalse(ready.contains("\"name\":\"overlay_ask\""), ready)
        awaitStep("called")

        // The calls of the adapter, in its own encoding, end up on the board.
        val board = withTimeout(10_000) {
            display.pageTitles.first { it[1] == "Wohnen" }
            display.board.value
        }
        board.tile(1, 2)!!.let {
            assertEquals(TileType.VALUE, it.type); assertEquals(TileSize.S, it.size)
            assertEquals(0, it.col); assertEquals(1, it.row)
            assertEquals("Wohnzimmer", it.label); assertEquals("°C", it.unit); assertEquals("thermometer", it.icon)
            assertEquals(1, it.decimals); assertEquals(-10.5f, it.min); assertEquals(40f, it.max)
            assertEquals(21.5f, it.value)
        }
        assertEquals("Hallo Welt", board.tile(1, 3)!!.text)
        board.tile(1, 4)!!.let { assertEquals(TileType.SWITCH, it.type); assertTrue(it.on) }
        assertContentEquals(listOf(1.5f, -2f, 3.25f), board.tile(1, 5)!!.history)
        assertTrue(board.tilesOf(4).isEmpty(), "page 4 was cleared")
        assertEquals(listOf(1), board.usedPages)

        // Both clients are connected; the assistant-like one is the voice session.
        val sessions = withTimeout(5000) { device.sessions.first { s -> s.size == 2 && s.any { it.eventsSubscribed } } }
        assertEquals("ioBroker.assistant", sessions.single { it.isVoiceSession }.clientInfo)
        assertEquals("ioBroker.satellite-display", sessions.single { it.eventsSubscribed }.clientInfo)

        // A touch on the screen: the switch goes off at once and the adapter gets esphome.tile_input.
        display.toggle(1, 4)
        assertFalse(display.board.value.tile(1, 4)!!.on)
        val input = awaitStep("input")
        assertTrue(
            input.contains("\"page\":1") && input.contains("\"slot\":4") && input.contains("\"input\":\"switch\"") &&
                    input.contains("\"value\":0"),
            input
        )
        awaitStep("voice-alive")
        assertTrue(proc.waitFor(10, TimeUnit.SECONDS), "interop script did not exit")
        assertEquals(0, proc.exitValue(), output.toString())
        println("Interop script output:\n$output")
        // The script said goodbye on both connections: the sessions and the voice session are gone.
        withTimeout(5000) { device.sessions.first { it.isEmpty() } }
        withTimeout(5000) { device.state.first { it == Disconnected } }
        satellite.close()
    }

    private fun displayDir(): File? {
        val candidates = listOfNotNull(
            System.getenv("SAT_DISPLAY_DIR")?.let { File(it) },
            System.getenv("SAT_REF_DIR")?.let { File(it, "satellite-display") },
        )
        return candidates.firstOrNull {
            File(it, "lib/satellite.js").isFile &&
                    File(it, "node_modules/@2colors/esphome-native-api/package.json").isFile
        }
    }

    private fun findScript(): File? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            val f = File(dir, "tools/interop/satellite-interop.js")
            if (f.isFile) return f
            dir = dir.parentFile
        }
        return null
    }
}
