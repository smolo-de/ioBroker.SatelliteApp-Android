package com.example.ava.esphome.voiceassistant

import android.Manifest
import androidx.annotation.RequiresPermission
import com.example.ava.esphome.Connected
import com.example.ava.esphome.Disconnected
import com.example.ava.esphome.EspHomeState
import com.example.ava.esphome.voiceassistant.VoiceTimer.Companion.timerFromEvent
import com.example.ava.wakewords.external.ExternalWakeWordOffer
import com.example.ava.wakewords.external.ExternalWakeWords
import com.example.esphomeproto.api.VoiceAssistantAnnounceRequest
import com.example.esphomeproto.api.VoiceAssistantAudio
import com.example.esphomeproto.api.VoiceAssistantConfigurationRequest
import com.example.esphomeproto.api.VoiceAssistantEventResponse
import com.example.esphomeproto.api.VoiceAssistantExternalWakeWord
import com.example.esphomeproto.api.VoiceAssistantSetConfiguration
import com.example.esphomeproto.api.VoiceAssistantTimerEvent
import com.example.esphomeproto.api.VoiceAssistantTimerEventResponse
import com.example.esphomeproto.api.voiceAssistantConfigurationResponse
import com.example.esphomeproto.api.voiceAssistantRequest
import com.example.esphomeproto.api.voiceAssistantWakeWord
import com.google.protobuf.MessageLite
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import timber.log.Timber
import kotlin.coroutines.CoroutineContext
import kotlin.time.Clock

data object Listening : EspHomeState
data object Responding : EspHomeState
data object Processing : EspHomeState

data class VoiceError(val message: String) : EspHomeState

