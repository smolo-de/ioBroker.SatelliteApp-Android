package com.example.ava.ui.services

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ava.R
import com.example.ava.esphome.EspHomeState
import com.example.ava.esphome.Stopped
import com.example.ava.permissions.VOICE_SATELLITE_PERMISSIONS
import com.example.ava.utils.translate
import kotlinx.coroutines.flow.flowOf

/**
 * The service start/stop control of Ava's home screen, made small for the right edge (docs/ARCHITECTURE.md §7.1):
 * the state in a short line and a small Start / Stop button. Same logic as [StartStopVoiceSatellite].
 */
@Composable
fun ServiceToggle(viewModel: ServiceViewModel = hiltViewModel()) {
    val service by viewModel.satellite.collectAsStateWithLifecycle(null)
    val current = service
    val state by remember(current) { current?.voiceSatelliteState ?: flowOf(Stopped) }.collectAsStateWithLifecycle(Stopped)
    val launch = rememberLaunchWithMultiplePermissions(onPermissionGranted = { current?.startVoiceSatellite() })
    ServiceToggleView(
        state = state,
        available = current != null,
        onStart = { launch.launch(VOICE_SATELLITE_PERMISSIONS) },
        onStop = { current?.stopVoiceSatellite() },
    )
}

/** [ServiceToggle] without the view model (screenshots). */
@Composable
fun ServiceToggleView(state: EspHomeState, available: Boolean, onStart: () -> Unit, onStop: () -> Unit) {
    val resources = LocalResources.current
    val started = state !is Stopped
    Column(
        Modifier.widthIn(max = 112.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = remember(state) { state.translate(resources) },
            color = stateColor(state),
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
        val padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)
        if (started) {
            OutlinedButton(onClick = onStop, enabled = available, contentPadding = padding, modifier = Modifier.heightIn(min = 32.dp)) {
                Text(stringResource(R.string.label_stop_service), style = MaterialTheme.typography.labelMedium)
            }
        } else {
            FilledTonalButton(onClick = onStart, enabled = available, contentPadding = padding, modifier = Modifier.heightIn(min = 32.dp)) {
                Text(stringResource(R.string.label_start_service), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
