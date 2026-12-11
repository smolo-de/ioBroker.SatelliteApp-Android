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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextAlign
import com.example.ava.display.LockState
import com.example.ava.satellite.VoiceControls
import com.example.ava.satellite.VoiceUiState
import com.example.ava.satellite.talkBlock
import com.example.ava.ui.voice.NowPlayingBar
import com.example.ava.ui.voice.TalkRing
import com.example.ava.ui.voice.VoiceColors
import com.example.ava.ui.voice.ringLabel
import com.example.ava.ui.voice.requestCardReserve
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
 *
 * WP8 follow-up: while the request card of the voice overlays is shown ([requestCard]: the overlays draw it) and would
 * reach into the talk block ([talkBlockCovered]), the block keeps its space but is not drawn and takes no touch.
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
    requestCard: Boolean = true,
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
        val layout = clockLayout(w, h, nowPlaying != null, timersLine.isNotEmpty())
        val bar = layout.bar
        val top = layout.top
        val stacked = layout.stacked
        val ring = layout.ring
        val font = layout.font
        // WP8 follow-up: the request card must never half cover the talk block; then the block keeps its space but is
        // not drawn and not touchable while the card is shown (changes with the phase only, not with the audio time)
        val hideTalk = requestCard && talkBlockCovered(layout, requestCardReserve(voice))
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
                ringLabel(voice.phase, block, strings.voice, voice.wakeWordListening), m.font(15),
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
                Column(Modifier.hiddenIf(hideTalk), horizontalAlignment = Alignment.CenterHorizontally) { talk() }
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
                Column(Modifier.hiddenIf(hideTalk), horizontalAlignment = Alignment.CenterHorizontally) { talk() }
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

/**
 * The layout numbers of the clock page in design px (firmware pixels): the space [w] × [h], the top row [top], the
 * now-playing bar [bar], the timers line [timers], the talk ring [ring], the time font [font], and whether the ring
 * sits below the time ([stacked], §7.1) or beside it.
 */
data class ClockLayout(
    val w: Float,
    val h: Float,
    val top: Float,
    val bar: Float,
    val timers: Float,
    val ring: Float,
    val font: Float,
    val stacked: Boolean,
) {
    /** Estimated height of the talk block: the ring, 4 px and its label. */
    val talkHeight: Float get() = ring + 4f + LABEL

    /** Estimated distance of the talk block's lower edge (its label) from the bottom edge of the screen. */
    val talkBottom: Float
        get() = if (stacked) {
            val content = font * 1.2f + DATE + timers + 14f + talkHeight
            bar + 8f + (h - top - bar - 8f - content).coerceAtLeast(0f) / 2f
        } else {
            bar + (h - (top - 10f) - bar - talkHeight).coerceAtLeast(0f) / 2f
        }

    /** Estimated horizontal span of the talk block (beside the time it sits right of the centre). */
    val talkSpan: ClosedFloatingPointRange<Float>
        get() {
            val width = maxOf(ring, LABEL_WIDTH)
            if (stacked) return (w - width) / 2f..(w + width) / 2f
            val clock = font * 2.6f // a little narrower than "00:00", so the block is rather taken too far left
            val left = (w - (clock + 24f + width)) / 2f + clock + 24f
            return left..left + width
        }

    companion object {
        /** The ring label (15 px font, 4 px above) and the date line, as the font formulas below count them. */
        const val LABEL = 22f
        const val DATE = 30f

        /** The widest ring label ("Nur Tippen – kein Aktivierungswort" is wider, but sits centred anyway). */
        const val LABEL_WIDTH = 150f

        /** Extra room before the card counts as reaching the talk block: an estimate, rounded towards hiding. */
        const val MARGIN = 16f
    }
}

/** The clock page's layout for the space [w] × [h] (design px), with or without the now-playing bar and timers. */
fun clockLayout(w: Float, h: Float, nowPlaying: Boolean, timersShown: Boolean): ClockLayout {
    val bar = if (nowPlaying) 42f else 0f
    val timers = if (timersShown) 30f else 0f
    val top = 44f
    // below the time (§7.1) whenever the time keeps at least 60 px; beside it on a low, wide screen
    val stackedRing = (h * 0.26f).coerceIn(64f, 120f)
    val stackedFont = (h - top - bar - 30f - stackedRing - 24f - timers - 30f) / 1.2f
    val stacked = stackedFont >= 60f || h > w
    return if (stacked) {
        ClockLayout(w, h, top, bar, timers, stackedRing, stackedFont.coerceIn(44f, 96f), stacked = true)
    } else {
        val ring = ((h - top - bar - 24f) * 0.6f).coerceIn(56f, 110f)
        val font = minOf((w - ring - 60f) / 2.8f, (h - top - bar - 30f - timers - 10f) / 1.2f).coerceIn(40f, 96f)
        ClockLayout(w, h, top, bar, timers, ring, font, stacked = false)
    }
}

/**
 * WP8 follow-up: whether the request card (bottom centre, [cardReserve] design px high, null while not shown; at most
 * 330 px wide with 8 px on each side) reaches into the talk block of [layout]. Then the clock page hides the block.
 */
fun talkBlockCovered(layout: ClockLayout, cardReserve: Float?): Boolean {
    if (cardReserve == null) return false
    if (cardReserve + ClockLayout.MARGIN <= layout.talkBottom) return false
    val card = minOf(330f, layout.w - 16f)
    val cardLeft = (layout.w - card) / 2f - ClockLayout.MARGIN
    val cardRight = (layout.w + card) / 2f + ClockLayout.MARGIN
    val talk = layout.talkSpan
    return talk.start < cardRight && talk.endInclusive > cardLeft
}

/** Keeps the space, draws nothing and takes no touch while [hidden]. */
private fun Modifier.hiddenIf(hidden: Boolean): Modifier = if (!hidden) this else this
    .alpha(0f)
    .clearAndSetSemantics {}
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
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
