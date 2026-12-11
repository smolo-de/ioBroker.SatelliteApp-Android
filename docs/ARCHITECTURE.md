# Architecture: Android satellite for ioBroker.assistant + ioBroker.satellite-display

This app is a fork of [Ava](https://github.com/brownard/Ava) (Apache-2.0). Ava is an ESPHome voice
satellite for Home Assistant. The fork turns it into a drop-in equivalent of the
*Waveshare ESP32-S3-AUDIO voice satellite with touch display* for ioBroker:

- **ioBroker.assistant** dials the app on TCP 6053 and drives voice (wake word on the device, STT/TTS in
  the adapter), exactly as it does with the ESP board.
- **ioBroker.satellite-display** dials the same port on a *second* connection and drives the tile pages
  through the `tile_*` actions, exactly as it does with the ESP board.

The user adds the phone/tablet in both adapters with its IP and port 6053. Nothing else.

## 1. Decisions (fixed)

| Topic | Decision |
|---|---|
| Code base | Fork of Ava. Kotlin package names (`com.example.ava…`) stay, so `upstream` can still be merged. Only `applicationId` and the app label change. |
| Tiles | Native emulation of the ESP tile protocol (`docs/TILES.md` of the firmware). The app appears under *Satellites* in satellite-display, not under *Tablets*. |
| Target devices | Wall tablet and phone: one responsive layout, landscape and portrait. |
| Transport security | Plain-text native API, no Noise, as the ready-made Waveshare firmware. LAN only. |
| Languages | The whole UI (satellite screen and Ava's screens) in Deutsch and English. Default = the system language (German system → Deutsch, every other → English); switchable in the app settings: System / Deutsch / English (user decision 2026-12-11). The adapter must not override this silently: the `display_language` entity is only announced when the setting "take the display language from the assistant" is on (default off). Русский stays in the string table but is not offered for now. |

## 2. Reference sources

Cloned for this work (read-only reference, never copy code whose licence does not allow it):

| What | Repo @ commit | Local path |
|---|---|---|
| Adapter, voice side | `ioBroker/ioBroker.assistant` @ `88807e7` (v1.19.0) | `<REF>/assistant` |
| Adapter, display side | `sadam6752-tech/ioBroker.satellite-display` @ `7d9490b` (0.5.0) | `<REF>/satellite-display` |
| ESP firmware (the device we emulate) | `sadam6752-tech/esphome-waveshare-esp32-s3-audio-va` @ `3a787d4` (2.6.5), MIT | `<REF>/esphome-va` |

`<REF>` = any folder that holds the three clones side by side (it is the `SAT_REF_DIR` of the interop test,
`docs/BUILD.md`).

The files that define the contract:

- `assistant/src/lib/voice/esphome.ts` – what the adapter sends and expects (handshake, pipeline, announce, timers,
  wake word config, entities). `esphomeEntities.ts` – entity kinds it mirrors. `wakeWords.ts` – external wake words.
  `replyFormat.ts` – which codec the reply is served in. `test/integration/esphome.test.js` – a **fake device in JS**
  the adapter is tested against: the most precise statement of device behaviour.
- `satellite-display/lib/satellite.js` – the display link (uses `@2colors/esphome-native-api` `Connection`).
  `main.js` – which actions it calls and when. `lib/screens.js` – overlays. `lib/layout.js` – sizes/types.
  `www/app.js`, `www/icons.js` – a JS renderer of every tile type (layout reference, MDI path data).
- `esphome-va/docs/TILES.md` – the tile protocol. `base/display.yaml` – the device UI and all `api: actions`.
  `components/tiles/tiles.cpp` – the reference renderer. `base/core.yaml` – voice, entities, wake word, timers.
  `wakewords/*.tflite|json` – the ioBroker wake words (MIT).

## 3. System context

```
                          TCP 6053, ESPHome native API (plain text, protobuf)
 ┌────────────────────┐  conn A: voice + entities      ┌───────────────────────────────────────┐
 │ ioBroker.assistant │ ─────────────────────────────▶ │ Android app                            │
 │  STT / LLM / TTS   │ ◀── HTTP GET reply audio ───── │  Server (multi client)                 │
 │  media server :8099│                                │   ├─ EspHomeDevice (sessions, routing) │
 └────────────────────┘                                │   ├─ VoiceAssistant (Ava)              │
 ┌────────────────────┐  conn B: tile_* actions        │   │    mic → microWakeWord → pipeline  │
 │ satellite-display  │ ─────────────────────────────▶ │   ├─ Entities (controls.*)             │
 │  states → tiles    │ ◀── esphome.tile_input events ─│   ├─ ServiceRegistry (user actions)    │
 └────────────────────┘                                │   └─ :display (tiles, lock, overlays)  │
                         mDNS _esphomelib._tcp         │  Compose UI: clock · tiles · voice     │
                                                       └───────────────────────────────────────┘
```

## 4. Gaps in Ava that this fork closes

Verified in the Ava source at `2c76f51`:

1. **One client only.** `ServerImpl` keeps a single connection and serves accepted sockets one after the other
   (`flatMapConcat`). A second client (satellite-display, or the discovery probe of assistant) is never served
   while the first is connected. → multi-client server with per-client sessions (§6.1).
2. **`SubscribeStatesRequest` (id 20) is ignored.** Ava starts sending entity states on
   `SubscribeHomeAssistantStatesRequest` (id 38), which only Home Assistant sends. ioBroker.assistant sends id 20.
3. **No answer to `AuthenticationRequest` (id 3).** ioBroker.assistant sends it in plain-text mode;
   `@2colors/esphome-native-api` (satellite-display) waits for the response before it reports `authorized`
   (verify in the library source). → always answer `AuthenticationResponse{invalid_password=false}`.
4. **No `GetTimeRequest`/`GetTimeResponse`** handling needed on the device side (Android has a clock), but an
   unsolicited `GetTimeResponse` must be ignored quietly.
5. **No user-defined actions** (`ListEntitiesServicesResponse`, `ExecuteServiceRequest`) and **no events**
   (`SubscribeHomeassistantServicesRequest`, `HomeassistantActionRequest{is_event}`).
6. **Entity kinds:** only switch and media player. Needed: number, select, text, button, event, sensor, text sensor.
7. **External wake words** (`VoiceAssistantConfigurationRequest.external_wake_words`, download on activation) are
   not implemented.
8. **No device UI:** no clock, no tiles, no conversation screen, no Yes/No, no ringing screen.

## 5. Modules

| Module | Kind | Content | Owner |
|---|---|---|---|
| `:esphomeproto` | JVM | protobuf + framing (unchanged) | upstream |
| `:microfeatures` | Android/NDK | audio features for microWakeWord (unchanged) | upstream |
| `:display` | **pure JVM** (new) | tile model + store, action specs, input → events, screen lock, overlays. No Android, no protobuf. | WP2 |
| `:app` | Android | server, device, entities, services, voice, wake words, Compose UI, settings | WP1, WP3, WP4, WP5 |

`:app` packages (under `com.example.ava`):

```
server/            multi-client server                                   WP1
esphome/           EspHomeDevice, sessions, routing                      WP1
esphome/entities/  + Number, Select, Text, Button, Event, Sensor…        WP1 (classes), WP4 (instances)
esphome/services/  UserService, ServiceRegistry, HomeAssistantEvents     WP1
satellite/         glue: :display ⇄ ServiceRegistry/Events, SatelliteState holder  WP3
ui/satellite/      SatelliteScreen: pager clock/system/tiles, overlays host        WP3
ui/tiles/          Compose renderers of the 12 tile types, icons                   WP3
ui/voice/          listening / thinking / answer / Yes-No / ringing / volume       WP4
wakewords/         + ioBroker models, external wake word provider                  WP4
```

## 6. Contracts

### 6.1 Server and sessions (`:app`, WP1)

```kotlin
@JvmInline value class ClientId(val value: Int)

sealed interface ServerEvent
data class ClientConnected(val client: ClientId) : ServerEvent
data class ClientDisconnected(val client: ClientId) : ServerEvent
data class ClientMessage(val client: ClientId, val message: MessageLite) : ServerEvent

interface Server : AutoCloseable {
    val clients: StateFlow<Set<ClientId>>
    /** Accepts any number of clients and serves them concurrently. Per client, order is preserved. */
    fun start(port: Int = DEFAULT_SERVER_PORT): Flow<ServerEvent>
    suspend fun send(client: ClientId, message: MessageLite)
    fun disconnect(client: ClientId)
}
```

`EspHomeDevice` keeps one `ClientSession` per client: `clientInfo` (from `HelloRequest`), `statesSubscribed`,
`eventsSubscribed`, `voiceSubscribed`, `logLevel`. Routing:

| Outgoing | Goes to |
|---|---|
| Replies (`HelloResponse`, `DeviceInfoResponse`, entity list, `PingResponse` …) | the requesting client only |
| Entity state | every session with `statesSubscribed`. On subscribing, that client first gets the **current** state of every entity. |
| `HomeassistantActionRequest` events | every session with `eventsSubscribed` |
| Voice assistant messages (`VoiceAssistantRequest`, `…Audio`, `…AnnounceFinished`) | the **voice session** only |
| `VoiceAssistantConfigurationResponse` | the client that asked |
| Log lines | sessions with a log level |

The **voice session** is the latest client that sent `SubscribeVoiceAssistantRequest{subscribe=true}`.
`VoiceAssistant.onConnected()` fires when a voice session appears, `onDisconnected()` when it unsubscribes or
drops; other clients coming and going never touch the voice pipeline. Voice messages from a non-voice session are
ignored. A disconnecting client never disturbs another one.

`EspHomeDevice.state` keeps its meaning for the UI (Connected = a voice session exists). New:
`val sessions: StateFlow<List<SessionInfo>>` (`clientInfo`, flags) for the system page.

`DeviceInfoResponse`: `name` = `<slug>-<last 6 hex of mac>`, `friendly_name`, `mac_address` (the stable
pseudo-MAC Ava already persists), `model` = Android model, `manufacturer` = Android manufacturer,
`esphome_version` = a current release string, `project_name`/`project_version` = app id / app version,
voice feature flags as Ava (`VOICE_ASSISTANT | API_AUDIO | TIMERS | ANNOUNCE | START_CONVERSATION`).

### 6.2 User actions and events (`:app`, WP1)

```kotlin
enum class ArgType { BOOL, INT, FLOAT, STRING, BOOL_ARRAY, INT_ARRAY, FLOAT_ARRAY, STRING_ARRAY }
data class ServiceArg(val name: String, val type: ArgType)
/** Typed access to the arguments of one call; a missing argument yields the type's zero value. */
class ServiceCall { fun bool(n: String): Boolean; fun int(n: String): Int; fun float(n: String): Float
                    fun string(n: String): String; fun floats(n: String): List<Float>; /* … arrays */ }
class UserService(val name: String, val args: List<ServiceArg>, val handler: suspend (ServiceCall) -> Unit)

interface ServiceRegistry {            // announces in ListEntities, dispatches ExecuteServiceRequest by key
    fun register(service: UserService) // key = ESPHome's fnv1 hash of the name; registration before start()
}
interface HomeAssistantEvents {        // HomeassistantActionRequest{service=event, is_event=true, data}
    suspend fun fire(event: String, data: Map<String, String>)
}
```

A handler that throws is logged; the connection stays up. Unknown keys are ignored.

### 6.3 Display core (`:display`, pure JVM, WP2)

`:display` has its own ports, so it compiles and tests without `:app`. `:app` adapts them (WP3, ~30 lines).

```kotlin
package com.example.ava.display.port
enum class ArgType { BOOL, INT, FLOAT, STRING, BOOL_ARRAY, INT_ARRAY, FLOAT_ARRAY, STRING_ARRAY }
data class ActionArg(val name: String, val type: ArgType)
class ActionCall(values: Map<String, Any?>)       // bool/int/float/string/floats/strings getters, zero defaults
data class ActionSpec(val name: String, val args: List<ActionArg>, val handler: (ActionCall) -> Unit)
fun interface EventEmitter { fun emit(event: String, data: Map<String, String>) }
interface Clock { fun nowMs(): Long }              // injectable for tests
interface KeyValueStore { fun get(key: String): String?; fun put(key: String, value: String?) }  // lock persistence
```

```kotlin
package com.example.ava.display

class DisplayCore(emitter: EventEmitter, clock: Clock, store: KeyValueStore, scope: CoroutineScope) {
    val actions: List<ActionSpec>               // every action the device offers, in firmware argument order
    val board: StateFlow<TileBoard>             // immutable snapshot, pages 1..4, slots 0..7
    val lock: StateFlow<LockState>              // enabled, locked, pinLength, failed, waitUntilMs, mode, minutes
    val overlay: StateFlow<Overlay?>            // adapter overlay (text / ask), null = none
    val brightness: StateFlow<Int?>             // display_brightness: null = app default, 0 = dark, 1..100
    val pageTitles: StateFlow<Map<Int, String>>

    // UI intents (optimistic update of `board`, then the event of TILES.md)
    fun toggle(page: Int, slot: Int)            // switch, dimmer toggle → esphome.tile_input input=switch
    fun setLevel(page: Int, slot: Int, level: Int)   // on release → input=level
    fun press(page: Int, slot: Int)             // button → input=press
    fun stepSetpoint(page: Int, slot: Int, direction: Int)  // ±step now, input=setpoint 1 s after the last press
    fun enterPin(pin: String): PinResult        // Ok / Wrong(remaining) / Blocked(untilMs)
    fun lockNow()
    fun userActivity()                          // any touch: feeds the auto-lock timer (mode 0)
    fun clockShown()                            // UI went back to the clock: mode 1 locks here
    fun answerOverlay(index: Int)               // overlay_ask button
    fun dismissOverlay()
}
```

Rules come from `TILES.md` and the firmware, not from this file: grid bounds and overlap, type/size combinations,
label/unit/text limits (cut at code points), `tile_set` clears value and items, values for an empty or
different-type slot are ignored, chart history of 60 points, thermostat debounce, a `tile_setpoint` from the
adapter does not overwrite the screen while the buttons are being pressed, lock modes 0/1/2, PIN hash
`SHA-256("satellite-display:" + PIN)`, 5 wrong PINs → 60 s wait, the lock survives a restart (`KeyValueStore`).

**Action catalogue.** Mandatory, with the exact names, argument names, types and order of `base/display.yaml`:
`tile_set`, `tile_value`, `tile_text`, `tile_state`, `tile_color`, `tile_background`, `tile_toggle`,
`tile_setpoint`, `tile_history`, `tile_clear`, `tile_item`, `tile_item_value`, `tile_item_text`,
`tile_item_color`, `lock_config`, `lock_set`, `display_brightness`.
Optional, where satellite-display already calls them when a satellite offers them (see `main.js`, `lib/screens.js`,
`lib/tablet-tiles.js`; take names and argument lists from the caller): `overlay_text`, `overlay_ask`,
`overlay_hide` (plus the event the adapter listens for as the answer), `page_title`.
**Not offered:** `media_play`/`media_stop`/`media_title`/`media_volume` (the player of a voice satellite belongs
to ioBroker.assistant; offering them would make satellite-display treat the device as a tile panel with its own
player) and `tile_config`/`tile_track` (tablet-only tile kinds).

Events: `esphome.tile_input` (`page`, `slot`, `input`, `value`), `esphome.screen_lock` (`locked`, `failed`).
All data values are strings, formatted as the firmware formats them.

**Findings of WP2 (satellite-display 0.5.0), which limit the optional actions:**

- The adapter has no parser for an overlay answer from a *satellite* (`lib/satellite.js` parses only `tile_input`,
  `screen_lock`, `media_state`; only the tablet link emits `overlay`). `:display` sends `esphome.overlay`
  (`id`, `event` = `shown`/`answer`/`closed`/`failed`, `index`, `error`), mirroring the tablet message, but nothing
  receives it yet. Therefore **`overlay_ask` is not announced by default** (a question would be shown and its answer
  lost); `:app` filters it out unless the user switches on an experimental setting. `overlay_text` and
  `overlay_hide` work one way and are announced.
- `page_title` is announced, but the adapter sends empty titles to every non-tablet, so none will show.
- `display_brightness` 0 replaces the last value in `DisplayCore.brightness`; the day value is kept by the app.
- The firmware relocks within a tick after a remote `lock_set false` when nobody touched the screen for the
  configured time; kept as is.

### 6.4 Satellite state for the UI (`:app`)

One holder, owned by the foreground service and exposed through the existing binder, so the Compose UI has a single
source: `display: DisplayCore`, `voice: StateFlow<VoiceUiState>`, `timers`, `sessions`, `settings`.

```kotlin
data class VoiceUiState(
    val phase: Phase,                 // Idle, Listening, Thinking, Replying, Error, NotConnected, MicOff
    val heard: String,                // STT_END text
    val answer: String,               // TTS_START text, or the text of an announcement
    val askYesNo: Boolean,            // the firmware's rule for showing Ja / Nein (see base/display.yaml)
    val ringing: Boolean, val nowPlaying: NowPlaying?, val volume: Float)
```

`VoiceUiState` is derived inside the voice layer from the `VoiceAssistantEventResponse` stream and the media
players; the UI never parses protocol messages.

### 6.5 Entities (WP1 classes, WP4 instances)

Every entity keeps the pattern of Ava's `SwitchEntity`: `handleMessage` answers `ListEntitiesRequest` and its own
command, `subscribe()` is the state flow. Keys must be stable and unique.

Object ids the adapters look for by name – these must match exactly:

| object_id | Kind | Meaning |
|---|---|---|
| `confirm_answer` | event, types `yes`/`no` | a touch on Ja/Nein; assistant takes it as the spoken answer |
| `display_language` | select `Deutsch`/`English` | assistant sets it to the voice language on connect. Announced only while the setting "take the display language from the assistant" is on (§1) |
| `media_title` | text | title for the now-playing bar |
| media player | media_player | replies, announcements, music URL (Ava's entity; check announced formats vs. `replyFormat.ts`) |

The remaining controls mirror what makes sense on Android from `base/core.yaml`/`base/display.yaml` (they appear
under `assistant.0.satellites.<room>.controls.*`): microphone mute, wake sound, night mode, display brightness day /
night, microphone gain, wake word sensitivity, timer ringing (switch, so a ring can be stopped remotely), next
timer (sensor), restart (button: restarts the satellite service). No LED ring, no firmware update entity.

**As built (WP4b).** Keys are fixed; never reuse or renumber one.

| Key | object_id | Kind | Notes |
|---|---|---|---|
| 0 | media player | media_player | Ava's |
| 1 | `microphone_mute` | switch | Ava's switch, renamed to the firmware id (was `mute_microphone`) |
| 2 | `wake_sound` | switch | Ava's switch, renamed to the firmware id (was `enable_wake_sound`) |
| 3 | `repeat_timer_sound` | switch | Ava's |
| 20 | `confirm_answer` | event | |
| 21 | `media_title` | text | |
| 22 | `night_mode` | switch | idle screen at the night brightness, no wake sound; a touch, the assistant or a ringing timer lights it for 10 s |
| 23 | `display_brightness` | number 5–100 % | the day brightness; goes through the `display_brightness` action |
| 24 | `display_night_brightness` | number 0–100 % | default 0 = dark |
| 25 | `mic_gain` | number 0–30 dB | **digital** gain on the audio streamed to the adapter and kept in the history; the wake word detector gets the unchanged signal. Not the firmware's hardware gain (`mic_gain__es7210_`) |
| 26 | `wake_word_sensitivity` | select | `Slightly sensitive` / `Moderately sensitive` / `Very sensitive` / `Custom`; cutoff lowered by 0 / 40 / 75 of 255, floor 64, as the firmware |
| 27 | `wake_word_threshold` | number 0.5–0.99 | the cutoff under `Custom` |
| 28 | `timer_ringing` | switch | on while a timer rings; off stops it; writing on is ignored |
| 29 | `next_timer` | sensor, s | -1 = none |
| 30 | `next_timer_name` | text sensor | `-` = none |
| 31 | `restart` | button | restarts the satellite service |
| 32 | `display_language` | select | see above |

## 7. Device UI (WP3 shell, WP4 voice)

```
System  ◀─ swipe ─  Clock  ─ swipe ▶  Tiles 1 ▶ 2 ▶ 3 ▶ 4          gear on the clock → settings
```

- **Clock:** time, date, running timers, lock or gear, state icon of the assistant top right on every page.
- **Tiles:** pages 1–4, a page without tiles is skipped. The grid is topological (2 columns × 4 rows, 6 dp gap):
  it stretches to the screen in any orientation; tile composables size their content from their own bounds, they
  never assume 320 × 240. After a minute without a touch the UI returns to the clock (and tells `DisplayCore`).
- **System:** app version, device, IP and port, uptime, connected clients (assistant / satellite-display), language,
  app settings, restart. No Wi-Fi name: reading it needs the location permission, which the app does not ask for.
- **Overlays** (top layer, cover any page, return to it): listening, thinking, answer with Ja/Nein, ringing
  ("Stopp", a touch anywhere stops), volume bar, now-playing bar, lock keypad, adapter overlay (text / ask).
- **Lock:** while locked only the clock is reachable and the wake word is ignored; alarms, timers, announcements
  and music still sound.
- **Brightness / night mode:** window brightness; "dark" = black scrim that a touch, the assistant or a ringing
  timer lifts for a while.
- Ava's existing home and settings screens stay reachable from the gear ("App settings").
- Icons: the fixed list of `TILES.md`, drawn from Material Design Icons path data (Apache-2.0).

### 7.1 Talk button, cancel, timing, history (WP4; asked for by the user on 2026-12-11)

- **Talk button ("action ring"):** a large round microphone button with a ring around it, in the middle of the
  clock page (below the time). A tap starts a request without the wake word (`VoiceAssistant.wakeAssistant()`,
  as the `start_va` action of the firmware). The ring shows the phase: idle outline, listening pulsing blue,
  thinking amber, replying green. Disabled with a hint while there is no voice session, the microphone is muted
  or the screen is locked.
- **Cancel:** a clearly visible "Abbrechen" button in the listening / thinking / answer overlay, and a tap on the
  ring while a request runs, both stop it at once (recording, waiting and the spoken reply:
  `VoiceAssistant.stopAssistant()`). A touch on the answer text stops it too, as on the firmware.
- **Timing:** every request is timed on the device: recording (wake or tap → end of speech), waiting (end of
  speech → reply starts playing), reply (playing time) and the total. The overlay shows the running time of the
  current phase; the finished request shows the three numbers.
- **History:** the last 5 requests are kept on the device: the microphone recording as it was streamed to the
  adapter (16 kHz mono WAV in app-private storage), the recognised text, the answer text, the wake word (or
  "button"), the time and the three durations. A history page (icon on the clock page) lists them with a play
  button each; entries can be cleared. Older ones are deleted. A setting switches the recording off; while the
  screen is locked the history is not reachable. Nothing leaves the device.
- **Ava's home screen:** the same ring goes in the middle; the service start/stop control becomes a small button
  at the right.

### 7.2 App settings, language, autostart (WP5)

- **One settings screen:** Ava's `SettingsScreen` (gear → "App settings"), built from Ava's setting components,
  gets the satellite groups. Every stored value has exactly one store (`DisplaySettingsStore`,
  `VoiceTuningSettingsStore`, Ava's stores); the entities of §6.5 and the screen write the same stores.
- **Language:** `DisplaySettings.language` (null = system) is the single source. Resolution: the explicit choice,
  otherwise German system → Deutsch, every other system language → English. It drives both string systems:
  the Kotlin tables (`SatelliteStrings`, `VoiceStrings`) and Ava's Android resources (`values/` English,
  `values-de/` German), the latter through a locale override of the activity and service context. A change applies
  at once (the activity is recreated). Picker: System / Deutsch / English.
- **Display:** day brightness, night mode, night brightness, keep screen on (never / while charging / always;
  default while charging), full screen (hide the system bars; default off).
- **Voice:** microphone gain, wake word sensitivity and threshold, keep recordings (history),
  "take the display language from the assistant" (restarts the satellite), experimental `overlay_ask`.
- **Start:** "start with the device" (default off). A microphone foreground service may not be started from the
  background on Android 14+, so the boot receiver opens the activity where the system allows it (the app holds
  "display over other apps", or it is the home app) and otherwise posts a notification that starts it with one
  tap. "Offer as home screen" enables a launcher alias (`HOME`/`DEFAULT`, disabled by default) for wall tablets:
  as the home app it is in the foreground after every boot. Opening the app with autostart on starts the
  satellite service.
- **Device name:** on a fresh install the friendly name defaults to the device's own name
  (`Settings.Global` `device_name`, else the model), not "Android Voice Assistant".

**As built (WP5).**

- "Start with the device" is Ava's existing `VoiceSatelliteSettings.autoStart` (it already meant "start when the
  app opens"); there is no second flag. The boot receiver (`autostart/Autostart.kt`, `BOOT_COMPLETED` and
  `MY_PACKAGE_REPLACED`) never starts the service:

  | autoStart | home app | API | "display over other apps" | action |
  |---|---|---|---|---|
  | off | any | any | any | nothing |
  | on | yes | any | any | nothing (Android starts the home app itself) |
  | on | no | < 29 | any | open `MainActivity` |
  | on | no | ≥ 29 | granted | open `MainActivity` |
  | on | no | ≥ 29 | missing | notification that opens the app |

- `MainActivity` is `singleTask`: launcher icon, home alias, boot receiver and notification all reach one instance.
- The permission request and the autostart run when the activity is first **resumed**, not when it is created
  (after a boot it may be created behind the lock screen, where Android refuses a microphone foreground service).
  A refused start is caught (`services/SafeStart.kt`), leaves the satellite stopped and does not block a later
  attempt (`AutoStartGate`).
- Language override (`language/AppLanguage.kt`): a SharedPreferences mirror of `DisplaySettings.language` feeds
  `attachBaseContext` of `MainActivity` and `VoiceSatelliteService`. The locale is
  forced exactly when the resolved language differs from the system's first language, so "System" on a French
  system with German second still gives English in both string systems. `MainActivity` recreates itself when the
  resolved language changes, whoever changed the setting.
- Day brightness can be reset to "as the system" (null). The screen takes only "dark" (0) from
  `DisplayCore.brightness`; every other level is the stored day brightness, which the `display_brightness`
  action writes on every call.
- Downloaded wake words are capped at 16; the oldest one that is not active is removed first.
- Ava's Tasker integration is removed: its library (`com.joaomgcd:taskerpluginlibrary`) is GPL-3.0, the app is
  published under Apache-2.0 (owner decision 2026-12-11).
- The node name is still derived by `nodeName()` without transliteration ("Küche Tablet" →
  `k-che-tablet-xxxxxx`); changing that would rename existing installs.

### 7.3 Without a wake word: assist key and on-demand microphone (WP7; asked for by the user on 2026-12-11)

Background: Google's "Hey Google" runs on a low-power chip that only the system's own assistant may use. An
installed app has to keep the microphone open and run the model on the CPU. For a phone on battery the app
therefore offers a mode without continuous listening. Two independent options, both off by default in effect
(the first is on = today's behaviour):

- **"Listen for the wake word"** (default on). Off = the microphone is **not captured while the assistant is
  idle**: no `AudioRecord`, no feature extraction, no model, no microphone indicator of Android. It opens when a
  request starts and stays open for as long as the assistant is active (listening, thinking, replying, a follow-up
  question, a ringing timer), so everything that works during an activity today keeps working, including the stop
  word; it closes when the assistant is idle again. Requests start from the talk ring, the assist key and from
  ioBroker (announcements with a follow-up). The configured wake words stay configured and are reported to the
  adapter unchanged; only the detection is off. `microphone_mute` keeps its meaning (nothing at all).
  The wake lock, the Wi-Fi lock and the connections stay as they are: tiles, announcements and timers must keep
  working. The saving is the continuous audio processing, not the awake state.
- **"Offer as digital assistant"** (default off). Enables an activity alias of `MainActivity` with
  `android.intent.action.ASSIST` (disabled by default, as the home alias), so Android lists the app under
  *Default apps → Digital assistant app*. The user picks it there (the role cannot be requested by an app; the
  settings screen opens the system page and shows whether the app holds the role). Then the system's assist
  trigger (long press on home, the corner swipe, on some devices the power or side key) opens the app and starts
  a request. Consequence the UI must state: the device's own assistant ("Hey Google") is off while another app
  is the digital assistant.

An assist launch behaves **as if the wake word had been heard** (same path as the talk ring's start, never a
cancel), with these rules:

| State when the assist key is pressed | Result |
|---|---|
| satellite running, voice session connected, idle | the satellite screen comes to the front, a request starts |
| listening or thinking | the screen comes to the front; nothing else |
| replying, or after an error | a new request, as a wake word would start one |
| a timer rings | the timer is stopped |
| satellite not running | it is started (the user asked for the assistant; not without the microphone permission); the request starts once the voice session is there, or the normal "no assistant connected" hint stays after 15 s |
| no voice session | the screen comes to the front with the existing hint; nothing else |
| microphone muted, or screen locked by the PIN lock | no request, as for the wake word and the talk ring; the screen shows why |

The history names the trigger ("assist key"). No new entity and no protocol change.

**As built (WP7).** `satellite/OnDemandMicrophone.kt` wraps Ava's `VoiceInput` (`OnDemandVoiceInput`, around
`GainVoiceInput`); the upstream voice files are unchanged. "Active" = the voice layer is busy (`Woken`, an
announcement, listening, thinking, replying, an error) or a timer rings. The microphone opens on `Woken`, which
`wakeAssistant()` emits before the wake sound, and closes 1 s after the assistant became idle (a follow-up passes
through idle). While it is open the wake word is detected as well, as today. The assist launch
(`satellite/AssistKey.kt`, `MainActivity.onCreate`/`onNewIntent`, handled once when resumed) pops the navigation
back to the satellite screen and keeps the current page. Both settings are in the group "Voice & microphone".

### 7.4 Listening bar and abort countdown (WP8; asked for by the user on 2026-12-11)

Problem: when the assistant asks back, the question stays on the screen but nothing shows that the microphone is
open again, and in no phase can the user see when the recording will be given up.

**When the adapter gives up** (ioBroker.assistant 1.19.0, `src/lib/voice/vad.ts` and `esphome.ts`; the device has
no VAD, the adapter decides, and it counts *audio time*, i.e. the audio the device has streamed):

| Case | Limit |
|---|---|
| Nobody starts speaking after a real wake word | `NO_SPEECH_MS` = 5 s |
| Nobody starts speaking after the talk ring, the assist key or a follow-up question (the device sends no wake word phrase, which the adapter treats as a follow-up) | `NO_SPEECH_FOLLOW_UP_MS` = 8 s |
| Somebody speaks and does not stop | hard stop after `WAKE_CHIRP_MS` + `maxMs` = 0.6 s + 12 s of audio |
| Dialog mode of the adapter (the device cannot see it; it looks like a follow-up) | no start limit; hard stop after 30 s of audio per window; a window restarts after 10 s with nothing heard |

The adapter does not send these numbers, so the app mirrors them in **one** place (a constants object that names
the adapter version and source lines). If the adapter changes them the countdown is off, but nothing breaks.

**Listening bar.** Whenever the device streams the microphone to the adapter (first request, follow-up, dialog),
the conversation overlay shows a bar along its lower edge, on every layout, also while a question with Ja / Nein
stays visible:

- It is visibly alive (a running light along the bar, as on an Echo), in the listening colour of the talk ring.
- Its filled length is the time left until the adapter would give up; it empties towards zero. Beside it the
  remaining seconds ("noch 4 s") and, as today, the running recording time.
- **Waiting for speech:** the no-speech limit (5 s after a wake word, 8 s otherwise). The last two seconds are
  amber.
- **Speech heard:** the bar refills and now shows what is left of the hard stop. Whether speech has started is
  estimated on the device from the level of the streamed audio (the adapter's default gate, RMS 250, after the
  microphone gain); the adapter's own decision is not visible to the device.
- **Self-correction:** when the countdown reaches zero and the adapter keeps listening, the estimate was wrong (the
  adapter heard speech, or it is in dialog mode): the bar goes on as "speech heard", or without a countdown when
  the hard stop has passed too. It never shows a negative or a stuck number.
- It disappears when the adapter ends the recording (`STT_VAD_END`), aborts it, or the user cancels.

**As built (WP8).** `satellite/ListeningCountdown.kt` holds the limits (`AssistantLimits`), the audio clock and the
speech estimate (30 ms frames, the adapter's fixed part of the gate: 250, kept above 0.6 x, 200 ms of speech; its
adaptive noise floor is not mirrored). The start limit counts the skipped 600 ms chirp, the hard stop does not.
The estimate switches to "speech heard" 1 s after the start limit passed with the adapter still listening, and to
no countdown 1 s after the hard stop. The audio time lives in its own flow (`SatelliteState.listeningAudio`,
every 100 ms of audio) and is read while drawing (`ui/voice/ListeningBarView.kt`), so the overlay does not
recompose for it. A wake word within 30 s of a question also gets 8 s in the adapter; that case is left to the
self-correction. The "Aufnahme" time beside the countdown is the wall-clock stage time and starts earlier.
Where the request card would reach into the talk ring of the clock page (a tablet in landscape), the ring and its
label are not drawn while the card is shown; their space is kept, so the time does not move
(`talkBlockCovered()` in `ui/satellite/ClockPage.kt`, the card heights in `RequestCardSize`).

The time base is the streamed audio (samples sent), not the wall clock, so it matches the adapter's count. The
level estimate costs one RMS per streamed chunk and nothing while nothing is streamed; the bar animates only while
listening (§12).

## 8. Wake words (WP4)

- Bundle `iobroker`, `hey_bro`, `alisa` (`esphome-va/wakewords`, MIT) next to Ava's models; default active
  wake word: `iobroker`. Up to two active, as now. The default applies to a fresh install only (no microphone
  settings file yet, `microphoneDefaults`); an install that already chose a wake word keeps it.
- A failed download keeps the **whole** previous selection (all or nothing). Downloaded models stay in
  `filesDir/external_wake_words` and are listed without an offer after a restart. The id is a file name and must
  match `^[a-z0-9_]{1,64}$`; manifest ≤ 64 KiB, model ≤ 1 MiB, size and SHA-256 of the offer are checked.
  Any client on the LAN can offer a URL (the API is not encrypted, §1), so the store is capped (WP5).
- External wake words: remember the offer of `VoiceAssistantConfigurationRequest.external_wake_words`, list them in
  the response, download manifest and model on activation (size and hash checked, stored in app files), keep the
  previous selection when a download or a model fails. Semantics as the ESPHome firmware; the serving side is
  `assistant/src/lib/voice/wakeWords.ts`.
- Phone microphones are quieter than the adapter's default speech threshold (RMS 250, see the assistant docs):
  expose microphone gain as an entity and document the per-device "Speech threshold".

## 9. Testing

- **JVM unit tests** for everything without Android: `:display` completely; in `:app` the server (real sockets on
  localhost), session routing, service registry, entities, voice UI state reduction, wake word download.
- **Interop test (opt-in, host):** a test that starts the real server on localhost and runs a Node script using
  the adapters' own code against it – at least `satellite-display/lib/satellite.js` (list actions, call every
  action with real argument types, receive `esphome.tile_input`). Enabled by an environment variable, skipped
  otherwise. Node 20+ is on the build machine.
- **Build gate for every work package:** `:app:assembleDebug` and all unit tests green.
- **Device test** stays with the user: microphone, wake word, playback (checklist in `docs/TESTING.md`, WP5).

## 10. Work packages

| WP | Scope | Runs |
|---|---|---|
| WP1 | Protocol foundation: multi-client server, sessions, auth/states fixes, services, events, entity classes, device info, rebrand | parallel with WP2 |
| WP2 | `:display` module: tiles, actions, input events, lock, overlays, tests | parallel with WP1 |
| WP3 | Glue `:display` ⇄ `:app`, satellite screen, tile renderers, clock, system page, lock keypad, brightness | after 1+2 |
| WP4 | Voice UI state and overlays, Ja/Nein, timers and ringing, parity entities, ioBroker and external wake words | after 3 |
| WP5 | Settings, autostart, kiosk options, README/NOTICE, build and test docs, final APK | after 4 |

Rules for all packages:

- Change upstream files as little as the task allows; prefer new files. This keeps `git merge upstream/master` cheap.
- No new dependency without need; nothing that requires Google Play services.
- Ava's existing unit tests keep passing (adapt them where an interface changes on purpose).
- Third-party material (wake word models, icon paths) gets its licence noted in `NOTICE.md`.

## 11. Build environment (this machine)

```bash
export JAVA_HOME="C:/Android/jdk-17…"        # portable JDK 17
# local.properties: sdk.dir=C\:\\Android\\sdk  (not tracked)
./gradlew :app:assembleDebug :app:testDebugUnitTest :display:test
```

## 12. Performance and energy (WP6)

The satellite listens all day, so the rule is: **nothing runs periodically while nothing is pending**, and nothing
in the UI runs while it cannot be seen.

- **Lock timer:** `DisplayCore` does not poll. `ScreenLock.nextDeadline()` gives the next moment at which the lock
  changes by itself (end of the PIN wait, relock of mode 0 or 1); one coroutine waits for it and is re-planned after
  every change. No lock, a locked screen and mode 2 plan nothing.
- **Clock:** wakes at the minute; every second only while a timer runs. It stops while the activity is not started
  (screen off, app in the background) and while the screen is dark by night mode.
- **Animations:** the talk ring's infinite transition exists only while it pulses (listening, thinking); an idle
  clock page requests no frames. The running time of a request recomposes one small text, not the whole overlay.
- **Tiles:** a value update keeps the `Tile` instances of untouched slots, so only the changed tile recomposes and
  redraws (each tile is its own layer).
- **Logging:** release builds plant a tree that passes warnings and errors only and builds no stack trace for a
  dropped line; the per-message protobuf dump in `EspHomeDevice` is built only when a debug build runs or a client
  subscribed to logs (`logging/AppLog.kt`).
- **Audio:** feature extraction runs once for all wake word models; a muted microphone is not captured at all
  (`AudioRecord` released, interpreters closed); at 0 dB gain the streamed chunks pass through uncopied. While the
  screen is locked the microphone keeps running on purpose: the stop word, announcements with a follow-up and a
  warm model after unlocking need it.
- **Locks:** the partial wake lock and the Wi-Fi lock are held while the satellite runs (the adapters dial the
  device) and are not reference-counted, so one release always frees them.
- **Build:** the published APK is the `release` variant (not debuggable, R8 off as upstream, baseline profile
  included), signed outside the build with `apksigner`.

Only a device can confirm the actual savings (`dumpsys batterystats`, `dumpsys gfxinfo`); see `docs/TESTING.md`.
