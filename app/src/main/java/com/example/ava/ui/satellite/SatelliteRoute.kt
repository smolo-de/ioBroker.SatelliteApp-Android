package com.example.ava.ui.satellite

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.example.ava.ui.Home
import com.example.ava.ui.Settings
import com.example.ava.ui.screens.home.HomeScreen
import com.example.ava.ui.services.ServiceViewModel
import com.example.ava.ui.voice.VoiceOverlays
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flowOf

/** How long the start may take before Ava's start screen is shown instead (the service binds, autostart runs). */
private const val START_GRACE_MS = 2_000L

/**
 * The first screen of the app. While the satellite runs (and the microphone is allowed): the device screen
 * ([SatelliteScreen]). Otherwise Ava's home screen with its start button and permission request, so the user is
 * never left with an empty screen; the device screen takes over as soon as the satellite runs.
 *
 * The voice overlays of WP4 go into the slot of [SatelliteScreen].
 */
@Composable
fun SatelliteRoute(navController: NavController, viewModel: ServiceViewModel = hiltViewModel()) {
    val service by viewModel.satellite.collectAsStateWithLifecycle()
    val state by remember(service) { service?.satelliteState ?: flowOf(null) }.collectAsStateWithLifecycle(null)
    val context = LocalContext.current
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumed++
        onPauseOrDispose { }
    }
    val micAllowed = remember(resumed) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    var grace by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(START_GRACE_MS)
        grace = false
    }

    val current = state
    when {
        current != null && micAllowed -> SatelliteScreen(
            current,
            onOpenApp = { navController.navigate(Home) },
            onSettings = { navController.navigate(Settings) },
            voiceOverlays = { VoiceOverlays(current) },
        )
        grace && micAllowed -> Box(Modifier.fillMaxSize().background(Color.Black))
        else -> HomeScreen(navController)
    }
}
