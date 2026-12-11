package com.example.ava.ui.satellite

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.example.ava.satellite.VoiceUiState
import com.example.ava.ui.tiles.MdiIcon
import com.example.ava.ui.tiles.TileColors
import com.example.ava.ui.tiles.TileText
import com.example.ava.ui.tiles.UiIcons

/** Colours of the device UI outside the tiles (base/display.yaml, components/screenlock). */
object SatelliteColors {
    val Background = Color.Black
    val Dim = TileColors.rgb(0x64748B)           // gear, lock
    val Date = TileColors.rgb(0xA0A0A0)
    val SystemText = TileColors.rgb(0xCBD5E1)
    val Button = TileColors.rgb(0x1E293B)
    val Dialog = TileColors.rgb(0x101828)
    val Yes = TileColors.rgb(0x15803D)
    val No = TileColors.rgb(0x334155)
    val KeypadBg = TileColors.rgb(0x0B1118)
    val Key = TileColors.rgb(0x18212B)
    val KeyPressed = TileColors.rgb(0x1F4F70)
    val Wrong = TileColors.rgb(0xEF4444)
    val Warning = TileColors.rgb(0xF59E0B)
    val Alert = TileColors.rgb(0xE5484D)
}

/**
 * Sizes of the full-screen pages (clock, system, keypad): the firmware's 320 × 240 px screen scaled into the
 * window. [s] = dp per firmware pixel.
 */
@Immutable
class ScreenMetrics(val s: Float, private val density: Density) {
    fun px(v: Number): Dp = (v.toFloat() * s).dp
    fun font(px: Number): TextUnit = with(density) { px(px).toSp() }

    companion object {
        const val MAX_S = 2.5f

        fun of(width: Dp, height: Dp, density: Density) =
            ScreenMetrics(minOf(width.value / 320f, height.value / 240f).coerceIn(1f, MAX_S), density)
    }
}

val LocalScreenMetrics = staticCompositionLocalOf<ScreenMetrics> { error("no ScreenMetrics") }

/**
 * The icon and colour of the assistant's state (`lbl_status` of base/display.yaml); null = nothing shown.
 * The firmware shows nothing while idle; with [showIdle] a dim microphone says "connected, ready" (clock and system
 * page; over the tiles it would only cover their top right corner).
 */
fun statusIcon(phase: VoiceUiState.Phase, showIdle: Boolean = true): Pair<String, Color>? = when (phase) {
    VoiceUiState.Phase.Idle -> if (showIdle) UiIcons.MICROPHONE to SatelliteColors.Dim else null
    VoiceUiState.Phase.MicOff -> UiIcons.MICROPHONE_OFF to TileColors.rgb(0x9CA3AF)
    VoiceUiState.Phase.Listening -> UiIcons.MICROPHONE to TileColors.rgb(0x38BDF8)
    VoiceUiState.Phase.Thinking -> UiIcons.DOTS to TileColors.rgb(0xFBBF24)
    VoiceUiState.Phase.Replying -> UiIcons.VOLUME_HIGH to TileColors.rgb(0x4ADE80)
    VoiceUiState.Phase.NotConnected -> UiIcons.LAN_DISCONNECT to TileColors.rgb(0xEF4444)
    VoiceUiState.Phase.Error -> UiIcons.ALERT_CIRCLE to TileColors.rgb(0xEF4444)
}

/** The state of the assistant top right, over every page. */
@Composable
fun BoxScope.StatusIcon(phase: VoiceUiState.Phase, showIdle: Boolean = true) {
    val m = LocalScreenMetrics.current
    val (icon, color) = statusIcon(phase, showIdle) ?: return
    MdiIcon(icon, color, m.px(30), Modifier.align(Alignment.TopEnd).padding(top = m.px(6), end = m.px(8)))
}

/** A layer that takes every touch, so nothing below it reacts (dialogs, keypad, scrim). */
fun Modifier.consumeTouches(onTouch: () -> Unit = {}): Modifier = pointerInput(onTouch) {
    awaitEachGesture {
        awaitFirstDown().consume()
        onTouch()
        while (true) {
            val event = awaitPointerEvent()
            event.changes.forEach { it.consume() }
            if (event.changes.none { it.pressed }) break
        }
    }
}

/** A flat button of the firmware's look (system page, dialogs). */
@Composable
fun FlatButton(text: String, color: Color, modifier: Modifier = Modifier, fontPx: Int = 18, onClick: () -> Unit) {
    val m = LocalScreenMetrics.current
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier
            .background(if (pressed) SatelliteColors.KeyPressed else color, RoundedCornerShape(m.px(8)))
            .pointerInput(onClick) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                    },
                    onTap = { onClick() },
                )
            }
            .padding(horizontal = m.px(12), vertical = m.px(6)),
        contentAlignment = Alignment.Center,
    ) {
        TileText(text, m.font(fontPx), Color.White, align = TextAlign.Center)
    }
}
