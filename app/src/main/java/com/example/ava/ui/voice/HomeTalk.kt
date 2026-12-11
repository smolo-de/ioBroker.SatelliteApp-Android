package com.example.ava.ui.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ava.satellite.DisplaySettings
import com.example.ava.satellite.SatelliteState
import com.example.ava.satellite.TalkBlock
import com.example.ava.satellite.VoiceUiState
import com.example.ava.satellite.talkBlock
import com.example.ava.ui.satellite.LocalSatelliteStrings
import com.example.ava.ui.satellite.SatelliteStrings

/**
 * The talk ring on Ava's home screen (docs/ARCHITECTURE.md §7.1): the same ring as on the clock, with the phase or
 * the reason it is disabled below. [state] = null while the satellite does not run (ring disabled).
 */
@Composable
fun HomeTalk(state: SatelliteState?, size: Dp = 168.dp) {
    if (state == null) {
        // the UI language of the app (MainActivity provides it), not the system's
        val t = LocalSatelliteStrings.current.voice
        HomeTalkView(VoiceUiState.Phase.NotConnected, TalkBlock.NotConnected, t.notRunning, size) {}
        return
    }
    val voice by state.voice.collectAsStateWithLifecycle()
    val lock by state.display.lock.collectAsStateWithLifecycle()
    // WP6: one flow per store, not a new subscription on every recomposition
    val settings by remember(state.settings) { state.settings.getFlow() }.collectAsStateWithLifecycle(DisplaySettings())
    val t = SatelliteStrings.of(settings.displayLanguage).voice
    val block = talkBlock(voice, lock.locked)
    HomeTalkView(voice.phase, block, ringLabel(voice.phase, block, t, voice.wakeWordListening), size) { state.voiceControls.talk() }
}

/** [HomeTalk] without the state holder (screenshots). */
@Composable
fun HomeTalkView(phase: VoiceUiState.Phase, block: TalkBlock?, label: String, size: Dp = 168.dp, onTap: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        TalkRing(phase, block, size, onTap, description = label)
        Text(
            label,
            Modifier.padding(top = 12.dp),
            style = MaterialTheme.typography.titleMedium,
            color = if (block != null && !phase.active) MaterialTheme.colorScheme.outline else ringLook(phase, block).color,
            textAlign = TextAlign.Center,
        )
    }
}
