package com.example.ava.ui.satellite

import androidx.compose.runtime.staticCompositionLocalOf
import com.example.ava.satellite.DisplayLanguage
import com.example.ava.ui.voice.VoiceStrings
import java.time.LocalDate

/**
 * The texts of the device UI in the three display languages, as the firmware has them (base/display.yaml,
 * components/screenlock). One table, chosen by the display language setting ([DisplayLanguage]).
 */
data class SatelliteStrings(
    val system: String,
    val uptime: String,
    val clients: String,
    val noClients: String,
    val restart: String,
    val restartAsk: String,
    val restarting: String,
    val yes: String,
    val no: String,
    val appVersion: String,
    val device: String,
    val language: String,
    val experimentalAsk: String,
    val experimentalAskHint: String,
    /** The setting "take the display language from the assistant" (WP4; shown by the settings screen of WP5). */
    val languageFromAssistant: String,
    val languageFromAssistantHint: String,
    val appSettings: String,
    val wrongPin: String,
    /** "%d" = seconds. */
    val lockout: String,
    val days: List<String>,
    val months: List<String>,
    val startTitle: String,
    val startText: String,
    val startButton: String,
    /** The texts of the voice UI (WP4); Русский has the English ones for now. */
    val voice: VoiceStrings = VoiceStrings.EN,
) {
    fun lockout(seconds: Int) = lockout.replace("%d", seconds.toString())

    /** The date line of the clock, without the year (it does not fit 320 px), as the firmware writes it. */
    fun date(date: LocalDate, language: DisplayLanguage): String {
        val day = days[date.dayOfWeek.value % 7]
        val month = months[date.monthValue - 1]
        return when (language) {
            DisplayLanguage.DE -> "$day, ${date.dayOfMonth}. $month"
            DisplayLanguage.EN -> "$day, $month ${date.dayOfMonth}"
            DisplayLanguage.RU -> "$day, ${date.dayOfMonth} $month"
        }
    }

    companion object {
        val DE = SatelliteStrings(
            system = "System",
            uptime = "Laufzeit",
            clients = "Verbunden",
            noClients = "kein Client verbunden",
            restart = "Neustart",
            restartAsk = "Satellit jetzt neu starten?",
            restarting = "Neustart ...",
            yes = "Ja",
            no = "Nein",
            appVersion = "App",
            device = "Gerät",
            language = "Sprache",
            experimentalAsk = "Fragen von satellite-display (experimentell)",
            experimentalAskHint = "gilt nach einem Neustart",
            languageFromAssistant = "Sprache vom Assistenten übernehmen",
            languageFromAssistantHint = "ioBroker.assistant stellt die Anzeigesprache auf seine Sprachausgabe; gilt nach einem Neustart",
            appSettings = "App-Einstellungen",
            wrongPin = "PIN falsch",
            lockout = "Gesperrt: %d s",
            days = listOf("Sonntag", "Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag"),
            months = listOf(
                "Januar", "Februar", "März", "April", "Mai", "Juni", "Juli", "August", "September", "Oktober",
                "November", "Dezember",
            ),
            startTitle = "Satellit läuft nicht",
            startText = "Starte den Satelliten und erlaube das Mikrofon, dann erscheint hier die Uhr.",
            startButton = "Zum Start",
            voice = VoiceStrings.DE,
        )

        val EN = SatelliteStrings(
            system = "System",
            uptime = "Uptime",
            clients = "Connected",
            noClients = "no client connected",
            restart = "Restart",
            restartAsk = "Restart the satellite now?",
            restarting = "Restarting ...",
            yes = "Yes",
            no = "No",
            appVersion = "App",
            device = "Device",
            language = "Language",
            experimentalAsk = "Questions from satellite-display (experimental)",
            experimentalAskHint = "takes effect after a restart",
            languageFromAssistant = "Take the display language from the assistant",
            languageFromAssistantHint = "ioBroker.assistant sets the display language to its voice language; takes effect after a restart",
            appSettings = "App settings",
            wrongPin = "Wrong PIN",
            lockout = "Locked: %d s",
            days = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"),
            months = listOf(
                "January", "February", "March", "April", "May", "June", "July", "August", "September", "October",
                "November", "December",
            ),
            startTitle = "The satellite is not running",
            startText = "Start the satellite and allow the microphone; then the clock appears here.",
            startButton = "Go to start",
        )

        val RU = SatelliteStrings(
            system = "Система",
            uptime = "Работает",
            clients = "Подключено",
            noClients = "нет подключений",
            restart = "Перезапуск",
            restartAsk = "Перезапустить спутник сейчас?",
            restarting = "Перезапуск ...",
            yes = "Да",
            no = "Нет",
            appVersion = "Приложение",
            device = "Устройство",
            language = "Язык",
            experimentalAsk = "Вопросы от satellite-display (эксперимент)",
            experimentalAskHint = "действует после перезапуска",
            languageFromAssistant = "Язык дисплея от ассистента",
            languageFromAssistantHint = "ioBroker.assistant ставит язык дисплея по языку голоса; действует после перезапуска",
            appSettings = "Настройки приложения",
            wrongPin = "Неверный PIN",
            lockout = "Блокировка: %d с",
            days = listOf("воскресенье", "понедельник", "вторник", "среда", "четверг", "пятница", "суббота"),
            months = listOf(
                "января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября",
                "ноября", "декабря",
            ),
            startTitle = "Спутник не запущен",
            startText = "Запустите спутник и разрешите микрофон, тогда здесь появятся часы.",
            startButton = "К запуску",
        )

        fun of(language: DisplayLanguage): SatelliteStrings = when (language) {
            DisplayLanguage.DE -> DE
            DisplayLanguage.EN -> EN
            DisplayLanguage.RU -> RU
        }
    }
}

/** The texts of the current display language. */
val LocalSatelliteStrings = staticCompositionLocalOf { SatelliteStrings.EN }

/** The current display language. */
val LocalDisplayLanguage = staticCompositionLocalOf { DisplayLanguage.EN }
