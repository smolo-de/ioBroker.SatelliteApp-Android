package com.example.ava.ui.voice

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import com.example.ava.esphome.voiceassistant.VoiceTimer
import com.example.ava.satellite.NowPlaying
import com.example.ava.satellite.VoiceControls
import com.example.ava.ui.satellite.LocalSatelliteStrings
import com.example.ava.ui.satellite.LocalScreenMetrics
import com.example.ava.ui.satellite.SatelliteColors
import com.example.ava.ui.tiles.MdiIcon
import com.example.ava.ui.tiles.TileText
import com.example.ava.ui.tiles.UiIcons
import kotlin.time.Instant

/** "4:59" or "1:02:03", as the firmware writes a timer on the clock. */
fun timerClock(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/**
 * The running timers on the clock (lbl_timer of base/display.yaml): only running ones, soonest first; one with its
 * name ("Tee  4:59"), several as "T1 4:59   T2 12:00" (at most three); "" = none.
 */
fun clockTimersLine(timers: List<VoiceTimer>, now: Instant): String {
    val running = timers.filterIsInstance<VoiceTimer.Running>().sortedBy { it.endsAt }
    // round up: a timer with 4.2 s left shows 0:05, as the firmware's seconds_left
    fun left(t: VoiceTimer.Running) = (t.remainingDuration(now).inWholeMilliseconds + 999) / 1000
    return when (running.size) {
        0 -> ""
        1 -> running[0].let { if (it.name.isEmpty()) timerClock(left(it)) else "${it.name}  ${timerClock(left(it))}" }
        else -> running.take(3).mapIndexed { i, t -> "T${i + 1} ${timerClock(left(t))}" }.joinToString("   ")
    }
}

/** media_bar: the title (or "Musik") and play/pause, stop, quieter, louder. 42 px high. */
@Composable
fun NowPlayingBar(nowPlaying: NowPlaying, controls: VoiceControls, modifier: Modifier = Modifier) {
    val m = LocalScreenMetrics.current
    val t = LocalSatelliteStrings.current.voice
    Row(
        modifier.fillMaxWidth().height(m.px(42)).background(VoiceColors.MediaBar).padding(m.px(2)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(m.px(4)),
    ) {
        TileText(
            nowPlaying.title.ifEmpty { t.music }, m.font(16), VoiceColors.MediaTitle,
            Modifier.weight(1f).padding(start = m.px(8)),
        )
        MediaButton(if (nowPlaying.playing) UiIcons.PAUSE else UiIcons.PLAY, controls::mediaPlayPause)
        MediaButton(UiIcons.STOP, controls::mediaStop)
        MediaButton(UiIcons.VOLUME_MINUS) { controls.volumeStep(up = false) }
        MediaButton(UiIcons.VOLUME_PLUS) { controls.volumeStep(up = true) }
    }
}

@Composable
private fun MediaButton(icon: String, onClick: () -> Unit) {
    val m = LocalScreenMetrics.current
    var pressed by remember { mutableStateOf(false) }
    Box(
        Modifier.size(m.px(40), m.px(38))
            .background(if (pressed) SatelliteColors.KeyPressed else SatelliteColors.Button, RoundedCornerShape(m.px(6)))
            .pointerInput(onClick) {
                detectTapGestures(onPress = { pressed = true; tryAwaitRelease(); pressed = false }, onTap = { onClick() })
            },
        contentAlignment = Alignment.Center,
    ) {
        MdiIcon(icon, Color.White, m.px(24))
    }
}
