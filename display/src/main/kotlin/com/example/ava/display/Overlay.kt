package com.example.ava.display

/**
 * An overlay of satellite-display (`screen.show` kind text, `screen.ask`), over any page.
 * The ESP firmware has none yet; the arguments follow the caller (`lib/screens.js` `sendTo`) and the behaviour the
 * web app of the adapter (`www/app.js` `showOverlay`).
 */
sealed interface Overlay {
    /** The adapter's id (letters and digits, 1–40). */
    val id: String
    val title: String
    val text: String

    /** When the display drops it by itself (the adapter's time + 2 s, as the web app); null = until `overlay_hide`. */
    val untilMs: Long?

    /** `overlay_text`: a message; a tap takes it away ([DisplayCore.dismissOverlay]). */
    data class Text(
        override val id: String,
        override val title: String,
        override val text: String,
        val severity: Severity,
        override val untilMs: Long?,
    ) : Overlay

    /** `overlay_ask`: a question with 1–4 answer buttons ([DisplayCore.answerOverlay]). */
    data class Ask(
        override val id: String,
        override val title: String,
        override val text: String,
        val answers: List<String>,
        override val untilMs: Long?,
    ) : Overlay

    /** `severity` of overlay_text: 0 info, 1 warning, 2 alert (the order of `SEVERITIES` in lib/screens.js). */
    enum class Severity { INFO, WARNING, ALERT }
}
