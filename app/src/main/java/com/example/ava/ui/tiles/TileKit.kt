package com.example.ava.ui.tiles

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.example.ava.display.Tile

/** The colours of the firmware's theme (components/tiles/tiles.cpp, base/display.yaml). */
object TileColors {
    val Tile = rgb(0x18212B)
    val TileOn = rgb(0x0C4A6E)
    val TilePressed = rgb(0x1F4F70)
    val Label = rgb(0x8A9AAC)
    val Value = Color.White
    val Accent = rgb(0x38BDF8)
    val Track = rgb(0x2E3A47)
    val HeatOn = rgb(0x4CAF50)
    val HeatOff = rgb(0x4B5563)
    val Battery = rgb(0x22C55E)

    /** 0xRRGGBB → colour; 0 = none (the theme), as `tile_color` / `tile_background` define it. */
    fun of(rgb: Int): Color? = if (rgb and 0xFFFFFF == 0) null else rgb(rgb)

    fun rgb(rgb: Int): Color = Color(0xFF000000.toInt() or (rgb and 0xFFFFFF))
}

/**
 * Sizes of one tile, from its own bounds. The firmware's pixel values are multiplied by [u], so the proportions stay
 * those of the ESP screen at any size; positions are anchored to the edges of the content area, so a larger cell
 * gives the content more room instead of stretching the letters.
 *
 * @param w width of the tile (and of its content)
 * @param h height of the content: the tile's height, but at most [STRETCH] times the firmware's height of the tile
 *   (a portrait phone has square cells; the content then stays together in the middle of the tile)
 * @param tileH height of the tile
 * @param u dp per firmware pixel
 */
@Immutable
class TileMetrics(val w: Dp, val h: Dp, val tileH: Dp, val u: Float, private val density: Density) {
    /** A length of the firmware in dp. */
    fun px(v: Number): Dp = (v.toFloat() * u).dp

    /** A font of the firmware's size [px] (its em size), independent of the system font scale. */
    fun font(px: Number): TextUnit = with(density) { px(px).toSp() }

    val label get() = font(15)      // font_tile_label
    val small get() = font(18)      // font_small
    val medium get() = font(22)     // font_text
    val large get() = font(34)      // font_value (Roboto 500)
    val icon get() = px(30)         // font_icons
    val iconSmall get() = px(20)    // font_icons_small

    companion object {
        /**
         * The cell of the 2.8" panel: 151 × 52.5 px. The fixed offsets of tiles.cpp (slider from 120 px, the right half
         * of a large thermostat …) are made for it; with a narrower cell they crowd.
         */
        const val CELL_W = 151f
        const val CELL_H = 52.5f

        /** How much taller than in the firmware the content of a tile may become. */
        const val STRETCH = 1.6f

        /** Height in firmware pixels of a tile over [rows] rows (row_y of tiles.cpp: 58.5 px a row, 6 px gap). */
        fun refHeight(rows: Int): Float = rows * 58.5f - 6f

        /** Largest scale: on a 10" tablet the ESP proportions would give letters several cm high. */
        const val MAX_U = 2.6f
        const val MIN_U = 0.6f

        /** dp per firmware pixel for a grid cell of [cellW] × [cellH]. */
        fun unitFor(cellW: Dp, cellH: Dp): Float =
            minOf(cellW.value / CELL_W, cellH.value / CELL_H).coerceIn(MIN_U, MAX_U)
    }
}

/** The colour of the value, arc, bar, line, toggle and slider: the tile's own or the accent. */
val Tile.accentColor: Color get() = TileColors.of(color) ?: TileColors.Accent

/** The value label takes the tile's colour only when it is set; the theme writes it white. */
val Tile.valueColor: Color get() = TileColors.of(color) ?: TileColors.Value

/** Background: lit when a switch or status is on, else the tile's own or the theme. */
val Tile.backgroundColor: Color
    get() = if (lit) TileColors.TileOn else TileColors.of(background) ?: TileColors.Tile

/** One line of text, cut with dots where it does not fit. */
@Composable
fun TileText(
    text: String,
    size: TextUnit,
    color: Color,
    modifier: Modifier = Modifier,
    bold: Boolean = false,
    align: TextAlign = TextAlign.Start,
    maxLines: Int = 1,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = TextStyle(
            color = color,
            fontSize = size,
            fontWeight = if (bold) FontWeight.Medium else FontWeight.Normal,
            textAlign = align,
            lineHeight = size * 1.15f,
        ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        softWrap = maxLines > 1,
    )
}

