package com.example.ava

import android.app.Application
import com.example.ava.language.AppLanguage
import com.example.ava.satellite.DisplaySettingsStore
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import timber.log.Timber
import javax.inject.Inject

@HiltAndroidApp
class AvaApplication : Application() {
    @Inject
    lateinit var displaySettings: DisplaySettingsStore

    override fun onCreate() {
        super.onCreate()
        Timber.plant(Timber.DebugTree())
        // WP5: mirror the UI language for the synchronous context override (AppLanguage), whoever changes it
        // (settings screen, the display_language entity), also while no activity runs
        displaySettings.getFlow { language }
            .onEach { AppLanguage.store(this, it) }
            .launchIn(CoroutineScope(SupervisorJob() + Dispatchers.IO))
    }
}
