package com.example.ava.ui.voice

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ava.display.port.Clock
import com.example.ava.satellite.RequestTiming
import com.example.ava.satellite.SatelliteState
import com.example.ava.satellite.VoiceControls
import com.example.ava.satellite.VoiceUiState
import com.example.ava.satellite.VoiceUiState.Phase
import com.example.ava.ui.satellite.LocalSatelliteStrings
import com.example.ava.ui.satellite.LocalScreenMetrics
import com.example.ava.ui.satellite.SatelliteColors
import com.example.ava.ui.satellite.consumeTouches
import com.example.ava.ui.tiles.MdiIcon
import com.example.ava.ui.tiles.TileText
import com.example.ava.ui.tiles.UiIcons
import kotlinx.coroutines.delay

/**
 * The voice overlays of the device screen (docs/ARCHITECTURE.md §7, §7.1), for the `voiceOverlays` slot of
 * `SatelliteScreen`: the conversation box (what was heard, the answer, Ja / Nein, Abbrechen, the timing), a small
 * card while listening / thinking without the box, the volume bar and the ringing screen on top.
 */
@Composable
fun BoxScope.VoiceOverlays(state: SatelliteState) {
    val voice by state.voice.collectAsStateWithLifecycle()
    VoiceOverlays(voice, state.clock, state.voiceControls)
}

/** [VoiceOverlays] from a [VoiceUiState] (screenshots). */
@Composable
fun BoxScope.VoiceOverlays(voice: VoiceUiState, clock: Clock, controls: VoiceControls) {
    val running = voice.phase.active || voice.phase == Phase.Error
    val nowMs = rememberNowMs(clock, ticking = voice.request?.finished == false)
    val card = !voice.conversationShown && running
    when {
        voice.conversationShown -> ConversationBox(
            voice, nowMs, running,
            onDismiss = controls::dismissAnswer, onCancel = controls::cancel, onConfirm = controls::confirm,
        )
        card -> RequestCard(voice, nowMs, onCancel = controls::cancel)
    }
    if (voice.volumeShown) VolumeBar(voice.volume, Modifier.align(if (card) Alignment.TopCenter else Alignment.BottomCenter))
    if (voice.ringing) RingingScreen(voice.ringingName, onStop = controls::stopRinging)
}

/**
 * The satellite clock, every 100 ms while [ticking] (the running time of a stage). WP6: returned as a function, so
 * only the composable that calls it (the timing line) is recomposed ten times a second, not the whole overlay.
 */
@Composable
fun rememberNowMs(clock: Clock, ticking: Boolean): () -> Long {
    val now = remember { mutableLongStateOf(clock.nowMs()) }
    LaunchedEffect(ticking) {
        now.longValue = clock.nowMs()
        while (ticking) {
            delay(100)
            now.longValue = clock.nowMs()
        }
    }
    val isTicking by rememberUpdatedState(ticking)
    return remember(clock) { { if (isTicking) now.longValue else clock.nowMs() } }
}

/** The timing line ([timingLine]); the only part of the overlays that reads [nowMs]. */
@Composable
private fun TimingText(
    request: RequestTiming?,
    nowMs: () -> Long,
    size: TextUnit,
    color: Color,
    modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.Start,
) {
    val t = LocalSatelliteStrings.current.voice
    TileText(timingLine(request, nowMs(), t), size, color, modifier, align = align)
}

/**
 * The timing line (§7.1): while a request runs the running time of its stage ("Aufnahme 2,1 s"), afterwards the
 * three stages ("Aufnahme 2,1 s · Warten 1,3 s · Antwort 4,0 s"); "" without a request.
 */
fun timingLine(request: RequestTiming?, nowMs: Long, t: VoiceStrings): String {
    val r = request ?: return ""
    if (!r.finished) return "${t.stageName(r.stage)} ${t.seconds(r.stageElapsedMs(nowMs))}"
    return listOf(
        t.recording to r.recordingMs, t.waiting to r.waitingMs, t.reply to r.replyMs,
    ).filter { it.second != null }.joinToString(" · ") { (name, ms) -> "$name ${t.seconds(ms!!)}" }
}

