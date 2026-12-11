package com.example.ava.wakewords

import com.example.ava.esphome.voiceassistant.VoiceAssistant
import com.example.ava.stubs.StubVoiceInput
import com.example.ava.stubs.StubVoiceOutput
import com.example.ava.support.WakeWordServer
import com.example.ava.support.wakeWordAssetDir
import com.example.ava.wakewords.external.ExternalWakeWordOffer
import com.example.ava.wakewords.external.ExternalWakeWordStore
import com.example.ava.wakewords.external.ModelRejected
import com.example.ava.wakewords.models.Micro
import com.example.ava.wakewords.models.WakeWord
import com.example.ava.wakewords.models.WakeWordWithId
import com.example.esphomeproto.api.VoiceAssistantConfigurationResponse
import com.example.esphomeproto.api.voiceAssistantConfigurationRequest
import com.example.esphomeproto.api.voiceAssistantExternalWakeWord
import com.example.esphomeproto.api.voiceAssistantSetConfiguration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket
import java.nio.ByteBuffer
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The external wake word flow of ioBroker.assistant (`requestWakeWordConfig` / `setWakeWords` in
 * `src/lib/voice/esphome.ts`, the files of `src/lib/voice/wakeWords.ts`) against a local HTTP server.
 */
class ExternalWakeWordsTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val id = "hey_test_1a2b3c4d"
    private val model: ByteArray = File(wakeWordAssetDir(), "hey_bro.tflite").readBytes()
    private val sha = ExternalWakeWordStore.sha256(model)

    /** The JSON as `prepareWakeWord` of the adapter writes it. */
    private val manifest = """
        {
          "type": "micro",
          "wake_word": "Hey Test",
          "model": "$id.tflite",
          "trained_languages": ["de"],
          "version": 2,
          "micro": { "probability_cutoff": 0.97, "sliding_window_size": 5, "feature_step_size": 10 },
          "extra": "ignored"
        }
    """.trimIndent().encodeToByteArray()

    private fun server(modelBytes: ByteArray = model, json: ByteArray = manifest) = WakeWordServer(
        mapOf("/wakeword/$id.json" to json, "/wakeword/$id.tflite" to modelBytes)
    )

    private fun offer(server: WakeWordServer, size: Int = model.size, hash: String = sha, url: String? = null) =
        ExternalWakeWordOffer(
            id = id, phrase = "Hey Test", languages = listOf("de"), modelType = "micro",
            size = size, sha256 = hash, url = url ?: server.url("/wakeword/$id.json"),
        )

    private fun store(dir: File = File(tmp.root, "external"), check: (ByteArray) -> Unit = {}) =
        ExternalWakeWordStore(dir, checkModel = check, dispatcher = Dispatchers.IO)

    // ---- the store -----------------------------------------------------------------------------------------

    @Test
    fun the_offer_keeps_micro_models_with_a_usable_id_and_each_request_replaces_it() {
        val store = store()
        val ok = ExternalWakeWordOffer("a_1", "A", emptyList(), "micro", 1, "", "http://h/a_1.json")
        store.offer(
            listOf(
                ok,
                ok.copy(id = "oww_model", modelType = "openWakeWord"),
                ok.copy(id = "../evil"),
                ok.copy(id = "Upper"),
            )
        )
        assertEquals(listOf("a_1"), store.offered().map { it.id })
        store.offer(emptyList())
        assertEquals(emptyList(), store.offered())
    }

    @Test
    fun the_model_is_taken_from_the_folder_of_the_manifest_without_query_and_fragment() {
        assertEquals(
            "http://10.0.0.5:8099/wakeword/x_1.tflite",
            ExternalWakeWordStore.modelUrl("http://10.0.0.5:8099/wakeword/x_1.json?token=abc#frag", "x_1"),
        )
    }

    @Test
    fun activation_downloads_manifest_and_model_and_stores_both() = runBlocking {
        server().use { server ->
            val dir = File(tmp.root, "external")
            val store = store(dir)
            store.offer(listOf(offer(server)))
            assertTrue(store.install(id))
            assertEquals(listOf("/wakeword/$id.json", "/wakeword/$id.tflite"), server.requests)
            assertTrue(File(dir, "$id.tflite").readBytes().contentEquals(model))

            val stored = store.stored().single()
            assertEquals(id, stored.id)
            assertEquals("Hey Test", stored.wakeWord.wake_word)
            assertEquals("$id.tflite", stored.wakeWord.model)
            assertEquals(0.97f, stored.wakeWord.micro.probability_cutoff)
            assertEquals(5, stored.wakeWord.micro.sliding_window_size)
            val buffer = stored.load()
            assertEquals(model.size, buffer.capacity())
            assertTrue(buffer.isDirect)

            // a second activation does not download again
            assertTrue(store.install(id))
            assertEquals(2, server.requests.size)
        }
    }

    @Test
    fun a_hash_mismatch_stores_nothing() = runBlocking {
        server().use { server ->
            val store = store()
            store.offer(listOf(offer(server, hash = "0".repeat(64))))
            assertFalse(store.install(id))
            assertEquals(emptyList(), store.stored())
            assertEquals(emptyList(), File(tmp.root, "external").listFiles().orEmpty().toList())
        }
    }

    @Test
    fun a_size_mismatch_stores_nothing() = runBlocking {
        server().use { server ->
            val store = store()
            store.offer(listOf(offer(server, size = model.size + 1)))
            assertFalse(store.install(id))
            assertEquals(emptyList(), store.stored())
        }
    }

    @Test
    fun a_file_that_is_not_a_model_stores_nothing() = runBlocking {
        val junk = "not a model at all, but long enough".encodeToByteArray()
        server(modelBytes = junk).use { server ->
            val store = store()
            store.offer(listOf(offer(server, size = junk.size, hash = ExternalWakeWordStore.sha256(junk))))
            assertFalse(store.install(id))
            assertEquals(emptyList(), store.stored())
        }
    }

    @Test
    fun a_model_the_check_rejects_stores_nothing() = runBlocking {
        server().use { server ->
            val store = store(check = { throw ModelRejected("input [1, 16, 96]") })
            store.offer(listOf(offer(server)))
            assertFalse(store.install(id))
            assertEquals(emptyList(), store.stored())
        }
    }

    @Test
    fun a_manifest_of_another_model_type_stores_nothing() = runBlocking {
        val oww = String(manifest).replace("\"micro\",", "\"openWakeWord\",").encodeToByteArray()
        server(json = oww).use { server ->
            val store = store()
            store.offer(listOf(offer(server)))
            assertFalse(store.install(id))
        }
    }

    @Test
    fun an_unreachable_server_fails_quietly() = runBlocking {
        val port = ServerSocket(0).use { it.localPort } // free, nobody listens
        val store = store()
        store.offer(
            listOf(
                ExternalWakeWordOffer(id, "Hey Test", emptyList(), "micro", model.size, sha, "http://127.0.0.1:$port/wakeword/$id.json")
            )
        )
        assertFalse(store.install(id))
        assertEquals(emptyList(), store.stored())
    }

    @Test
    fun a_word_that_is_not_offered_is_not_installed() = runBlocking {
        assertFalse(store().install(id))
    }

    @Test
    fun a_stored_model_survives_a_restart_without_the_offer() = runBlocking {
        val dir = File(tmp.root, "external")
        server().use { server ->
            val store = store(dir)
            store.offer(listOf(offer(server)))
            assertTrue(store.install(id))
        }
        val again = store(dir)
        assertEquals(listOf(id), again.stored().map { it.id })
        assertTrue(again.install(id)) // stored: no offer and no server needed
        assertEquals(model.size, again.stored().single().load().capacity())
    }

    // ---- through the voice assistant, as the adapter drives it ---------------------------------------------

    /** The bundled words plus the downloaded ones, as `DeviceBuilder` lists them. */
    private class Input(private val store: ExternalWakeWordStore, active: List<String>) : StubVoiceInput() {
        val local = listOf(fakeWord("iobroker", "ioBroker"), fakeWord("hey_bro", "Hey Bro"))
        override suspend fun getAvailableWakeWords() = local + store.stored()
        override val activeWakeWords = com.example.ava.stubs.stubSettingState(active)
    }

    private fun <T> withAssistant(store: ExternalWakeWordStore, active: List<String>, block: suspend (VoiceAssistant, Input) -> T): T =
        runBlocking {
            val input = Input(store, active)
            val assistant = VoiceAssistant(coroutineContext, input, StubVoiceOutput(), externalWakeWords = store)
            try {
                block(assistant, input)
            } finally {
                assistant.close()
            }
        }

    private fun request(server: WakeWordServer?, hash: String = sha) = voiceAssistantConfigurationRequest {
        if (server != null) externalWakeWords += voiceAssistantExternalWakeWord {
            id = this@ExternalWakeWordsTest.id
            wakeWord = "Hey Test"
            trainedLanguages += "de"
            modelType = "micro"
            modelSize = model.size
            modelHash = hash
            url = server.url("/wakeword/${this@ExternalWakeWordsTest.id}.json")
        }
    }

    private fun VoiceAssistantConfigurationResponse.ids() = availableWakeWordsList.map { it.id }

    @Test
    fun the_offer_is_listed_activation_downloads_it_and_the_answer_confirms_it() {
        server().use { server ->
            val store = store()
            withAssistant(store, listOf("iobroker")) { assistant, input ->
                val first = assistant.configurationResponse(request(server))
                assertEquals(listOf("iobroker", "hey_bro", id), first.ids())
                val offered = first.availableWakeWordsList.last()
                assertEquals("Hey Test", offered.wakeWord)
                assertEquals(listOf("de"), offered.trainedLanguagesList)
                assertEquals(2, first.maxActiveWakeWords)
                assertTrue(server.requests.isEmpty(), "nothing is downloaded before activation")

                assistant.handleMessage(voiceAssistantSetConfiguration { activeWakeWords += listOf("iobroker", id) })
                assertEquals(listOf("iobroker", id), input.activeWakeWords.get())

                // the read-back of the adapter: listed once (stored now), and active
                val second = assistant.configurationResponse(request(server))
                assertEquals(listOf("iobroker", "hey_bro", id), second.ids())
                assertEquals(listOf("iobroker", id), second.activeWakeWordsList)
            }
        }
    }

    @Test
    fun a_failed_download_keeps_the_previous_selection() {
        server().use { server ->
            withAssistant(store(), listOf("iobroker", "hey_bro")) { assistant, input ->
                assistant.configurationResponse(request(server, hash = "f".repeat(64)))
                // as activateWakeWord of the adapter: the new word replaces one of the same slot
                assistant.handleMessage(voiceAssistantSetConfiguration { activeWakeWords += listOf("iobroker", id) })
                assertEquals(listOf("iobroker", "hey_bro"), input.activeWakeWords.get())
                assertEquals(listOf("iobroker", "hey_bro"), assistant.configurationResponse(request(server)).activeWakeWordsList)
            }
        }
    }

    @Test
    fun an_unreachable_media_server_keeps_the_previous_selection() {
        val dead = server().also { it.close() }
        withAssistant(store(), listOf("iobroker")) { assistant, input ->
            assistant.configurationResponse(request(dead))
            assistant.handleMessage(voiceAssistantSetConfiguration { activeWakeWords += id })
            assertEquals(listOf("iobroker"), input.activeWakeWords.get())
        }
    }

    @Test
    fun after_a_restart_the_stored_word_is_available_without_an_offer() {
        val dir = File(tmp.root, "external")
        server().use { server ->
            withAssistant(store(dir), listOf("iobroker")) { assistant, _ ->
                assistant.configurationResponse(request(server))
                assistant.handleMessage(voiceAssistantSetConfiguration { activeWakeWords += id })
            }
        }
        // new process: new store on the same files, the adapter has deleted the upload (no offer)
        withAssistant(store(dir), listOf(id)) { assistant, input ->
            val answer = assistant.configurationResponse(request(null))
            assertEquals(listOf("iobroker", "hey_bro", id), answer.ids())
            assertEquals(listOf(id), answer.activeWakeWordsList)
            assertEquals(model.size, input.getAvailableWakeWords().last().load().capacity())
        }
    }

    companion object {
        fun fakeWord(id: String, phrase: String) = WakeWordWithId(
            id, WakeWord("micro", phrase, "$id.tflite", Micro(0.97f, 5), trained_languages = listOf("de"))
        ) { ByteBuffer.allocateDirect(8) }
    }
}
