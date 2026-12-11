package com.example.ava

import android.Manifest
import android.content.Context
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
import com.example.ava.ui.MainNavHost
import com.example.ava.ui.satellite.LocalDisplayLanguage
import com.example.ava.ui.satellite.LocalSatelliteStrings
import com.example.ava.ui.satellite.SatelliteStrings
import com.example.ava.ui.services.ServiceViewModel
import com.example.ava.ui.services.rememberLaunchWithMultiplePermissions
import com.example.ava.ui.theme.AvaTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val serviceViewModel: ServiceViewModel by viewModels()

    /** WP5: the UI language setting, followed at once (the activity is recreated on a change). */
    @Inject
    lateinit var displaySettings: DisplaySettingsStore

    /** The UI language the resources and tables of this instance use. */
    private lateinit var uiLanguage: DisplayLanguage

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
        setContent {
            AvaTheme {
                CompositionLocalProvider(
                    LocalSatelliteStrings provides SatelliteStrings.of(uiLanguage),
                    LocalDisplayLanguage provides uiLanguage,
                ) {
                    OnCreate()
                    MainNavHost()
                }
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
