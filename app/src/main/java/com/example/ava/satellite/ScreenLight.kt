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
 * The brightness of the screen (the backlight part of the 250 ms interval in base/display.yaml).
 *
 * @param core `DisplayCore.brightness`: null = never set, 0 = dark, 5..100 = the day brightness
 * @param day the remembered day brightness ([DisplaySettings.dayBrightness]), used while [core] is null (after a
 *   restart, before the adapter sends it again) and while a dark screen is awake
 * @param awake something lights a dark screen now: a touch in the last [WAKE_AFTER_TOUCH_MS], the assistant, a
 *   ringing timer
 */
fun screenLight(core: Int?, day: Int?, awake: Boolean): ScreenLight {
    fun dayLight(): ScreenLight = day?.takeIf { it > 0 }?.let { ScreenLight.Level(it.coerceIn(1, 100)) }
        ?: ScreenLight.SystemDefault
    return when {
        core == null -> dayLight()
        core <= 0 -> if (awake) dayLight() else ScreenLight.Dark
        else -> ScreenLight.Level(core.coerceIn(1, 100))
    }
}
