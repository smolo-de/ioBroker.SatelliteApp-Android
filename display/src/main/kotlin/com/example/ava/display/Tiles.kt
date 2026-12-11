package com.example.ava.display

/**
 * The tile model (docs/TILES.md of the firmware, rules ported from `components/tiles/tiles.cpp`, MIT).
 * Everything here is immutable: [DisplayCore.board] publishes a new [TileBoard] on every change.
 */

const val PAGES = 4
const val SLOTS = 8
const val GRID_COLS = 2
const val GRID_ROWS = 4
/** A chart keeps this many values. */
const val HISTORY = 60
/** Items (extra values) per tile. */
const val ITEMS = 4

/** Size of a tile: its name in the protocol and the cells it covers (columns × rows). */
enum class TileSize(val code: String, val cols: Int, val rows: Int) {
    S("s", 1, 1),
    Q("q", 1, 2),
    W("w", 2, 1),
    L("l", 2, 2),
    /** Half the width over the whole height; thermostat only. */
    T("t", 1, 4),
    /** The whole page; thermostat only. */
    F("f", 2, 4);

    /** Square (1 × 2) or large (2 × 2): the "tall" layouts of the firmware. */
    val tall: Boolean get() = rows == 2

    companion object {
        fun of(code: String): TileSize? = entries.firstOrNull { it.code == code }
    }
}

enum class TileType(val code: String) {
    VALUE("value"),
    GAUGE("gauge"),
    BAR("bar"),
    CHART("chart"),
    SWITCH("switch"),
    DIMMER("dimmer"),
    BUTTON("button"),
    THERMOSTAT("thermostat"),
    GROUP("group"),
    LEVEL("level"),
    BATTERY("battery"),
    STATUS("status");

    /** Which sizes this type comes in (`size_allowed` of tiles.cpp). */
    fun allows(size: TileSize): Boolean {
        if ((size == TileSize.T || size == TileSize.F) && this != THERMOSTAT) return false
        return when (this) {
            VALUE, BAR, GROUP, BATTERY -> true
            GAUGE, LEVEL -> size == TileSize.Q || size == TileSize.L
            CHART -> size != TileSize.Q
            SWITCH, BUTTON, STATUS -> size != TileSize.L
            DIMMER -> size == TileSize.W || size == TileSize.L
            THERMOSTAT -> size == TileSize.Q || size == TileSize.T || size == TileSize.L || size == TileSize.F
        }
    }

    companion object {
        fun of(code: String): TileType? = entries.firstOrNull { it.code == code }
    }
}

/**
 * One extra value of a `group` (rows 0–3), `level` (index 1: the second amount) or `battery` (index 1: the power).
 *
 * @property text a text sent with `tile_item_text`; shown instead of the number until the next `tile_item_value`
 * @property color 0xRRGGBB of the value, 0 = the item's own colour (white for group and battery rows, the label
 *   colour for the second amount of a level)
 */
data class TileItem(
    val index: Int,
    val label: String,
    val unit: String,
    val decimals: Int,
    val value: Float? = null,
    val text: String? = null,
    val color: Int = 0,
) {
    /** What the value label shows: the text, the number with decimals and unit, or "–". */
    val valueText: String
        get() = text ?: value?.let { Format.withUnit(it, decimals, unit) } ?: Format.NONE
}

/**
 * One tile as the firmware holds it.
 *
 * @property icon the icon name from [TILE_ICONS] without `mdi:`, null when none or unknown
 * @property value the number of `tile_value` (the current temperature of a thermostat, the level 0–100 of a dimmer);
 *   null until one came (or NaN was sent)
 * @property text a text of `tile_text` (`value` and `status` only), shown instead of the number until the next
 *   `tile_value`
 * @property on on/off of switch, dimmer, status; relay of a thermostat; charging of a battery
 * @property hasState a `tile_state` came since `tile_set` (shows the relay dot of a thermostat, the bolt of a battery)
 * @property color 0xRRGGBB of the value and of its arc, bar or line; 0 = the theme. Group: its title; battery: the
 *   fill (0 = green); status: icon and value while on (0 = accent)
 * @property background 0xRRGGBB of the tile, 0 = the theme
 * @property wholeTileSwitch a switch without its toggle: the whole tile is the switch and lights up when on
 * @property setpoint target of a thermostat, null until `tile_setpoint`
 * @property step step of − / + of a thermostat
 * @property history the line of a chart, oldest first, at most [HISTORY] points
 * @property items always [ITEMS] entries; null = not configured
 */
