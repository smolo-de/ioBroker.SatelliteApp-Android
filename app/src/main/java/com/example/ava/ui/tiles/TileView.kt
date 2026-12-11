package com.example.ava.ui.tiles

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import com.example.ava.display.Tile
import com.example.ava.display.TileItem
import com.example.ava.display.TileSize
import com.example.ava.display.TileType

/*
 * Renderers of the 12 tile types in every size the model allows (TileType.allows), after the reference layout of
 * components/tiles/tiles.cpp (Tiles::set, place_icon_, layout_group_). Positions are firmware pixels from the edges
 * (TileMetrics.px); what depends on the size of the tile (arcs, bars, the line of a chart, tanks) is computed from
 * the tile's bounds. Everything shown is read from the Tile model; no protocol rule is repeated here.
 */

/** Draws [tile] at the size of [m]. */
@Composable
fun TileView(tile: Tile, m: TileMetrics, actions: TileActions) {
    val onTap: (() -> Unit)? = when (tile.type) {
        TileType.SWITCH -> ({ actions.toggle(tile) })
        TileType.BUTTON -> ({ actions.press(tile) })
        else -> null
    }
    TileBox(tile, m, onTap) {
        val l = TileLayout(tile)
        when (tile.type) {
            TileType.VALUE -> ValueTile(tile, m, l)
            TileType.BAR -> BarTile(tile, m, l)
            TileType.CHART -> ChartTile(tile, m, l)
            TileType.GAUGE -> GaugeTile(tile, m, l)
            TileType.THERMOSTAT -> ThermostatTile(tile, m, l, actions)
            TileType.SWITCH -> SwitchTile(tile, m, l)
            TileType.DIMMER -> DimmerTile(tile, m, l, actions)
            TileType.BUTTON -> ButtonTile(tile, m)
            TileType.GROUP -> GroupTile(tile, m)
            TileType.LEVEL -> LevelTile(tile, m, l)
            TileType.BATTERY -> BatteryTile(tile, m, l)
            TileType.STATUS -> StatusTile(tile, m)
        }
    }
}

/** Where the icon and the name go (Tiles::set and place_icon_). */
private class TileLayout(tile: Tile) {
    private val ownLayout = tile.type == TileType.GROUP || tile.type == TileType.LEVEL ||
        tile.type == TileType.BATTERY || tile.type == TileType.STATUS
    private val takesIcon = !ownLayout ||
        ((tile.type == TileType.LEVEL || tile.type == TileType.BATTERY) && tile.size == TileSize.L)
    private val placed = tile.icon != null && tile.type != TileType.BUTTON && tile.size != TileSize.Q && takesIcon

    val icon: String? = tile.icon
    val named = tile.label.isNotEmpty()

    /** Large, whole page, half page: the icon top left, the name next to it, the value lower. */
    val topIcon = placed && (tile.size == TileSize.L || tile.size == TileSize.F || tile.size == TileSize.T)

    /** Small and wide: the icon left in the middle, the rest moves right. */
    val sideIcon = placed && (tile.size == TileSize.S || tile.size == TileSize.W)

    /** The name is shown (an icon without a name takes its place). */
    val nameShown = named || !placed

    /** Left edge of the content right of a side icon. */
    val x = if (sideIcon) 47 else 9
}

// ---- building blocks ---------------------------------------------------------------------------------------------

/** The name top left (or right of a top icon), cut with dots at [endPad] from the right edge. */
@Composable
private fun BoxScope.Name(tile: Tile, m: TileMetrics, l: TileLayout, x: Int = l.x, endPad: Number = 9, color: Color = TileColors.Label) {
    if (l.topIcon) {
        MdiIcon(l.icon!!, TileColors.Label, m.icon, Modifier.align(Alignment.TopStart).offset(m.px(9), m.px(4)))
    }
    if (!l.nameShown) return
    val (nx, ny) = if (l.topIcon) 47 to 11 else x to 6
    TileText(
        tile.label, m.label, color,
        Modifier.align(Alignment.TopStart).padding(start = m.px(nx), top = m.px(ny), end = m.px(endPad)),
    )
}

