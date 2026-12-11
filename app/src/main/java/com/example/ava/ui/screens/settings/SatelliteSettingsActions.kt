package com.example.ava.ui.screens.settings

import android.content.ActivityNotFoundException
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.example.ava.autostart.openAssistantSettings
import com.example.ava.autostart.overlayPermissionIntent
import com.example.ava.satellite.DisplayLanguage
import com.example.ava.satellite.KeepScreenOn
import com.example.ava.satellite.SatelliteState
import com.example.ava.satellite.WakeWordSensitivity
import com.example.ava.ui.services.ServiceViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * The [SatelliteSettingsActions] of the app: the view model writes the stores; the running satellite (if any) takes
 * the day brightness as the entity does, and is restarted after a setting it only reads when it starts
 * (`languageFromAssistant`, `experimentalOverlayAsk`). A stopped satellite stays stopped.
 */
@Composable
fun rememberSatelliteSettingsActions(
    viewModel: SatelliteSettingsViewModel,
    service: ServiceViewModel?,
): SatelliteSettingsActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }
    return remember(viewModel, service, context, scope) {
        suspend fun running(): SatelliteState? = service?.satellite?.value?.satelliteState?.first()

        fun restartAfter(job: Job) = scope.launch {
            job.join()
            val satellite = service?.satellite?.value ?: return@launch
            if (satellite.satelliteState.first() != null) satellite.restartVoiceSatellite()
        }

        object : SatelliteSettingsActions {
            override fun language(language: DisplayLanguage?) {
                viewModel.setLanguage(language)
            }

            override fun dayBrightness(percent: Int) {
                scope.launch { viewModel.setDayBrightness(percent, running()?.setDayBrightness) }
            }

            override fun resetDayBrightness() {
                viewModel.resetDayBrightness()
            }

            override fun nightMode(on: Boolean) {
                viewModel.setNightMode(on)
            }

            override fun nightBrightness(percent: Int) {
                viewModel.setNightBrightness(percent)
            }

            override fun keepScreenOn(mode: KeepScreenOn) {
                viewModel.setKeepScreenOn(mode)
            }

            override fun fullScreen(on: Boolean) {
                viewModel.setFullScreen(on)
            }

            override fun micGain(db: Float) {
                viewModel.setMicGain(db)
            }

            override fun sensitivity(sensitivity: WakeWordSensitivity) {
                viewModel.setSensitivity(sensitivity)
            }

            override fun threshold(threshold: Float) {
                viewModel.setThreshold(threshold)
            }

            override fun recordHistory(on: Boolean) {
                viewModel.setRecordHistory(on)
            }

            override fun languageFromAssistant(on: Boolean) {
                restartAfter(viewModel.setLanguageFromAssistant(on))
            }

            override fun overlayAsk(on: Boolean) {
                restartAfter(viewModel.setOverlayAsk(on))
            }

            override fun autoStart(on: Boolean) {
                viewModel.setAutoStart(on)
            }

            override fun allowOverlay() {
                try {
                    context.startActivity(context.overlayPermissionIntent())
                } catch (e: ActivityNotFoundException) {
                    Timber.w(e, "No screen for the overlay permission")
                }
            }

            override fun homeAlias(on: Boolean) {
                viewModel.setHomeAlias(on)
            }

            override fun listenForWakeWord(on: Boolean) {
                viewModel.setListenForWakeWord(on)
            }

            override fun assistAlias(on: Boolean) {
                viewModel.setAssistAlias(on)
            }

            override fun openAssistantSettings() {
                // the status is read again when the settings screen resumes (refresh above)
                context.openAssistantSettings()
            }
        }
    }
}
