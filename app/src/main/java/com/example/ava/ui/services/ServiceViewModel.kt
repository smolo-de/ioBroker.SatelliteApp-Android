package com.example.ava.ui.services

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ava.esphome.Stopped
import com.example.ava.satellite.VoiceUiState
import com.example.ava.satellite.assistAction
import com.example.ava.services.AutoStartGate
import com.example.ava.services.VoiceSatelliteService
import com.example.ava.settings.VoiceSatelliteSettingsStore
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.dropWhile
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import javax.inject.Inject

@HiltViewModel
class ServiceViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val settings: VoiceSatelliteSettingsStore
) : ViewModel() {
    /** WP5: one successful autostart per view model; a refused one may be tried again. */
    private val autoStart = AutoStartGate()

    private val _satellite = MutableStateFlow<VoiceSatelliteService?>(null)
    val satellite = _satellite.asStateFlow()

    val voiceTimers = _satellite.flatMapLatest { service ->
        service?.voiceTimers ?: flowOf(emptyList())
    }

    private val serviceConnection = bindService(context) {
        _satellite.value = it
    }

    override fun onCleared() {
        context.unbindService(serviceConnection)
        super.onCleared()
    }

    private fun bindService(
        context: Context,
        connectedChanged: (VoiceSatelliteService?) -> Unit
    ): ServiceConnection {
        val serviceConnection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                (binder as? VoiceSatelliteService.VoiceSatelliteBinder)?.let {
                    connectedChanged(it.service)
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                connectedChanged(null)
            }
        }
        val serviceIntent = Intent(context, VoiceSatelliteService::class.java)
        val bound = context.bindService(
            serviceIntent,
            serviceConnection,
            Context.BIND_AUTO_CREATE
        )
        if (!bound)
            Timber.e("Cannot bind to VoiceAssistantService")
        return serviceConnection
    }

    fun autoStartServiceIfRequired() {
        viewModelScope.launch {
            autoStart.run(enabled = { settings.autoStart.get() }) {
                val service = _satellite.dropWhile { it == null }.first() ?: return@run false
                // WP5: started = the satellite really runs (the service may still refuse the foreground)
                service.startVoiceSatellite() && withTimeoutOrNull(AUTO_START_TIMEOUT_MS) {
                    service.voiceSatelliteState.first { it !is Stopped }
                } != null
            }
        }
    }

    /**
     * WP7: the assist key opened the app (docs/ARCHITECTURE.md §7.3). Call while the activity is in the foreground
     * (a stopped satellite is started here, and Android allows the microphone service only then). A running
     * satellite decides by [assistAction] (`VoiceControls.assist`); a stopped one is started through the safe start
     * path and asked once its voice session is there, or left with its hint after [ASSIST_CONNECT_TIMEOUT_MS].
     */
    fun assist() {
        viewModelScope.launch {
            val service = withTimeoutOrNull(ASSIST_BIND_TIMEOUT_MS) { _satellite.filterNotNull().first() } ?: run {
                Timber.w("Assist: the satellite service is not bound")
                return@launch
            }
            val running = service.satelliteState.first()
            if (running != null) {
                running.voiceControls.assist()
                return@launch
            }
            // START_SATELLITE; without the microphone permission the start screen asks for it first
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
                PackageManager.PERMISSION_GRANTED || !service.startVoiceSatellite()
            ) return@launch
            val connected = withTimeoutOrNull(ASSIST_CONNECT_TIMEOUT_MS) {
                service.satelliteState.filterNotNull()
                    .flatMapLatest { state -> state.voice.map { state to it } }
                    .first { (_, voice) -> voice.phase != VoiceUiState.Phase.NotConnected }
                    .first
            }
            if (connected == null) Timber.i("Assist: no voice session after the start") else connected.voiceControls.assist()
        }
    }

    private companion object {
        /** How long the satellite may take to come up before an autostart counts as failed. */
        const val AUTO_START_TIMEOUT_MS = 15_000L

        /** WP7: the service binds right after the activity is created. */
        const val ASSIST_BIND_TIMEOUT_MS = 5_000L

        /** WP7: how long an assist launch waits for ioBroker.assistant to connect to a satellite it just started. */
        const val ASSIST_CONNECT_TIMEOUT_MS = 15_000L
    }
}