package com.example.ava.display

/**
 * The rules of the `tile_*` actions, ported from `components/tiles/tiles.cpp` (Tiles::set … Tiles::clear, MIT).
 * Not thread-safe: [DisplayCore] calls it under its lock.
 */
internal class TileStore {
    private val slots = arrayOfNulls<Tile>(PAGES * SLOTS)

    fun snapshot(): TileBoard = TileBoard(slots.toList())

    fun get(page: Int, slot: Int): Tile? = if (valid(page, slot)) slots[index(page, slot)] else null

    private fun put(t: Tile) {
        slots[index(t.page, t.slot)] = t
    }

    /** Places a tile. Returns null when placed, else why it was refused (the firmware logs it as a warning). */
    fun set(
        page: Int, slot: Int, col: Int, row: Int, sizeName: String, typeName: String, label: String, unit: String,
        icon: String, decimals: Int, min: Float, max: Float,
    ): String? {
        if (!valid(page, slot)) return "Tile $page/$slot: no such page or slot"
        val size = TileSize.of(sizeName) ?: return "Tile $page/$slot: unknown size \"$sizeName\""
        val type = TileType.of(typeName) ?: return "Tile $page/$slot: unknown type \"$typeName\""
        if (!type.allows(size)) return "Tile $page/$slot: a $typeName tile has no size \"$sizeName\""
        if (col < 0 || row < 0 || col + size.cols > GRID_COLS || row + size.rows > GRID_ROWS) {
            return "Tile $page/$slot: does not fit the grid at column $col, row $row"
        }
        for (i in 0 until SLOTS) {
            val o = slots[index(page, i)] ?: continue
            if (i == slot) continue
            if (col < o.col + o.cols && o.col < col + size.cols && row < o.row + o.rows && o.row < row + size.rows) {
                return "Tile $page/$slot: covers tile $page/$i"
            }
        }
        val name = Format.cut(label, 24)
        val iconName = iconName(icon)
        // a small or wide switch with an icon and a name: the whole tile is the switch (place_icon_)
        val whole = type == TileType.SWITCH && (size == TileSize.S || size == TileSize.W) &&
            iconName != null && name.isNotEmpty()
        put(
            Tile(
                page = page, slot = slot, col = col, row = row, size = size, type = type, label = name,
                unit = Format.cut(unit, 8), icon = iconName, decimals = decimals.coerceIn(0, 3), min = min, max = max,
                wholeTileSwitch = whole,
            ),
        )
        return null
    }

    fun setValue(page: Int, slot: Int, value: Float) {
        val t = get(page, slot) ?: return
        if (t.type == TileType.SWITCH || t.type == TileType.BUTTON || t.type == TileType.GROUP) return
        var v: Float? = value.orNull()
        if (t.type == TileType.DIMMER && v != null) v = v.coerceIn(0f, 100f)
        var history = t.history
        if (t.type == TileType.CHART && v != null) history = (history + v).takeLast(HISTORY)
        // the value label shows the number again (a text of tile_text is overwritten)
        put(t.copy(value = v, text = null, history = history))
    }

    fun setText(page: Int, slot: Int, text: String) {
        val t = get(page, slot) ?: return
        when (t.type) {
            TileType.VALUE -> put(t.copy(text = Format.cut(text, 32)))
            TileType.STATUS -> put(t.copy(text = Format.cut(text, 48)))
            else -> return
        }
    }

    fun setState(page: Int, slot: Int, on: Boolean) {
        val t = get(page, slot) ?: return
        if (t.type !in STATE_TYPES) return
        put(t.copy(on = on, hasState = true))
    }

    fun setColor(page: Int, slot: Int, color: Int) {
        val t = get(page, slot) ?: return
        put(t.copy(color = color and 0xFFFFFF))
    }

    fun setBackground(page: Int, slot: Int, color: Int) {
        val t = get(page, slot) ?: return
        put(t.copy(background = color and 0xFFFFFF))
    }

    fun setToggle(page: Int, slot: Int, show: Boolean) {
        val t = get(page, slot) ?: return
        if (t.type != TileType.SWITCH) return
        put(t.copy(wholeTileSwitch = !show))
    }

    /** [pressing]: − / + were pressed less than a second ago; the target on the screen then stays. */
    fun setSetpoint(page: Int, slot: Int, value: Float, step: Float, pressing: Boolean) {
        val t = get(page, slot) ?: return
        if (t.type != TileType.THERMOSTAT) return
        val newStep = if (step > 0 && !step.isNaN()) step else t.step
        put(if (pressing) t.copy(step = newStep) else t.copy(step = newStep, setpoint = value.orNull()))
    }

