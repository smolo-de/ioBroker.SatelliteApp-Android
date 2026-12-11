package com.example.ava.ui.satellite

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ava.display.PAGES
import com.example.ava.display.TileBoard
import com.example.ava.esphome.voiceassistant.VoiceTimer
import com.example.ava.satellite.DisplaySettings
import com.example.ava.satellite.SatelliteState
import com.example.ava.satellite.ScreenLight
import com.example.ava.satellite.WAKE_AFTER_TOUCH_MS
import com.example.ava.satellite.coreForScreen
import com.example.ava.satellite.localIpv4Addresses
import com.example.ava.satellite.screenLight
import com.example.ava.ui.tiles.TileGrid
import com.example.ava.ui.tiles.tileActions
import com.example.ava.ui.voice.HistoryPage
import com.example.ava.ui.voice.clockTimersLine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import kotlin.time.Clock as WallClock

/** Without a touch for this long every page but the clock goes back to the clock (base/display.yaml). */
const val BACK_TO_CLOCK_MS = 60_000L

/** Keys of the pages: the system page, the clock, the tile pages 1..4. */
const val PAGE_SYSTEM = -1
const val PAGE_CLOCK = 0

/** The pages in swipe order: System ◀ Clock ▶ Tiles 1…4, pages without tiles left out. */
fun satellitePages(board: TileBoard): List<Int> = listOf(PAGE_SYSTEM, PAGE_CLOCK) + board.usedPages

/**
 * The device screen (docs/ARCHITECTURE.md §7): `System ◀ Clock ▶ Tiles 1…4` with the status icon of the assistant,
 * the adapter overlay, the lock keypad and the brightness scrim on top.
 *
 * Layers, bottom to top: pages · status icon · history page · lock keypad · adapter overlay · [voiceOverlays] ·
 * restart question · dark scrim. The clock page carries the talk ring, the running timers and the now-playing bar
 * (WP4); its history icon opens the history page (not while locked).
 *
 * @param state the holder of the satellite service (§6.4)
 * @param onOpenApp the gear: Ava's home screen (with its settings)
 * @param onSettings "App settings" of the system page: the settings screen (WP5)
 * @param now the wall time of the clock (replaceable for screenshots)
 * @param voiceOverlays **OVERLAY SLOT for WP4.** Drawn over every page, the keypad and the adapter overlay, under the
 *   dark scrim: listening, thinking, the answer with Ja / Nein, ringing ("Stopp", a touch anywhere stops), the volume
 *   bar, the now-playing bar. Read `state.voice` (VoiceUiState) and `state.timers` in it. An overlay that covers the
 *   page should take the touches itself (e.g. [consumeTouches]); every touch is reported to the display core
 *   (`userActivity`) by this screen already.
 * @param requestCard whether [voiceOverlays] draws the request card of `VoiceOverlays` (WP8 follow-up: the clock page
 *   hides its talk block where the card would half cover it); false only for screenshots of the bare talk ring
 */
