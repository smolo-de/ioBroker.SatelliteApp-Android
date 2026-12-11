package com.example.ava.satellite

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VoiceHistoryStoreTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun entry(id: Long, heard: String = "Anfrage $id") =
        VoiceHistoryEntry(id = id, trigger = VoiceTrigger.BUTTON, heard = heard, answer = "Antwort $id", recordingMs = 1_000, totalMs = 3_000)

    private fun pcm(n: Int) = ByteArray(n) { (it % 7).toByte() }

    @Test
    fun keeps_the_newest_five_and_deletes_the_older_recordings() = runBlocking<Unit> {
        val dir = tmp.newFolder("h")
        val store = VoiceHistoryStore(dir, io = Dispatchers.Unconfined)
        for (i in 1L..7L) store.add(entry(i), pcm(320))
        val ids = store.entries.value.map { it.id }
        assertEquals(listOf(7L, 6L, 5L, 4L, 3L), ids, "newest first, five kept")
        val wavs = dir.listFiles()!!.filter { it.name.endsWith(".wav") }.map { it.name }.toSet()
        assertEquals((3..7).map { "$it.wav" }.toSet(), wavs, "the recordings of 1 and 2 are gone")
    }

    @Test
    fun survives_a_restart_and_drops_a_recording_whose_file_is_gone() = runBlocking<Unit> {
        val dir = tmp.newFolder("h")
        VoiceHistoryStore(dir, io = Dispatchers.Unconfined).apply {
            add(entry(1, heard = "Licht an"), pcm(640))
            add(entry(2), null)
            add(entry(3), pcm(320))
        }
        File(dir, "3.wav").delete()
        val again = VoiceHistoryStore(dir, io = Dispatchers.Unconfined)
        val entries = again.entries.value
        assertEquals(listOf(3L, 2L, 1L), entries.map { it.id })
        assertNull(entries[0].audio, "its file is gone")
        assertNull(entries[1].audio, "never recorded")
        val first = entries[2]
        assertEquals("Licht an", first.heard)
        assertEquals(1_000, first.recordingMs)
        assertNotNull(again.audioFile(first))
    }

    @Test
    fun the_same_start_time_gets_its_own_id_and_clear_removes_everything() = runBlocking<Unit> {
        val dir = tmp.newFolder("h")
        val store = VoiceHistoryStore(dir, io = Dispatchers.Unconfined)
        store.add(entry(5), pcm(10))
        store.add(entry(5), pcm(10))
        assertEquals(listOf(6L, 5L), store.entries.value.map { it.id })
        store.clear()
        assertTrue(store.entries.value.isEmpty())
        assertTrue(dir.listFiles()!!.none { it.name.endsWith(".wav") })
        assertTrue(VoiceHistoryStore(dir).entries.value.isEmpty())
    }

    @Test
    fun a_broken_index_starts_empty() {
        val dir = tmp.newFolder("h")
        File(dir, "history.json").writeText("{ not json")
        assertTrue(VoiceHistoryStore(dir).entries.value.isEmpty())
    }

    @Test
    fun the_recording_is_a_16_khz_mono_16_bit_wav() {
        val file = tmp.newFile("a.wav")
        val data = pcm(3200)
        writeWav(file, data)
        val bytes = file.readBytes()
        assertEquals(44 + 3200, bytes.size)
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(bytes, 0, 4))
        assertEquals("WAVE", String(bytes, 8, 4))
        assertEquals(1, b.getShort(22).toInt(), "mono")
        assertEquals(16_000, b.getInt(24))
        assertEquals(32_000, b.getInt(28), "byte rate")
        assertEquals(16, b.getShort(34).toInt(), "bits")
        assertEquals(3200, b.getInt(40))
        assertEquals(data.toList(), bytes.drop(44))
    }
}
