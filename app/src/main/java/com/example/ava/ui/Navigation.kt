package com.example.ava.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.ava.ui.screens.home.HomeScreen
import com.example.ava.ui.screens.settings.AudioProcessingScreen
import com.example.ava.ui.screens.settings.SettingsScreen
import com.example.ava.ui.satellite.SatelliteRoute
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.serialization.Serializable

/** The device screen (clock, tiles, system); Ava's home is reachable from its gear. */
@Serializable
object SatelliteHome

@Serializable
object Home

@Serializable
object Settings

@Serializable
object AudioProcessing

/** @param toSatelliteScreen WP7: each emission goes back to the satellite screen (the assist key, §7.3). */
@Composable
fun MainNavHost(toSatelliteScreen: Flow<Unit> = emptyFlow()) {
    val navController = rememberNavController()
    LaunchedEffect(navController, toSatelliteScreen) {
        toSatelliteScreen.collect { navController.popBackStack<SatelliteHome>(inclusive = false) }
    }
    NavHost(navController = navController, startDestination = SatelliteHome) {
        composable<SatelliteHome> {
            SatelliteRoute(navController)
        }
        composable<Home> {
            HomeScreen(navController)
        }
        composable<Settings> {
            SettingsScreen(navController)
        }
        composable<AudioProcessing> {
            AudioProcessingScreen(navController)
        }
    }
}