    fun setHistory(page: Int, slot: Int, points: List<Float>) {
        val t = get(page, slot) ?: return
        if (t.type != TileType.CHART) return
        put(t.copy(history = points.takeLast(HISTORY).filter { !it.isNaN() }))
    }

    fun setItem(page: Int, slot: Int, index: Int, label: String, unit: String, decimals: Int) {
        val t = get(page, slot) ?: return
        if (index !in 0 until ITEMS) return
        // a group has up to 4 rows; a level and a battery one second amount (index 1), a small battery no room
        val group = t.type == TileType.GROUP
        val second = (t.type == TileType.LEVEL || (t.type == TileType.BATTERY && t.size != TileSize.S)) && index == 1
        if (!group && !second) return
        val item = TileItem(index, Format.cut(label, 24), Format.cut(unit, 8), decimals.coerceIn(0, 3))
        put(t.copy(items = t.items.toMutableList().also { it[index] = item }))
    }

    fun setItemValue(page: Int, slot: Int, index: Int, value: Float) =
        updateItem(page, slot, index) { it.copy(value = value.orNull(), text = null) }

    fun setItemText(page: Int, slot: Int, index: Int, text: String) =
        updateItem(page, slot, index) { it.copy(text = Format.cut(text, 32)) }

    fun setItemColor(page: Int, slot: Int, index: Int, color: Int) =
        updateItem(page, slot, index) { it.copy(color = color and 0xFFFFFF) }

    private fun updateItem(page: Int, slot: Int, index: Int, change: (TileItem) -> TileItem) {
        val t = get(page, slot) ?: return
        if (index !in 0 until ITEMS) return
        val item = t.items[index] ?: return
        put(t.copy(items = t.items.toMutableList().also { it[index] = change(item) }))
    }

    /** Removes the tiles of a page, 0 = all pages; returns the slots removed (page, slot). */
    fun clear(page: Int): List<Pair<Int, Int>> {
        val removed = mutableListOf<Pair<Int, Int>>()
        for (p in 1..PAGES) {
            if (page != 0 && page != p) continue
            for (s in 0 until SLOTS) {
                if (slots[index(p, s)] != null) removed += p to s
                slots[index(p, s)] = null
            }
        }
        return removed
    }

    // ---- touches (optimistic, as on_box_clicked / on_switch_changed / on_slider_released / on_step) ----

    /** Switch or dimmer toggled: the new state, null when the tile has no toggle. */
    fun toggle(page: Int, slot: Int): Boolean? {
        val t = get(page, slot) ?: return null
        if (t.type != TileType.SWITCH && t.type != TileType.DIMMER) return null
        val on = !t.on
        put(t.copy(on = on))
        return on
    }

    /** Dimmer slider released at [level]: the value sent, null when the tile is no dimmer. */
    fun level(page: Int, slot: Int, level: Int): Float? {
        val t = get(page, slot) ?: return null
        if (t.type != TileType.DIMMER) return null
        val v = level.coerceIn(0, 100).toFloat()
        // dimmed up it is on, dimmed to 0 off
        put(t.copy(value = v, on = v > 0))
        return v
    }

    /** One step of − / +: the new target, null when the tile is no thermostat or has no target yet. */
    fun step(page: Int, slot: Int, dir: Int): Float? {
        val t = get(page, slot) ?: return null
        val sp = t.setpoint
        if (t.type != TileType.THERMOSTAT || sp == null) return null
        // to the grid of the step, within min..max (float arithmetic and roundf as the firmware)
        var v = roundHalfAway((sp + dir * t.step) / t.step) * t.step
        if (t.max > t.min) v = v.coerceIn(t.min, t.max)
        put(t.copy(setpoint = v))
        return v
    }

    private fun valid(page: Int, slot: Int) = page in 1..PAGES && slot in 0 until SLOTS

    private fun index(page: Int, slot: Int) = (page - 1) * SLOTS + slot

    companion object {
        private val STATE_TYPES =
            setOf(TileType.SWITCH, TileType.DIMMER, TileType.THERMOSTAT, TileType.BATTERY, TileType.STATUS)

        /** The icon name of the list ("mdi:" in front is allowed), null when empty or unknown. */
        fun iconName(icon: String): String? {
            val n = icon.removePrefix("mdi:")
            return if (n in TILE_ICONS) n else null
        }

        /** C `roundf`: halves away from zero. */
        fun roundHalfAway(x: Float): Float {
            val t = kotlin.math.truncate(x)
            return if (kotlin.math.abs(x - t) >= 0.5f) t + kotlin.math.sign(x) else t
        }

        private fun Float.orNull(): Float? = if (isNaN()) null else this
    }
}