/** What was heard, as the firmware writes it («…»), or the Ja / Nein touch. */
fun heardLine(voice: VoiceUiState, yes: String, no: String): String = when {
    voice.confirmed != null -> "«${if (voice.confirmed) yes else no}»"
    voice.heard.isNotEmpty() -> "«${voice.heard}»"
    else -> ""
}

/** dialog_box: full screen; a touch on it stops the answer and closes it unless Ja / Nein wait for an answer. */
@Composable
private fun ConversationBox(
    voice: VoiceUiState,
    nowMs: () -> Long,
    running: Boolean,
    onDismiss: () -> Unit,
    onCancel: () -> Unit,
    onConfirm: (Boolean) -> Unit,
) {
    val m = LocalScreenMetrics.current
    val s = LocalSatelliteStrings.current
    val t = s.voice
    Box(
        Modifier.fillMaxSize().background(VoiceColors.Panel)
            .consumeTouches(onTouch = { if (!voice.askYesNo) onDismiss() })
            .padding(m.px(12)),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f).padding(end = m.px(8))) {
                    TileText(heardLine(voice, s.yes, s.no), m.font(16), VoiceColors.Heard, maxLines = 2)
                    // the phase under what was heard, unless the middle already says it (no answer yet)
                    if (voice.answer.isNotEmpty()) {
                        TileText(phaseLine(voice, t), m.font(14), phaseColor(voice.phase), Modifier.padding(top = m.px(2)))
                    }
                }
                if (running) CancelButton(t.cancel, onCancel)
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = m.px(6)), contentAlignment = Alignment.Center) {
                when {
                    voice.answer.isNotEmpty() ->
                        TileText(voice.answer, m.font(22), Color.White, align = TextAlign.Center, maxLines = 9)
                    voice.phase == Phase.Thinking ->
                        TileText(t.thinking, m.font(22), VoiceColors.Thinking, align = TextAlign.Center)
                    voice.phase == Phase.Listening ->
                        TileText(t.listening, m.font(22), VoiceColors.Listening, align = TextAlign.Center)
                }
            }
            if (voice.askYesNo) {
                TileText(
                    t.yesNoHint, m.font(16), VoiceColors.Hint, Modifier.fillMaxWidth().padding(bottom = m.px(8)),
                    align = TextAlign.Center,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    BigButton(s.yes, VoiceColors.Yes) { onConfirm(true) }
                    BigButton(s.no, VoiceColors.No) { onConfirm(false) }
                }
            } else {
                TimingText(
                    voice.request, nowMs, m.font(14), SatelliteColors.Dim,
                    Modifier.fillMaxWidth(), align = TextAlign.Center,
                )
            }
        }
    }
}

/** The phase in words for the box ("" when idle). */
private fun phaseLine(voice: VoiceUiState, t: VoiceStrings): String = when (voice.phase) {
    Phase.Listening -> t.listening
    Phase.Thinking -> t.thinking
    Phase.Replying -> t.replying
    Phase.Error -> t.error
    else -> ""
}

private fun phaseColor(phase: Phase): Color = when (phase) {
    Phase.Listening -> VoiceColors.Listening
    Phase.Thinking -> VoiceColors.Thinking
    Phase.Replying -> VoiceColors.Replying
    Phase.Error -> VoiceColors.Error
    else -> SatelliteColors.Dim
}

