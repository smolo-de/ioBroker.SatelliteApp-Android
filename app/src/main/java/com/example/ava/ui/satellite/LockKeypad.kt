package com.example.ava.ui.satellite

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.min
import com.example.ava.display.LockState
import com.example.ava.display.PinResult
import com.example.ava.display.port.Clock
import com.example.ava.ui.tiles.MdiIcon
import com.example.ava.ui.tiles.TileColors
import com.example.ava.ui.tiles.TileText
import com.example.ava.ui.tiles.UiIcons
import kotlinx.coroutines.delay

/** The keypad closes after this long without a key (KEYPAD_TIMEOUT_MS of components/screenlock). */
const val KEYPAD_TIMEOUT_MS = 30_000L

/** "Wrong PIN" stays this long (WRONG_MS). */
const val WRONG_PIN_MS = 1_500L

/**
 * What the keypad shows in its top line (ScreenLock::show_entry_): the wait while blocked, "wrong PIN" for a moment,
 * else a star per typed digit and a line for each one still to come.
 */
fun keypadLine(entry: String, lock: LockState, nowMs: Long, wrongUntilMs: Long, strings: SatelliteStrings): KeypadLine {
    val wait = lock.waitUntilMs?.takeIf { it - nowMs > 0 }
    if (wait != null) return KeypadLine(strings.lockout(((wait - nowMs + 999) / 1000).toInt()), error = true)
    if (wrongUntilMs - nowMs > 0) return KeypadLine(strings.wrongPin, error = true)
    val stars = (0 until lock.pinLength).joinToString(" ") { if (it < entry.length) "*" else "_" }
    return KeypadLine(stars, error = false)
}

data class KeypadLine(val text: String, val error: Boolean)

/**
 * The PIN keypad over everything (ScreenLock::show_keypad_): 1–9, close, 0, backspace. The PIN is checked as soon as
 * it has its length (no OK key); 30 s without a key close it; it closes when the display is unlocked.
 */
@Composable
fun LockKeypad(
    lock: LockState,
    clock: Clock,
    onPin: (String) -> PinResult,
    onClose: () -> Unit,
) {
    val m = LocalScreenMetrics.current
    val strings = LocalSatelliteStrings.current
    var entry by remember { mutableStateOf("") }
    var wrongUntil by remember { mutableLongStateOf(0L) }
    var lastKey by remember { mutableLongStateOf(clock.nowMs()) }
    var now by remember { mutableLongStateOf(clock.nowMs()) }
    val close by rememberUpdatedState(onClose)

    LaunchedEffect(lock.locked) { if (!lock.locked) close() }
    LaunchedEffect(Unit) {
        while (true) {
            now = clock.nowMs()
            if (now - lastKey > KEYPAD_TIMEOUT_MS) close()
            delay(250)
        }
    }

    fun key(k: Int) {
        val t = clock.nowMs()
        lastKey = t
        now = t
        if (k == KEY_CLOSE) return close()
        if (lock.waitUntilMs?.let { it - t > 0 } == true) return
        wrongUntil = 0
        when {
            k == KEY_BACK -> entry = entry.dropLast(1)
            k in 0..9 && entry.length < lock.pinLength -> entry += ('0' + k)
        }
        if (entry.length == lock.pinLength) {
            val pin = entry
            entry = ""
            when (onPin(pin)) {
                PinResult.Ok -> close()
                else -> wrongUntil = t + WRONG_PIN_MS
            }
        }
    }

    val line = keypadLine(entry, lock, now, wrongUntil, strings)
    BoxWithConstraints(Modifier.fillMaxSize().background(SatelliteColors.KeypadBg).consumeTouches()) {
        // the keypad keeps the proportions of the 320 × 240 screen and stays centred
        val w = min(maxWidth, maxHeight * (4f / 3f))
        Column(
            Modifier.align(Alignment.Center).width(w).fillMaxHeight().padding(m.px(8)),
            verticalArrangement = Arrangement.spacedBy(m.px(6)),
        ) {
            Box(Modifier.fillMaxWidth().weight(0.9f), contentAlignment = Alignment.Center) {
                TileText(
                    line.text, if (line.error) m.font(18) else m.font(34),
                    if (line.error) SatelliteColors.Wrong else TileColors.Value,
                    bold = !line.error, align = TextAlign.Center,
                )
            }
            for (row in KEYS.chunked(3)) {
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(m.px(8))) {
                    for (k in row) Key(k, Modifier.weight(1f).fillMaxHeight()) { key(k) }
                }
            }
        }
    }
}

private const val KEY_BACK = 10
private const val KEY_CLOSE = 11
private val KEYS = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, KEY_CLOSE, 0, KEY_BACK)

@Composable
private fun Key(k: Int, modifier: Modifier, onClick: () -> Unit) {
    val m = LocalScreenMetrics.current
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier
            .background(if (pressed) SatelliteColors.KeyPressed else SatelliteColors.Key, RoundedCornerShape(m.px(10)))
            .pointerInput(k) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                    },
                    onTap = { onClick() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        when (k) {
            KEY_BACK -> MdiIcon(UiIcons.BACKSPACE, TileColors.Label, m.px(30))
            KEY_CLOSE -> MdiIcon(UiIcons.CLOSE, TileColors.Label, m.px(30))
            else -> TileText("$k", m.font(34), TileColors.Value, bold = true)
        }
    }
}
