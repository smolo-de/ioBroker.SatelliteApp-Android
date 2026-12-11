package com.example.ava.satellite

import android.content.Context
import androidx.datastore.dataStoreFile
import com.example.ava.esphome.voiceassistant.AudioResult
import com.example.ava.esphome.voiceassistant.VoiceInput
import com.example.ava.settings.SettingState
import com.example.ava.settings.SettingsStore
import com.example.ava.settings.SettingsStoreImpl
import com.example.ava.settings.setting
import com.example.ava.wakewords.models.WakeWordWithId
import com.google.protobuf.ByteString
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The wake word sensitivity presets of the firmware (`wake_word_sensitivity` in base/core.yaml). [label] is the
 * option of the select entity, so it must stay exactly as it is. [offset] lowers each model's own cutoff in the
 * firmware's quantised steps (255 = 1.0); [CUSTOM] uses the threshold number instead.
 */
enum class WakeWordSensitivity(val label: String, val offset: Int) {
    SLIGHTLY("Slightly sensitive", 0),
    MODERATELY("Moderately sensitive", 40),
    VERY("Very sensitive", 75),
    CUSTOM("Custom", 0);

    companion object {
        fun ofLabel(label: String?): WakeWordSensitivity? = entries.firstOrNull { it.label == label }
    }
}

/**
 * Voice settings of the satellite that the firmware has as entities (WP4). Persisted like Ava's settings.
 *
 * @property micGainDb digital gain on the audio streamed to the assistant, 0..[MAX_MIC_GAIN_DB] dB (see
 *   [GainVoiceInput]); the wake word hears the microphone unchanged
 * @property wakeWordSensitivity a [WakeWordSensitivity] label
 * @property wakeWordThreshold the cutoff for every wake word while the sensitivity is [WakeWordSensitivity.CUSTOM]
 * @property listenForWakeWord WP7 "Listen for the wake word": off = the microphone runs only while the assistant is
 *   active (see [OnDemandVoiceInput], docs/ARCHITECTURE.md §7.3); applies at once
 */
@Serializable
data class VoiceTuningSettings(
    val micGainDb: Float = 0f,
    val wakeWordSensitivity: String = "Slightly sensitive",
    val wakeWordThreshold: Float = 0.9f,
    val listenForWakeWord: Boolean = true,
) {
    val sensitivity: WakeWordSensitivity
        get() = WakeWordSensitivity.ofLabel(wakeWordSensitivity) ?: WakeWordSensitivity.SLIGHTLY
}

interface VoiceTuningSettingsStore : SettingsStore<VoiceTuningSettings> {
    val micGainDb: SettingState<Float>
        get() = setting(get = { micGainDb }, set = { copy(micGainDb = it) })

    val wakeWordSensitivity: SettingState<WakeWordSensitivity>
        get() = setting(get = { sensitivity }, set = { copy(wakeWordSensitivity = it.label) })

    val wakeWordThreshold: SettingState<Float>
        get() = setting(get = { wakeWordThreshold }, set = { copy(wakeWordThreshold = it) })

    /** "Listen for the wake word" (see [VoiceTuningSettings.listenForWakeWord]). */
    val listenForWakeWord: SettingState<Boolean>
        get() = setting(get = { listenForWakeWord }, set = { copy(listenForWakeWord = it) })

    /** Changes whenever the cutoffs of the wake words change (the detector must reload them). */
    val sensitivityChanges: Flow<Pair<WakeWordSensitivity, Float>>
        get() = getFlow { sensitivity to wakeWordThreshold }
}

@Suppress("unused")
@Module
@InstallIn(SingletonComponent::class)
object VoiceTuningSettingsModule {
    private const val FILE_NAME = "satellite_voice_settings.json"

    @Provides
    @Singleton
    fun provideVoiceTuningSettingsStore(@ApplicationContext context: Context): VoiceTuningSettingsStore =
        object : VoiceTuningSettingsStore,
            SettingsStore<VoiceTuningSettings> by SettingsStoreImpl(
                default = VoiceTuningSettings(),
                produceFile = { context.dataStoreFile(FILE_NAME) },
                serializer = VoiceTuningSettings.serializer()
            ) {}
}

const val MAX_MIC_GAIN_DB = 30f
const val MIC_GAIN_STEP_DB = 3f

/** The firmware's floor for a preset cutoff (64 / 255 ≈ 0.25). */
private const val MIN_PRESET_CUTOFF = 64

/**
 * The cutoff of one model under [sensitivity], as `apply_wake_word_sensitivity` of the firmware: a preset lowers the
 * model's own cutoff by its offset in 1/255 steps (not below 64/255), Custom takes [threshold] for every model.
 */
fun wakeWordCutoff(modelCutoff: Float, sensitivity: WakeWordSensitivity, threshold: Float): Float {
    if (sensitivity == WakeWordSensitivity.CUSTOM) return threshold.coerceIn(0f, 1f)
    val quantised = (modelCutoff.coerceIn(0f, 1f) * 255f).roundToInt()
    return max(MIN_PRESET_CUTOFF, quantised - sensitivity.offset) / 255f
}

/** [words] with the cutoffs of [sensitivity] (see [wakeWordCutoff]). */
fun List<WakeWordWithId>.withSensitivity(sensitivity: WakeWordSensitivity, threshold: Float) =
    if (sensitivity == WakeWordSensitivity.SLIGHTLY) this else map {
        val micro = it.wakeWord.micro
        it.copy(
            wakeWord = it.wakeWord.copy(
                micro = micro.copy(probability_cutoff = wakeWordCutoff(micro.probability_cutoff, sensitivity, threshold))
            )
        )
    }

/** Gain factor of [db] decibels. */
fun gainFactor(db: Float): Float = 10f.pow(db / 20f)

/** 16-bit little-endian PCM [audio] times [factor], clipped. */
fun applyGain(audio: ByteString, factor: Float): ByteString {
    if (factor == 1f) return audio
    val input = audio.asReadOnlyByteBuffer().order(ByteOrder.LITTLE_ENDIAN)
    val output = ByteBuffer.allocate(audio.size()).order(ByteOrder.LITTLE_ENDIAN)
    while (input.remaining() >= 2) {
        val sample = (input.short * factor).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        output.putShort(sample.toShort())
    }
    while (input.hasRemaining()) output.put(input.get())
    output.flip()
    return ByteString.copyFrom(output)
}

/**
 * The microphone gain of the satellite: [inner] with [gainDb] applied to the audio streamed to the assistant
 * (and kept in the history). Phone microphones deliver speech well below what the ESP board's codec does, and
 * ioBroker.assistant drops an utterance below its speech threshold (RMS 250 by default). Android has no portable
 * hardware gain, so this is a digital gain: it raises the noise floor with the voice. Wake word detection gets the
 * unchanged signal, so the gain cannot make it worse.
 */
class GainVoiceInput(
    private val inner: VoiceInput,
    private val gainDb: Flow<Float>,
) : VoiceInput by inner {
    @Volatile
    private var factor = 1f

    override fun start(): Flow<AudioResult> = channelFlow {
        val gain = launch { gainDb.collect { factor = gainFactor(it) } }
        inner.start().collect { result ->
            val f = factor
            // WP6: at 0 dB the chunk goes through as it is (no new result object per chunk)
            send(if (result is AudioResult.Audio && f != 1f) AudioResult.Audio(applyGain(result.audio, f)) else result)
        }
        gain.cancel()
    }
}