/** While listening or thinking without the box: a card at the bottom with the phase, its time and Abbrechen. */
@Composable
private fun BoxScope.RequestCard(voice: VoiceUiState, nowMs: () -> Long, onCancel: () -> Unit) {
    val m = LocalScreenMetrics.current
    val t = LocalSatelliteStrings.current.voice
    val look = ringLook(voice.phase, null)
    Row(
        Modifier.align(Alignment.BottomCenter).padding(bottom = m.px(10), start = m.px(8), end = m.px(8))
            .widthIn(max = m.px(330)).fillMaxWidth()
            .background(VoiceColors.Disc, RoundedCornerShape(m.px(14)))
            .border(m.px(2), look.color, RoundedCornerShape(m.px(14)))
            .consumeTouches()
            .padding(horizontal = m.px(10), vertical = m.px(8)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MdiIcon(look.icon, look.color, m.px(30))
        Column(Modifier.weight(1f).padding(horizontal = m.px(8))) {
            TileText(phaseLine(voice, t), m.font(18), Color.White)
            TimingText(voice.request, nowMs, m.font(14), SatelliteColors.Date)
        }
        CancelButton(t.cancel, onCancel)
    }
}

/** "Abbrechen": red, framed, big enough to hit. */
@Composable
private fun CancelButton(text: String, onClick: () -> Unit) {
    val m = LocalScreenMetrics.current
    var pressed by remember { mutableStateOf(false) }
    Row(
        Modifier
            .background(if (pressed) VoiceColors.No else VoiceColors.Cancel, RoundedCornerShape(m.px(10)))
            .border(m.px(1.5f), VoiceColors.CancelBorder, RoundedCornerShape(m.px(10)))
            .pointerInput(onClick) {
                detectTapGestures(onPress = { pressed = true; tryAwaitRelease(); pressed = false }, onTap = { onClick() })
            }
            .padding(horizontal = m.px(10), vertical = m.px(7)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MdiIcon(UiIcons.CLOSE, Color.White, m.px(18))
        Spacer(Modifier.width(m.px(4)))
        TileText(text, m.font(17), Color.White)
    }
}

/** Ja / Nein: 130 × 48 as btn_confirm_yes / btn_confirm_no. */
@Composable
private fun BigButton(text: String, color: Color, onClick: () -> Unit) {
    val m = LocalScreenMetrics.current
    var pressed by remember { mutableStateOf(false) }
    Box(
        Modifier.width(m.px(130)).height(m.px(48))
            .background(if (pressed) SatelliteColors.KeyPressed else color, RoundedCornerShape(m.px(8)))
            .pointerInput(onClick) {
                detectTapGestures(onPress = { pressed = true; tryAwaitRelease(); pressed = false }, onTap = { onClick() })
            },
        contentAlignment = Alignment.Center,
    ) {
        TileText(text, m.font(22), Color.White, align = TextAlign.Center)
    }
}

/** volume_box: the volume while it changes. */
@Composable
private fun VolumeBar(volume: Float, modifier: Modifier) {
    val m = LocalScreenMetrics.current
    val percent = (volume * 100 + 0.5f).toInt().coerceIn(0, 100)
    Row(
        modifier.padding(m.px(12)).width(m.px(260)).height(m.px(54))
            .background(VoiceColors.Disc, RoundedCornerShape(m.px(12)))
            .padding(m.px(8)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MdiIcon(UiIcons.VOLUME_HIGH, Color.White, m.px(28))
        Spacer(Modifier.width(m.px(10)))
        Box(Modifier.weight(1f).height(m.px(12)).background(VoiceColors.Track, RoundedCornerShape(m.px(6)))) {
            Box(
                Modifier.fillMaxHeight().fillMaxWidth(percent / 100f)
                    .background(VoiceColors.Listening, RoundedCornerShape(m.px(6))),
            )
        }
        Spacer(Modifier.width(m.px(10)))
        TileText("$percent %", m.font(16), Color.White, Modifier.width(m.px(48)), align = TextAlign.End)
    }
}

/** ring_box: orange over everything, "Stopp"; a touch anywhere stops the ring. */
@Composable
private fun RingingScreen(name: String, onStop: () -> Unit) {
    val m = LocalScreenMetrics.current
    val t = LocalSatelliteStrings.current.voice
    Box(Modifier.fillMaxSize().background(VoiceColors.Ring).consumeTouches(onTouch = onStop)) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            MdiIcon("bell", Color.White, m.px(44))
            TileText(t.stop, m.font(72), Color.White, bold = true, align = TextAlign.Center)
        }
        TileText(
            name.ifEmpty { t.timer }, m.font(22), VoiceColors.RingName,
            Modifier.align(Alignment.BottomCenter).padding(bottom = m.px(10), start = m.px(8), end = m.px(8)),
            align = TextAlign.Center,
        )
    }
}
