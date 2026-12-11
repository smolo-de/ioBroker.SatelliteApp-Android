package com.example.ava.ui.voice

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import com.example.ava.satellite.VoiceHistoryEntry
import com.example.ava.ui.satellite.ConfirmDialog
import com.example.ava.ui.satellite.FlatButton
import com.example.ava.ui.satellite.LocalSatelliteStrings
import com.example.ava.ui.satellite.LocalScreenMetrics
import com.example.ava.ui.satellite.SatelliteColors
import com.example.ava.ui.satellite.ScreenMetrics
import com.example.ava.ui.satellite.consumeTouches
import com.example.ava.ui.tiles.MdiIcon
import com.example.ava.ui.tiles.TileColors
import com.example.ava.ui.tiles.TileText
import com.example.ava.ui.tiles.UiIcons
import timber.log.Timber
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The durations of a history entry ("Aufnahme 2,1 s · Warten 1,3 s · Antwort 4,0 s · Gesamt 7,4 s"). */
fun historyTimes(e: VoiceHistoryEntry, t: VoiceStrings): String = listOf(
    t.recording to e.recordingMs, t.waiting to e.waitingMs, t.reply to e.replyMs, t.total to e.totalMs,
).filter { it.second != null }.joinToString(" · ") { (name, ms) -> "$name ${t.seconds(ms!!)}" }

private val timeFormat = DateTimeFormatter.ofPattern("dd.MM. HH:mm:ss")

/**
 * The history page (docs/ARCHITECTURE.md §7.1): the last requests, newest first, each with what was heard, the
 * answer, how it started, the times and a play button for its recording; "keep recordings" and "clear" at the top.
 * Full screen over the pages; [onClose] goes back to the clock.
 */
@Composable
fun HistoryPage(
    entries: List<VoiceHistoryEntry>,
    keepAudio: Boolean,
    audioFile: (VoiceHistoryEntry) -> File?,
    onKeepAudio: (Boolean) -> Unit,
    onClear: () -> Unit,
    onClose: () -> Unit,
    zone: ZoneId = ZoneId.systemDefault(),
) {
    // a list, not a picture of the firmware: on a big screen it needn't grow with the clock (as the system page)
    val m = LocalScreenMetrics.current.let { if (it.s > 1.8f) ScreenMetrics(1.8f, LocalDensity.current) else it }
    val s = LocalSatelliteStrings.current
    val t = s.voice
    val player = rememberHistoryPlayer()
    var askClear by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(SatelliteColors.Background).consumeTouches()) {
        Column(Modifier.fillMaxSize().padding(start = m.px(10), top = m.px(8), end = m.px(10))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(UiIcons.ARROW_LEFT, m) {
                    player.stop()
                    onClose()
                }
                TileText(t.history, m.font(22), Color.White, Modifier.weight(1f).padding(start = m.px(6)))
                if (entries.isNotEmpty()) {
                    FlatButton(t.historyClear, SatelliteColors.Button, fontPx = 16) { askClear = true }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = m.px(6), bottom = m.px(4)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    TileText(t.historyKeepAudio, m.font(16), SatelliteColors.SystemText)
                    TileText(t.historyNote, m.font(13), SatelliteColors.Dim, maxLines = 2)
                }
                Spacer(Modifier.width(m.px(8)))
                FlatButton(
                    if (keepAudio) s.yes else s.no, if (keepAudio) TileColors.TileOn else SatelliteColors.Button,
                    fontPx = 16,
                ) { onKeepAudio(!keepAudio) }
            }
            if (entries.isEmpty()) {
                TileText(t.historyEmpty, m.font(18), SatelliteColors.Dim, Modifier.padding(top = m.px(20)))
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = m.px(10)),
                verticalArrangement = Arrangement.spacedBy(m.px(6)),
            ) {
                items(entries, key = { it.id }) { e ->
                    HistoryRow(e, audioFile(e), player, m, zone)
                }
            }
        }
        if (askClear) {
            ConfirmDialog(
                t.historyClearAsk,
                onYes = {
                    askClear = false
                    player.stop()
                    onClear()
                },
                onNo = { askClear = false },
            )
        }
    }
}

@Composable
private fun HistoryRow(e: VoiceHistoryEntry, file: File?, player: HistoryPlayer, m: ScreenMetrics, zone: ZoneId) {
    val s = LocalSatelliteStrings.current
    val t = s.voice
    Row(
        Modifier.fillMaxWidth().background(TileColors.Tile, RoundedCornerShape(m.px(8))).padding(m.px(8)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            val head = buildList {
                add(timeFormat.format(Instant.ofEpochMilli(e.id).atZone(zone)))
                add(t.trigger(e.trigger))
                // a Ja / Nein touch ends the listening on purpose: not "cancelled"
                if (e.cancelled && e.confirmed == null) add(t.cancelled)
                if (file == null) add(t.historyNoAudio)
            }.joinToString(" · ")
            TileText(head, m.font(13), SatelliteColors.Dim, maxLines = 2)
            val heard = when {
                e.confirmed != null -> "«${if (e.confirmed) s.yes else s.no}»"
                e.heard.isNotEmpty() -> "«${e.heard}»"
                else -> t.nothingHeard
            }
            TileText(heard, m.font(16), if (e.heard.isEmpty() && e.confirmed == null) SatelliteColors.Dim else VoiceColors.Heard, maxLines = 2)
            if (e.answer.isNotEmpty()) TileText(e.answer, m.font(16), Color.White, maxLines = 3)
            TileText(historyTimes(e, t), m.font(13), SatelliteColors.Date, maxLines = 2)
        }
        if (file != null) {
            Spacer(Modifier.width(m.px(8)))
            val playing = player.playing == e.id
            IconButton(if (playing) UiIcons.STOP else UiIcons.PLAY, m, filled = true) {
                if (playing) player.stop() else player.play(e.id, file)
            }
        }
    }
}

@Composable
private fun IconButton(icon: String, m: ScreenMetrics, filled: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.size(m.px(44))
            .then(if (filled) Modifier.background(SatelliteColors.Button, RoundedCornerShape(m.px(22))) else Modifier)
            .pointerInput(onClick) { detectTapGestures { onClick() } },
        contentAlignment = Alignment.Center,
    ) {
        MdiIcon(icon, Color.White, m.px(28))
    }
}

/** Plays one recording of the history at a time (Android's MediaPlayer, media volume). */
@Stable
class HistoryPlayer {
    var playing by mutableStateOf<Long?>(null)
        private set
    private var player: MediaPlayer? = null

    fun play(id: Long, file: File) {
        stop()
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
                )
                setDataSource(file.path)
                setOnCompletionListener { stop() }
                prepare()
                start()
            }
            playing = id
        } catch (e: Exception) {
            Timber.w(e, "History: cannot play %s", file)
            stop()
        }
    }

    fun stop() {
        player?.runCatching { stop() }
        player?.release()
        player = null
        playing = null
    }
}

@Composable
fun rememberHistoryPlayer(): HistoryPlayer {
    val player = remember { HistoryPlayer() }
    DisposableEffect(player) { onDispose { player.stop() } }
    return player
}
