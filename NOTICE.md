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

Wake words and device settings (work package 4):

- **ioBroker wake words** "ioBroker", "Hey Bro" and "Alisa" bundled in `app/src/main/assets/wakeWords/`; a fresh
  install starts with "ioBroker" (`app/.../wakewords/IoBrokerWakeWords.kt`, default in `MicrophoneSettings.kt`).
- **External wake words** (`app/.../wakewords/external/`): wake words offered by the client in
  `VoiceAssistantConfigurationRequest` are listed in the answer and downloaded (manifest and model, size, SHA-256 and
  model checked) when activated; stored in app-private files. `VoiceAssistant` takes the offer and downloads before
  it applies a `VoiceAssistantSetConfiguration`; a failed download keeps the previous selection.
- **Settings entities** (`app/.../satellite/SettingsEntities.kt`, `VoiceTuning.kt`): night mode, display brightness
  day / night, microphone gain (a digital gain on the streamed audio), wake word sensitivity and threshold, timer
  ringing, next timer, restart, and `display_language` when the user allows it. Ava's mute and wake sound switches
  carry the firmware's names and object ids (`microphone_mute`, `wake_sound`); night mode skips the wake sound.

## Third-party material

- **Material Design Icons** 7.4.47 (Pictogrammers, https://pictogrammers.com/library/mdi/), Apache License 2.0:
  the SVG path data of the tile and screen icons in `app/src/main/java/com/example/ava/ui/tiles/IconPaths.kt`,
  taken from ioBroker.satellite-display (`www/icons.js`) and from the MDI SVG files.

- **Wake word models** `iobroker`, `hey_bro`, `alisa` (`.tflite` and `.json` in `app/src/main/assets/wakeWords/`),
  unchanged from [esphome-waveshare-esp32-s3-audio-va](https://github.com/sadam6752-tech/esphome-waveshare-esp32-s3-audio-va)
  (`wakewords/`), MIT License:

  > Copyright (c) 2026 Michał Zaniewicz
  >
  > Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated
  > documentation files (the "Software"), to deal in the Software without restriction, including without limitation
  > the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and
  > to permit persons to whom the Software is furnished to do so, subject to the following conditions:
  >
  > The above copyright notice and this permission notice shall be included in all copies or substantial portions
  > of the Software.
  >
  > THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO
  > THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
  > AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF
  > CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
  > IN THE SOFTWARE.

Ava's own third-party notices (wake word models, sounds; see `app/src/main/assets/**/LICENSE*`) apply
unchanged.
