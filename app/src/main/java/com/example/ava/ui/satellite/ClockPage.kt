package com.example.ava.ui.satellite

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import com.example.ava.display.LockState
import com.example.ava.satellite.VoiceControls
import com.example.ava.satellite.VoiceUiState
import com.example.ava.satellite.talkBlock
import com.example.ava.ui.voice.NowPlayingBar
import com.example.ava.ui.voice.TalkRing
import com.example.ava.ui.voice.VoiceColors
import com.example.ava.ui.voice.ringLabel
import com.example.ava.ui.voice.ringLook
import com.example.ava.ui.tiles.MdiIcon
import com.example.ava.ui.tiles.TileColors
import com.example.ava.ui.tiles.TileText
import com.example.ava.ui.tiles.UiIcons
import kotlinx.coroutines.delay
import java.time.LocalDateTime

/**
 * Milliseconds until the screen next shows something else (WP6): the next full second while [everySecond] (a
 * running timer counts down in seconds), else the next full minute of the wall time [wallMs] (the clock shows
 * minutes), or earlier the next full minute of [uptimeMs] (the system page shows the uptime in minutes).
 */
fun nextWallTickMs(wallMs: Long, everySecond: Boolean, uptimeMs: Long? = null): Long {
    if (everySecond) return 1000L - wallMs.mod(1000L)
    val toMinute = 60_000L - wallMs.mod(60_000L)
    val toUptimeMinute = uptimeMs?.let { 60_000L - it.coerceAtLeast(0).mod(60_000L) } ?: Long.MAX_VALUE
    return minOf(toMinute, toUptimeMinute)
}

/**
 * The wall time from [now], read again when the screen would change ([nextWallTickMs]): every second while
 * [everySecond], otherwise at the minute (and at the minute of [uptimeMs]). Nothing runs while the activity is not
 * started (screen off, app in the background) or while [active] is false (the screen is dark); the time is read at
 * once when it may run again.
 */
@Composable
fun rememberWallTime(
    now: () -> LocalDateTime,
    everySecond: Boolean = true,
    active: Boolean = true,
    uptimeMs: (() -> Long)? = null,
): LocalDateTime {
    var time by remember { mutableStateOf(now()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val uptime by rememberUpdatedState(uptimeMs)
    LaunchedEffect(now, everySecond, active, lifecycle) {
        if (!active) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                time = now()
                delay(nextWallTickMs(System.currentTimeMillis(), everySecond, uptime?.invoke()))
            }
        }
    }
    return time
}

/**
 * The clock (page_clock of base/display.yaml): time, date, the gear top left; with the lock on an open lock next to
 * it (locks at once), while locked a closed lock instead of the gear and a touch anywhere opens the keypad.
 *
 * WP4 (docs/ARCHITECTURE.md §7.1): the talk ring below the time (beside it on a wide, low screen), the history icon
 * next to the gear, the running timers ([timersLine]) and the now-playing bar at the bottom.
 */
@Composable
fun ClockPage(
    lock: LockState,
    time: LocalDateTime,
    onGear: () -> Unit,
    onLockNow: () -> Unit,
    onLockedTouch: () -> Unit,
    voice: VoiceUiState = VoiceUiState(),
    timersLine: String = "",
    onTalk: () -> Unit = {},
    onHistory: (() -> Unit)? = null,
    controls: VoiceControls = VoiceControls.None,
) {
    val m = LocalScreenMetrics.current
    val strings = LocalSatelliteStrings.current
    val language = LocalDisplayLanguage.current
    val block = talkBlock(voice, lock.locked)
    BoxWithConstraints(
        Modifier.fillMaxSize().background(SatelliteColors.Background)
            .then(if (lock.locked) Modifier.pointerInput(Unit) { detectTapGestures { onLockedTouch() } } else Modifier),
    ) {
        // the space in firmware pixels
        val w = maxWidth.value / m.s
        val h = maxHeight.value / m.s
        val nowPlaying = voice.nowPlaying
        val bar = if (nowPlaying != null) 42f else 0f
        val timers = if (timersLine.isEmpty()) 0f else 30f
        val top = 44f
        // below the time (§7.1) whenever the time keeps at least 60 px; beside it on a low, wide screen
        val stackedRing = (h * 0.26f).coerceIn(64f, 120f)
        val stackedFont = (h - top - bar - 30f - stackedRing - 24f - timers - 30f) / 1.2f
        val stacked = stackedFont >= 60f || h > w
        val ring: Float
        val font: Float
        if (stacked) {
            ring = stackedRing
            font = stackedFont.coerceIn(44f, 96f)
        } else {
            ring = ((h - top - bar - 24f) * 0.6f).coerceIn(56f, 110f)
            font = minOf((w - ring - 60f) / 2.8f, (h - top - bar - 30f - timers - 10f) / 1.2f).coerceIn(40f, 96f)
        }
        val timeText = "%02d:%02d".format(time.hour, time.minute)
        val clock: @Composable () -> Unit = {
            TileText(timeText, m.font(font), TileColors.Value, bold = true, align = TextAlign.Center)
            TileText(
                strings.date(time.toLocalDate(), language), m.font(24), SatelliteColors.Date,
                Modifier.padding(horizontal = m.px(8)), align = TextAlign.Center,
            )
        }
        val timerLine: @Composable () -> Unit = {
            if (timersLine.isNotEmpty()) {
                TileText(
                    timersLine, m.font(22), VoiceColors.Timers, Modifier.padding(top = m.px(6), start = m.px(8), end = m.px(8)),
                    align = TextAlign.Center,
                )
            }
        }
        val talk: @Composable () -> Unit = {
            TalkRing(voice.phase, block, m.px(ring), onTalk, description = strings.voice.talkHint)
            TileText(
                ringLabel(voice.phase, block, strings.voice), m.font(15),
                if (block != null && !voice.phase.active) SatelliteColors.Dim else ringLook(voice.phase, block).color,
                Modifier.padding(top = m.px(4)), align = TextAlign.Center,
            )
        }
        if (stacked) {
            Column(
                Modifier.fillMaxSize().padding(top = m.px(top), bottom = m.px(bar + 8f)),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                clock()
                timerLine()
                Spacer(Modifier.height(m.px(14)))
                talk()
            }
        } else {
            Row(
                Modifier.fillMaxSize().padding(top = m.px(top - 10f), bottom = m.px(bar)),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    clock()
                    timerLine()
                }
                Spacer(Modifier.width(m.px(24)))
                Column(horizontalAlignment = Alignment.CenterHorizontally) { talk() }
            }
        }
        Row(Modifier.padding(start = m.px(2), top = m.px(2))) {
            if (lock.locked) {
                IconSpot(UiIcons.LOCK, onClick = null)
            } else {
                IconSpot(UiIcons.COG, onClick = onGear)
                if (onHistory != null) IconSpot(UiIcons.HISTORY, onClick = onHistory)
                if (lock.enabled) IconSpot(UiIcons.LOCK_OPEN, onClick = onLockNow)
            }
        }
        if (nowPlaying != null) {
            NowPlayingBar(nowPlaying, controls, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** A 48 × 44 touch spot with an icon (btn_settings, btn_lock of base/display.yaml). */
@Composable
private fun IconSpot(icon: String, onClick: (() -> Unit)?) {
    val m = LocalScreenMetrics.current
    Box(
        Modifier.size(m.px(48), m.px(44))
            .then(if (onClick != null) Modifier.pointerInput(onClick) { detectTapGestures { onClick() } } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        MdiIcon(icon, SatelliteColors.Dim, m.px(30))
    }
}