data class Tile(
    val page: Int,
    val slot: Int,
    val col: Int,
    val row: Int,
    val size: TileSize,
    val type: TileType,
    val label: String,
    val unit: String,
    val icon: String?,
    val decimals: Int,
    val min: Float,
    val max: Float,
    val value: Float? = null,
    val text: String? = null,
    val on: Boolean = false,
    val hasState: Boolean = false,
    val color: Int = 0,
    val background: Int = 0,
    val wholeTileSwitch: Boolean = false,
    val setpoint: Float? = null,
    val step: Float = 0.5f,
    val history: List<Float> = emptyList(),
    val items: List<TileItem?> = List(ITEMS) { null },
) {
    /** Cells covered. */
    val cols: Int get() = size.cols
    val rows: Int get() = size.rows

    /** The tile reacts to a touch (switch, dimmer, button, thermostat). */
    val touchable: Boolean
        get() = type == TileType.SWITCH || type == TileType.DIMMER || type == TileType.BUTTON ||
            type == TileType.THERMOSTAT

    /** A toggle is drawn: a dimmer always, a switch unless the whole tile is the switch. */
    val showToggle: Boolean
        get() = type == TileType.DIMMER || (type == TileType.SWITCH && !wholeTileSwitch)

    /** The tile lights up (background "on" colour): a switch or a status that is on. */
    val lit: Boolean get() = on && (type == TileType.SWITCH || type == TileType.STATUS)

    /** The relay dot of a thermostat is drawn (green when [on], grey when off). */
    val relayDotShown: Boolean get() = type == TileType.THERMOSTAT && hasState

    /** The bolt of a battery is drawn. */
    val boltShown: Boolean get() = type == TileType.BATTERY && hasState && on

    /**
     * What the value label shows (`show_value_` / `set_text` of tiles.cpp): a dimmer "57 %", a number with its
     * decimals and unit "21.5 °C", a text, or "–". Empty for types without a value (switch, button, group).
     */
    val valueText: String
        get() = when (type) {
            TileType.SWITCH, TileType.BUTTON, TileType.GROUP -> ""
            TileType.DIMMER -> value?.let { "${(it + 0.5f).toInt()} %" } ?: Format.NONE
            else -> text ?: value?.let { Format.withUnit(it, decimals, unit) } ?: Format.NONE
        }

    /** The target of a thermostat as shown: as many decimals as the step needs (0.5 → 1), at least the tile's. */
    val setpointText: String
        get() {
            if (type != TileType.THERMOSTAT) return ""
            val sp = setpoint ?: return Format.NONE
            var dec = decimals
            if (step < 1f && dec < 1) dec = 1
            if (step < 0.1f && dec < 2) dec = 2
            return Format.withUnit(sp, dec, unit)
        }

    /**
     * Fill of the arc (gauge, thermostat), bar, tank or battery, 0..1. A level or battery with min = max uses 0..100.
     */
    val fraction: Float
        get() {
            var lo = min
            var hi = max
            if ((type == TileType.LEVEL || type == TileType.BATTERY) && lo == hi) {
                lo = 0f
                hi = 100f
            }
            val v = value ?: return 0f
            if (!(hi > lo)) return 0f
            return ((v - lo) / (hi - lo)).coerceIn(0f, 1f)
        }

    /** Position of the slider of a dimmer, 0..100; null before the first value. */
    val sliderLevel: Int? get() = if (type == TileType.DIMMER) value?.let { (it + 0.5f).toInt() } else null

    /**
     * The value range of the chart line (`draw_chart_`): min..max of tile_set, or of the points when min ≥ max;
     * widened by 1 each way when flat. Null with fewer than 2 points (no line).
     */
    val chartScale: ClosedFloatingPointRange<Float>?
        get() {
            if (type != TileType.CHART || history.size < 2) return null
            var lo = min
            var hi = max
            if (!(hi > lo)) {
                lo = history.min()
                hi = history.max()
            }
            if (hi - lo < 1e-6f) {
                lo -= 1f
                hi += 1f
            }
            return lo..hi
        }
}

