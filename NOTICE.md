# NOTICE

**ioBroker Satellite** (`app.iobsat.satellite`) is a fork of
[Ava](https://github.com/brownard/Ava), an ESPHome voice satellite for Home Assistant on Android,
Copyright its authors, licensed under the Apache License, Version 2.0 (see `LICENSE.md`).

This fork is distributed under the same licence. Files changed from the original carry the
original licence; the modifications are summarised below as required by section 4(b) of the
Apache License 2.0.

## Changes from Ava

Protocol foundation (work package 1, see `docs/ARCHITECTURE.md`):

- **Multi-client server** (`app/.../server/Server.kt`): any number of ESPHome API clients are served
  concurrently, each with its own ordered send queue; a slow or dead client is dropped without
  blocking the others. Ava served one client at a time.
- **Sessions and routing** (`app/.../esphome/EspHomeDevice.kt`): one session per client; replies to the
  asking client, entity states to state subscribers (with the current state on subscribe), events to
  event subscribers, voice messages to the latest client that subscribed to the voice assistant, log
  lines per session log level. Answers `AuthenticationRequest`; starts entity states on
  `SubscribeStatesRequest` (as well as Ava's original trigger).
- **User-defined actions and Home Assistant events** (`app/.../esphome/services/`): actions are announced
  in the entity list and dispatched from `ExecuteServiceRequest`; events are sent as
  `HomeassistantActionRequest{is_event}`.
- **New entity kinds** (`app/.../esphome/entities/`): number, select, text, button, event, sensor, text sensor.
- **Device info** (`app/.../esphome/DeviceIdentity.kt`): ESPHome node name, friendly name, model,
  manufacturer, project name/version; matching mDNS TXT records (`app/.../nsd/`).
- `VoiceAssistant`: the wake word configuration answer is available as a function, so it can be sent to
  the client that asked.
- **Rebrand:** application id `app.iobsat.satellite`, app label "ioBroker Satellite", APK name
  `ioBrokerSatellite-<version>.apk`. Kotlin packages (`com.example.ava`) are unchanged so that upstream
  changes can still be merged.
- Tests: JVM tests with real localhost sockets; an opt-in interop test (`tools/interop/`) against the
  client code of ioBroker.satellite-display.

Device screen (work package 3):

- **Display glue** (`app/.../satellite/`): the actions of the `:display` module (tiles, screen lock, brightness,
  adapter overlays) are announced as user-defined actions, their events are sent as Home Assistant events;
  display settings (language, experimental ask overlay, day brightness) in their own DataStore file.
- **Satellite screen** (`app/.../ui/satellite/`, `app/.../ui/tiles/`): clock, tile pages, system page, PIN
  keypad, adapter text overlay; it is the app's first screen. Ava's own screens are reached from the gear.
- `VoiceAssistant`: a wake word is ignored while `wakeWordBlocked()` is true (the screen is locked).
- `VoiceSatelliteService`: builds the device through `SatelliteBuilder` (device plus display core) and exposes
  the satellite's state to the screen; a restart from the system page stops and starts it.
- `Navigation`: the satellite screen is the start destination.
- Tests: JVM tests of the glue; opt-in screenshot tests with Robolectric and Roborazzi (test-only).

## Third-party material

- **Material Design Icons** 7.4.47 (Pictogrammers, https://pictogrammers.com/library/mdi/), Apache License 2.0:
  the SVG path data of the tile and screen icons in `app/src/main/java/com/example/ava/ui/tiles/IconPaths.kt`,
  taken from ioBroker.satellite-display (`www/icons.js`) and from the MDI SVG files.

Ava's own third-party notices (wake word models, sounds; see `app/src/main/assets/**/LICENSE*`) apply
unchanged. Material added by later work packages (wake word models) is listed here when it is added.