class VoiceAssistant(
    coroutineContext: CoroutineContext,
    val voiceInput: VoiceInput,
    val voiceOutput: VoiceOutput,
    /** WP4: wake words offered by the client and downloaded on activation; null = none (Ava's behaviour). */
    private val externalWakeWords: ExternalWakeWords? = null,
) : AutoCloseable {
    private val scope = CoroutineScope(
        coroutineContext + Job(coroutineContext.job) + CoroutineName("${this.javaClass.simpleName} Scope")
    )
    private val isConnected = MutableStateFlow(false)
    private val subscription = MutableSharedFlow<MessageLite>()
    private val _state = MutableStateFlow<EspHomeState>(Disconnected)
    val state = _state.asStateFlow()

    // WP4: what happens, in order, for the device UI (VoiceActivity). Buffered and never suspending, so a slow
    // reader cannot hold up the pipeline; the buffer covers many seconds of microphone audio.
    private val _activity = MutableSharedFlow<VoiceActivity>(
        extraBufferCapacity = 1024,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    /** What happens in the voice layer, in order (see [VoiceActivity]); no replay. */
    val activity: SharedFlow<VoiceActivity> = _activity.asSharedFlow()

    private var pipeline: VoicePipeline? = null
    private var announcement: Announcement? = null
    private val _pendingTimers = MutableStateFlow<Map<String, VoiceTimer>>(emptyMap())
    private val _ringingTimer = MutableStateFlow<VoiceTimer?>(null)

    val allTimers = combine(_pendingTimers, _ringingTimer) { pending, ringing ->
        listOfNotNull(ringing) + pending.values.sorted()
    }

    private val isRinging: Boolean
        get() = _ringingTimer.value != null

    /**
     * While this returns true a detected wake word is ignored (the screen lock of the display, as the firmware's
     * `voice_locked`). Announcements, timers, the stop word and music are not affected.
     */
    @Volatile
    var wakeWordBlocked: () -> Boolean = { false }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    fun start() {
        startVoiceInput()
    }

    fun subscribe() = subscription.asSharedFlow()

    fun wakeAssistant() {
        scope.launch { doWakeAssistant() }
    }

    fun stopAssistant() {
        scope.launch { doStopAssistant() }
    }

    fun stopTimer() {
        doStopTimer()
    }

    /**
     * Stops whatever runs now at once, also while the microphone streams (unlike [stopAssistant], which the stop
     * word uses and which leaves a listening pipeline alone): the talk button, "Abbrechen" and the Ja/Nein buttons
     * of the device UI, as `voice_assistant.stop` of the firmware.
     */
    fun cancelAssistant() {
        scope.launch { doCancelAssistant() }
    }

    @RequiresPermission(Manifest.permission.RECORD_AUDIO)
    private fun startVoiceInput() = isConnected
        .flatMapLatest { isConnected ->
            if (isConnected) voiceInput.start() else emptyFlow()
        }
        .onEach {
            handleAudioResult(audioResult = it)
        }
        .launchIn(scope)

    suspend fun onConnected() {
        isConnected.value = true
        resetState()
    }

    suspend fun onDisconnected() {
        isConnected.value = false
        resetState(Disconnected)
    }

    /**
     * The answer to [request]; the caller sends it to the client that asked. The request's external wake words
     * replace the remembered offer and are listed after the local ones (a stored one only once).
     */
    suspend fun configurationResponse(request: VoiceAssistantConfigurationRequest) =
        voiceAssistantConfigurationResponse {
            externalWakeWords?.offer(request.externalWakeWordsList.map { it.toOffer() })
            val local = voiceInput.getAvailableWakeWords()
            availableWakeWords += local.map {
                voiceAssistantWakeWord {
                    id = it.id
                    wakeWord = it.wakeWord.wake_word
                    trainedLanguages += it.wakeWord.trained_languages.toList()
                }
            }
            externalWakeWords?.offered()?.filter { offer -> local.none { it.id == offer.id } }?.forEach { offer ->
                availableWakeWords += voiceAssistantWakeWord {
                    id = offer.id
                    wakeWord = offer.phrase
                    trainedLanguages += offer.languages
                }
            }
            activeWakeWords += voiceInput.activeWakeWords.get()
            maxActiveWakeWords = 2
        }

    suspend fun handleMessage(message: MessageLite) {
        when (message) {
            is VoiceAssistantConfigurationRequest -> subscription.emit(configurationResponse(message))

            is VoiceAssistantSetConfiguration -> {
                // WP4: an offered external wake word is downloaded first; if one fails, the selection stays
                if (!installExternalWakeWords(message.activeWakeWordsList)) return
                val availableWakeWords = voiceInput.getAvailableWakeWords()
                val activeWakeWords =
                    message.activeWakeWordsList.filter { availableWakeWords.any { wakeWord -> wakeWord.id == it } }
                Timber.d("Setting active wake words: $activeWakeWords")
                if (activeWakeWords.isNotEmpty()) {
                    voiceInput.activeWakeWords.set(activeWakeWords)
                }
                val ignoredWakeWords =
                    message.activeWakeWordsList.filter { !activeWakeWords.contains(it) }
                if (ignoredWakeWords.isNotEmpty())
                    Timber.w("Ignoring wake words: $ignoredWakeWords")
            }

            is VoiceAssistantAnnounceRequest -> handleAnnouncement(
                startConversation = message.startConversation,
                mediaId = message.mediaId,
                preannounceId = message.preannounceMediaId,
                text = message.text
            )

            is VoiceAssistantEventResponse -> {
                _activity.tryEmit(
                    VoiceActivity.Event(message.eventType, message.dataList.associate { it.name to it.value })
                )
                pipeline?.handleEvent(message) ?: Timber.w("No pipeline to handle event: $message")
            }

            is VoiceAssistantTimerEventResponse -> handleTimerMessage(message)
        }
    }

    /**
     * Downloads the requested ids that are offered but not local yet, while this message is handled (as the
     * firmware does), so the configuration the client asks for next already tells whether it worked.
     * False = a download or its model failed: the previous selection stays.
     */
    private suspend fun installExternalWakeWords(requested: List<String>): Boolean {
        val external = externalWakeWords ?: return true
        val local = voiceInput.getAvailableWakeWords().map { it.id }.toSet()
        val offered = external.offered().map { it.id }.toSet()
        val failed = requested.filter { it !in local && it in offered }.filterNot { external.install(it) }
        if (failed.isNotEmpty()) Timber.w("Wake words $failed could not be installed, keeping the selection")
        return failed.isEmpty()
    }

    private suspend fun handleTimerMessage(event: VoiceAssistantTimerEventResponse) {
        Timber.d("Timer event: ${event.eventType}")
        val timer = timerFromEvent(event, Clock.System)
        when (event.eventType) {
            VoiceAssistantTimerEvent.VOICE_ASSISTANT_TIMER_STARTED, VoiceAssistantTimerEvent.VOICE_ASSISTANT_TIMER_UPDATED -> {
                _pendingTimers.update { it + (timer.id to timer) }
            }

            VoiceAssistantTimerEvent.VOICE_ASSISTANT_TIMER_CANCELLED -> {
                _pendingTimers.update { it - timer.id }
            }

            VoiceAssistantTimerEvent.VOICE_ASSISTANT_TIMER_FINISHED -> {
                // Remove the timer now and stash it into _ringingTimer to avoid
                // race conditions if several timers finish at the same time.
                val wasNotRinging = !isRinging
                _pendingTimers.update { it - timer.id }
                _ringingTimer.update { timer }

                if (wasNotRinging) {
                    voiceOutput.duck()
                    voiceOutput.playTimerFinishedSound { repeat ->
                        scope.launch { onTimerSoundFinished(repeat) }
                    }
                }
            }

            VoiceAssistantTimerEvent.UNRECOGNIZED -> {}
        }
    }

    private suspend fun handleAnnouncement(
        startConversation: Boolean,
        mediaId: String,
        preannounceId: String,
        text: String = ""
    ) {
        resetState()
        _activity.tryEmit(VoiceActivity.Announcement(text, startConversation))
        announcement = Announcement(
            scope = scope,
            voiceOutput = voiceOutput,
            sendMessage = ::send,
            stateChanged = ::setState,
            ended = { onTtsFinished(it) }
        ).apply {
            voiceOutput.duck()
            announce(mediaId, preannounceId, startConversation)
        }
    }

    private suspend fun handleAudioResult(audioResult: AudioResult) {
        when (audioResult) {
            is AudioResult.Audio -> pipeline?.processMicAudio(audioResult.audio)

            is AudioResult.WakeDetected ->
                onWakeDetected(audioResult.wakeWord)

            is AudioResult.StopDetected ->
                onStopDetected()
        }
    }

    private suspend fun onWakeDetected(wakeWordPhrase: String) {
        if (wakeWordBlocked()) {
            Timber.d("Wake word ignored: the screen is locked")
            return
        }
        // Allow using the wake word to stop the timer.
        // TODO: Should the assistant also wake?
        if (isRinging) {
            doStopTimer()
        } else {
            doWakeAssistant(wakeWordPhrase)
        }
    }

    private suspend fun onStopDetected() {
        if (isRinging) {
            doStopTimer()
        } else {
            doStopAssistant()
        }
    }

    private suspend fun doWakeAssistant(
        wakeWordPhrase: String = "",
        isContinueConversation: Boolean = false
    ) {
        // Multiple wake detections from the same wake word can be triggered
        // so ensure the assistant is only woken once. Currently this is
        // achieved by creating a pipeline in the Listening state
        // on the first wake detection and checking for that here.
        if (pipeline?.state == Listening) return

        Timber.d("Wake assistant")
        resetState()
        _activity.tryEmit(VoiceActivity.Woken(wakeWordPhrase, isContinueConversation))
        pipeline = createPipeline()
        if (!isContinueConversation) {
            voiceOutput.duck()
            // Start streaming audio only after the wake sound has finished
            voiceOutput.playWakeSound {
                scope.launch { pipeline?.start(wakeWordPhrase) }
            }
        } else {
            pipeline?.start()
        }
    }

    private fun createPipeline() = VoicePipeline(
        scope = scope,
        voiceOutput = voiceOutput,
        sendMessage = ::send,
        listeningChanged = {
            if (it) voiceOutput.duck()
            voiceInput.isStreaming = it
        },
        stateChanged = ::setState,
        ended = { onTtsFinished(it) }
    )

    private suspend fun doStopAssistant() {
        // Ignore the stop request if the assistant is idle or currently streaming
        // microphone audio as there's either nothing to stop or the stop word was
        // used incidentally as part of the voice command.
        val state = _state.value
        if (state is Connected || state is Listening) return
        Timber.d("Stop assistant")
        _activity.tryEmit(VoiceActivity.Cancelled)
        resetState()
        voiceOutput.unDuck()
    }

    private suspend fun doCancelAssistant() {
        val state = _state.value
        if (state is Connected || state is Disconnected) return
        Timber.d("Cancel assistant")
        _activity.tryEmit(VoiceActivity.Cancelled)
        // A run asked for but not yet started by the adapter: tell it, or it keeps waiting for audio.
        val unanswered = pipeline?.waitingForRun == true
        resetState()
        if (unanswered) send(voiceAssistantRequest { start = false })
        voiceOutput.unDuck()
    }

    private fun setState(state: EspHomeState) {
        _state.value = state
        _activity.tryEmit(VoiceActivity.StateChanged(state))
    }

    /** Every message to the voice session; the microphone audio also goes to [activity]. */
    private suspend fun send(message: MessageLite) {
        if (message is VoiceAssistantAudio) _activity.tryEmit(VoiceActivity.MicAudio(message.data))
        subscription.emit(message)
    }

    private fun doStopTimer() {
        Timber.d("Stop timer")
        if (isRinging) {
            _ringingTimer.update { null }
            voiceOutput.stopTTS()
            voiceOutput.unDuck()
        }
    }

    private suspend fun onTtsFinished(continueConversation: Boolean) {
        Timber.d("TTS finished")
        if (continueConversation) {
            Timber.d("Continuing conversation")
            doWakeAssistant(isContinueConversation = true)
        } else {
            voiceOutput.unDuck()
        }
    }

    private suspend fun onTimerSoundFinished(repeat: Boolean) {
        delay(1000)
        if (isRinging) {
            if (repeat) {
                voiceOutput.playTimerFinishedSound {
                    scope.launch { onTimerSoundFinished(it) }
                }
            } else {
                doStopTimer()
            }
        } else {
            voiceOutput.unDuck()
        }
    }

    private suspend fun resetState(newState: EspHomeState = Connected) {
        pipeline?.stop()
        pipeline = null
        announcement?.stop()
        announcement = null
        _ringingTimer.update { null }
        voiceInput.isStreaming = false
        voiceOutput.stopTTS()
        setState(newState)
    }

    override fun close() {
        scope.cancel()
        voiceOutput.close()
    }
}

private fun VoiceAssistantExternalWakeWord.toOffer() = ExternalWakeWordOffer(
    id = id,
    phrase = wakeWord,
    languages = trainedLanguagesList.toList(),
    modelType = modelType,
    size = modelSize,
    sha256 = modelHash,
    url = url,
)
