package com.example.ava.ui.voice

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import com.example.ava.display.port.Clock
import com.example.ava.satellite.CountdownPhase
import com.example.ava.satellite.ListeningAudio
import com.example.ava.satellite.ListeningBar
import com.example.ava.satellite.RequestTiming
import com.example.ava.ui.satellite.LocalSatelliteStrings
import com.example.ava.ui.tiles.TileText
import kotlinx.coroutines.flow.StateFlow

/** How long the running light takes along the bar. */
private const val LIGHT_PERIOD_MS = 1_600

/**
 * The listening bar (docs/ARCHITECTURE.md §7.4): its filled part is the time left until the adapter would give up
 * (listening blue, the last two seconds of waiting for speech amber), a running light moves along it while the
 * microphone streams. WP8/§12: the audio time and the light are read in the draw phase only, so they redraw the bar and
 * recompose nothing; the bar exists only while listening.
 */
@Composable
fun ListeningBarView(
    bar: ListeningBar,
    audio: StateFlow<ListeningAudio>,
    clock: Clock,
    height: Dp,
    modifier: Modifier = Modifier,
) {
    val audioState = audio.collectAsState()
    val light = rememberInfiniteTransition(label = "listening light").animateFloat(
        0f, 1f, infiniteRepeatable(tween(LIGHT_PERIOD_MS, easing = LinearEasing), RepeatMode.Restart), label = "light",
    )
    ListeningBarCanvas(bar, audioState, light, clock, modifier.fillMaxWidth().height(height))
}

@Composable
private fun ListeningBarCanvas(
    bar: ListeningBar,
    audio: State<ListeningAudio>,
    light: State<Float>,
    clock: Clock,
    modifier: Modifier,
) {
    Canvas(modifier) {
        val ms = audio.value.at(clock.nowMs())
        val fraction = bar.fraction(ms)
        val color = if (bar.warning(ms)) VoiceColors.Thinking else VoiceColors.Listening
        val r = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(VoiceColors.Track, cornerRadius = r)
        if (fraction > 0f) drawRoundRect(color, size = Size(size.width * fraction, size.height), cornerRadius = r)
        // the running light: a bright spot that moves along the whole bar, kept inside the rounded track
        val spot = size.width * 0.18f
        val x = -spot + (size.width + spot) * light.value
        val track = Path().apply { addRoundRect(RoundRect(0f, 0f, size.width, size.height, r)) }
        clipPath(track) {
            drawRect(
                Brush.horizontalGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.85f), Color.Transparent),
                    startX = x, endX = x + spot,
                ),
                topLeft = Offset(x, 0f), size = Size(spot, size.height),
            )
        }
    }
}

/**
 * The line beside the bar: "Sprache erkannt" once speech is (estimated to be) heard, the seconds left ("noch 4 s", none
 * without a countdown) and the running recording time ("Aufnahme 2,1 s"). Recomposes only when the shown second changes or the timing line ticks.
 */
@Composable
fun CountdownLine(
    bar: ListeningBar,
    audio: StateFlow<ListeningAudio>,
    clock: Clock,
    request: RequestTiming?,
    nowMs: () -> Long,
    size: TextUnit,
    color: Color,
    modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.Start,
) {
    val t = LocalSatelliteStrings.current.voice
    val audioState = audio.collectAsState()
    val left by remember(bar) { derivedStateOf { bar.secondsLeft(audioState.value.at(clock.nowMs())) } }
    val text = listOfNotNull(
        t.speechHeard.takeIf { bar.phase == CountdownPhase.SpeechHeard },
        left?.let { t.secondsLeft(it) },
        timingLine(request, nowMs(), t).ifEmpty { null },
    )
        .joinToString(" · ")
    TileText(text, size, color, modifier, align = align)
}
