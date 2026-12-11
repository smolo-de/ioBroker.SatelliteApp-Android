package com.example.ava.ui

import android.app.Application
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToIndex
import androidx.navigation.compose.rememberNavController
import com.example.ava.autostart.AssistAlias
import com.example.ava.esphome.Connected
import com.example.ava.satellite.DisplaySettings
import com.example.ava.satellite.TalkBlock
import com.example.ava.satellite.VoiceTuningSettings
import com.example.ava.satellite.VoiceUiState.Phase
import com.example.ava.settings.MicrophoneSettings
import com.example.ava.settings.VoiceSatelliteSettings
import com.example.ava.support.FakeDisplaySettingsStore
import com.example.ava.support.FakeVoiceTuningSettingsStore
import com.example.ava.support.fakeMicrophoneSettings
import com.example.ava.support.fakePlayerSettings
import com.example.ava.support.fakeSatelliteSettings
import com.example.ava.support.wakeWordAssetDir
import com.example.ava.wakewords.external.ExternalWakeWordStore
import com.example.ava.ui.satellite.SatelliteStrings
import com.example.ava.ui.screens.home.HomeLayout
import com.example.ava.ui.screens.settings.SatelliteSettingsViewModel
import com.example.ava.ui.screens.settings.SettingsScreen
import com.example.ava.ui.screens.settings.SettingsViewModel
import com.example.ava.ui.services.ServiceToggleView
import com.example.ava.ui.services.components.TimerState
import com.example.ava.ui.theme.AvaTheme
import com.example.ava.ui.voice.HomeTalkView
import com.example.ava.ui.voice.ringLabel
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * WP5: JVM screenshots of the settings screen in Deutsch and English (portrait phone, landscape tablet) and of
 * Ava's home screen in Deutsch, with the Android resources of the qualifier's language. Opt-in like
 * [SatelliteScreenshotTest] (`SAT_SCREENSHOTS=1`); the PNG files go to `app/build/satellite-screenshots/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class)
class SettingsScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private val dir = File(System.getProperty("sat.screenshotDir") ?: "build/satellite-screenshots")

    @Before
    fun enabled() {
        assumeTrue("SAT_SCREENSHOTS is not 1: screenshots skipped", System.getenv("SAT_SCREENSHOTS") == "1")
        dir.mkdirs()
    }

    @Test
    @Config(qualifiers = "de-rDE-w411dp-h891dp-port-xhdpi")
    fun phone_de() = settings("phone_settings_de")

    @Test
    @Config(qualifiers = "en-rUS-w411dp-h891dp-port-xhdpi")
    fun phone_en() = settings("phone_settings_en")

    @Test
    @Config(qualifiers = "de-rDE-w1280dp-h800dp-land-mdpi")
    fun tablet_de() = settings("tablet_settings_de")

    @Test
    @Config(qualifiers = "en-rUS-w1280dp-h800dp-land-mdpi")
    fun tablet_en() = settings("tablet_settings_en")

    @Test
    @Config(qualifiers = "de-rDE-w411dp-h891dp-port-xhdpi")
    fun phone_home_de() = home("phone_home_de")

    /** WP7: the voice group with "listen for the wake word" off and "offer as digital assistant" on. */
    @Test
    @Config(qualifiers = "de-rDE-w411dp-h891dp-port-xhdpi")
    fun phone_voice_options_de() = settings("phone_settings_voice_options_de", withoutWakeWord = true)

    @Test
    @Config(qualifiers = "en-rUS-w411dp-h891dp-port-xhdpi")
    fun phone_voice_options_en() = settings("phone_settings_voice_options_en", withoutWakeWord = true)

    @Test
    @Config(qualifiers = "de-rDE-w1280dp-h800dp-land-mdpi")
    fun tablet_home_de() = home("tablet_home_de")

    private fun settings(name: String, withoutWakeWord: Boolean = false) {
        val context = RuntimeEnvironment.getApplication()
        if (withoutWakeWord) AssistAlias.setEnabled(context, true)
        // Robolectric lists no assets here: the picker shows the wake words as downloaded ones (WP5 lists those too)
        val external = File(context.filesDir, ExternalWakeWordStore.DIR_NAME).apply { mkdirs() }
        for (id in listOf("iobroker", "hey_bro")) {
            File(wakeWordAssetDir(), "$id.json").copyTo(File(external, "$id.json"), overwrite = true)
            File(wakeWordAssetDir(), "$id.tflite").copyTo(File(external, "$id.tflite"), overwrite = true)
        }
        val satellite = fakeSatelliteSettings(VoiceSatelliteSettings(name = "Küche Tablet", autoStart = true))
        val viewModel = SettingsViewModel(
            context, satellite, fakePlayerSettings(), fakeMicrophoneSettings(MicrophoneSettings(wakeWord = "iobroker")),
        )
        val satelliteViewModel = SatelliteSettingsViewModel(
            context,
            FakeDisplaySettingsStore(DisplaySettings(dayBrightness = 80, nightMode = true, nightBrightness = 10)),
            FakeVoiceTuningSettingsStore(VoiceTuningSettings(micGainDb = 12f, listenForWakeWord = !withoutWakeWord)),
            satellite,
        )
        compose.setContent {
            AvaTheme(darkTheme = false, dynamicColor = false) {
                SettingsScreen(rememberNavController(), viewModel, satelliteViewModel, serviceViewModel = null)
            }
        }
        compose.waitForIdle()
        // the whole list, one screen at a time: the first item of each shot
        val list = compose.onNode(hasScrollToIndexAction())
        // WP7: only the voice group (it starts after the display group)
        val firsts = if (withoutWakeWord) listOf(14) else listOf(0, 7, 14, 21, 28, 35)
        for ((i, first) in firsts.withIndex()) {
            list.performScrollToIndex(first)
            compose.waitForIdle()
            compose.onRoot().captureRoboImage(File(dir, "${name}_${i + 1}.png").path)
        }
    }

    private fun home(name: String) {
        val t = SatelliteStrings.DE.voice
        compose.setContent {
            AvaTheme(darkTheme = false, dynamicColor = false) {
                HomeLayout(
                    timerState = TimerState(emptyList(), kotlin.time.Clock.System.now()),
                    onSettings = {},
                    talk = { HomeTalkView(Phase.Idle, null as TalkBlock?, ringLabel(Phase.Idle, null, t)) {} },
                    serviceControl = { ServiceToggleView(Connected, available = true, onStart = {}, onStop = {}) },
                )
            }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage(File(dir, "$name.png").path)
    }
}