/** An immutable snapshot of the 4 pages × 8 slots. */
class TileBoard internal constructor(private val slots: List<Tile?>) {
    /** The tile in a slot, null when empty or out of range. */
    fun tile(page: Int, slot: Int): Tile? =
        if (page in 1..PAGES && slot in 0 until SLOTS) slots[(page - 1) * SLOTS + slot] else null

    /** The tiles of a page (1..4), by slot. */
    fun tilesOf(page: Int): List<Tile> =
        if (page in 1..PAGES) slots.subList((page - 1) * SLOTS, page * SLOTS).filterNotNull() else emptyList()

    /** Every tile. */
    val tiles: List<Tile> get() = slots.filterNotNull()

    /** True when the page has a tile; a page without tiles is skipped. */
    fun pageUsed(page: Int): Boolean = tilesOf(page).isNotEmpty()

    /** The pages that have tiles, in order. */
    val usedPages: List<Int> get() = (1..PAGES).filter { pageUsed(it) }

    /** The next page with tiles from [page] (0 = the clock) in direction +1 / −1; 0 = none (`next_page`). */
    fun nextPage(page: Int, dir: Int): Int {
        var p = page + dir
        while (p in 1..PAGES) {
            if (pageUsed(p)) return p
            p += dir
        }
        return 0
    }

    override fun equals(other: Any?): Boolean = other is TileBoard && other.slots == slots

    override fun hashCode(): Int = slots.hashCode()

    override fun toString(): String = "TileBoard(${tiles})"

    companion object {
        val EMPTY = TileBoard(List(PAGES * SLOTS) { null })
    }
}

/**
 * The fixed icon list of the firmware (`ICONS` of tiles.cpp, docs/TILES.md): name → Material Design Icons code point.
 * A name not in this list shows no icon.
 */
val TILE_ICONS: Map<String, Int> = linkedMapOf(
    "lightbulb" to 0xF0335, "lamp" to 0xF06B5, "ceiling-light" to 0xF0769, "power-plug" to 0xF06A5,
    "power" to 0xF0425, "fan" to 0xF0210, "radiator" to 0xF0438, "thermometer" to 0xF050F,
    "water-percent" to 0xF058E, "flash" to 0xF0241, "solar-power" to 0xF0A72, "battery" to 0xF0079,
    "window-closed" to 0xF05AE, "window-open" to 0xF05B1, "door" to 0xF081A, "garage" to 0xF06D9,
    "blinds" to 0xF00AC, "lock" to 0xF033E, "lock-open" to 0xF033F, "bell" to 0xF009A,
    "television" to 0xF0502, "movie" to 0xF0381, "music" to 0xF075A, "speaker" to 0xF04C3,
    "coffee" to 0xF0176, "washing-machine" to 0xF072A, "dishwasher" to 0xF0AAC, "car" to 0xF010B,
    "home" to 0xF02DC, "bed" to 0xF02E3, "sofa" to 0xF04B9, "shower" to 0xF09A0,
    "weather-sunny" to 0xF0599, "weather-night" to 0xF0594, "alarm" to 0xF0020, "play" to 0xF040A,
    "pause" to 0xF03E4, "stop" to 0xF04DB, "check" to 0xF012C, "close" to 0xF0156,
)
