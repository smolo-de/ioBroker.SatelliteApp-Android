package com.example.ava.display

import com.example.ava.display.port.ActionArg
import com.example.ava.display.port.ActionCall
import com.example.ava.display.port.ActionSpec
import com.example.ava.display.port.ArgType
import com.example.ava.display.port.Clock
import com.example.ava.display.port.EventEmitter
import com.example.ava.display.port.KeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Names of the Home Assistant events the display sends. */
object DisplayEvents {
    /** A touch on a tile: `page`, `slot`, `input` (switch / level / press / setpoint), `value` (`%g`). */
    const val TILE_INPUT = "esphome.tile_input"

    /** The screen lock changed or a PIN was wrong: `locked` (1/0), `failed` (wrong PINs in a row). */
    const val SCREEN_LOCK = "esphome.screen_lock"

    /**
     * An adapter overlay: `id`, `event` (shown / answer / closed / failed), `index` (answer), `error` (failed).
     * Not in the firmware and not yet parsed by satellite-display's SatelliteLink: the fields mirror the overlay
     * messages of its web app (`lib/tablet.js` parseOverlayEvent), so the adapter can take them over 1:1.
     */
    const val OVERLAY = "esphome.overlay"
}

/**
 * The display of the satellite as pure state: tile pages, screen lock, adapter overlays, brightness, page titles.
 * Emulates the tile display of the ESP firmware (docs/TILES.md, components/tiles, components/screenlock).
 *
 * Thread-safe: actions may come from the network, intents from the UI. Events are emitted after the state was
 * published, outside the internal lock.
 *
 * @param scope runs the timers (thermostat debounce, the lock deadline, overlay expiry); cancel it to stop them.
 *   Nothing runs in it while nothing is pending: no polling.
 * @param log warnings the firmware writes to its log (a refused tile_set)
 */