/** The icon left in the middle of a small or wide tile. */
@Composable
private fun BoxScope.SideIcon(l: TileLayout, m: TileMetrics, color: Color = TileColors.Label) {
    if (l.sideIcon) MdiIcon(l.icon!!, color, m.icon, Modifier.align(Alignment.CenterStart).offset(m.px(9)))
}

/** One line: [icon] name … value. */
@Composable
private fun BoxScope.OneLine(tile: Tile, m: TileMetrics, l: TileLayout, value: @Composable () -> Unit) {
    SideIcon(l, m)
    Row(
        Modifier.align(Alignment.CenterStart).fillMaxWidth().padding(start = m.px(l.x), end = m.px(9)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { if (l.nameShown) TileText(tile.label, m.label, TileColors.Label) }
        Spacer(Modifier.width(m.px(6)))
        value()
    }
}

@Composable
private fun BoxScope.BottomValue(tile: Tile, m: TileMetrics, x: Int, bottom: Int, large: Boolean) {
    ValueText(
        tile.valueText, if (large) m.large else m.medium, tile.valueColor,
        Modifier.align(Alignment.BottomStart).padding(start = m.px(x), bottom = m.px(bottom), end = m.px(9)),
    )
}

// ---- value, bar, chart -------------------------------------------------------------------------------------------

@Composable
private fun BoxScope.ValueTile(tile: Tile, m: TileMetrics, l: TileLayout) {
    when (tile.size) {
        // WP5: name and value on one line only when the name fits there; else as the wide tile, in two lines
        TileSize.S -> if (oneLineFits(tile, m, l)) {
            OneLine(tile, m, l) { ValueText(tile.valueText, m.medium, tile.valueColor) }
        } else {
            TwoLines(tile, m, l)
        }
        TileSize.W -> TwoLines(tile, m, l)
        else -> {
            Name(tile, m, l)
            BottomValue(tile, m, 9, 8, large = true)
        }
    }
}

/** The name above, the value below (wide value tile, small one whose name does not fit beside its value). */
@Composable
private fun BoxScope.TwoLines(tile: Tile, m: TileMetrics, l: TileLayout) {
    SideIcon(l, m)
    Name(tile, m, l)
    BottomValue(tile, m, l.x, 4, large = false)
}

/** Whether name and value of a small value tile fit beside each other in [OneLine] without cutting the name. */
@Composable
private fun oneLineFits(tile: Tile, m: TileMetrics, l: TileLayout): Boolean {
    if (!l.nameShown || tile.label.isEmpty()) return true
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val label = measurer.measure(tile.label, TextStyle(fontSize = m.label), maxLines = 1, softWrap = false)
    val value = measurer.measure(
        tile.valueText, TextStyle(fontSize = m.medium, fontWeight = FontWeight.Medium), maxLines = 1, softWrap = false,
    )
    val room = with(density) { (m.w - m.px(l.x) - m.px(9) - m.px(6)).toPx() }
    return label.size.width + value.size.width <= room
}

/** Name and value on the first line (small bar and chart). */
@Composable
private fun BoxScope.TwoLineHead(tile: Tile, m: TileMetrics, l: TileLayout) {
    SideIcon(l, m)
    Row(
        Modifier.align(Alignment.TopStart).fillMaxWidth().padding(start = m.px(l.x), end = m.px(9), top = m.px(4)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { if (l.nameShown) TileText(tile.label, m.label, TileColors.Label) }
        Spacer(Modifier.width(m.px(6)))
        ValueText(tile.valueText, m.medium, tile.valueColor)
    }
}

@Composable
private fun BoxScope.BarTile(tile: Tile, m: TileMetrics, l: TileLayout) {
    val fill = tile.accentColor
    when (tile.size) {
        TileSize.S -> {
            TwoLineHead(tile, m, l)
            TileBar(
                tile.fraction, fill,
                Modifier.align(Alignment.BottomStart).padding(start = m.px(l.x), end = m.px(9), bottom = m.px(9))
                    .fillMaxWidth().height(m.px(6)),
            )
        }
        TileSize.W -> {
            SideIcon(l, m)
            Name(tile, m, l)
            BottomValue(tile, m, l.x, 4, large = false)
            TileBar(
                tile.fraction, fill,
                Modifier.align(Alignment.CenterEnd).padding(start = m.px(130), end = m.px(12)).fillMaxWidth()
                    .height(m.px(8)),
            )
        }
        else -> {
            Name(tile, m, l)
            ValueText(
                tile.valueText, m.large, tile.valueColor,
                Modifier.padding(start = m.px(9), top = m.px(if (l.topIcon) 36 else 22), end = m.px(9)),
            )
            TileBar(
                tile.fraction, fill,
                Modifier.align(Alignment.BottomStart).padding(start = m.px(9), end = m.px(9), bottom = m.px(12))
                    .fillMaxWidth().height(m.px(8)),
            )
        }
    }
}

@Composable
private fun BoxScope.ChartTile(tile: Tile, m: TileMetrics, l: TileLayout) {
    when (tile.size) {
        TileSize.S -> {
            TwoLineHead(tile, m, l)
            ChartLine(tile, m, Modifier.padding(start = m.px(l.x), end = m.px(9), top = m.px(30), bottom = m.px(5)))
        }
        TileSize.W -> {
            SideIcon(l, m)
            Name(tile, m, l, endPad = 9)
            BottomValue(tile, m, l.x, 4, large = false)
            ChartLine(tile, m, Modifier.padding(start = m.px(125), end = m.px(10), top = m.px(8), bottom = m.px(8)))
        }
        else -> {
            Name(tile, m, l)
            ValueText(
                tile.valueText, m.large, tile.valueColor,
                Modifier.padding(start = m.px(9), top = m.px(if (l.topIcon) 36 else 22), end = m.px(9)),
            )
            ChartLine(
                tile, m,
                Modifier.padding(start = m.px(9), end = m.px(9), top = m.px(if (l.topIcon) 74 else 64), bottom = m.px(6)),
            )
        }
    }
}

/** The line of the last values (draw_chart_): oldest left, scaled by Tile.chartScale. */
@Composable
private fun ChartLine(tile: Tile, m: TileMetrics, padding: Modifier) {
    val scale = tile.chartScale ?: return
    val points = tile.history
    val color = tile.accentColor
    Canvas(Modifier.fillMaxSize().then(padding)) {
        val sw = m.px(2).toPx()
        val n = points.size
        val path = Path()
        points.forEachIndexed { i, v ->
            val c = v.coerceIn(scale.start, scale.endInclusive)
            val x = sw / 2 + i * (size.width - sw) / (n - 1)
            val y = sw / 2 + (size.height - sw) * (1f - (c - scale.start) / (scale.endInclusive - scale.start))
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

// ---- gauge, thermostat -------------------------------------------------------------------------------------------

@Composable
private fun BoxScope.GaugeTile(tile: Tile, m: TileMetrics, l: TileLayout) {
    Name(tile, m, l)
    if (tile.size == TileSize.Q) {
        val d = min(m.w - m.px(18), m.h - m.px(30))
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = m.px(4)).size(d)) {
            TileArc(tile.fraction, tile.accentColor, d, m.px(8))
            FitValueText(
                tile.valueText, m.font(18 * grow(d, m, 78)), tile.valueColor, d * 0.74f,
                Modifier.align(Alignment.Center).offset(y = m.px(2)).padding(horizontal = m.px(8)),
            )
        }
    } else {
        val d = min(m.h - m.px(30), m.w / 2)
        Box(Modifier.align(Alignment.BottomStart).padding(start = m.px(20), bottom = m.px(4)).size(d)) {
            TileArc(tile.fraction, tile.accentColor, d, m.px(8))
        }
        ValueText(
            tile.valueText, m.large, tile.valueColor,
            Modifier.align(Alignment.CenterStart).padding(start = m.px(40) + d, end = m.px(9)).offset(y = m.px(8)),
        )
    }
}

/** How much larger than in the firmware (where it is [refPx]) an arc of diameter [d] is: fonts in it grow along. */
private fun grow(d: Dp, m: TileMetrics, refPx: Int): Float = (d / m.px(refPx)).coerceIn(0.7f, 2.2f)

@Composable
private fun BoxScope.ThermostatTile(tile: Tile, m: TileMetrics, l: TileLayout, actions: TileActions) {
    Name(tile, m, l, endPad = 9 + 24)
    if (tile.relayDotShown) {
        Box(
            Modifier.align(Alignment.TopEnd).offset(x = -m.px(10), y = m.px(8)).size(m.px(16))
                .background(if (tile.on) TileColors.HeatOn else TileColors.HeatOff, RoundedCornerShape(50)),
        )
    }
    val minus = { actions.step(tile, -1) }
    val plus = { actions.step(tile, +1) }
    when (tile.size) {
        TileSize.T -> {
            // the arc at the top, the target under it, - and + side by side below
            val d = max(m.px(40), min(m.w - m.px(16), m.h - m.px(124)))
            Box(Modifier.align(Alignment.TopCenter).padding(top = m.px(30)).size(d)) {
                TileArc(tile.fraction, tile.accentColor, d, m.px(10))
                FitValueText(
                    tile.valueText, m.font((if (m.w >= m.px(140)) 22 else 18) * grow(d, m, 100)), tile.valueColor, d * 0.74f,
                    Modifier.align(Alignment.Center).padding(horizontal = m.px(10)),
                )
            }
            ValueText(
                tile.setpointText, m.medium, TileColors.Value,
                Modifier.align(Alignment.TopCenter).padding(top = m.px(38) + d),
            )
            val bw = (m.w - m.px(18)) / 2
            StepButton(UiIcons.MINUS, m.icon, minus, Modifier.align(Alignment.BottomStart).offset(m.px(6), -m.px(6)).size(bw, m.px(44)))
            StepButton(UiIcons.PLUS, m.icon, plus, Modifier.align(Alignment.BottomEnd).offset(-m.px(6), -m.px(6)).size(bw, m.px(44)))
        }
        TileSize.Q -> {
            // a big arc; the target and small - / + low in the gap at the bottom of the arc
            val d = max(m.px(40), min(m.w - m.px(40), m.h - m.px(25)))
            Box(Modifier.align(Alignment.TopCenter).padding(top = m.px(21)).size(d)) {
                TileArc(tile.fraction, tile.accentColor, d, m.px(8))
                FitValueText(
                    tile.valueText, m.font(18 * grow(d, m, 82)), tile.valueColor, d * 0.74f,
                    Modifier.align(Alignment.Center).padding(horizontal = m.px(8)),
                )
            }
            StepButton(UiIcons.MINUS, m.iconSmall, minus, Modifier.align(Alignment.BottomStart).offset(m.px(2)).size(m.px(34), m.px(28)))
            StepButton(UiIcons.PLUS, m.iconSmall, plus, Modifier.align(Alignment.BottomEnd).offset(-m.px(2)).size(m.px(34), m.px(28)))
            TileText(
                tile.setpointText, m.label, TileColors.Label,
                Modifier.align(Alignment.BottomCenter).padding(bottom = m.px(3)),
            )
        }
        TileSize.F -> {
            // the whole page: a big arc with the current temperature, - target + across the bottom
            val d = max(m.px(40), min(m.w - m.px(40), m.h - m.px(86)))
            Box(Modifier.align(Alignment.TopCenter).padding(top = m.px(30)).size(d)) {
                TileArc(tile.fraction, tile.accentColor, d, m.px(12))
                FitValueText(
                    tile.valueText, m.font(34 * grow(d, m, 142).coerceAtMost(1.6f)), tile.valueColor, d * 0.74f,
                    Modifier.align(Alignment.Center).padding(horizontal = m.px(12)),
                )
            }
            StepButton(UiIcons.MINUS, m.icon, minus, Modifier.align(Alignment.BottomStart).offset(m.px(8), -m.px(8)).size(m.px(56), m.px(44)))
            StepButton(UiIcons.PLUS, m.icon, plus, Modifier.align(Alignment.BottomEnd).offset(-m.px(8), -m.px(8)).size(m.px(56), m.px(44)))
            ValueText(
                tile.setpointText, m.large, TileColors.Value,
                Modifier.align(Alignment.BottomCenter).padding(bottom = m.px(14)),
            )
        }
        else -> {
            // large: the arc left, - target + in the right half
            val d = max(m.px(40), min(m.h - m.px(30), m.w / 2 - m.px(20)))
            Box(Modifier.align(Alignment.BottomStart).padding(start = m.px(20), bottom = m.px(4)).size(d)) {
                TileArc(tile.fraction, tile.accentColor, d, m.px(8))
                FitValueText(
                    tile.valueText, m.font(22 * grow(d, m, 78)), tile.valueColor, d * 0.74f,
                    Modifier.align(Alignment.Center).offset(y = m.px(2)).padding(horizontal = m.px(8)),
                )
            }
            val right = Modifier.align(Alignment.CenterEnd).padding(start = m.px(34) + d, end = m.px(12)).fillMaxWidth()
            if (m.w - d - m.px(46) >= m.px(190)) {
                Row(
                    right.offset(y = m.px(10)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    StepButton(UiIcons.MINUS, m.icon, minus, Modifier.size(m.px(40), m.px(34)))
                    ValueText(tile.setpointText, m.large, TileColors.Value, Modifier.weight(1f), align = TextAlign.Center)
                    StepButton(UiIcons.PLUS, m.icon, plus, Modifier.size(m.px(40), m.px(34)))
                }
            } else {
                // too narrow for "- 21.5 °C +" in a line (a phone held upright): the target above - and +
                Column(right, horizontalAlignment = Alignment.CenterHorizontally) {
                    ValueText(tile.setpointText, m.medium, TileColors.Value, align = TextAlign.Center)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        StepButton(UiIcons.MINUS, m.icon, minus, Modifier.size(m.px(40), m.px(34)))
                        StepButton(UiIcons.PLUS, m.icon, plus, Modifier.size(m.px(40), m.px(34)))
                    }
                }
            }
        }
    }
}

/** − or + of a thermostat: an icon on a round area that lights up while pressed. */
@Composable
private fun StepButton(icon: String, iconSize: Dp, onClick: () -> Unit, modifier: Modifier) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier
            .background(if (pressed) TileColors.TilePressed else Color.Transparent, RoundedCornerShape(50))
            .pointerInput(onClick) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                    },
                    onTap = { onClick() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        MdiIcon(icon, TileColors.Label, iconSize)
    }
}

// ---- switch, dimmer, button --------------------------------------------------------------------------------------

@Composable
private fun BoxScope.SwitchTile(tile: Tile, m: TileMetrics, l: TileLayout) {
    val lit = tile.accentColor
    val iconColor = if (tile.on) lit else TileColors.Label
    if (tile.size == TileSize.Q) {
        Name(tile, m, l)
        if (tile.showToggle) TileToggle(tile.on, lit, m, Modifier.align(Alignment.BottomEnd).offset(-m.px(9), -m.px(10)))
        tile.icon?.let { MdiIcon(it, iconColor, m.icon, Modifier.align(Alignment.BottomStart).offset(m.px(9), -m.px(8))) }
        return
    }
    SideIcon(l, m, iconColor)
    Row(
        Modifier.align(Alignment.CenterStart).fillMaxWidth().padding(start = m.px(l.x), end = m.px(9)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { if (l.nameShown) TileText(tile.label, m.label, TileColors.Label) }
        if (tile.showToggle) {
            Spacer(Modifier.width(m.px(10)))
            TileToggle(tile.on, lit, m)
        }
    }
}

@Composable
private fun BoxScope.DimmerTile(tile: Tile, m: TileMetrics, l: TileLayout, actions: TileActions) {
    val accent = tile.accentColor
    val toggle = Modifier.pointerInput(tile.page, tile.slot) { detectTapGestures { actions.toggle(tile) } }
    if (tile.size == TileSize.W) {
        // wide: icon, name, toggle, slider, percent
        SideIcon(l, m)
        val iconShift = if (l.sideIcon) 38 else 0
        val named = l.named || !l.sideIcon
        if (l.nameShown) {
            TileText(
                tile.label, m.label, TileColors.Label,
                Modifier.align(Alignment.CenterStart).padding(start = m.px(l.x)).width(m.px(54)),
            )
        }
        val toggleX = (if (named) 66 else 9) + iconShift
        val sliderX = (if (named) 120 else 63) + iconShift
        TileToggle(tile.on, accent, m, Modifier.align(Alignment.CenterStart).offset(m.px(toggleX)).then(toggle))
        DimmerSlider(
            tile, accent, m.px(8), actions,
            Modifier.align(Alignment.CenterStart).padding(start = m.px(sliderX), end = m.px(58)).fillMaxWidth(),
        )
        ValueText(
            tile.valueText, m.small, TileColors.Value,
            Modifier.align(Alignment.CenterEnd).padding(end = m.px(9)).width(m.px(50)), align = TextAlign.End,
        )
    } else {
        Name(tile, m, l, endPad = 9 + 54)
        TileToggle(tile.on, accent, m, Modifier.align(Alignment.TopEnd).offset(-m.px(9), m.px(6)).then(toggle))
        ValueText(
            tile.valueText, m.large, TileColors.Value,
            Modifier.padding(start = m.px(9), top = m.px(if (l.topIcon) 38 else 26)),
        )
        DimmerSlider(
            tile, accent, m.px(10), actions,
            Modifier.align(Alignment.BottomCenter).padding(start = m.px(18), end = m.px(18), bottom = m.px(6))
                .fillMaxWidth(),
        )
    }
}

/**
 * The slider of a dimmer: follows the finger, sends the level once on release (DisplayCore.setLevel). It consumes
 * the drag, so a drag on the slider never turns the page. The touch area is higher than the track.
 */
@Composable
private fun DimmerSlider(tile: Tile, accent: Color, track: Dp, actions: TileActions, modifier: Modifier) {
    var dragging by remember { mutableStateOf<Int?>(null) }
    val level = dragging ?: tile.sliderLevel ?: 0
    val touchHeight = track * 3.2f
    Canvas(
        modifier.height(touchHeight).pointerInput(tile.page, tile.slot) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                fun levelAt(x: Float) = ((x - track.toPx()) / (size.width - 2 * track.toPx()) * 100f)
                    .coerceIn(0f, 100f).let { (it + 0.5f).toInt() }
                dragging = levelAt(down.position.x)
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    change.consume()
                    dragging = levelAt(change.position.x)
                }
                dragging?.let { actions.setLevel(tile, it) }
                dragging = null
            }
        },
    ) {
        val th = track.toPx()
        val knobR = th
        val left = knobR
        val right = size.width - knobR
        val cy = size.height / 2
        val r = CornerRadius(th / 2, th / 2)
        drawRoundRect(TileColors.Track, Offset(left, cy - th / 2), Size(right - left, th), r)
        val x = left + (right - left) * level / 100f
        if (level > 0) drawRoundRect(accent, Offset(left, cy - th / 2), Size(x - left, th), r)
        drawCircle(Color.White, knobR, Offset(x, cy))
    }
}

