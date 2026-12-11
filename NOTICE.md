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
  `ioBrokerSatellite-<version>-debug.apk`. Kotlin packages (`com.example.ava`) are unchanged so that upstream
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
- **Voice screen** (`app/.../ui/voice/`, `app/.../satellite/`): listening / thinking / answer overlays with Yes / No,
  cancel, timing, the ringing screen, volume and now-playing bars, the talk button on the clock and on Ava's home
  screen, and the history of the last 5 requests (recordings in app-private storage).

Settings, language and start (work package 5):

- **Settings screen** (`app/.../ui/screens/settings/`): Ava's screen gets the groups language, display, voice and
  microphone, and start; Ava's texts that were written into the code moved to string resources.
- **Languages**: German resources (`app/src/main/res/values-de/`) and a language override of the activity and service
  (`app/.../language/`).
- **Start** (`app/.../autostart/`): a boot receiver that opens the app or posts a notification, and an optional home
  screen alias; window options keep the screen on and hide the system bars.
- **Device name**: a fresh install takes the device's own name instead of "Android Voice Assistant".
- Documentation: `README.md`, `README.de.md`, `docs/BUILD.md`, `docs/TESTING.md`.

Performance and energy (work package 6):

- **Idle behaviour**: the screen lock of the `:display` module waits for its next deadline instead of a 250 ms
  tick; the clock reads the time once a minute (every second only while a timer runs), not while the screen is dark
  or the app is in the background; the talk ring animates only while listening or thinking.
- **Release logging** (`app/.../logging/AppLog.kt`, `AvaApplication`): a release build logs only warnings and errors;
  `EspHomeDevice` formats its per-message debug lines only when a log is wanted.
- `WifiWakeLock`: the wake lock and Wi-Fi lock are not reference-counted, so one release always frees them;
  `VoiceSatelliteService` starts single-flight (a second start while one runs does nothing; a stop cancels it).

Without a wake word, assist key (work package 7):

- **On-demand microphone** (`app/.../satellite/OnDemandMicrophone.kt`): with the setting "Listen for the wake word"
  off, Ava's `VoiceInput` is wrapped so the microphone and the wake word models run only while the assistant is
  active (a request, a reply, a follow-up, a ringing timer); `DeviceBuilder` wraps the input, the setting lives in
  `VoiceTuning.kt`.
- **Digital assistant** (`app/.../satellite/AssistKey.kt`, `app/.../autostart/Autostart.kt`): an optional activity
  alias with `ACTION_ASSIST` so the app can be chosen as the digital assistant app; the assist key starts a request
  like the talk button. `MainActivity` takes the assist intent (also through `onNewIntent`) once and brings the
  satellite screen to the front; `ServiceViewModel` starts a stopped satellite for it. The home screen alias and the
  new alias share one helper.

Listening bar (work package 8):

- **Listening bar and abort countdown** (`app/.../satellite/ListeningCountdown.kt`, `app/.../ui/voice/ListeningBarView.kt`,
  `VoiceUiController`, `VoiceOverlays`): while the microphone streams to the assistant, the conversation overlay shows
  a bar with the time left until ioBroker.assistant 1.19.0 would give up (its limits mirrored in `AssistantLimits`),
  counted in streamed audio, with a device-side estimate of speech from the level of the streamed audio.

Removed:

- **Tasker integration** (Ava's `app/.../tasker/`, its three plugin activities, strings and `docs/TASKER.md`): its
  library `com.joaomgcd:taskerpluginlibrary` is published under GNU GPL 3.0, and this app is released under the
  Apache License 2.0.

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

Third-party material that comes from Ava, unchanged:

- **Wake word and stop word models** in `app/src/main/assets/wakeWords/` and `app/src/main/assets/stopWords/`
  (microWakeWord `.tflite` with `.json` manifests). The authors are named in each `.json`:
  - `okay_nabu`, `hey_jarvis`, `alexa`, `hey_mycroft` (Kevin Ahrendt) and `choo_choo_homie`, `hey_home_assistant`,
    `hey_peppa_pig`, `okay_computer` (Michael Hansen): published in
    [esphome/micro-wake-word-models](https://github.com/esphome/micro-wake-word-models) (`models/v2` and
    `models/v2/experiments`), Apache License 2.0.
  - `stop` (stop word, Kevin Ahrendt): from the microWakeWord project of the same author; Ava's repository does not
    record its source or licence.
  - `hey_luna` (author `adamlonsdale`, https://github.com/adamlonsdale): Ava's repository does not record its source
    or licence.
- **Sounds** `wake_word_triggered.flac`, `timer_finished.flac`, `error.flac` in `app/src/main/assets/sounds/`:
  [Home Assistant Voice Preview Edition Sounds](https://github.com/esphome/home-assistant-voice-pe/tree/dev/sounds)
  © 2024 Clayton Charles Tapp, Creative Commons Attribution 4.0 International (see
  `app/src/main/assets/sounds/LICENSE.md`).
- **TensorFlow Lite micro frontend** (`microfeatures/src/main/cpp/tensorflow/lite/experimental/microfrontend/`),
  Copyright The TensorFlow Authors, Apache License 2.0 (header of each file).
- **KISS FFT** (`microfeatures/src/main/cpp/kissfft/`), Copyright (c) 2003-2010 Mark Borgerding, BSD 3-Clause
  licence (header of each file).

Libraries the APK is built with (Gradle dependencies, `gradle/libs.versions.toml`; the licence texts come with the
libraries):

| Library | Licence |
|---|---|
| AndroidX (core, lifecycle, activity, Compose, Material 3, navigation, DataStore, AppCompat, DocumentFile, Media3/ExoPlayer, Hilt integration) | Apache License 2.0 |
| Dagger Hilt (`com.google.dagger`) | Apache License 2.0 |
| Kotlin standard library, kotlinx.coroutines, kotlinx.serialization | Apache License 2.0 |
| LiteRT (`com.google.ai.edge.litert`) | Apache License 2.0 |
| Protocol Buffers lite runtime (`com.google.protobuf`) | BSD 3-Clause |
| Timber (`com.jakewharton.timber`) | Apache License 2.0 |

Used only for tests, not part of the APK: JUnit 4 (Eclipse Public License 1.0), Robolectric (MIT), Roborazzi
(Apache License 2.0), AndroidX Test and Espresso (Apache License 2.0). The Gradle wrapper (`gradle/wrapper/`) is
Apache License 2.0.
