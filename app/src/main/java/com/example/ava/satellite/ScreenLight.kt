package com.example.ava.satellite

/** How bright the window is. */
sealed interface ScreenLight {
    /** The app does not set a brightness: the system's (or the user's) applies. */
    data object SystemDefault : ScreenLight

    /** The window brightness in percent, 1..100. */
    data class Level(val percent: Int) : ScreenLight

    /** Dark: a black scrim over everything and the lowest window brightness; a touch lifts it. */
    data object Dark : ScreenLight
}

/** A touch lights a dark screen this long (the firmware's `lcd_last_touch < 10000`). */
const val WAKE_AFTER_TOUCH_MS = 10_000L

/**
 * The brightness of the screen (what the firmware sets in the 250 ms interval of base/display.yaml; here derived
 * from the state whenever it changes, nothing polls).
 *
 * @param core `DisplayCore.brightness`: null = never set, 0 = dark, 5..100 = the day brightness
 * @param day the remembered day brightness ([DisplaySettings.dayBrightness]), used while [core] is null (after a
 *   restart, before the adapter sends it again) and while a dark screen is awake
 * @param awake something lights a dark screen now: a touch in the last [WAKE_AFTER_TOUCH_MS], the assistant, a
 *   ringing timer
 * @param night the night brightness while night mode is on ([DisplaySettings.nightLevel]), null = off. As the
 *   firmware: while nothing happens the screen is at this level (0 = dark); [awake] lights it at day brightness.
 */
fun screenLight(core: Int?, day: Int?, awake: Boolean, night: Int? = null): ScreenLight {
    fun dayLight(): ScreenLight = day?.takeIf { it > 0 }?.let { ScreenLight.Level(it.coerceIn(1, 100)) }
        ?: ScreenLight.SystemDefault
    if (night != null && !awake && (core == null || core > 0)) {
        return if (night <= 0) ScreenLight.Dark else ScreenLight.Level(night.coerceIn(1, 100))
    }
    return when {
        core == null -> dayLight()
        core <= 0 -> if (awake) dayLight() else ScreenLight.Dark
        else -> ScreenLight.Level(core.coerceIn(1, 100))
    }
}

/**
 * WP5: what the screen takes from `DisplayCore.brightness`: only "dark" (0). Every 5..100 the adapter or the entity
 * sends is copied into the day brightness setting (`wireSatellite`), and the user may reset that setting to "as the
 * system" (null) in the app settings, which must win over the last value the core still holds.
 */
fun coreForScreen(core: Int?): Int? = if (core == 0) 0 else null
