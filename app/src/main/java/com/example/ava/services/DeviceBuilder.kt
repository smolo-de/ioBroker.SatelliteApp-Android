package com.example.ava.services

import android.content.Context
import android.media.AudioManager
import android.os.Build
import androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC
import androidx.media3.common.C.AUDIO_CONTENT_TYPE_SPEECH
import androidx.media3.common.C.USAGE_ASSISTANT
import androidx.media3.common.C.USAGE_MEDIA
import com.example.ava.esphome.EspHomeDevice
import com.example.ava.esphome.android.appVersionName
import com.example.ava.esphome.buildDeviceInfo
import com.example.ava.esphome.android.logger.TimberLogger
import com.example.ava.esphome.android.mediaplayer.media3MediaPlayer
import com.example.ava.esphome.android.microphone.audioRecordMicrophoneFlow
import com.example.ava.esphome.android.wakeword.MicroWakeWord
import com.example.ava.esphome.entities.Entity
import com.example.ava.esphome.entities.MediaPlayerEntity
import com.example.ava.esphome.entities.SwitchEntity
import com.example.ava.esphome.voiceassistant.VoiceAssistant
import com.example.ava.esphome.voiceassistant.VoiceInputImpl
import com.example.ava.esphome.voiceassistant.VoiceOutputImpl
import com.example.ava.server.ServerImpl
import com.example.ava.settings.AudioProcessingSettingsStore
import com.example.ava.settings.MicrophoneSettingsStore
import com.example.ava.settings.PlayerSettingsStore
import com.example.ava.settings.VoiceSatelliteSettingsStore
import com.example.ava.settings.availableStopWords
import com.example.ava.settings.availableWakeWords
import com.example.ava.esphome.android.wakeword.checkMicroWakeWordModel
import com.example.ava.satellite.DisplaySettingsStore
import com.example.ava.satellite.GainVoiceInput
import com.example.ava.satellite.OnDemandVoiceInput
import com.example.ava.satellite.VoiceTuningSettingsStore
import com.example.ava.satellite.withSensitivity
import com.example.ava.wakewords.external.ExternalWakeWordStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.combine
import java.io.File
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext

