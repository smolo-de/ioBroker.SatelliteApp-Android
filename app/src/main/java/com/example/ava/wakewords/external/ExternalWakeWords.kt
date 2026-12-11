package com.example.ava.wakewords.external

import com.example.ava.wakewords.models.WakeWord
import com.example.ava.wakewords.models.WakeWordWithId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.security.MessageDigest

/**
 * A wake word the client offers in `VoiceAssistantConfigurationRequest.external_wake_words`
 * (ioBroker.assistant: `requestWakeWordConfig` in `src/lib/voice/esphome.ts`).
 *
 * @property url the URL of the JSON manifest; the model is `<id>.tflite` in the same directory
 * @property size size of the `.tflite` in bytes, 0 = not given
 * @property sha256 SHA-256 of the `.tflite`, hex, "" = not given
 */
data class ExternalWakeWordOffer(
    val id: String,
    val phrase: String,
    val languages: List<String>,
    val modelType: String,
    val size: Int,
    val sha256: String,
    val url: String,
)

/**
 * External wake words as the ESPHome firmware handles them (docs/ARCHITECTURE.md §8):
 *
 * - every configuration request **replaces** the offer ([offer]); only microWakeWord models (`micro`) are taken;
 * - an offered wake word is downloaded only when it is activated ([install]): the manifest from `url`, the model
 *   `<id>.tflite` from the same directory (query and fragment dropped);
 * - once stored it is a local wake word ([stored]) and stays, also across restarts and after the offer is gone
 *   (the API has no message to remove one).
 */
interface ExternalWakeWords {
    /** Replaces the remembered offer with [offers] (one configuration request). */
    fun offer(offers: List<ExternalWakeWordOffer>)

    /** The offer of the last configuration request (micro models with a valid id only). */
    fun offered(): List<ExternalWakeWordOffer>

    /** The wake words downloaded earlier, ready for the detector. */
    suspend fun stored(): List<WakeWordWithId>

    /**
     * Makes the offered wake word [id] a stored one: downloads manifest and model, checks size, hash and model,
     * stores both. True when it is stored afterwards (also when it already was); false when it is not offered or
     * any step failed (nothing is stored then).
     */
    suspend fun install(id: String): Boolean
}

/** Downloads [url] into memory; at most [maxBytes], otherwise an [IOException]. */
fun interface HttpFetcher {
    suspend fun fetch(url: String, maxBytes: Int): ByteArray
}

/**
 * Plain [HttpURLConnection] (the files come over plain HTTP from the media server of ioBroker.assistant; the
 * network security config allows clear text). Short timeouts: the download runs while the session of the adapter
 * waits for the answer to its `VoiceAssistantSetConfiguration` (it pings every 20 s and gives up after 3 misses).
 */
class UrlConnectionFetcher(
    private val connectTimeoutMs: Int = 5_000,
    private val readTimeoutMs: Int = 10_000,
) : HttpFetcher {
    override suspend fun fetch(url: String, maxBytes: Int): ByteArray {
        val parsed = URL(url)
        if (parsed.protocol != "http" && parsed.protocol != "https") throw IOException("unsupported URL $url")
        val connection = parsed.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.instanceFollowRedirects = true
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code for $url")
            val declared = connection.contentLengthLong
            if (declared > maxBytes) throw IOException("$url is $declared bytes, more than $maxBytes")
            return connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    if (out.size() > maxBytes) throw IOException("$url is more than $maxBytes bytes")
                }
                out.toByteArray()
            }
        } finally {
            connection.disconnect()
        }
    }
}

/** Why a downloaded file is not a usable model; thrown by a model check. */
class ModelRejected(message: String) : Exception(message)

/** A TensorFlow Lite flatbuffer carries the identifier `TFL3` at byte 4 (as `isTfliteModel` of the adapter). */
fun checkTfliteHeader(model: ByteArray) {
    if (model.size <= 8 || String(model, 4, 4, Charsets.ISO_8859_1) != "TFL3")
        throw ModelRejected("not a TensorFlow Lite model")
}

/**
 * The store of external wake words in app-private files: `<dir>/<id>.json` (the manifest, its `model` rewritten to
 * `<id>.tflite`) and `<dir>/<id>.tflite`. All file and network work runs on [dispatcher].
 *
 * @param checkModel throws when the model cannot run here; on the device a TFLite check
 *   (`checkMicroWakeWordModel`), in JVM tests [checkTfliteHeader]. The header check always runs first.
 * @param active the ids of the active wake words, never removed to make room (WP5: any LAN client can offer
 *   URLs, so the store keeps at most [maxStored] models; the oldest inactive one goes first)
 */