class DisplayCore(
    private val emitter: EventEmitter,
    private val clock: Clock,
    store: KeyValueStore,
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
) {
    private val mutex = Any()
    private val queued = ArrayList<Pair<String, Map<String, String>>>()
    private val tiles = TileStore()
    private val screenLock = ScreenLock(store) { locked, failed ->
        queue(DisplayEvents.SCREEN_LOCK, linkedMapOf("locked" to if (locked) "1" else "0", "failed" to "$failed"))
    }
    private val setpointJobs = HashMap<Int, Job>()
    private val overlays = ArrayList<Overlay>()
    private val overlayJobs = HashMap<String, Job>()
    private val titles = sortedMapOf<Int, String>()
    private var lastTouchMs = clock.nowMs()

    private val _board = MutableStateFlow(TileBoard.EMPTY)
    private val _lock = MutableStateFlow(screenLock.state())
    private val _overlay = MutableStateFlow<Overlay?>(null)
    private val _brightness = MutableStateFlow<Int?>(null)
    private val _pageTitles = MutableStateFlow<Map<Int, String>>(emptyMap())

    /** Immutable snapshot of pages 1..4, slots 0..7. */
    val board: StateFlow<TileBoard> = _board.asStateFlow()

    val lock: StateFlow<LockState> = _lock.asStateFlow()

    /** The adapter overlay on top (the latest shown), null = none. */
    val overlay: StateFlow<Overlay?> = _overlay.asStateFlow()

    /**
     * `display_brightness`: null = not set (app default), 0 = dark until a touch / the assistant / a ringing timer
     * lights it for a while (as night mode), 5..100 = day brightness in %.
     */
    val brightness: StateFlow<Int?> = _brightness.asStateFlow()

    /** `page_title`: page 1..4 → title (at most 32 characters); pages without one are missing. */
    val pageTitles: StateFlow<Map<Int, String>> = _pageTitles.asStateFlow()

    /** Every action the device offers, with the names, argument names, types and order of the firmware. */
    val actions: List<ActionSpec> = buildActions()

    /** The coroutine that waits for [tickAtMs], the next lock deadline; null = none planned (nothing to wait for). */
    private var tickJob: Job? = null
    private var tickAtMs: Long? = null

    // ---- UI intents ------------------------------------------------------------------------------------------

    /** A tap on a switch tile or on the toggle of a dimmer: flips it at once, sends `input=switch` 1/0. */
    fun toggle(page: Int, slot: Int) = update {
        if (screenLock.locked) return@update
        touch()
        val on = tiles.toggle(page, slot) ?: return@update
        input(page, slot, "switch", if (on) 1f else 0f)
    }

    /** The slider of a dimmer released at [level] 0..100: shows it, on when > 0, sends `input=level`. */
    fun setLevel(page: Int, slot: Int, level: Int) = update {
        if (screenLock.locked) return@update
        touch()
        val v = tiles.level(page, slot, level) ?: return@update
        input(page, slot, "level", v)
    }

    /** A tap on a button tile: `input=press` 1. */
    fun press(page: Int, slot: Int) = update {
        if (screenLock.locked) return@update
        touch()
        if (tiles.get(page, slot)?.type != TileType.BUTTON) return@update
        input(page, slot, "press", 1f)
    }

    /**
     * − ([direction] < 0) or + (> 0) of a thermostat: the target moves by one step at once (on the step grid, within
     * min..max); `input=setpoint` goes 1 s after the last press. Until then a `tile_setpoint` does not change the
     * target on the screen. Nothing happens before the adapter sent a target.
     */
    fun stepSetpoint(page: Int, slot: Int, direction: Int) = update {
        if (screenLock.locked || direction == 0) return@update
        touch()
        tiles.step(page, slot, if (direction > 0) 1 else -1) ?: return@update
        val key = key(page, slot)
        setpointJobs.remove(key)?.cancel()
        setpointJobs[key] = scope.launch {
            delay(SETPOINT_DELAY_MS)
            val self = currentCoroutineContext()[Job]
            update {
                if (setpointJobs[key] !== self) return@update
                setpointJobs.remove(key)
                val t = tiles.get(page, slot) ?: return@update
                val sp = t.setpoint
                if (t.type == TileType.THERMOSTAT && sp != null) input(page, slot, "setpoint", sp)
            }
        }
    }

    /**
     * A PIN typed on the keypad (all [LockState.pinLength] digits). Right: unlocked. Wrong: counted; every 5th wrong
     * one makes the keypad wait 60 s. Every wrong PIN and the unlock are reported with `esphome.screen_lock`.
     */
    fun enterPin(pin: String): PinResult = update {
        touch()
        screenLock.enterPin(pin, clock.nowMs())
    }

    /** The open lock on the clock: locks at once (only while the lock is on). */
    fun lockNow() = update { screenLock.setLocked(true) }

    /** Any touch on the screen: restarts the time of mode 0 (and of the fallback of mode 1). */
    fun userActivity() = update { touch() }

    /** The UI went back to the clock by itself (a minute without a touch): mode 1 locks here. */
    fun clockShown() = update {
        val now = clock.nowMs()
        screenLock.tick(now, now - lastTouchMs, true)
    }

    /** A tap on answer [index] of the question on top: it goes, the adapter gets `answer`. Refused while locked. */
    fun answerOverlay(index: Int) = update {
        val top = overlays.lastOrNull() as? Overlay.Ask ?: return@update
        if (screenLock.locked || index !in top.answers.indices) return@update
        touch()
        removeOverlay(top.id)
        queue(DisplayEvents.OVERLAY, linkedMapOf("id" to top.id, "event" to "answer", "index" to "$index"))
    }

    /** The overlay on top was closed by a tap: it goes, the adapter gets `closed` (a question then ends unanswered). */
    fun dismissOverlay() = update {
        val top = overlays.lastOrNull() ?: return@update
        touch()
        removeOverlay(top.id)
        queue(DisplayEvents.OVERLAY, linkedMapOf("id" to top.id, "event" to "closed"))
    }

    // ---- timers ----------------------------------------------------------------------------------------------

    /**
     * The lock part of the firmware's 250 ms display interval (end of the PIN wait, relock in modes 0 and 1). The
     * firmware polls; here one coroutine waits for the next deadline ([ScreenLock.nextDeadline]), so an idle display
     * wakes nothing: no lock, a locked screen or mode 2 plan no tick at all. Called under the lock after every change
     * (a touch moves the deadline of mode 0/1); keeps the planned coroutine when the deadline stays the same.
     */
    private fun planTick() {
        val due = screenLock.nextDeadline(lastTouchMs)
        if (due == tickAtMs && (due == null || tickJob?.isActive == true)) return
        tickJob?.cancel()
        tickAtMs = due
        tickJob = if (due == null) null else scope.launch {
            // at least 1 ms: always suspends, so the body never runs inside the update that planned it (an
            // immediate dispatcher would otherwise run it right here)
            delay((due - clock.nowMs()).coerceAtLeast(1))
            val self = currentCoroutineContext()[Job]
            update {
                // a newer plan replaced this one while it woke up
                if (tickJob !== self) return@update
                tickJob = null
                tickAtMs = null
                val now = clock.nowMs()
                screenLock.tick(now, now - lastTouchMs, false)
            }
        }
    }

    // ---- actions ---------------------------------------------------------------------------------------------

    private fun buildActions(): List<ActionSpec> {
        val page = ActionArg("page", ArgType.INT)
        val slot = ActionArg("slot", ArgType.INT)
        val index = ActionArg("index", ArgType.INT)
        fun spec(name: String, vararg args: ActionArg, handler: (ActionCall) -> Unit) =
            ActionSpec(name, args.toList()) { call -> update { handler(call) } }
        fun str(n: String) = ActionArg(n, ArgType.STRING)
        fun int(n: String) = ActionArg(n, ArgType.INT)
        fun flt(n: String) = ActionArg(n, ArgType.FLOAT)
        fun bool(n: String) = ActionArg(n, ArgType.BOOL)
        return listOf(
            spec(
                "tile_set", page, slot, int("col"), int("row"), str("size"), str("type"), str("label"), str("unit"),
                str("icon"), int("decimals"), flt("min"), flt("max"),
            ) { c ->
                val p = c.int("page")
                val s = c.int("slot")
                val error = tiles.set(
                    p, s, c.int("col"), c.int("row"), c.string("size"), c.string("type"), c.string("label"),
                    c.string("unit"), c.string("icon"), c.int("decimals"), c.float("min"), c.float("max"),
                )
                if (error == null) {
                    // the slot is new: a pending setpoint of the tile before goes with it
                    setpointJobs.remove(key(p, s))?.cancel()
                    val icon = c.string("icon").removePrefix("mdi:")
                    if (icon.isNotEmpty() && icon !in TILE_ICONS) log("Unknown icon \"$icon\"")
                } else {
                    log(error)
                }
            },
            spec("tile_value", page, slot, flt("value")) { c ->
                tiles.setValue(c.int("page"), c.int("slot"), c.float("value"))
            },
            spec("tile_text", page, slot, str("value")) { c ->
                tiles.setText(c.int("page"), c.int("slot"), c.string("value"))
            },
            spec("tile_state", page, slot, bool("on")) { c ->
                tiles.setState(c.int("page"), c.int("slot"), c.bool("on"))
            },
            spec("tile_color", page, slot, int("color")) { c ->
                tiles.setColor(c.int("page"), c.int("slot"), c.int("color"))
            },
            spec("tile_background", page, slot, int("color")) { c ->
                tiles.setBackground(c.int("page"), c.int("slot"), c.int("color"))
            },
            spec("tile_toggle", page, slot, bool("show")) { c ->
                tiles.setToggle(c.int("page"), c.int("slot"), c.bool("show"))
            },
            spec("tile_setpoint", page, slot, flt("value"), flt("step")) { c ->
                val p = c.int("page")
                val s = c.int("slot")
                val pressing = setpointJobs[key(p, s)]?.isActive == true
                tiles.setSetpoint(p, s, c.float("value"), c.float("step"), pressing)
            },
            spec("tile_history", page, slot, ActionArg("points", ArgType.FLOAT_ARRAY)) { c ->
                tiles.setHistory(c.int("page"), c.int("slot"), c.floats("points"))
            },
            spec("tile_clear", page) { c ->
                for ((p, s) in tiles.clear(c.int("page"))) setpointJobs.remove(key(p, s))?.cancel()
            },
            spec("tile_item", page, slot, index, str("label"), str("unit"), int("decimals")) { c ->
                tiles.setItem(
                    c.int("page"), c.int("slot"), c.int("index"), c.string("label"), c.string("unit"),
                    c.int("decimals"),
                )
            },
            spec("tile_item_value", page, slot, index, flt("value")) { c ->
                tiles.setItemValue(c.int("page"), c.int("slot"), c.int("index"), c.float("value"))
            },
            spec("tile_item_text", page, slot, index, str("value")) { c ->
                tiles.setItemText(c.int("page"), c.int("slot"), c.int("index"), c.string("value"))
            },
            spec("tile_item_color", page, slot, index, int("color")) { c ->
                tiles.setItemColor(c.int("page"), c.int("slot"), c.int("index"), c.int("color"))
            },
            spec("lock_config", bool("enabled"), str("pin_hash"), int("length"), int("mode"), int("minutes")) { c ->
                screenLock.configure(c.bool("enabled"), c.string("pin_hash"), c.int("length"), c.int("mode"), c.int("minutes"))
            },
            spec("lock_set", bool("locked")) { c ->
                screenLock.setLocked(c.bool("locked"))
            },
            spec("display_brightness", int("brightness")) { c ->
                val b = c.int("brightness")
                _brightness.value = if (b <= 0) 0 else b.coerceIn(5, 100)
            },
            spec("overlay_text", str("id"), str("title"), str("text"), int("severity"), int("seconds")) { c ->
                val severity = Overlay.Severity.entries.getOrElse(c.int("severity")) { Overlay.Severity.INFO }
                val seconds = c.int("seconds")
                showOverlay(
                    Overlay.Text(
                        c.string("id"), Format.cut(c.string("title"), MAX_TITLE), Format.cut(c.string("text"), MAX_TEXT),
                        severity, untilOf(seconds),
                    ),
                    seconds,
                )
            },
            spec(
                "overlay_ask", str("id"), str("title"), str("text"), ActionArg("answers", ArgType.STRING_ARRAY),
                int("seconds"),
            ) { c ->
                val seconds = c.int("seconds")
                val answers = c.strings("answers").take(MAX_ANSWERS).map { Format.cut(it, MAX_ANSWER) }
                showOverlay(
                    Overlay.Ask(
                        c.string("id"), Format.cut(c.string("title"), MAX_TITLE), Format.cut(c.string("text"), MAX_TEXT),
                        answers, untilOf(seconds),
                    ),
                    seconds,
                )
            },
            spec("overlay_hide", str("id")) { c ->
                removeOverlay(c.string("id"))
            },
            spec("page_title", page, str("title")) { c ->
                val p = c.int("page")
                if (p in 1..PAGES) {
                    val title = Format.cut(c.string("title"), MAX_PAGE_TITLE)
                    if (title.isEmpty()) titles.remove(p) else titles[p] = title
                }
            },
        )
    }

    // ---- internals (called under the lock) -------------------------------------------------------------------

    private fun showOverlay(o: Overlay, seconds: Int) {
        if (!OVERLAY_ID.matches(o.id)) return
        if (o is Overlay.Ask && screenLock.locked) {
            // an answer would get past the PIN (as the web app of the adapter)
            queue(DisplayEvents.OVERLAY, linkedMapOf("id" to o.id, "event" to "failed", "error" to "locked"))
            return
        }
        removeOverlay(o.id)
        overlays += o
        if (seconds > 0) {
            // the adapter ends it as well; this one is for a connection that is gone
            overlayJobs[o.id] = scope.launch {
                delay(seconds * 1000L + OVERLAY_GRACE_MS)
                update { if (overlays.any { it === o }) removeOverlay(o.id) }
            }
        }
        queue(DisplayEvents.OVERLAY, linkedMapOf("id" to o.id, "event" to "shown"))
    }

    private fun removeOverlay(id: String) {
        overlays.removeAll { it.id == id }
        overlayJobs.remove(id)?.cancel()
    }

    private fun untilOf(seconds: Int): Long? = if (seconds > 0) clock.nowMs() + seconds * 1000L + OVERLAY_GRACE_MS else null

    private fun touch() {
        lastTouchMs = clock.nowMs()
    }

    private fun input(page: Int, slot: Int, input: String, value: Float) {
        queue(
            DisplayEvents.TILE_INPUT,
            linkedMapOf("page" to "$page", "slot" to "$slot", "input" to input, "value" to Format.g(value)),
        )
    }

    private fun queue(event: String, data: Map<String, String>) {
        queued += event to data
    }

    private fun key(page: Int, slot: Int) = page * 100 + slot

    /** Runs [block] under the lock, publishes the state, then emits the events it queued. */
    private fun <T> update(block: () -> T): T {
        val events: List<Pair<String, Map<String, String>>>
        val result: T
        synchronized(mutex) {
            result = block()
            if (screenLock.locked) {
                // a question cannot be answered behind the lock
                for (ask in overlays.filterIsInstance<Overlay.Ask>()) {
                    removeOverlay(ask.id)
                    queue(DisplayEvents.OVERLAY, linkedMapOf("id" to ask.id, "event" to "closed"))
                }
            }
            _board.value = tiles.snapshot()
            _lock.value = screenLock.state()
            _overlay.value = overlays.lastOrNull()
            _pageTitles.value = titles.toMap()
            planTick()
            events = ArrayList(queued)
            queued.clear()
        }
        for ((event, data) in events) emitter.emit(event, data)
        return result
    }

    companion object {
        /** The setpoint goes this long after the last press of − / + (SETPOINT_DELAY_MS of tiles.cpp). */
        const val SETPOINT_DELAY_MS = 1000L
        /**
         * The display interval of the firmware that drives the lock. Not polled here (see [planTick]); the lock
         * reacts at its deadline, at most this much earlier than the firmware would.
         */
        const val TICK_MS = 250L
        /** An overlay with a time stays this much longer when the adapter does not hide it (web app). */
        const val OVERLAY_GRACE_MS = 2000L
        private val OVERLAY_ID = Regex("^[a-zA-Z0-9]{1,40}$")
        /** Limits of lib/screens.js (MAX_TITLE, MAX_TEXT, MAX_ANSWERS, MAX_ANSWER) and lib/layout.js (TITLE_MAX). */
        private const val MAX_TITLE = 80
        private const val MAX_TEXT = 500
        private const val MAX_ANSWERS = 4
        private const val MAX_ANSWER = 40
        private const val MAX_PAGE_TITLE = 32
    }
}
