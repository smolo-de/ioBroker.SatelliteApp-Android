package com.example.ava.ui.voice

import com.example.ava.satellite.TalkBlock
import com.example.ava.satellite.VoiceTrigger
import java.util.Locale

/**
 * The texts of the voice UI (WP4), part of the string table [com.example.ava.ui.satellite.SatelliteStrings]
 * (`SatelliteStrings.voice`). Deutsch and English; Русский is not offered for now (docs/ARCHITECTURE.md §1) and
 * shows the English texts. Firmware texts (Stopp, the Ja/Nein hint, Musik, Timer) are the firmware's.
 */
data class VoiceStrings(
    val listening: String,
    val thinking: String,
    val replying: String,
    val error: String,
    val cancel: String,
    val yesNoHint: String,
    val stop: String,
    val timer: String,
    val music: String,
    val talkHint: String,
    /** WP7: the hint under the ring while the wake word is off (only the ring and the assist key start). */
    val talkHintNoWakeWord: String,
    val talkCancelHint: String,
    val notConnected: String,
    val micOff: String,
    val locked: String,
    val notRunning: String,
    val recording: String,
    val waiting: String,
    val reply: String,
    val total: String,
    val history: String,
    val historyEmpty: String,
    val historyClear: String,
    val historyClearAsk: String,
    val historyKeepAudio: String,
    val historyNote: String,
    val historyNoAudio: String,
    val nothingHeard: String,
    val cancelled: String,
    val byButton: String,
    val followUp: String,
    val byAssist: String,
    /** WP8: the seconds left of the listening bar, `%d` = seconds ("noch 4 s"). */
    val secondsLeftFormat: String,
    /** WP8: the listening bar after speech was (estimated to be) heard. */
    val speechHeard: String,
    val volume: String,
    /** Decimal separator of seconds ("2,1 s" / "2.1 s"). */
    val locale: Locale,
) {
    /** "2,1 s". */
    fun seconds(ms: Long): String = String.format(locale, "%.1f s", ms / 1000.0)

    /** WP8: "noch 4 s" / "4 s left". */
    fun secondsLeft(seconds: Long): String = String.format(locale, secondsLeftFormat, seconds)

    fun stageName(stage: com.example.ava.satellite.RequestTiming.Stage): String = when (stage) {
        com.example.ava.satellite.RequestTiming.Stage.Recording -> recording
        com.example.ava.satellite.RequestTiming.Stage.Waiting -> waiting
        com.example.ava.satellite.RequestTiming.Stage.Reply -> reply
    }

    fun blocked(block: TalkBlock): String = when (block) {
        TalkBlock.NotConnected -> notConnected
        TalkBlock.MicOff -> micOff
        TalkBlock.Locked -> locked
    }

    /** How a request started: the wake word phrase, "Taste", "Assistenten-Taste" or "Folgefrage". */
    fun trigger(trigger: String): String = when (trigger) {
        VoiceTrigger.BUTTON -> byButton
        VoiceTrigger.FOLLOW_UP -> followUp
        VoiceTrigger.ASSIST -> byAssist
        else -> "„$trigger“"
    }

    companion object {
        val DE = VoiceStrings(
            listening = "Ich höre zu …",
            thinking = "Einen Moment …",
            replying = "Antwort",
            error = "Fehler",
            cancel = "Abbrechen",
            yesNoHint = "Sag „Ja“ oder „Nein“ - oder tippe",
            stop = "Stopp",
            timer = "Timer",
            music = "Musik",
            talkHint = "Tippen und sprechen",
            talkHintNoWakeWord = "Nur Tippen – kein Aktivierungswort",
            talkCancelHint = "Tippen zum Abbrechen",
            notConnected = "Kein Assistent verbunden",
            micOff = "Mikrofon aus",
            locked = "Gesperrt",
            notRunning = "Satellit gestoppt",
            recording = "Aufnahme",
            waiting = "Warten",
            reply = "Antwort",
            total = "Gesamt",
            history = "Verlauf",
            historyEmpty = "Noch keine Anfragen",
            historyClear = "Löschen",
            historyClearAsk = "Verlauf und Aufnahmen löschen?",
            historyKeepAudio = "Aufnahmen behalten",
            historyNote = "Die letzten 5 Anfragen bleiben nur auf diesem Gerät.",
            historyNoAudio = "keine Aufnahme",
            nothingHeard = "nichts erkannt",
            cancelled = "abgebrochen",
            byButton = "Taste",
            followUp = "Folgefrage",
            byAssist = "Assistenten-Taste",
            secondsLeftFormat = "noch %d s",
            speechHeard = "Sprache erkannt",
            volume = "Lautstärke",
            locale = Locale.GERMANY,
        )

        val EN = VoiceStrings(
            listening = "Listening …",
            thinking = "One moment …",
            replying = "Answer",
            error = "Error",
            cancel = "Cancel",
            yesNoHint = "Say “yes” or “no” - or tap",
            stop = "Stop",
            timer = "Timer",
            music = "Music",
            talkHint = "Tap and speak",
            talkHintNoWakeWord = "Tap only – no wake word",
            talkCancelHint = "Tap to cancel",
            notConnected = "No assistant connected",
            micOff = "Microphone off",
            locked = "Locked",
            notRunning = "Satellite stopped",
            recording = "Recording",
            waiting = "Waiting",
            reply = "Reply",
            total = "Total",
            history = "History",
            historyEmpty = "No requests yet",
            historyClear = "Clear",
            historyClearAsk = "Clear the history and its recordings?",
            historyKeepAudio = "Keep recordings",
            historyNote = "The last 5 requests stay on this device only.",
            historyNoAudio = "no recording",
            nothingHeard = "nothing recognised",
            cancelled = "cancelled",
            byButton = "Button",
            followUp = "Follow-up",
            byAssist = "Assist key",
            secondsLeftFormat = "%d s left",
            speechHeard = "speech heard",
            volume = "Volume",
            locale = Locale.UK,
        )
    }
}