class ExternalWakeWordStore(
    private val dir: File,
    private val fetcher: HttpFetcher = UrlConnectionFetcher(),
    private val checkModel: (ByteArray) -> Unit = {},
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val active: suspend () -> Set<String> = { emptySet() },
    private val maxStored: Int = MAX_STORED,
) : ExternalWakeWords {
    @Volatile
    private var offers: List<ExternalWakeWordOffer> = emptyList()

    override fun offer(offers: List<ExternalWakeWordOffer>) {
        val usable = offers.filter { it.modelType == MODEL_TYPE_MICRO && ID_RE.matches(it.id) }.distinctBy { it.id }
        val skipped = offers.map { it.id } - usable.map { it.id }.toSet()
        if (skipped.isNotEmpty()) Timber.w("External wake words skipped (not micro or bad id): %s", skipped)
        this.offers = usable
    }

    override fun offered(): List<ExternalWakeWordOffer> = offers

    override suspend fun stored(): List<WakeWordWithId> = withContext(dispatcher) {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") }.orEmpty().sortedBy { it.name }
        files.mapNotNull { manifest ->
            val id = manifest.name.removeSuffix(".json")
            val model = File(dir, "$id.tflite")
            if (!ID_RE.matches(id) || !model.isFile) return@mapNotNull null
            runCatching {
                val wakeWord = json.decodeFromString(WakeWord.serializer(), manifest.readText())
                WakeWordWithId(id, wakeWord) { loadModel(model) }
            }.onFailure { Timber.e(it, "External wake word %s unreadable", id) }.getOrNull()
        }
    }

    override suspend fun install(id: String): Boolean = withContext(dispatcher) {
        if (isStored(id)) return@withContext true
        val offer = offers.firstOrNull { it.id == id } ?: run {
            Timber.w("External wake word %s: not offered", id)
            return@withContext false
        }
        try {
            val manifestBytes = fetcher.fetch(offer.url, MAX_MANIFEST_BYTES)
            val manifest = json.decodeFromString(WakeWord.serializer(), manifestBytes.decodeToString())
            if (manifest.type != MODEL_TYPE_MICRO) throw ModelRejected("manifest type ${manifest.type}, not micro")
            val modelUrl = modelUrl(offer.url, id)
            val model = fetcher.fetch(modelUrl, MAX_MODEL_BYTES)
            if (offer.size > 0 && model.size != offer.size)
                throw ModelRejected("size ${model.size}, offered ${offer.size}")
            if (offer.sha256.isNotEmpty() && !sha256(model).equals(offer.sha256, ignoreCase = true))
                throw ModelRejected("SHA-256 does not match the offer")
            checkTfliteHeader(model)
            checkModel(model)
            if (!makeRoom(active())) throw ModelRejected("store full: all $maxStored stored wake words are active")
            write(id, manifest.copy(model = "$id.tflite"), model)
            Timber.i("External wake word %s (%s) stored from %s", id, manifest.wake_word, modelUrl)
            true
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Timber.w(e, "External wake word %s: download failed", id)
            false
        }
    }

    /**
     * Removes the oldest stored models (by file time, then id) that are not in [keep] until one more fits under
     * [maxStored]. False when that is impossible (every stored model is active).
     */
    private fun makeRoom(keep: Set<String>): Boolean {
        val models = dir.listFiles { f -> f.isFile && f.name.endsWith(".tflite") }.orEmpty()
            .map { it.name.removeSuffix(".tflite") to it.lastModified() }
        var excess = models.size - maxStored + 1
        if (excess <= 0) return true
        val removable = models.filter { (id, _) -> id !in keep }.sortedWith(compareBy({ it.second }, { it.first }))
        for ((id, _) in removable) {
            if (excess <= 0) break
            File(dir, "$id.json").delete()
            File(dir, "$id.tflite").delete()
            Timber.i("External wake word %s removed to make room (at most %d stored)", id, maxStored)
            excess--
        }
        return excess <= 0
    }

    private fun isStored(id: String) =
        ID_RE.matches(id) && File(dir, "$id.json").isFile && File(dir, "$id.tflite").isFile

    /** Model first, manifest last: a manifest is only there when its model is complete. */
    private fun write(id: String, manifest: WakeWord, model: ByteArray) {
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create $dir")
        val modelFile = File(dir, "$id.tflite")
        val manifestFile = File(dir, "$id.json")
        writeAtomically(modelFile, model)
        writeAtomically(manifestFile, json.encodeToString(WakeWord.serializer(), manifest).encodeToByteArray())
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, "${target.name}.part")
        tmp.writeBytes(bytes)
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.delete()
            throw IOException("cannot write $target")
        }
    }

    private suspend fun loadModel(file: File): ByteBuffer = withContext(dispatcher) {
        RandomAccessFile(file, "r").use { raf ->
            raf.channel.map(FileChannel.MapMode.READ_ONLY, 0, raf.length()).apply { order(ByteOrder.nativeOrder()) }
        }
    }

    companion object {
        const val DIR_NAME = "external_wake_words"
        const val MODEL_TYPE_MICRO = "micro"

        /** As `MAX_MODEL_BYTES` of the adapter: microWakeWord models are 50–200 KB. */
        const val MAX_MODEL_BYTES = 1024 * 1024
        const val MAX_MANIFEST_BYTES = 64 * 1024

        /** At most this many downloaded models are kept (WP5). */
        const val MAX_STORED = 16

        /** As `WAKE_WORD_ID_RE` of the adapter; the id is a file name here. */
        val ID_RE = Regex("^[a-z0-9_]{1,64}$")

        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

        /** `<url without query and fragment, last segment replaced>/<id>.tflite`. */
        fun modelUrl(manifestUrl: String, id: String): String {
            val base = manifestUrl.substringBefore('#').substringBefore('?')
            return URI(base).resolve("$id.tflite").toString()
        }

        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
