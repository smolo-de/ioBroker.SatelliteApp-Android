package com.example.ava.satellite

import com.google.protobuf.ByteString
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * When ioBroker.assistant gives up a recording (docs/ARCHITECTURE.md §7.4). The adapter does not send these numbers,
 * so they are mirrored here, the only place in the app. Source: ioBroker.assistant **1.19.0**,
 * `src/lib/voice/esphome.ts` (constants at the top, `onPipelineRequest`, `speechDetector`, `onAudio`) and
 * `src/lib/voice/vad.ts` (`SpeechDetector.push`). If the adapter changes them, the countdown is off; nothing breaks.
 *
 * Both limits count **audio**, in 30 ms frames of what the device streamed since the run started:
 * - the no-speech limit (`startTimeoutMs`) is compared with `elapsedMs`, which includes the skipped wake chirp;
 * - the hard stop (`maxMs`) is compared with `totalMs`, which does not: it ends at `WAKE_CHIRP_MS + maxMs` of audio.
 */
object AssistantLimits {
    /** The adapter version these numbers are taken from. */
    const val ADAPTER_VERSION = "1.19.0"

    /** `NO_SPEECH_MS`: a request started by a wake word phrase and nobody speaks. */
    const val NO_SPEECH_MS = 5_000L

    /**
     * `NO_SPEECH_FOLLOW_UP_MS`: the adapter takes a run as a follow-up when its wake word phrase is empty, a question is
     * open or the dialog mode is on (`followUp = answersQuestion || !phrase || dialog`). Ava sends an empty phrase for
     * the talk ring, the assist key and every follow-up, so all of those get this limit.
     */
    const val NO_SPEECH_FOLLOW_UP_MS = 8_000L

    /** `WAKE_CHIRP_MS`: audio at the start of every run that the detector does not analyse (also after a follow-up). */
    const val WAKE_CHIRP_MS = 600L

    /** `maxMs` of `SpeechDetector` (its default; the adapter sets it only in dialog mode), counted after the chirp. */
    const val MAX_SPEECH_MS = 12_000L

    /** The hard stop in audio since the run started. */
    const val HARD_STOP_MS = WAKE_CHIRP_MS + MAX_SPEECH_MS

    /** `DEFAULT_SPEECH_LEVEL`: the lowest RMS that counts as speech (configurable per device in the adapter). */
    const val SPEECH_LEVEL = 250

    /** `SILENCE_SHARE`: the silence gate as a share of the speech gate (250 → 150). */
    const val SILENCE_SHARE = 0.6

    /** `MIN_SPEECH_MS`: sound needed before a loud moment counts as speech (a click does not). */
    const val MIN_SPEECH_MS = 200L

    /** `speechGapMs` (default): a candidate that falls quiet this long before [MIN_SPEECH_MS] is forgotten. */
    const val SPEECH_GAP_MS = 300L

    /** `warmupMs` (default, adaptive mode): after the chirp, no speech before this much audio. */
    const val WARMUP_MS = 150L

    /** `frameMs` (default): the analysis frame. */
    const val FRAME_MS = 30L

    /** `MIC_SAMPLE_RATE`. */
    const val SAMPLE_RATE = 16_000

    /** Dialog mode: a window with nothing heard starts over after this much audio (`DIALOG_WINDOW_MS`). */
    const val DIALOG_WINDOW_MS = 10_000L

    /** Dialog mode: the longest request (`DIALOG_MAX_SPEECH_MS`); `maxMs` is window + this, counted per window. */
    const val DIALOG_MAX_SPEECH_MS = 20_000L
}

/**
 * The audio the device has streamed in one run, in ms of 16 kHz mono 16-bit samples (the adapter's time base).
 */
class AudioTime {
    private var samples = 0L

    val ms: Long get() = samples * 1000 / AssistantLimits.SAMPLE_RATE

    fun add(bytes: Int) {
        samples += bytes / 2
    }
}

/**
 * An estimate of the adapter's speech gate on the streamed audio (`SpeechDetector` of vad.ts, docs/ARCHITECTURE.md
 * §7.4), on the device: 30 ms frames; the first [AssistantLimits.WAKE_CHIRP_MS] and the warm-up are not analysed; a
 * frame at or above [level] opens a candidate, frames at or above the silence gate keep it sounding, a gap of
 * [AssistantLimits.SPEECH_GAP_MS] forgets it, [AssistantLimits.MIN_SPEECH_MS] of sound make it speech.
 *
 * Not mirrored: the adapter's adaptive noise floor, which can only raise its gate above [level] in a noisy room, and
 * a speech threshold configured per device in the adapter. Hence an estimate. One pass over each chunk, no copy.
 */
