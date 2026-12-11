package com.example.ava

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.example.ava.language.AppLanguage
import com.example.ava.permissions.VOICE_SATELLITE_PERMISSIONS
import com.example.ava.satellite.DisplayLanguage
import com.example.ava.satellite.DisplaySettingsStore
import com.example.ava.satellite.isAssistLaunch
import com.example.ava.ui.MainNavHost
import com.example.ava.ui.satellite.LocalDisplayLanguage
import com.example.ava.ui.satellite.LocalSatelliteStrings
import com.example.ava.ui.satellite.SatelliteStrings
import com.example.ava.ui.services.ServiceViewModel
import com.example.ava.ui.services.rememberLaunchWithMultiplePermissions
import com.example.ava.ui.theme.AvaTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val serviceViewModel: ServiceViewModel by viewModels()

    /** WP5: the UI language setting, followed at once (the activity is recreated on a change). */
    @Inject
    lateinit var displaySettings: DisplaySettingsStore

    /** The UI language the resources and tables of this instance use. */
    private lateinit var uiLanguage: DisplayLanguage

    /** WP7: assist launches not handled yet (one is enough); per instance, so a recreate starts empty. */
    private val assistLaunches = Channel<Unit>(Channel.CONFLATED)

    /** WP7: tells the navigation to go back to the satellite screen. */
    private val toSatelliteScreen = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    override fun attachBaseContext(newBase: Context) {
        // WP5: Ava's resources in the chosen language (docs/ARCHITECTURE.md §7.2)
        uiLanguage = AppLanguage.current(newBase)
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        followLanguageSetting()
        // WP7: a cold start by the assist key; a recreate (configuration, language) keeps the old intent: not again
        takeAssistLaunch(intent, restored = savedInstanceState != null)
        handleAssistLaunches()
        setContent {
            AvaTheme {
                CompositionLocalProvider(
                    LocalSatelliteStrings provides SatelliteStrings.of(uiLanguage),
                    LocalDisplayLanguage provides uiLanguage,
                ) {
                    OnCreate()
                    MainNavHost(toSatelliteScreen)
                }
            }
        }
    }

    /** WP7: MainActivity is singleTask, so the assist key reaches a running instance here. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeAssistLaunch(intent, restored = false)
    }

    private fun takeAssistLaunch(intent: Intent?, restored: Boolean) {
        if (intent != null && isAssistLaunch(intent.action, intent.flags, restored)) assistLaunches.trySend(Unit)
    }

    /**
     * WP7 (docs/ARCHITECTURE.md §7.3): each assist launch, once, when the activity is resumed (a stopped satellite
     * may only be started in the foreground): the satellite screen comes to the front (from the settings or Ava's
     * home; the voice overlays cover any page of it) and the satellite decides what the key does.
     */
    private fun handleAssistLaunches() = lifecycleScope.launch {
        for (launch in assistLaunches) {
            lifecycle.withResumed {
                toSatelliteScreen.tryEmit(Unit)
                serviceViewModel.assist()
            }
        }
    }

    /**
     * A change of the language (settings screen, or the `display_language` entity while the app is open) is mirrored
     * for [attachBaseContext] and recreates the activity, so both string systems switch at once.
     */
    private fun followLanguageSetting() = displaySettings.getFlow { language }
        .onEach { code ->
            AppLanguage.store(this, code)
            if (DisplayLanguage.resolve(code, AppLanguage.systemLocale()) != uiLanguage) recreate()
        }
        .launchIn(lifecycleScope)

    @Composable
    fun OnCreate() {
        val permissionsLauncher = rememberLaunchWithMultiplePermissions(
            onPermissionGranted = { serviceViewModel.autoStartServiceIfRequired() },
            // WP5: the satellite needs the microphone; a refused notification permission does not stop autostart
            onPermissionDenied = { denied ->
                if (Manifest.permission.RECORD_AUDIO !in denied) serviceViewModel.autoStartServiceIfRequired()
            }
        )
        // WP5: not at creation but when the activity is resumed for the first time: after a boot it is created
        // behind the lock screen, and a foreground service with the microphone may only start in the foreground
        LaunchedEffect(Unit) {
            lifecycle.withResumed { permissionsLauncher.launch(VOICE_SATELLITE_PERMISSIONS) }
        }
    }
}