@Composable
private fun BoxScope.ButtonTile(tile: Tile, m: TileMetrics) {
    val icon = tile.icon
    when {
        icon == null -> TileText(
            tile.label, m.label, TileColors.Value,
            Modifier.align(Alignment.Center).padding(horizontal = m.px(9)), align = TextAlign.Center,
        )
        tile.size.tall -> {
            MdiIcon(icon, TileColors.Accent, m.icon, Modifier.align(Alignment.Center).offset(y = -m.px(14)))
            TileText(
                tile.label, m.label, TileColors.Value,
                Modifier.align(Alignment.BottomCenter).padding(start = m.px(9), end = m.px(9), bottom = m.px(14)),
                align = TextAlign.Center,
            )
        }
        else -> {
            MdiIcon(icon, TileColors.Accent, m.icon, Modifier.align(Alignment.CenterStart).offset(m.px(9)))
            TileText(
                tile.label, m.label, TileColors.Value,
                Modifier.align(Alignment.CenterStart).padding(start = m.px(48), end = m.px(9)),
            )
        }
    }
}

// ---- group, level, battery, status -------------------------------------------------------------------------------

@Composable
private fun BoxScope.GroupTile(tile: Tile, m: TileMetrics) {
    val n = tile.items.indexOfLast { it != null } + 1
    if (tile.size.tall) {
        val titled = tile.label.isNotEmpty()
        if (titled) {
            TileText(
                tile.label, m.label, TileColors.of(tile.color) ?: TileColors.Label,
                Modifier.padding(start = m.px(9), top = m.px(6), end = m.px(9)),
            )
        }
        if (n == 0) return
        Column(Modifier.fillMaxSize().padding(top = m.px(if (titled) 26 else 6), bottom = m.px(4))) {
            for (i in 0 until n) {
                val item = tile.items[i]
                Row(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = m.px(9)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (item != null) {
                        TileText(item.label, m.label, TileColors.Label, Modifier.weight(1f))
                        Spacer(Modifier.width(m.px(8)))
                        ValueText(item.valueText, m.small, itemColor(item, TileColors.Value))
                    }
                }
            }
        }
    } else {
        // flat: no title, the items side by side (name over value)
        if (n == 0) return
        val font = if (tile.size == TileSize.W) m.medium else m.small
        Row(Modifier.fillMaxSize().padding(horizontal = m.px(9))) {
            for (i in 0 until n) {
                val item = tile.items[i]
                Box(Modifier.weight(1f).fillMaxHeight().padding(end = m.px(4))) {
                    if (item != null) {
                        TileText(item.label, m.label, TileColors.Label, Modifier.align(Alignment.TopStart).padding(top = m.px(6)))
                        ValueText(
                            item.valueText, font, itemColor(item, TileColors.Value),
                            Modifier.align(Alignment.BottomStart).padding(bottom = m.px(5)),
                        )
                    }
                }
            }
        }
    }
}