class SpeechEstimate(private val level: Int = AssistantLimits.SPEECH_LEVEL) {
    private val endLevel = level * AssistantLimits.SILENCE_SHARE
    private val frameSamples = (AssistantLimits.SAMPLE_RATE * AssistantLimits.FRAME_MS / 1000).toInt()
    private val ignoredMs = AssistantLimits.WAKE_CHIRP_MS + AssistantLimits.WARMUP_MS

    private var frameSum = 0.0
    private var frameCount = 0
    private var elapsedMs = 0L
    private var candidate = false
    private var voicedMs = 0L
    private var quietMs = 0L

    /** Speech has started (stays true for the run). */
    var speech = false
        private set

    /** Feeds 16-bit little-endian mono PCM; returns [speech]. */
    fun push(pcm: ByteString): Boolean {
        if (speech) return true
        val buffer = pcm.asReadOnlyByteBuffer().order(ByteOrder.LITTLE_ENDIAN)
        while (buffer.remaining() >= 2) {
            val s = buffer.short.toDouble()
            frameSum += s * s
            if (++frameCount == frameSamples) {
                frame(sqrt(frameSum / frameCount))
                frameSum = 0.0
                frameCount = 0
                if (speech) return true
            }
        }
        return speech
    }

    private fun frame(rms: Double) {
        elapsedMs += AssistantLimits.FRAME_MS
        if (elapsedMs <= ignoredMs) return
        if (!candidate) {
            if (rms >= level) {
                candidate = true
                voicedMs = AssistantLimits.FRAME_MS
                quietMs = 0
            }
        } else if (rms >= endLevel) {
            voicedMs += AssistantLimits.FRAME_MS
            quietMs = 0
        } else {
            quietMs += AssistantLimits.FRAME_MS
            if (quietMs >= AssistantLimits.SPEECH_GAP_MS) {
                candidate = false
                voicedMs = 0
            }
        }
        if (candidate && voicedMs >= AssistantLimits.MIN_SPEECH_MS) speech = true
    }
}

/** What the listening bar counts down to (§7.4). */
enum class CountdownPhase {
    /** Nobody has spoken yet: the no-speech limit. */
    WaitingForSpeech,

    /** Speech was heard (estimated, or the adapter listened on past the no-speech limit): the hard stop. */
    SpeechHeard,

    /** Past every limit the device knows (dialog mode, or a changed adapter): the running light only. */
    NoCountdown,
}

/**
 * The listening bar of one run, as plain data for the UI (§7.4). Changes only when the phase changes; the audio time
 * itself is [ListeningAudio], updated often, so the overlay is not recomposed for it.
 *
 * @property followUp the microphone opened again after a reply that asked for it (or an announcement with a question)
 * @property phase what the bar counts down to
 * @property fromMs audio time at which the bar was full (the phase began)
 * @property limitMs audio time at which the adapter would give up in this phase (unused for [CountdownPhase.NoCountdown])
 */
data class ListeningBar(
    val followUp: Boolean,
    val phase: CountdownPhase,
    val fromMs: Long,
    val limitMs: Long,
) {
    /** The time left at [audioMs], never negative; null without a countdown. */
    fun remainingMs(audioMs: Long): Long? =
        if (phase == CountdownPhase.NoCountdown) null else (limitMs - audioMs).coerceAtLeast(0)

    /** The filled share of the bar at [audioMs], 1 = full, 0 = the limit; 1 without a countdown. */
    fun fraction(audioMs: Long): Float {
        val left = remainingMs(audioMs) ?: return 1f
        val span = (limitMs - fromMs).coerceAtLeast(1)
        return (left.toFloat() / span).coerceIn(0f, 1f)
    }

    /** The last [WARNING_MS] of waiting for speech: amber. */
    fun warning(audioMs: Long): Boolean =
        phase == CountdownPhase.WaitingForSpeech && (remainingMs(audioMs) ?: Long.MAX_VALUE) <= WARNING_MS

    /** Whole seconds left, rounded up ("noch 4 s"); null without a countdown. */
    fun secondsLeft(audioMs: Long): Long? = remainingMs(audioMs)?.let { (it + 999) / 1000 }

    companion object {
        const val WARNING_MS = 2_000L
    }
}