class DeviceBuilder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val satelliteSettingsStore: VoiceSatelliteSettingsStore,
    private val microphoneSettingsStore: MicrophoneSettingsStore,
    private val audioProcessingSettingsStore: AudioProcessingSettingsStore,
    private val playerSettingsStore: PlayerSettingsStore,
    private val displaySettingsStore: DisplaySettingsStore,
    private val voiceTuningSettingsStore: VoiceTuningSettingsStore,
) {
    /** WP4: wake words downloaded from the adapter, in app-private files (survive a restart). */
    private val externalWakeWords = ExternalWakeWordStore(
        dir = File(context.filesDir, ExternalWakeWordStore.DIR_NAME),
        checkModel = ::checkMicroWakeWordModel,
        // WP5: the store is capped; the active wake words are never removed to make room
        active = { microphoneSettingsStore.activeWakeWords.get().toSet() },
    )

    /** [extraEntities]: entity instances of the device UI (WP4), appended to Ava's. */
    suspend fun buildVoiceSatellite(
        coroutineContext: CoroutineContext,
        extraEntities: List<Entity> = emptyList()
    ): EspHomeDevice {
        val satelliteSettings = satelliteSettingsStore.get()
        // Need a reference to voiceOutput as it needs to be passed to
        // both the VoiceAssistant and MediaPlayerEntity
        val voiceOutput = playerSettingsStore.toVoiceOutput()
        return EspHomeDevice(
            coroutineContext = coroutineContext,
            port = satelliteSettings.serverPort,
            server = ServerImpl(),
            deviceInfo = buildDeviceInfo(
                friendlyName = satelliteSettings.name,
                macAddress = satelliteSettings.macAddress,
                model = Build.MODEL,
                manufacturer = Build.MANUFACTURER,
                projectName = context.packageName,
                projectVersion = context.appVersionName()
            ),
            voiceAssistant = VoiceAssistant(
                coroutineContext = coroutineContext,
                voiceInput = microphoneSettingsStore.toVoiceInput(),
                voiceOutput = voiceOutput,
                externalWakeWords = externalWakeWords,
            ),
            logger = TimberLogger(),
            entities = listOf(
                MediaPlayerEntity(
                    key = 0,
                    name = "Media Player",
                    objectId = "media_player",
                    mediaPlayer = voiceOutput,
                    getVolumeState = playerSettingsStore.volume,
                    setVolume = { playerSettingsStore.volume.set(it) },
                    getMutedState = playerSettingsStore.muted,
                    setMuted = { playerSettingsStore.muted.set(it) }
                ),
                SwitchEntity(
                    key = 1,
                    // WP4: the firmware's name and object id (base/core.yaml); key unchanged
                    name = "Microphone Mute",
                    objectId = "microphone_mute",
                    getState = microphoneSettingsStore.muted
                ) { microphoneSettingsStore.muted.set(it) },
                SwitchEntity(
                    key = 2,
                    name = "Wake sound",
                    objectId = "wake_sound",
                    getState = playerSettingsStore.enableWakeSound
                ) { playerSettingsStore.enableWakeSound.set(it) },
                SwitchEntity(
                    key = 3,
                    name = "Repeat Timer Sound",
                    objectId = "repeat_timer_sound",
                    getState = playerSettingsStore.repeatTimerFinishedSound
                ) { playerSettingsStore.repeatTimerFinishedSound.set(it) }
            ) + extraEntities
        )
    }

    /**
     * WP4: the bundled and the downloaded wake words with the cutoffs of the sensitivity setting (a change restarts
     * the microphone, so the detector reloads them), and the microphone gain on the streamed audio.
     * WP7: outermost, the setting "Listen for the wake word" (on demand: the microphone runs only during an activity;
     * `wireSatellite` feeds it the state of the assistant).
     */
    private fun MicrophoneSettingsStore.toVoiceInput() = OnDemandVoiceInput(
        inner = gainVoiceInput(),
        listenForWakeWord = voiceTuningSettingsStore.listenForWakeWord,
    )

    private fun MicrophoneSettingsStore.gainVoiceInput() = GainVoiceInput(
        inner = VoiceInputImpl(
            microphone = combine(
                audioProcessingSettingsStore.toMicrophone(),
                voiceTuningSettingsStore.sensitivityChanges
            ) { microphone, _ -> microphone },
            wakeWord = MicroWakeWord(),
            availableWakeWords = {
                val tuning = voiceTuningSettingsStore.get()
                val bundled = get().availableWakeWords(context)
                val downloaded = externalWakeWords.stored().filter { d -> bundled.none { it.id == d.id } }
                (bundled + downloaded).withSensitivity(tuning.sensitivity, tuning.wakeWordThreshold)
            },
            availableStopWords = { get().availableStopWords(context) },
            activeWakeWords = activeWakeWords,
            activeStopWords = activeStopWords,
            muted = muted
        ),
        gainDb = voiceTuningSettingsStore.micGainDb,
    )

    private fun AudioProcessingSettingsStore.toMicrophone() = audioRecordMicrophoneFlow(
        audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager,
        audioSource = audioSource,
        audioMode = audioMode,
        useSpeakerphone = speakerphone
    )

    private suspend fun PlayerSettingsStore.toVoiceOutput(): VoiceOutputImpl {
        val playerSettings = get()
        return VoiceOutputImpl(
            ttsPlayer = context.media3MediaPlayer(
                USAGE_ASSISTANT,
                AUDIO_CONTENT_TYPE_SPEECH,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK

            ),
            mediaPlayer = context.media3MediaPlayer(
                USAGE_MEDIA,
                AUDIO_CONTENT_TYPE_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            ),
            // WP4: night mode skips the wake sound, as the firmware
            enableWakeSound = { enableWakeSound.get() && !displaySettingsStore.nightMode.get() },
            wakeSound = { wakeSound.get() },
            timerFinishedSound = { timerFinishedSound.get() },
            repeatTimerFinishedSound = { repeatTimerFinishedSound.get() },
            enableErrorSound = { enableErrorSound.get() },
            errorSound = { errorSound.get() },
            volume = playerSettings.volume,
            muted = playerSettings.muted,
        )
    }
}