/** A value: the firmware writes values in Roboto 500 (font_value) or Roboto (font_text); medium reads alike. */
@Composable
fun ValueText(text: String, size: TextUnit, color: Color, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Start) =
    TileText(text, size, color, modifier, bold = true, align = align)

/**
 * A value that shrinks (down to half of [size]) until it fits [maxWidth] on one line, as the value inside an arc.
 */
@Composable
fun FitValueText(text: String, size: TextUnit, color: Color, maxWidth: Dp, modifier: Modifier = Modifier) {
    BasicText(
        text = text,
        modifier = modifier.widthIn(max = maxWidth),
        style = TextStyle(
            color = color,
            fontSize = size,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            lineHeight = size * 1.15f,
        ),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        autoSize = TextAutoSize.StepBased(minFontSize = size * 0.5f, maxFontSize = size, stepSize = (size.value / 16f).sp),
    )
}

/**
 * An arc of 270° from bottom left to bottom right (lv_arc with bg angles 135..45) with [fraction] filled.
 */
@Composable
fun TileArc(fraction: Float, color: Color, diameter: Dp, stroke: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(diameter)) {
        val sw = stroke.toPx()
        val inset = sw / 2
        val arcSize = Size(size.width - sw, size.height - sw)
        val style = Stroke(width = sw, cap = StrokeCap.Round)
        drawArc(TileColors.Track, 135f, 270f, false, Offset(inset, inset), arcSize, style = style)
        if (fraction > 0f) {
            drawArc(color, 135f, 270f * fraction.coerceIn(0f, 1f), false, Offset(inset, inset), arcSize, style = style)
        }
    }
}

/** A horizontal bar (lv_bar): track and a fill from the left. */
@Composable
fun TileBar(fraction: Float, color: Color, modifier: Modifier, track: Color = TileColors.Track) {
    Canvas(modifier) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(track, cornerRadius = r)
        val f = fraction.coerceIn(0f, 1f)
        if (f > 0f) drawRoundRect(color, size = Size(size.width * f, size.height), cornerRadius = r)
    }
}

/** The toggle of a switch or dimmer (lv_switch 44 × 24): track, accent when on, white knob. */
@Composable
fun TileToggle(on: Boolean, color: Color, m: TileMetrics, modifier: Modifier = Modifier) {
    Canvas(modifier.size(m.px(44), m.px(24))) {
        val r = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(if (on) color else TileColors.Track, cornerRadius = r)
        val knob = size.height / 2 - size.height * 0.12f
        val cx = if (on) size.width - size.height / 2 else size.height / 2
        drawCircle(Color.White, knob, Offset(cx, size.height / 2))
    }
}

/**
 * The tile background with its press colour. [onTap] = null: not touchable. A touch is a tap only when it does not
 * move further than the touch slop (a swipe over the tile turns the page instead).
 */
@Composable
fun TileBox(
    tile: Tile,
    m: TileMetrics,
    onTap: (() -> Unit)?,
    content: @Composable BoxScope.() -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(m.px(10))
    val bg = if (pressed) TileColors.TilePressed else tile.backgroundColor
    val tap = if (onTap == null) Modifier else Modifier.pointerInput(onTap) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)
            pressed = true
            var tapped = true
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (change.isConsumed || (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                    tapped = false
                }
                if (!change.pressed) break
            }
            pressed = false
            if (tapped) onTap()
        }
    }
    Box(
        Modifier
            .size(m.w, m.tileH)
            .clip(shape)
            .background(bg, shape)
            .then(tap),
    ) {
        Box(Modifier.align(Alignment.Center).size(m.w, m.h), content = content)
    }
}

/** Places [content] like `lv_obj_align(obj, align, x, y)` with firmware pixels. */
@Composable
fun BoxScope.At(alignment: Alignment, x: Number, y: Number, m: TileMetrics, content: @Composable () -> Unit) {
    Box(Modifier.align(alignment).offsetPx(m, x, y)) { content() }
}

fun Modifier.offsetPx(m: TileMetrics, x: Number, y: Number): Modifier = this.offset(m.px(x), m.px(y))