/**
 * The audio time of the running bar for the UI: [audioMs] streamed as of [atClockMs] (satellite clock). [live]: the
 * microphone streams, so the bar may move on between two updates (by at most [ListeningAudio.MAX_AHEAD_MS]).
 */
data class ListeningAudio(val audioMs: Long = 0, val atClockMs: Long = 0, val live: Boolean = false) {
    /** The audio time at [nowMs]: between updates the audio runs on in real time, capped so a stall cannot run away. */
    fun at(nowMs: Long): Long = if (!live) audioMs else audioMs + (nowMs - atClockMs).coerceIn(0, MAX_AHEAD_MS)

    companion object {
        /** About two update periods. */
        const val MAX_AHEAD_MS = 200L

        /** How much audio between two updates (about ten a second). */
        const val UPDATE_MS = 100L
    }
}

/**
 * The countdown logic of one run (§7.4): counts the streamed audio, estimates speech, and moves the phase on.
 *
 * - Start: waiting for speech, the no-speech limit ([AssistantLimits.NO_SPEECH_FOLLOW_UP_MS] unless the run was started
 *   by a wake word phrase, see [noSpeechLimitMs]).
 * - Speech estimated: the bar refills and counts down to the hard stop.
 * - Self-correction: when a limit has passed by [CORRECTION_MS] and the adapter still listens (it would have ended the
 *   recording, and its `STT_VAD_END` would be here by now), the estimate was wrong: waiting goes on as "speech heard",
 *   and past the hard stop there is no countdown any more. The number never goes below zero and never stays there.
 */
class ListeningMeter(
    private val followUp: Boolean,
    wakeWordPhrase: Boolean,
    speechLevel: Int = AssistantLimits.SPEECH_LEVEL,
) {
    private val time = AudioTime()
    private val estimate = SpeechEstimate(speechLevel)

    var bar = ListeningBar(followUp, CountdownPhase.WaitingForSpeech, 0, noSpeechLimitMs(wakeWordPhrase))
        private set

    val audioMs: Long get() = time.ms

    /** One streamed chunk; returns whether [bar] changed. */
    fun push(pcm: ByteString): Boolean {
        time.add(pcm.size())
        val speech = bar.phase == CountdownPhase.WaitingForSpeech && estimate.push(pcm)
        val next = nextBar(bar, audioMs, speech)
        if (next == bar) return false
        bar = next
        return true
    }

    companion object {
        /** How far past a limit the adapter's end may take to arrive before the bar corrects itself. */
        const val CORRECTION_MS = 1_000L

        /** The no-speech limit: 5 s after a wake word phrase, 8 s otherwise (talk ring, assist key, follow-up). */
        fun noSpeechLimitMs(wakeWordPhrase: Boolean) =
            if (wakeWordPhrase) AssistantLimits.NO_SPEECH_MS else AssistantLimits.NO_SPEECH_FOLLOW_UP_MS

        /** The phase after [audioMs] of audio, [speech] estimated in it (pure; see the class). */
        fun nextBar(bar: ListeningBar, audioMs: Long, speech: Boolean): ListeningBar = when (bar.phase) {
            CountdownPhase.WaitingForSpeech ->
                if (speech || audioMs >= bar.limitMs + CORRECTION_MS) speechHeard(bar, audioMs) else bar
            CountdownPhase.SpeechHeard ->
                if (audioMs >= bar.limitMs + CORRECTION_MS) bar.copy(phase = CountdownPhase.NoCountdown, fromMs = audioMs)
                else bar
            CountdownPhase.NoCountdown -> bar
        }

        private fun speechHeard(bar: ListeningBar, audioMs: Long) =
            if (audioMs >= AssistantLimits.HARD_STOP_MS + CORRECTION_MS) {
                bar.copy(phase = CountdownPhase.NoCountdown, fromMs = audioMs)
            } else {
                bar.copy(phase = CountdownPhase.SpeechHeard, fromMs = audioMs, limitMs = AssistantLimits.HARD_STOP_MS)
            }
    }
}
