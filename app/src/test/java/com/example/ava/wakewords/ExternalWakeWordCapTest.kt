package com.example.ava.wakewords

import com.example.ava.support.WakeWordServer
import com.example.ava.support.wakeWordAssetDir
import com.example.ava.wakewords.external.ExternalWakeWordOffer
import com.example.ava.wakewords.external.ExternalWakeWordStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * WP5: any LAN client can offer wake word URLs, so the store keeps at most 16 models; to make room the oldest stored
 * model that is not active goes, and when every stored model is active the new one is refused.
 */
class ExternalWakeWordCapTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val id = "new_word"
    private val model: ByteArray = File(wakeWordAssetDir(), "hey_bro.tflite").readBytes()
    private val manifest = """{"type":"micro","wake_word":"New","model":"$id.tflite","micro":{"probability_cutoff":0.9,"sliding_window_size":5}}"""
        .encodeToByteArray()

    private fun server() = WakeWordServer(mapOf("/w/$id.json" to manifest, "/w/$id.tflite" to model))

    private fun offer(server: WakeWordServer) = ExternalWakeWordOffer(
        id, "New", listOf("de"), "micro", model.size, ExternalWakeWordStore.sha256(model), server.url("/w/$id.json"),
    )

    /** [count] stored models `old_00` … with increasing file times (`old_00` the oldest). */
    private fun prefill(dir: File, count: Int): List<String> {
        dir.mkdirs()
        val base = 1_700_000_000_000L
        return (0 until count).map { i ->
            val name = "old_%02d".format(i)
            File(dir, "$name.tflite").apply { writeBytes(model); setLastModified(base + i * 60_000L) }
            File(dir, "$name.json").writeText("""{"type":"micro","wake_word":"Old $i","model":"$name.tflite"}""")
            name
        }
    }

    private fun storedIds(dir: File) =
        dir.listFiles { f -> f.name.endsWith(".tflite") }.orEmpty().map { it.name.removeSuffix(".tflite") }.toSet()

    private fun store(dir: File, active: Set<String>) =
        ExternalWakeWordStore(dir, dispatcher = Dispatchers.IO, active = { active })

    @Test
    fun below_the_cap_nothing_is_removed() = runBlocking {
        val dir = File(tmp.root, "ext")
        val old = prefill(dir, ExternalWakeWordStore.MAX_STORED - 1)
        server().use { server ->
            val store = store(dir, emptySet())
            store.offer(listOf(offer(server)))
            assertTrue(store.install(id))
        }
        assertEquals(old.toSet() + id, storedIds(dir))
    }

    @Test
    fun a_full_store_removes_the_oldest_model_that_is_not_active() = runBlocking {
        val dir = File(tmp.root, "ext")
        val old = prefill(dir, ExternalWakeWordStore.MAX_STORED)
        server().use { server ->
            // the two oldest are the active wake words
            val store = store(dir, setOf(old[0], old[1]))
            store.offer(listOf(offer(server)))
            assertTrue(store.install(id))
        }
        val ids = storedIds(dir)
        assertEquals(ExternalWakeWordStore.MAX_STORED, ids.size)
        assertTrue(id in ids)
        assertTrue(old[0] in ids && old[1] in ids, "active ones kept")
        assertFalse(old[2] in ids, "the oldest inactive one is removed")
        assertFalse(File(dir, "${old[2]}.json").exists(), "with its manifest")
        assertTrue(old.drop(3).all { it in ids })
    }

    @Test
    fun a_store_of_only_active_models_refuses_a_new_one() = runBlocking {
        val dir = File(tmp.root, "ext")
        val old = prefill(dir, 3)
        server().use { server ->
            val store = ExternalWakeWordStore(dir, dispatcher = Dispatchers.IO, active = { old.toSet() }, maxStored = 3)
            store.offer(listOf(offer(server)))
            assertFalse(store.install(id))
        }
        assertEquals(old.toSet(), storedIds(dir))
        assertFalse(File(dir, "$id.json").exists())
    }

    @Test
    fun an_already_stored_model_needs_no_room() = runBlocking {
        val dir = File(tmp.root, "ext")
        val old = prefill(dir, ExternalWakeWordStore.MAX_STORED)
        val store = store(dir, emptySet())
        assertTrue(store.install(old[5]))
        assertEquals(old.toSet(), storedIds(dir))
    }
}
