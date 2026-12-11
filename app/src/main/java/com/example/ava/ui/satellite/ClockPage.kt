package com.example.ava.ui.satellite

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import com.example.ava.display.LockState
import com.example.ava.ui.tiles.MdiIcon
import com.example.ava.ui.tiles.TileColors
import com.example.ava.ui.tiles.TileText
import com.example.ava.ui.tiles.UiIcons
import kotlinx.coroutines.delay
import java.time.LocalDateTime

/** The wall time, once per second (aligned to the second), from [now]. */
@Composable
fun rememberWallTime(now: () -> LocalDateTime): LocalDateTime {
    var time by remember { mutableStateOf(now()) }
    LaunchedEffect(now) {
        while (true) {
            time = now()
            delay(1000L - (System.currentTimeMillis() % 1000L))
        }
    }
    return time
}

/**
 * The clock (page_clock of base/display.yaml): time, date, the gear top left; with the lock on an open lock next to
 * it (locks at once), while locked a closed lock instead of the gear and a touch anywhere opens the keypad.
 */
@Composable
fun ClockPage(
    lock: LockState,
    time: LocalDateTime,
    onGear: () -> Unit,
    onLockNow: () -> Unit,
    onLockedTouch: () -> Unit,
) {
    val m = LocalScreenMetrics.current
    val strings = LocalSatelliteStrings.current
    val language = LocalDisplayLanguage.current
    Box(
        Modifier.fillMaxSize().background(SatelliteColors.Background)
            .then(if (lock.locked) Modifier.pointerInput(Unit) { detectTapGestures { onLockedTouch() } } else Modifier),
    ) {
        Row(Modifier.padding(start = m.px(2), top = m.px(2))) {
            if (lock.locked) {
                IconSpot(UiIcons.LOCK, onClick = null)
            } else {
                IconSpot(UiIcons.COG, onClick = onGear)
                if (lock.enabled) IconSpot(UiIcons.LOCK_OPEN, onClick = onLockNow)
            }
        }
        Column(
            Modifier.align(Alignment.Center).fillMaxWidth().offset(y = m.px(10)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            TileText(
                "%02d:%02d".format(time.hour, time.minute), m.font(96), TileColors.Value, bold = true,
                align = TextAlign.Center,
            )
            TileText(
                strings.date(time.toLocalDate(), language), m.font(24), SatelliteColors.Date,
                Modifier.padding(horizontal = m.px(8)), align = TextAlign.Center,
            )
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