private fun itemColor(item: TileItem, base: Color): Color = TileColors.of(item.color) ?: base

@Composable
private fun BoxScope.LevelTile(tile: Tile, m: TileMetrics, l: TileLayout) {
    Name(tile, m, l)
    val q = tile.size == TileSize.Q
    val top = if (l.topIcon) 38 else 28
    val tw = m.px(if (q) 26 else 34)
    val accent = tile.accentColor
    Canvas(
        Modifier.padding(start = m.px(9), top = m.px(top), bottom = m.px(8)).width(tw).fillMaxHeight(),
    ) {
        val r = CornerRadius(m.px(4).toPx(), m.px(4).toPx())
        drawRoundRect(TileColors.Track, cornerRadius = r)
        val f = tile.fraction
        if (f > 0f) drawRoundRect(accent, Offset(0f, size.height * (1 - f)), Size(size.width, size.height * f), r)
        for (pct in listOf(25, 50, 75)) {
            val y = size.height - size.height * pct / 100f - m.px(1).toPx()
            drawRect(TileColors.Label, Offset(0f, y), Size(m.px(6).toPx(), m.px(2).toPx()))
        }
    }
    val x = m.px(9 + 12) + tw
    Column(Modifier.padding(start = x, top = m.px(top + 2), end = m.px(9))) {
        ValueText(tile.valueText, if (q) m.medium else m.large, tile.valueColor)
        tile.items[1]?.let {
            Spacer(Modifier.height(m.px(if (q) 6 else 4)))
            ValueText(it.valueText, m.small, itemColor(it, TileColors.Label))
        }
    }
}

