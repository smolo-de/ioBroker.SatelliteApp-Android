package com.example.ava.ui.tiles

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ava.display.DisplayCore
import com.example.ava.display.GRID_COLS
import com.example.ava.display.GRID_ROWS
import com.example.ava.display.Tile

/** What a touch on a tile does. The rules (optimistic update, events, lock) are in the display core. */
interface TileActions {
    fun toggle(tile: Tile)
    fun setLevel(tile: Tile, level: Int)
    fun press(tile: Tile)
    fun step(tile: Tile, direction: Int)

    companion object {
        /** For previews and screenshots. */
        val None = object : TileActions {
            override fun toggle(tile: Tile) {}
            override fun setLevel(tile: Tile, level: Int) {}
            override fun press(tile: Tile) {}
            override fun step(tile: Tile, direction: Int) {}
        }
    }
}

/** The UI intents of [DisplayCore] as [TileActions]. */
fun DisplayCore.tileActions(): TileActions = object : TileActions {
    override fun toggle(tile: Tile) = this@tileActions.toggle(tile.page, tile.slot)
    override fun setLevel(tile: Tile, level: Int) = this@tileActions.setLevel(tile.page, tile.slot, level)
    override fun press(tile: Tile) = this@tileActions.press(tile.page, tile.slot)
    override fun step(tile: Tile, direction: Int) = this@tileActions.stepSetpoint(tile.page, tile.slot, direction)
}

/** Margin around the grid and gap between cells (docs/ARCHITECTURE.md §7: 6 dp). */
val TILE_GAP: Dp = 6.dp

/**
 * Highest row of the grid relative to the cell width (WP5). The firmware's cell is 151 × 52.5 px; on a portrait
 * phone the four rows would otherwise stretch every cell taller than wide. Capped, the grid sits in the middle.
 */
const val MAX_ROW_HEIGHT_PER_CELL_WIDTH = 0.75f

/** The row height of a grid with cells [cellW] wide and [available] high: at most [MAX_ROW_HEIGHT_PER_CELL_WIDTH]. */
fun rowHeight(cellW: Dp, available: Dp): Dp = minOf(available, cellW * MAX_ROW_HEIGHT_PER_CELL_WIDTH)

/**
 * One tile page: a topological grid of 2 columns × 4 rows that stretches to [modifier]'s bounds in any orientation,
 * with the rows at most [MAX_ROW_HEIGHT_PER_CELL_WIDTH] of the cell width high (the grid then centred vertically).
 * Each tile covers its cells (TileSize) and sizes its content from its own bounds.
 */
@Composable
fun TileGrid(tiles: List<Tile>, actions: TileActions, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current
        val cellW = (maxWidth - TILE_GAP * (GRID_COLS + 1)) / GRID_COLS
        val cellH = rowHeight(cellW, (maxHeight - TILE_GAP * (GRID_ROWS + 1)) / GRID_ROWS)
        val top = (maxHeight - cellH * GRID_ROWS - TILE_GAP * (GRID_ROWS + 1)) / 2
        val u = TileMetrics.unitFor(cellW, cellH)
        for (tile in tiles) {
            val w = cellW * tile.cols + TILE_GAP * (tile.cols - 1)
            val h = cellH * tile.rows + TILE_GAP * (tile.rows - 1)
            val x = TILE_GAP + (cellW + TILE_GAP) * tile.col
            val y = top + TILE_GAP + (cellH + TILE_GAP) * tile.row
            // the content keeps together in the middle of a tile much taller than in the firmware
            val contentH = minOf(h, (TileMetrics.refHeight(tile.rows) * u * TileMetrics.STRETCH).dp)
            val metrics = remember(w, h, contentH, u, density) { TileMetrics(w, contentH, h, u, density) }
            Box(Modifier.offset(x, y)) {
                TileView(tile, metrics, actions)
            }
        }
    }
}
