package com.example.ava.ui.voice

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.example.ava.satellite.TalkBlock
import com.example.ava.satellite.VoiceUiState.Phase
import com.example.ava.ui.tiles.MdiIcon
import com.example.ava.ui.tiles.TileColors
import com.example.ava.ui.tiles.UiIcons

/** Colours of the voice UI (base/display.yaml where the firmware has them). */
object VoiceColors {
    val Idle = TileColors.rgb(0x94A3B8)
    val Listening = TileColors.rgb(0x38BDF8)
    val Thinking = TileColors.rgb(0xFBBF24)
    val Replying = TileColors.rgb(0x4ADE80)
    val Error = TileColors.rgb(0xEF4444)
    val Disabled = TileColors.rgb(0x334155)
    val DisabledIcon = TileColors.rgb(0x64748B)
    val Disc = TileColors.rgb(0x1E293B)
    val Panel = TileColors.rgb(0x101828)          // dialog_box
    val Heard = TileColors.rgb(0x94A3B8)          // lbl_heard
    val Hint = TileColors.rgb(0x7DD3FC)           // lbl_hint
    val Yes = TileColors.rgb(0x15803D)            // btn_confirm_yes
    val No = TileColors.rgb(0xB91C1C)             // btn_confirm_no
    val Cancel = TileColors.rgb(0x7F1D1D)
    val CancelBorder = TileColors.rgb(0xF87171)
    val Ring = TileColors.rgb(0xEA580C)           // ring_box
    val RingName = TileColors.rgb(0xFFEDD5)
    val MediaBar = TileColors.rgb(0x111827)       // media_bar
    val MediaTitle = TileColors.rgb(0xE2E8F0)
    val Timers = TileColors.rgb(0xFBBF24)         // lbl_timer
    val Track = TileColors.rgb(0x334155)
}

/** How the talk ring looks: ring colour, icon, icon colour; [enabled] = a tap does something. */
data class RingLook(val color: Color, val icon: String, val iconColor: Color, val enabled: Boolean)

/**
 * The look of the talk ring (docs/ARCHITECTURE.md §7.1): idle outline, listening blue, thinking amber, replying green;
 * grey with the reason's icon while [block] keeps it from starting a request. While a request runs it is always
 * enabled (a tap cancels).
 */
fun ringLook(phase: Phase, block: TalkBlock?): RingLook = when {
    phase == Phase.Listening -> RingLook(VoiceColors.Listening, UiIcons.MICROPHONE, Color.White, true)
    phase == Phase.Thinking -> RingLook(VoiceColors.Thinking, UiIcons.DOTS, Color.White, true)
    phase == Phase.Replying -> RingLook(VoiceColors.Replying, UiIcons.VOLUME_HIGH, Color.White, true)
    phase == Phase.Error -> RingLook(VoiceColors.Error, UiIcons.ALERT_CIRCLE, Color.White, true)
    block == TalkBlock.NotConnected -> RingLook(VoiceColors.Disabled, UiIcons.LAN_DISCONNECT, VoiceColors.DisabledIcon, false)
    block == TalkBlock.MicOff -> RingLook(VoiceColors.Disabled, UiIcons.MICROPHONE_OFF, VoiceColors.DisabledIcon, false)
    block == TalkBlock.Locked -> RingLook(VoiceColors.Disabled, UiIcons.LOCK, VoiceColors.DisabledIcon, false)
    else -> RingLook(VoiceColors.Idle, UiIcons.MICROPHONE, Color.White, true)
}

/** WP6: the ring moves only while listening (the halo) and thinking (the arc); otherwise it is drawn once. */
fun ringAnimates(phase: Phase): Boolean = phase == Phase.Listening || phase == Phase.Thinking

private val STILL: State<Float> = object : State<Float> {
    override val value = 0f
}

/**
 * The line under the ring: what a tap does, the phase, or why it is disabled. WP7: with [wakeWord] off the idle hint
 * says that only the ring (and the assist key) starts a request.
 */
fun ringLabel(phase: Phase, block: TalkBlock?, t: VoiceStrings, wakeWord: Boolean = true): String = when {
    phase == Phase.Listening -> t.listening
    phase == Phase.Thinking -> t.thinking
    phase == Phase.Replying -> t.replying
    phase == Phase.Error -> t.error
    block != null -> t.blocked(block)
    !wakeWord -> t.talkHintNoWakeWord
    else -> t.talkHint
}

/**
 * The talk button ("action ring", §7.1): a round microphone button with a ring around it that shows the phase.
 * A tap calls [onTap] (start a request, or cancel the running one) unless [ringLook] says it is disabled; then the
 * touch goes to what lies below (the locked clock opens its keypad).
 */
@Composable
fun TalkRing(
    phase: Phase,
    block: TalkBlock?,
    size: Dp,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    description: String = "",
) {
    val look = ringLook(phase, block)
    // WP6: an infinite transition asks for a frame at every vsync while it exists, even when nothing reads it, so it
    // is only composed while the ring moves (listening: the halo, thinking: the arc); the idle ring draws once
    val pulse: State<Float>
    val spin: State<Float>
    if (ringAnimates(phase)) {
        val transition = rememberInfiniteTransition(label = "talk ring")
        pulse = transition.animateFloat(
            0f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart), label = "pulse",
        )
        spin = transition.animateFloat(
            0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "spin",
        )
    } else {
        pulse = STILL
        spin = STILL
    }
    Box(
        modifier.size(size)
            .semantics {
                role = Role.Button
                contentDescription = description
            }
            .then(if (look.enabled) Modifier.pointerInput(onTap) { detectTapGestures { onTap() } } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2f
            val stroke = r * 0.08f
            val ring = r * 0.80f
            val c = Offset(this.size.width / 2f, this.size.height / 2f)
            if (phase == Phase.Listening) {
                // a halo that grows out of the ring
                val pulse = pulse.value
                drawCircle(look.color.copy(alpha = 0.45f * (1f - pulse)), ring + (r - ring) * pulse, c)
                drawCircle(look.color.copy(alpha = 0.18f), r, c)
            }
            drawCircle(VoiceColors.Disc, ring - stroke * 0.5f, c)
            when (phase) {
                Phase.Thinking -> {
                    drawCircle(look.color.copy(alpha = 0.25f), ring, c, style = Stroke(stroke))
                    drawArc(
                        look.color, spin.value - 90f, 110f, false,
                        topLeft = Offset(c.x - ring, c.y - ring), size = Size(ring * 2, ring * 2),
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
                Phase.Idle, Phase.MicOff, Phase.NotConnected -> drawCircle(look.color, ring, c, style = Stroke(stroke * 0.55f))
                else -> drawCircle(look.color, ring, c, style = Stroke(stroke))
            }
        }
        MdiIcon(look.icon, look.iconColor, size * 0.36f)
    }
}
