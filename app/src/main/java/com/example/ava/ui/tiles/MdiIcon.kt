package com.example.ava.ui.tiles

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.concurrent.ConcurrentHashMap

private val vectors = ConcurrentHashMap<String, ImageVector>()

/** The vector of a Material Design Icon of [TILE_ICON_PATHS] or [UI_ICON_PATHS]; null when unknown. */
fun mdiVector(name: String): ImageVector? {
    vectors[name]?.let { return it }
    val path = TILE_ICON_PATHS[name] ?: UI_ICON_PATHS[name] ?: return null
    val vector = ImageVector.Builder(
        name = "mdi-$name",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).addPath(pathData = addPathNodes(path), fill = SolidColor(Color.Black)).build()
    vectors[name] = vector
    return vector
}

/**
 * A Material Design Icon by name (the tile icon list of the firmware or a UI icon), drawn in [color] at [size]
 * (the font size of the firmware's icon font: the glyph fills the em square). Draws nothing for an unknown name.
 */
@Composable
fun MdiIcon(name: String, color: Color, size: Dp, modifier: Modifier = Modifier) {
    val vector = mdiVector(name) ?: return
    Image(
        painter = rememberVectorPainter(vector),
        contentDescription = null,
        colorFilter = ColorFilter.tint(color),
        modifier = modifier.size(size),
    )
}

/** Names of the UI icons (code points of base/display.yaml in the comments). */
object UiIcons {
    const val COG = "cog"                       // F0493, the gear on the clock
    const val MICROPHONE = "microphone"         // F036C, listening
    const val MICROPHONE_OFF = "microphone-off" // F036D, microphone muted
    const val DOTS = "dots-horizontal"          // F01D8, thinking
    const val VOLUME_HIGH = "volume-high"       // F057E, replying
    const val LAN_DISCONNECT = "lan-disconnect" // F0319, no assistant
    const val ALERT_CIRCLE = "alert-circle"     // F0028, error
    const val WIFI_OFF = "wifi-off"             // F05AA, no network
    const val BACKSPACE = "backspace"           // F006E, keypad
    const val CLOSE = "close"                   // F0156, keypad
    const val LOCK = "lock"                     // F033E
    const val LOCK_OPEN = "lock-open"           // F033F
    const val PLUS = "plus"                     // F0415, thermostat
    const val MINUS = "minus"                   // F0374, thermostat
    const val FLASH = "flash"                   // F0241, battery bolt
    const val INFORMATION = "information"       // overlay severities (satellite-display www/app.js)
    const val ALERT = "alert"
    const val ALERT_OCTAGON = "alert-octagon"
    // voice UI (WP4)
    const val HISTORY = "history"               // F02DA, the history page
    const val ARROW_LEFT = "arrow-left"         // F004D
    const val DELETE = "delete"                 // F01B4
    const val PLAY = "play"                     // F040A, now playing
    const val PAUSE = "pause"                   // F03E4
    const val STOP = "stop"                     // F04DB
    const val VOLUME_MINUS = "volume-minus"     // F075E
    const val VOLUME_PLUS = "volume-plus"       // F075D
}
