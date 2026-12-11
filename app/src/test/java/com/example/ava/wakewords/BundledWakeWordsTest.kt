package com.example.ava.wakewords

import com.example.ava.settings.MicrophoneSettings
import com.example.ava.settings.SettingsSerializer
import com.example.ava.settings.SettingsStoreImpl
import com.example.ava.support.wakeWordAssetDir
import com.example.ava.wakewords.models.WakeWord
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The bundled ioBroker wake words as Ava's `AssetWakeWordProvider` and `MicroWakeWord` read them. The instrumented
 * detection test (`androidTest/.../MicroWakeWordTest.kt`) needs a device; this checks on the JVM what can be checked:
 * manifest, model file, the model's input tensor.
 */
class BundledWakeWordsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun the_three_manifests_parse_as_ava_parses_them_and_point_at_their_models() {
        val dir = wakeWordAssetDir()
        val expected = mapOf("iobroker" to "ioBroker", "hey_bro" to "Hey Bro", "alisa" to "Alisa")
        assertEquals(expected.keys.toList(), IOBROKER_WAKE_WORDS)
        for ((id, phrase) in expected) {
            // AssetWakeWordProvider: Json.decodeFromStream<WakeWord>, id = file name, model next to the manifest
            val wakeWord = Json.decodeFromString(WakeWord.serializer(), File(dir, "$id.json").readText())
            assertEquals("micro", wakeWord.type, id)
            assertEquals(phrase, wakeWord.wake_word)
            assertEquals("$id.tflite", wakeWord.model)
            assertTrue(wakeWord.micro.probability_cutoff in 0.5f..1f, id)
            assertTrue(wakeWord.micro.sliding_window_size > 0, id)
            assertTrue(wakeWord.trained_languages.isNotEmpty(), id)

            val model = File(dir, wakeWord.model)
            assertTrue(model.isFile, "${model.name} missing")
            val io = TfliteIo.read(model.readBytes())
            // MicroWakeWordModel: a [1, n, 40] feature window in, one quantised probability out
            assertEquals(3, io.input.size, "$id input ${io.input}")
            assertEquals(1, io.input[0])
            assertEquals(40, io.input[2], "$id input ${io.input}")
            assertEquals(1, io.output.fold(1) { a, b -> a * b }, "$id output ${io.output}")
        }
        assertEquals(DEFAULT_WAKE_WORD, "iobroker")
    }

    // ---- the default wake word -----------------------------------------------------------------------------

    @Test
    fun a_fresh_install_starts_with_iobroker_and_an_existing_install_keeps_its_wake_word() {
        assertEquals("iobroker", microphoneDefaults(settingsFileExists = false).wakeWord)
        assertEquals(MicrophoneSettings().wakeWord, microphoneDefaults(settingsFileExists = true).wakeWord)

        // an existing file without "wakeWord" (Ava's okay_nabu, never stored) stays on it
        val existing = SettingsSerializer(MicrophoneSettings.serializer(), microphoneDefaults(true))
        val kept = runBlocking { existing.readFrom(ByteArrayInputStream("""{"muted":true}""".toByteArray())) }
        assertEquals("okay_nabu", kept.wakeWord)
        assertEquals(true, kept.muted)

        // a fresh install writes iobroker with its first change, so it stays after the file exists
        val fresh = SettingsSerializer(MicrophoneSettings.serializer(), microphoneDefaults(false))
        val out = ByteArrayOutputStream()
        runBlocking { fresh.writeTo(fresh.defaultValue.copy(muted = true), out) }
        val reread = runBlocking { existing.readFrom(ByteArrayInputStream(out.toByteArray())) }
        assertEquals("iobroker", reread.wakeWord)

        // and a choice the user made is kept
        out.reset()
        runBlocking { fresh.writeTo(fresh.defaultValue.copy(wakeWord = "hey_jarvis"), out) }
        assertEquals("hey_jarvis", runBlocking { existing.readFrom(ByteArrayInputStream(out.toByteArray())) }.wakeWord)
    }

    @Test
    fun the_settings_store_of_a_fresh_install_reports_iobroker_as_active() = runBlocking {
        val file = File(tmp.root, "microphone_settings.json")
        val store = SettingsStoreImpl(microphoneDefaults(file.exists()), { file }, MicrophoneSettings.serializer())
        assertEquals("iobroker", store.get().wakeWord)
    }
}

/** Reads the shapes of the first input and output tensor of a TFLite flatbuffer (schema.fbs), test-only. */
private class TfliteIo(val input: List<Int>, val output: List<Int>) {
    companion object {
        fun read(bytes: ByteArray): TfliteIo {
            require(String(bytes, 4, 4, Charsets.ISO_8859_1) == "TFL3") { "not a TFLite model" }
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            fun field(table: Int, index: Int): Int {
                val vtable = table - b.getInt(table)
                val offset = 4 + 2 * index
                if (offset >= b.getShort(vtable).toInt()) return 0
                val at = b.getShort(vtable + offset).toInt()
                return if (at == 0) 0 else table + at
            }
            fun ref(table: Int, index: Int): Int = field(table, index).let { if (it == 0) 0 else it + b.getInt(it) }
            fun length(vector: Int) = if (vector == 0) 0 else b.getInt(vector)
            fun tableAt(vector: Int, k: Int) = (vector + 4 + 4 * k).let { it + b.getInt(it) }
            fun intAt(vector: Int, k: Int) = b.getInt(vector + 4 + 4 * k)

            val model = b.getInt(0)
            val subgraph = tableAt(ref(model, 2), 0)          // Model.subgraphs[0]
            val tensors = ref(subgraph, 0)                     // SubGraph.tensors
            fun shapeOf(list: Int): List<Int> {
                val tensor = tableAt(tensors, intAt(list, 0))
                val shape = ref(tensor, 0)                     // Tensor.shape
                return (0 until length(shape)).map { intAt(shape, it) }
            }
            return TfliteIo(shapeOf(ref(subgraph, 1)), shapeOf(ref(subgraph, 2)))
        }
    }
}
