package com.example.ava.satellite

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.File
import java.io.RandomAccessFile

/** How a request was started, in [VoiceHistoryEntry.trigger] besides a wake word phrase. */
object VoiceTrigger {
    /** The talk button: `VoiceAssistant.wakeAssistant()`. */
    const val BUTTON = "button"

    /** The microphone opened again after a reply that asked for it. */
    const val FOLLOW_UP = "follow-up"

    /** WP7: the assist key of the system (the app is the digital assistant), docs/ARCHITECTURE.md §7.3. */
    const val ASSIST = "assist"
}

/**
 * One request of the history (docs/ARCHITECTURE.md §7.1).
 *
 * @property id the wall time of the start, ms since 1970; unique in the store
 * @property trigger the wake word phrase, [VoiceTrigger.BUTTON], [VoiceTrigger.ASSIST] or [VoiceTrigger.FOLLOW_UP]
 * @property audio the file name of the recording in the store's directory; null = not recorded
 * @property confirmed the request was answered with the Ja (true) / Nein (false) button
 */
@Serializable
data class VoiceHistoryEntry(
    val id: Long,
    val trigger: String,
    val heard: String = "",
    val answer: String = "",
    val recordingMs: Long? = null,
    val waitingMs: Long? = null,
    val replyMs: Long? = null,
    val totalMs: Long? = null,
    val audio: String? = null,
    val cancelled: Boolean = false,
    val confirmed: Boolean? = null,
)

@Serializable
private data class VoiceHistoryIndex(val version: Int = 1, val entries: List<VoiceHistoryEntry> = emptyList())

/**
 * The last [max] requests, kept in app-private storage that is not backed up (`noBackupFilesDir/voice_history`):
 *
 * - `history.json`: the entries, newest first (written to a temporary file, then renamed),
 * - `<id>.wav`: the microphone audio as it was streamed to the adapter, 16 kHz mono 16 bit.
 *
 * Adding an entry drops the oldest beyond [max] and deletes every audio file no entry refers to. Nothing leaves the
 * device.
 */
class VoiceHistoryStore(
    private val dir: File,
    private val max: Int = MAX_ENTRIES,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutex = Mutex()
    private val _entries = MutableStateFlow(load())

    /** Newest first. */
    val entries: StateFlow<List<VoiceHistoryEntry>> = _entries.asStateFlow()

    /** The recording of [entry], or null when it has none (or the file is gone). */
    fun audioFile(entry: VoiceHistoryEntry): File? = entry.audio?.let { File(dir, it) }?.takeIf { it.isFile }

    /** Adds [entry] with its microphone audio ([pcm] 16 kHz mono s16le; null or empty = no recording). */
    suspend fun add(entry: VoiceHistoryEntry, pcm: ByteArray?) = withContext(io) {
        mutex.withLock {
            dir.mkdirs()
            var id = entry.id
            while (_entries.value.any { it.id == id }) id++
            val audio = if (pcm != null && pcm.isNotEmpty()) {
                val name = "$id.wav"
                runCatching { writeWav(File(dir, name), pcm) }
                    .onFailure { Timber.w(it, "History: cannot write the recording") }
                    .map { name }.getOrNull()
            } else null
            val all = (listOf(entry.copy(id = id, audio = audio)) + _entries.value).take(max)
            save(all)
            _entries.value = all
            deleteUnreferenced(all)
        }
    }

    /** Deletes every entry and recording. */
    suspend fun clear() = withContext(io) {
        mutex.withLock {
            save(emptyList())
            _entries.value = emptyList()
            deleteUnreferenced(emptyList())
        }
    }

    private fun load(): List<VoiceHistoryEntry> = try {
        val file = File(dir, INDEX)
        if (!file.isFile) emptyList()
        else json.decodeFromString(VoiceHistoryIndex.serializer(), file.readText()).entries
            .map { if (it.audio != null && !File(dir, it.audio).isFile) it.copy(audio = null) else it }
            .take(max)
    } catch (e: Exception) {
        Timber.w(e, "History: cannot read %s, starting empty", INDEX)
        emptyList()
    }

    private fun save(entries: List<VoiceHistoryEntry>) {
        dir.mkdirs()
        val tmp = File(dir, "$INDEX.tmp")
        tmp.writeText(json.encodeToString(VoiceHistoryIndex.serializer(), VoiceHistoryIndex(entries = entries)))
        val target = File(dir, INDEX)
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) tmp.copyTo(target, overwrite = true).also { tmp.delete() }
        }
    }

    private fun deleteUnreferenced(entries: List<VoiceHistoryEntry>) {
        val keep = entries.mapNotNull { it.audio }.toSet()
        dir.listFiles()?.filter { it.name.endsWith(".wav") && it.name !in keep }?.forEach { it.delete() }
    }

    companion object {
        const val MAX_ENTRIES = 5
        const val DIR_NAME = "voice_history"
        private const val INDEX = "history.json"
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    }
}

/** Sample rate of the microphone audio the pipeline streams (Ava's `AudioRecordMicrophone`). */
const val MIC_SAMPLE_RATE = 16_000

/** Writes [pcm] (mono s16le at [sampleRate]) as a WAV file. */
fun writeWav(file: File, pcm: ByteArray, sampleRate: Int = MIC_SAMPLE_RATE) {
    RandomAccessFile(file, "rw").use { f ->
        f.setLength(0)
        val header = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
            putInt(sampleRate); putInt(sampleRate * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(pcm.size)
        }
        f.write(header.array())
        f.write(pcm)
    }
}