@Composable
private fun BoxScope.BatteryTile(tile: Tile, m: TileMetrics, l: TileLayout) {
    val power = tile.items[1]
    when (tile.size) {
        TileSize.S, TileSize.W -> {
            val small = tile.size == TileSize.S
            BatterySymbol(
                tile, m, m.px(if (small) 44 else 60), m.px(if (small) 24 else 28), bolt = m.iconSmall,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = m.px(9)),
            )
            val x = if (small) 62 else 82
            val endPad = if (small) 9 else 9 + 90
            TileText(
                tile.label, m.label, TileColors.Label,
                Modifier.padding(start = m.px(x), top = m.px(6), end = m.px(endPad)),
            )
            ValueText(
                tile.valueText, m.medium, tile.valueColor,
                Modifier.align(Alignment.BottomStart).padding(start = m.px(x), bottom = m.px(4), end = m.px(endPad)),
            )
            if (!small && power != null) {
                ValueText(
                    power.valueText, m.medium, itemColor(power, TileColors.Value),
                    Modifier.align(Alignment.CenterEnd).padding(end = m.px(9)),
                )
            }
        }
        TileSize.Q -> {
            Name(tile, m, l)
            BatterySymbol(
                tile, m, m.w - m.px(24 + 4), m.px(36), bolt = m.icon,
                modifier = Modifier.padding(start = m.px(9), top = m.px(30)),
            )
            ValueText(
                tile.valueText, m.medium, tile.valueColor,
                Modifier.align(Alignment.BottomStart).padding(start = m.px(9), bottom = m.px(6)),
            )
            if (power != null) {
                ValueText(
                    power.valueText, m.small, itemColor(power, TileColors.Value),
                    Modifier.align(Alignment.BottomEnd).padding(end = m.px(9), bottom = m.px(8)),
                )
            }
        }
        else -> {
            Name(tile, m, l)
            val bh = min(m.px(50) * 1.6f, m.h - m.px(36 + 12))
            val bw = min(m.w / 2 - m.px(30), bh * 2.4f)
            BatterySymbol(
                tile, m, bw, bh, bolt = m.icon,
                modifier = Modifier.padding(start = m.px(9), top = m.px(if (l.topIcon) 40 else 36)),
            )
            Column(Modifier.padding(start = m.w / 2 - m.px(4), top = m.px(30), end = m.px(9))) {
                ValueText(tile.valueText, m.large, tile.valueColor)
                if (power != null) ValueText(power.valueText, m.medium, itemColor(power, TileColors.Value))
            }
        }
    }
}

