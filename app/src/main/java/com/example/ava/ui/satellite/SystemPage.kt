package com.example.ava.ui.satellite

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import com.example.ava.esphome.SessionInfo
import com.example.ava.satellite.DisplayLanguage
import com.example.ava.satellite.SatelliteInfo
import com.example.ava.ui.tiles.TileColors
import com.example.ava.ui.tiles.TileText

/** What the system page shows; built by [SatelliteScreen] from the state holder. */
data class SystemInfo(
    val info: SatelliteInfo,
    val addresses: List<String>,
    val sessions: List<SessionInfo>,
    val uptimeMs: Long,
)

/** "1d 02:03" as the firmware writes the uptime. */
fun formatUptime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%dd %02d:%02d".format(s / 86400, s / 3600 % 24, s / 60 % 60)
}

/** The name a client gives itself, or its address before it said hello. */
fun SessionInfo.displayName(): String = clientInfo.ifEmpty { remoteAddress ?: client.toString() }

/**
 * The system page (page_system of base/display.yaml): app version, device, IP and port, the connected clients,
 * uptime, restart (asks first). Also the display language and the experimental overlay_ask switch.
 */
@Composable
fun SystemPage(
    system: SystemInfo,
    language: DisplayLanguage,
    experimentalAsk: Boolean,
    onLanguage: (DisplayLanguage) -> Unit,
    onExperimentalAsk: (Boolean) -> Unit,
    onRestart: () -> Unit,
    onAppSettings: () -> Unit,
) {
    // a list of facts, not a picture of the firmware: on a big screen it needn't grow with the clock
    val m = LocalScreenMetrics.current.let { if (it.s > 1.8f) ScreenMetrics(1.8f, LocalDensity.current) else it }
    val t = LocalSatelliteStrings.current
    val text = m.font(18)
    val info = system.info
    Column(
        Modifier.fillMaxSize().background(SatelliteColors.Background).verticalScroll(rememberScrollState())
            .padding(start = m.px(14), top = m.px(12), end = m.px(14), bottom = m.px(10)),
    ) {
        TileText(t.system, m.font(22), Color.White, Modifier.padding(end = m.px(40)))
        Spacer(Modifier.height(m.px(10)))
        val lines = buildList {
            add("${t.appVersion}: ${info.appVersion.ifEmpty { "-" }}")
            add("${t.device}: ${info.friendlyName} (${info.nodeName})")
            val ips = system.addresses.ifEmpty { listOf("-") }
            add("IP: " + ips.joinToString(", ") { "$it:${info.port}" })
            add("${t.uptime}: ${formatUptime(system.uptimeMs)}")
            add("${t.clients}:")
        }
        for (line in lines) TileText(line, text, SatelliteColors.SystemText)
        if (system.sessions.isEmpty()) {
            TileText("  ${t.noClients}", text, SatelliteColors.SystemText)
        } else {
            for (session in system.sessions) {
                val voice = if (session.isVoiceSession) "  ●" else ""
                TileText("  ${session.displayName()}$voice", text, SatelliteColors.SystemText)
            }
        }
        Spacer(Modifier.height(m.px(12)))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TileText("${t.language}:", text, SatelliteColors.SystemText)
            for (l in DisplayLanguage.entries) {
                Spacer(Modifier.width(m.px(8)))
                FlatButton(
                    l.label, if (l == language) TileColors.TileOn else SatelliteColors.Button, fontPx = 16,
                ) { onLanguage(l) }
            }
        }
        Spacer(Modifier.height(m.px(10)))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                TileText(t.experimentalAsk, m.font(16), SatelliteColors.SystemText, maxLines = 2)
                TileText(t.experimentalAskHint, m.font(14), SatelliteColors.Dim)
            }
            Spacer(Modifier.width(m.px(8)))
            FlatButton(
                if (experimentalAsk) t.yes else t.no,
                if (experimentalAsk) TileColors.TileOn else SatelliteColors.Button, fontPx = 16,
            ) { onExperimentalAsk(!experimentalAsk) }
        }
        Spacer(Modifier.height(m.px(14)))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            FlatButton(t.appSettings, SatelliteColors.Button, onClick = onAppSettings)
            FlatButton(t.restart, SatelliteColors.Button, onClick = onRestart)
        }
    }
}

/** A question over the whole screen with Ja / Nein (fw_box of base/display.yaml). */
@Composable
fun ConfirmDialog(question: String, onYes: () -> Unit, onNo: () -> Unit) {
    val m = LocalScreenMetrics.current
    val t = LocalSatelliteStrings.current
    Box(
        Modifier.fillMaxSize().background(SatelliteColors.Dialog).consumeTouches()
            .padding(m.px(14)),
    ) {
        TileText(
            question, m.font(22), Color.White, Modifier.align(Alignment.TopCenter).padding(top = m.px(20)),
            align = TextAlign.Center, maxLines = 4,
        )
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = m.px(10)),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            FlatButton(t.yes, SatelliteColors.Yes, Modifier.width(m.px(130)).height(m.px(48)), fontPx = 22, onClick = onYes)
            FlatButton(t.no, SatelliteColors.No, Modifier.width(m.px(130)).height(m.px(48)), fontPx = 22, onClick = onNo)
        }
    }
}
