package com.example.ava.ui.satellite

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import com.example.ava.display.Overlay
import com.example.ava.ui.tiles.MdiIcon
import com.example.ava.ui.tiles.TileColors
import com.example.ava.ui.tiles.TileText
import com.example.ava.ui.tiles.UiIcons

/** Icon and colour of a severity of `overlay_text` (satellite-display www/app.js, style.css). */
fun severityStyle(severity: Overlay.Severity): Pair<String, Color> = when (severity) {
    Overlay.Severity.INFO -> UiIcons.INFORMATION to TileColors.Accent
    Overlay.Severity.WARNING -> UiIcons.ALERT to SatelliteColors.Warning
    Overlay.Severity.ALERT -> UiIcons.ALERT_OCTAGON to SatelliteColors.Alert
}

/**
 * An overlay of satellite-display (`overlay_text`, `overlay_ask`) over every page, like the web app of the adapter:
 * a card on a dimmed screen. A tap on a text closes it ([onDismiss]); a question closes only by an answer
 * ([onAnswer]). The display core drops it when its time is up.
 */
@Composable
fun AdapterOverlay(overlay: Overlay, onDismiss: () -> Unit, onAnswer: (Int) -> Unit) {
    val m = LocalScreenMetrics.current
    val shape = RoundedCornerShape(m.px(12))
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f))
            .consumeTouches(onTouch = { if (overlay is Overlay.Text) onDismiss() }),
        contentAlignment = Alignment.Center,
    ) {
        val severity = (overlay as? Overlay.Text)?.severity
        val card = Modifier.padding(m.px(12)).widthIn(max = m.px(300)).fillMaxWidth()
            .background(TileColors.Tile, shape)
            .then(if (severity == Overlay.Severity.ALERT) Modifier.border(m.px(3), SatelliteColors.Alert, shape) else Modifier)
            .padding(m.px(14))
        Column(
            card.verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(m.px(8)),
        ) {
            if (severity != null) {
                val (icon, color) = severityStyle(severity)
                MdiIcon(icon, color, m.px(40))
            }
            if (overlay.title.isNotEmpty()) {
                TileText(overlay.title, m.font(22), Color.White, bold = true, align = TextAlign.Center, maxLines = 3)
            }
            if (overlay.text.isNotEmpty()) {
                TileText(overlay.text, m.font(18), SatelliteColors.SystemText, align = TextAlign.Center, maxLines = 12)
            }
            if (overlay is Overlay.Ask) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(m.px(8), Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(m.px(8)),
                ) {
                    overlay.answers.forEachIndexed { i, answer ->
                        FlatButton(answer, TileColors.Accent, Modifier.widthIn(min = m.px(90))) { onAnswer(i) }
                    }
                }
            }
        }
    }
}
