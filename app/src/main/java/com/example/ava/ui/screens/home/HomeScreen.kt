package com.example.ava.ui.screens.home

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults.topAppBarColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.example.ava.R
import com.example.ava.ui.Settings
import com.example.ava.ui.services.ServiceToggle
import com.example.ava.ui.services.ServiceViewModel
import com.example.ava.ui.services.components.TimerState
import com.example.ava.ui.services.components.timerListSection
import com.example.ava.ui.services.components.timerState
import com.example.ava.ui.voice.HomeTalk
import kotlinx.coroutines.flow.flowOf

/**
 * Ava's home screen. WP4 (docs/ARCHITECTURE.md §7.1): the talk ring in the middle, the service start/stop control
 * small at the right; the timers as before. The layout is [HomeLayout].
 */
@Composable
fun HomeScreen(navController: NavController, viewModel: ServiceViewModel = hiltViewModel()) {
    val timerState = timerState(viewModel)
    val service by viewModel.satellite.collectAsStateWithLifecycle()
    val satellite by remember(service) { service?.satelliteState ?: flowOf(null) }.collectAsStateWithLifecycle(null)
    HomeLayout(
        timerState = timerState,
        onSettings = { navController.navigate(Settings) },
        talk = { HomeTalk(satellite) },
        serviceControl = { ServiceToggle(viewModel) },
    )
}

/** The home screen without view models: [talk] in the middle, [serviceControl] small at the right, the timers. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeLayout(
    timerState: TimerState,
    onSettings: () -> Unit,
    talk: @Composable () -> Unit,
    serviceControl: @Composable () -> Unit,
) {
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            CenterAlignedTopAppBar(
                colors = topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
                title = {
                    Text(stringResource(R.string.app_name))
                },
                actions = {
                    IconButton(onClick = onSettings) {
                        Icon(
                            painter = painterResource(R.drawable.settings_24px),
                            contentDescription = stringResource(R.string.label_settings),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        val hasTimers = timerState.timers.isNotEmpty()

        if (isLandscape) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = 16.dp, end = if (hasTimers) 136.dp else 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        talk()
                    }

                    if (hasTimers) {
                        LazyColumn(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            contentPadding = PaddingValues(vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(
                                16.dp,
                                Alignment.CenterVertically
                            )
                        ) {
                            timerListSection(state = timerState)
                        }
                    }
                }
                // small, at the right edge; the ring stays in the middle
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 16.dp)
                ) {
                    serviceControl()
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    Box(Modifier.align(Alignment.Center)) { talk() }
                    Box(Modifier.align(Alignment.CenterEnd)) { serviceControl() }
                }
                if (hasTimers) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        timerListSection(state = timerState)
                    }
                }
            }
        }
    }
}