@Composable
fun SatelliteScreen(
    state: SatelliteState,
    onOpenApp: () -> Unit,
    modifier: Modifier = Modifier,
    onSettings: () -> Unit = onOpenApp,
    now: () -> LocalDateTime = { LocalDateTime.now() },
    voiceOverlays: @Composable BoxScope.() -> Unit = {},
    requestCard: Boolean = true,
) {
    val display = state.display
    val board by display.board.collectAsStateWithLifecycle()
    val lock by display.lock.collectAsStateWithLifecycle()
    val overlay by display.overlay.collectAsStateWithLifecycle()
    val coreBrightness by display.brightness.collectAsStateWithLifecycle()
    val voice by state.voice.collectAsStateWithLifecycle()
    val sessions by state.sessions.collectAsStateWithLifecycle()
    val timers by state.timers.collectAsStateWithLifecycle()
    val historyEntries by (state.history?.entries ?: remember { MutableStateFlow(emptyList()) })
        .collectAsStateWithLifecycle()
    // WP6: one flow per store; a new one on every recomposition (a tile value, a touch) would subscribe again
    val settings by remember(state.settings) { state.settings.getFlow() }.collectAsStateWithLifecycle(DisplaySettings())
    val language = settings.displayLanguage
    val strings = SatelliteStrings.of(language)
    val scope = rememberCoroutineScope()

    var lastTouch by remember { mutableLongStateOf(state.clock.nowMs()) }
    var touchAwake by remember { mutableStateOf(true) }
    var keypadOpen by remember { mutableStateOf(false) }
    var askRestart by remember { mutableStateOf(false) }
    var historyOpen by remember { mutableStateOf(false) }

    val pages = satellitePages(board)
    val pagerState = rememberPagerState(initialPage = pages.indexOf(PAGE_CLOCK)) { pages.size }
    val currentPages by rememberUpdatedState(pages)
    var shownPage by remember { mutableStateOf(PAGE_CLOCK) }

    fun showPage(key: Int, animate: Boolean = false) {
        val index = currentPages.indexOf(key).takeIf { it >= 0 } ?: currentPages.indexOf(PAGE_CLOCK)
        scope.launch { if (animate) pagerState.animateScrollToPage(index) else pagerState.scrollToPage(index) }
    }

    // the page shown, by key (the indices move when tile pages come and go)
    LaunchedEffect(pagerState.settledPage) { shownPage = currentPages.getOrElse(pagerState.settledPage) { PAGE_CLOCK } }
    // a tile page that lost its tiles: back to the clock; otherwise stay on the same page
    LaunchedEffect(pages) {
        val index = pages.indexOf(shownPage)
        if (index < 0) showPage(PAGE_CLOCK) else if (index != pagerState.currentPage) pagerState.scrollToPage(index)
    }
    // locked: only the clock
    LaunchedEffect(lock.locked, shownPage) {
        if (lock.locked && shownPage != PAGE_CLOCK) showPage(PAGE_CLOCK)
        if (!lock.locked) keypadOpen = false
        if (lock.locked) historyOpen = false
    }
    // the history page goes back to the clock like any page
    LaunchedEffect(lastTouch, historyOpen) {
        if (!historyOpen) return@LaunchedEffect
        delay((BACK_TO_CLOCK_MS - (state.clock.nowMs() - lastTouch)).coerceAtLeast(0))
        historyOpen = false
    }
    // a minute without a touch: back to the clock, by itself (mode 1 of the lock locks here)
    LaunchedEffect(lastTouch, shownPage) {
        if (shownPage == PAGE_CLOCK) return@LaunchedEffect
        delay((BACK_TO_CLOCK_MS - (state.clock.nowMs() - lastTouch)).coerceAtLeast(0))
        showPage(PAGE_CLOCK, animate = true)
        display.clockShown()
    }
    // a touch keeps a dark screen lit for a while
    LaunchedEffect(lastTouch) {
        touchAwake = true
        delay(WAKE_AFTER_TOUCH_MS)
        touchAwake = false
    }

    val light = screenLight(
        coreForScreen(coreBrightness), settings.dayBrightness, touchAwake || voice.phase.active || voice.ringing, settings.nightLevel,
    )
    WindowBrightness(light)
    // WP5: keep the screen on and hide the system bars while this screen is shown (docs/ARCHITECTURE.md §7.2)
    WindowOptions(settings.keepScreenOnMode, settings.fullScreen)

    CompositionLocalProvider(LocalSatelliteStrings provides strings, LocalDisplayLanguage provides language) {
        BoxWithConstraints(
            modifier.fillMaxSize().background(SatelliteColors.Background)
                // under the system bars only black (kiosk mode hides them: WP5)
                .safeDrawingPadding()
                .pointerInput(Unit) {
                    // every touch, before any page sees it: the idle timers and the lock (mode 0)
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.type == PointerEventType.Press) {
                                lastTouch = state.clock.nowMs()
                                display.userActivity()
                            }
                        }
                    }
                },
        ) {
            val metrics = ScreenMetrics.of(maxWidth, maxHeight, LocalDensity.current)
            CompositionLocalProvider(LocalScreenMetrics provides metrics) {
                // WP6: the clock shows minutes; seconds only while a timer counts down on it. Nothing ticks under
                // the dark scrim, nor while the activity is stopped (rememberWallTime).
                val time = rememberWallTime(
                    now,
                    everySecond = timers.any { it is VoiceTimer.Running },
                    active = light != ScreenLight.Dark,
                    uptimeMs = { state.clock.nowMs() - state.info.startedAtMs },
                )
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = !lock.locked,
                    key = { pages.getOrElse(it) { it } },
                    beyondViewportPageCount = 1,
                ) { index ->
                    when (val key = pages.getOrElse(index) { PAGE_CLOCK }) {
                        PAGE_CLOCK -> ClockPage(
                            lock = lock,
                            time = time,
                            onGear = onOpenApp,
                            onLockNow = { display.lockNow() },
                            onLockedTouch = { keypadOpen = true },
                            voice = voice,
                            // read time: the timers count down with the clock
                            timersLine = remember(timers, time) { clockTimersLine(timers, WallClock.System.now()) },
                            onTalk = { state.voiceControls.talk() },
                            onHistory = if (state.history != null) ({ historyOpen = true }) else null,
                            controls = state.voiceControls,
                            requestCard = requestCard,
                        )
                        PAGE_SYSTEM -> SystemPage(
                            system = SystemInfo(
                                info = state.info,
                                addresses = remember(sessions) { localIpv4Addresses() },
                                sessions = sessions,
                                // read time: the uptime moves on with the clock
                                uptimeMs = remember(time) { state.clock.nowMs() - state.info.startedAtMs },
                            ),
                            language = language,
                            onRestart = { askRestart = true },
                            onAppSettings = onSettings,
                        )
                        in 1..PAGES -> TileGrid(
                            tiles = board.tilesOf(key),
                            actions = remember(display) { display.tileActions() },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                StatusIcon(voice.phase, showIdle = shownPage == PAGE_CLOCK || shownPage == PAGE_SYSTEM)
                val history = state.history
                if (historyOpen && history != null && !lock.locked) {
                    HistoryPage(
                        entries = historyEntries,
                        keepAudio = settings.recordHistory,
                        audioFile = { history.audioFile(it) },
                        onKeepAudio = { scope.launch { state.settings.recordHistory.set(it) } },
                        onClear = { scope.launch { history.clear() } },
                        onClose = { historyOpen = false },
                    )
                }
                if (keypadOpen && lock.locked) {
                    LockKeypad(
                        lock = lock,
                        clock = state.clock,
                        onPin = { display.enterPin(it) },
                        onClose = { keypadOpen = false },
                    )
                }
                overlay?.let {
                    AdapterOverlay(it, onDismiss = { display.dismissOverlay() }, onAnswer = { i -> display.answerOverlay(i) })
                }
                voiceOverlays()
                if (askRestart) {
                    ConfirmDialog(
                        strings.restartAsk,
                        onYes = {
                            askRestart = false
                            state.restart()
                        },
                        onNo = { askRestart = false },
                    )
                }
                if (light == ScreenLight.Dark) {
                    Box(Modifier.fillMaxSize().background(Color.Black).consumeTouches())
                }
            }
        }
    }
}

/**
 * Applies [light] to the window of the activity: a level as `screenBrightness`, dark as the lowest level (the
 * black scrim does the rest), the system default as `BRIGHTNESS_OVERRIDE_NONE`. Restored when the screen leaves.
 */
@Composable
fun WindowBrightness(light: ScreenLight) {
    val window = LocalActivity.current?.window ?: return
    val value = when (light) {
        ScreenLight.SystemDefault -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        ScreenLight.Dark -> 0.01f
        is ScreenLight.Level -> (light.percent / 100f).coerceIn(0.01f, 1f)
    }
    DisposableEffect(window, value) {
        window.attributes = window.attributes.apply { screenBrightness = value }
        onDispose {
            window.attributes = window.attributes.apply {
                screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
        }
    }
}