/** A frame with a cap, the fill inside it, the bolt while charging. [bw] × [bh] is the frame without the cap. */
@Composable
private fun BatterySymbol(tile: Tile, m: TileMetrics, bw: Dp, bh: Dp, bolt: Dp, modifier: Modifier) {
    val fill = TileColors.of(tile.color) ?: TileColors.Battery
    Box(modifier.size(bw + m.px(4), bh)) {
        Canvas(Modifier.fillMaxSize()) {
            val border = m.px(3).toPx()
            val frameW = bw.toPx()
            val r5 = m.px(5).toPx()
            drawRoundRect(
                TileColors.Label, Offset(border / 2, border / 2), Size(frameW - border, size.height - border),
                CornerRadius(r5, r5), style = Stroke(border),
            )
            val ch = size.height * 2 / 5
            drawRect(TileColors.Label, Offset(frameW, (size.height - ch) / 2), Size(m.px(4).toPx(), ch))
            val inset = m.px(6).toPx()
            val innerW = frameW - 2 * inset
            val f = tile.fraction
            if (f > 0f) {
                val r2 = m.px(2).toPx()
                drawRoundRect(fill, Offset(inset, inset), Size(innerW * f, size.height - 2 * inset), CornerRadius(r2, r2))
            }
        }
        if (tile.boltShown) {
            MdiIcon(UiIcons.FLASH, TileColors.Value, bolt, Modifier.align(Alignment.CenterStart).offset((bw - bolt) / 2))
        }
    }
}

