package com.example.ava.satellite

/**
 * The timing of one request on the device (docs/ARCHITECTURE.md §7.1), all times in ms on the satellite clock
 * ([SatelliteState.clock]):
 *
 * - **recording**: wake word or tap → end of speech (STT_VAD_END / STT_END),
 * - **waiting**: end of speech → the reply starts playing,
 * - **reply**: playing time of the reply,
 * - **total**: wake word or tap → end of the request.
 *
 * A stage that never came (cancelled while recording, no reply) has no duration (null).
 */
data class RequestTiming(
    val startedAtMs: Long,
    val speechEndedAtMs: Long? = null,
    val replyStartedAtMs: Long? = null,
    val replyEndedAtMs: Long? = null,
    val endedAtMs: Long? = null,
) {
    enum class Stage { Recording, Waiting, Reply }

    val finished: Boolean get() = endedAtMs != null

    /** The stage the request is in (or ended in). */
    val stage: Stage
        get() = when {
            speechEndedAtMs == null -> Stage.Recording
            replyStartedAtMs == null -> Stage.Waiting
            else -> Stage.Reply
        }

    /** How long the current stage runs at [nowMs] (until the end when finished). */
    fun stageElapsedMs(nowMs: Long): Long {
        val from = when (stage) {
            Stage.Recording -> startedAtMs
            Stage.Waiting -> speechEndedAtMs!!
            Stage.Reply -> replyStartedAtMs!!
        }
        val to = when (stage) {
            Stage.Reply -> replyEndedAtMs ?: endedAtMs ?: nowMs
            else -> endedAtMs ?: nowMs
        }
        return (to - from).coerceAtLeast(0)
    }

    val recordingMs: Long? get() = (speechEndedAtMs ?: endedAtMs)?.let { it - startedAtMs }
    val waitingMs: Long? get() = speechEndedAtMs?.let { s -> (replyStartedAtMs ?: endedAtMs)?.let { it - s } }
    val replyMs: Long? get() = replyStartedAtMs?.let { r -> (replyEndedAtMs ?: endedAtMs)?.let { it - r } }
    val totalMs: Long? get() = endedAtMs?.let { it - startedAtMs }

    fun speechEnded(nowMs: Long) = if (speechEndedAtMs != null || finished) this else copy(speechEndedAtMs = nowMs)

    /** The reply player started or stopped; only a reply after the end of speech counts (not the wake sound). */
    fun replyPlaying(playing: Boolean, nowMs: Long): RequestTiming = when {
        finished || speechEndedAtMs == null -> this
        playing && replyStartedAtMs == null -> copy(replyStartedAtMs = nowMs)
        !playing && replyStartedAtMs != null && replyEndedAtMs == null -> copy(replyEndedAtMs = nowMs)
        else -> this
    }

    fun ended(nowMs: Long) = if (finished) this else copy(endedAtMs = nowMs)
}
