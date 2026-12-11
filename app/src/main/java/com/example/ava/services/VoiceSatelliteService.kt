package com.example.ava.services

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.IBinder
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import com.example.ava.esphome.EspHomeDevice
import com.example.ava.esphome.Stopped
import com.example.ava.esphome.android.appVersionName
import com.example.ava.esphome.nodeName
import com.example.ava.language.AppLanguage
import com.example.ava.language.localized
import com.example.ava.notifications.createVoiceSatelliteServiceNotification
import com.example.ava.notifications.createVoiceSatelliteServiceNotificationChannel
import com.example.ava.satellite.Satellite
import com.example.ava.satellite.DisplaySettingsStore
import com.example.ava.satellite.SatelliteBuilder
import com.example.ava.satellite.SatelliteState
import com.example.ava.nsd.NsdRegistration
import com.example.ava.nsd.registerVoiceSatelliteNsd
import com.example.ava.settings.VoiceSatelliteSettings
import com.example.ava.settings.VoiceSatelliteSettingsStore
import com.example.ava.utils.setTrustAllSSLCertificates
import com.example.ava.utils.translate
import com.example.ava.wakelocks.WifiWakeLock
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject

@androidx.annotation.OptIn(UnstableApi::class)
@AndroidEntryPoint
class VoiceSatelliteService() : LifecycleService() {
    @Inject
    lateinit var satelliteSettingsStore: VoiceSatelliteSettingsStore

    @Inject
    lateinit var satelliteBuilder: SatelliteBuilder

    /** WP5: the notification texts follow the UI language setting. */
    @Inject
    lateinit var displaySettingsStore: DisplaySettingsStore

    private val wifiWakeLock = WifiWakeLock()
    private var voiceSatelliteNsd = AtomicReference<NsdRegistration?>(null)
    private val _voiceSatellite = MutableStateFlow<EspHomeDevice?>(null)
    private val _satellite = MutableStateFlow<Satellite?>(null)

    /** WP6: one start at a time; a stop cancels a start in progress (main thread only). */
    private val startFlight = StartFlight()

    /** The state of the device UI while the satellite runs (docs/ARCHITECTURE.md §6.4), else null. */
    val satelliteState: Flow<SatelliteState?> = _satellite.map { it?.state }

    val voiceSatelliteState = _voiceSatellite.flatMapLatest {
        it?.voiceAssistant?.state ?: flowOf(Stopped)
    }

    val voiceTimers = _voiceSatellite.flatMapLatest {
        it?.voiceAssistant?.allTimers ?: flowOf(listOf())
    }

    /** WP5: false (logged, the satellite stays stopped) when Android refuses the start, e.g. from the background. */
    fun startVoiceSatellite(): Boolean {
        val serviceIntent = Intent(this, this::class.java)
        return startForegroundServiceSafely(applicationContext, serviceIntent)
    }

    /** Stops the satellite and starts it again (the "restart" of the system page). */
    fun restartVoiceSatellite() {
        Timber.d("Restarting voice satellite")
        stopVoiceSatellite()
        startVoiceSatellite()
    }

    fun stopVoiceSatellite() {
        // a start in progress is cancelled: it closes what it builds (restart: the next start runs afresh)
        val startCancelled = startFlight.cancel()
        val satellite = _satellite.getAndUpdate { null }
        _voiceSatellite.value = null
        if (satellite != null || startCancelled) {
            Timber.d("Stopping voice satellite")
            satellite?.close()
            voiceSatelliteNsd.getAndSet(null)?.unregister(this)
            wifiWakeLock.release()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    // WP5: the resources of the service in the chosen UI language (docs/ARCHITECTURE.md §7.2)
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate() {
        super.onCreate()
        wifiWakeLock.create(applicationContext, TAG)
        createVoiceSatelliteServiceNotificationChannel(this)
        updateNotificationOnStateChanges()
        startNetworkSettingsObserver()
    }

    class VoiceSatelliteBinder(val service: VoiceSatelliteService) : Binder()

    override fun onBind(intent: Intent): IBinder {
        super.onBind(intent)
        return VoiceSatelliteBinder(this)
    }

    @androidx.annotation.RequiresPermission(android.Manifest.permission.RECORD_AUDIO)
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lifecycleScope.launch {
            // already started?
            if (_voiceSatellite.value != null) return@launch
            // WP6: single-flight; the start suspends, so a second intent must not build a second satellite
            val ticket = startFlight.begin()
            if (ticket == null) {
                Timber.d("Voice satellite start already in progress")
                return@launch
            }
            try {
                startSatellite(ticket)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // WP6: logged, the satellite stays stopped and the next start works
                Timber.e(e, "Starting the voice satellite failed")
                if (startFlight.isCurrent(ticket)) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            } finally {
                startFlight.finish(ticket)
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    @androidx.annotation.RequiresPermission(android.Manifest.permission.RECORD_AUDIO)
    private suspend fun startSatellite(ticket: Long) {
        Timber.d("Starting voice satellite")
        // WP5: refused (background, microphone type on Android 14+): stay stopped instead of crashing
        val foreground = tryStartForeground {
            startForeground(
                2,
                createVoiceSatelliteServiceNotification(
                    this@VoiceSatelliteService,
                    Stopped.translate(localized().resources)
                )
            )
        }
        if (!foreground) {
            stopSelf()
            return
        }
        satelliteSettingsStore.ensureMacAddressIsSet()
        val settings = satelliteSettingsStore.get()
        val satellite = satelliteBuilder.build(lifecycleScope.coroutineContext) {
            restartVoiceSatellite()
        }
        // WP6: a stop (or restart) came while building: this start is void, its satellite never runs
        if (!startFlight.isCurrent(ticket)) {
            Timber.d("Voice satellite start cancelled by a stop")
            satellite.close()
            return
        }
        try {
            satellite.start()
        } catch (e: Exception) {
            satellite.close()
            throw e
        }
        _satellite.value = satellite
        _voiceSatellite.value = satellite.device
        voiceSatelliteNsd.set(registerVoiceSatelliteNsd(settings))
        wifiWakeLock.acquire()
    }

    fun startNetworkSettingsObserver() = satelliteSettingsStore.trustAllSSLCerts.onEach {
        setTrustAllSSLCertificates(it)
    }.launchIn(lifecycleScope)

    private fun updateNotificationOnStateChanges() = _voiceSatellite
        .flatMapLatest {
            it?.voiceAssistant?.state ?: emptyFlow()
        }
        // WP5: also when the UI language changes (the context is localized afresh)
        .combine(displaySettingsStore.getFlow { language }) { state, _ -> state }
        .onEach {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(
                2,
                createVoiceSatelliteServiceNotification(
                    this,
                    it.translate(localized().resources)
                )
            )
        }
        .launchIn(lifecycleScope)

    private fun registerVoiceSatelliteNsd(settings: VoiceSatelliteSettings) =
        registerVoiceSatelliteNsd(
            context = this,
            name = nodeName(settings.name, settings.macAddress),
            port = settings.serverPort,
            macAddress = settings.macAddress,
            friendlyName = settings.name,
            projectName = packageName,
            projectVersion = appVersionName()
        )

    override fun onDestroy() {
        startFlight.cancel()
        _voiceSatellite.value = null
        _satellite.getAndUpdate { null }?.close()
        voiceSatelliteNsd.getAndSet(null)?.unregister(this)
        wifiWakeLock.release()
        super.onDestroy()
    }

    companion object {
        const val TAG = "VoiceSatelliteService"
    }
}