@Composable
private fun BoxScope.StatusTile(tile: Tile, m: TileMetrics) {
    val lit = tile.accentColor
    val iconColor = if (tile.on) lit else TileColors.Label
    val valueColor = if (tile.on) lit else TileColors.Value
    val icon = tile.icon
    if (tile.size == TileSize.Q) {
        if (icon != null) MdiIcon(icon, iconColor, m.icon, Modifier.align(Alignment.TopCenter).offset(y = m.px(8)))
        TileText(
            tile.label, m.label, TileColors.Label,
            Modifier.align(Alignment.TopCenter).padding(top = m.px(if (icon != null) 46 else 14), start = m.px(9), end = m.px(9)),
            align = TextAlign.Center,
        )
        // one line of the value font when it fits, else the font of the name in up to 2 lines (Tiles::set_text)
        val measurer = rememberTextMeasurer()
        val oneLine = measurer.measure(tile.valueText, TextStyle(fontSize = m.medium)).size.width
        val available = with(androidx.compose.ui.platform.LocalDensity.current) { (m.w - m.px(18)).roundToPx() }
        val fits = oneLine <= available
        TileText(
            tile.valueText, if (fits) m.medium else m.label, valueColor,
            Modifier.align(Alignment.BottomCenter).padding(start = m.px(9), end = m.px(9), bottom = m.px(8)),
            bold = fits, align = TextAlign.Center, maxLines = if (fits) 1 else 2,
        )
    } else {
        val x = if (icon != null) 47 else 9
        if (icon != null) MdiIcon(icon, iconColor, m.icon, Modifier.align(Alignment.CenterStart).offset(m.px(9)))
        TileText(tile.label, m.label, TileColors.Label, Modifier.padding(start = m.px(x), top = m.px(6), end = m.px(9)))
        TileText(
            tile.valueText, m.small, valueColor,
            Modifier.align(Alignment.BottomStart).padding(start = m.px(x), bottom = m.px(5), end = m.px(9)),
        )
    }
}
