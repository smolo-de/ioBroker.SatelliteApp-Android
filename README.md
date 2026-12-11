# ioBroker Satellite

[Deutsche Fassung](README.de.md)

ioBroker Satellite turns an Android phone or wall tablet into a voice satellite with a touch display for
[ioBroker.assistant](https://github.com/ioBroker/ioBroker.assistant) (voice) and
[ioBroker.satellite-display](https://github.com/sadam6752-tech/ioBroker.satellite-display) (tile pages). To both
adapters it looks like the
[Waveshare ESP32-S3-AUDIO voice satellite with touch display](https://github.com/sadam6752-tech/esphome-waveshare-esp32-s3-audio-va).

It is a fork of [Ava](https://github.com/brownard/Ava) by brownard, an ESPHome voice satellite for Home Assistant
(Apache-2.0). All of the voice engine comes from Ava; see [NOTICE.md](NOTICE.md) for what this fork changed.

> **Status: version 0.2.0, not yet tested on a real device.** The app is built and covered by unit tests,
> but microphone, wake word and playback have never run on a real phone or tablet. Please report what you find.

## What it does

- **Voice with a wake word.** The wake word is detected on the device; speech recognition, the answer and the
  speech output run in ioBroker.assistant. Up to two wake words can be active. Bundled: "ioBroker" (active on a fresh
  install), "Hey Bro", "Alisa" and Ava's models ("Okay Nabu", "Hey Jarvis", "Alexa" and others). Wake words that you
  upload in ioBroker.assistant are downloaded by the app when you activate them.
- **Talk button.** The round microphone button on the clock page starts a request without the wake word.
- **Without a wake word (optional).** The app can leave the microphone off while nothing happens and open it only
  for a request started with the talk button, the assist key of the device or by ioBroker (see
  [Using the app without a wake word](#using-the-app-without-a-wake-word)).
- **Digital assistant (optional).** The app can be chosen as the digital assistant app of Android; the assist key
  then starts a request.
- **Cancel.** "Cancel" in the request window, or a tap on the talk button while a request runs, stops recording,
  waiting and the spoken answer at once.
- **Answer on screen.** What was heard, the answer text, and "Yes" / "No" buttons when the assistant asks back.
- **Timing.** Each request is timed on the device: recording, waiting, reply and total.
- **History.** The last 5 requests with recognised text, answer, wake word, time, durations and the microphone
  recording (can be switched off). Stored only on the device.
- **Tile pages.** Up to 4 pages of tiles from ioBroker.satellite-display: value, gauge, bar, chart, switch, dimmer,
  button, thermostat, group, tank, battery, status. Switch, dimmer, button and thermostat react to touch.
- **Screen lock** with a PIN, set in ioBroker.satellite-display.
- **Timers and announcements** from ioBroker.assistant; a ringing timer shows a full-screen "Stop".
- **Controls in ioBroker**: microphone mute, wake sound, night mode, brightness, microphone gain, wake word
  sensitivity, timer state, restart and more (see [Controls in ioBroker](#controls-in-iobroker)).
- **Languages:** German and English, following the system language or chosen in the settings.

## What you need

- An Android phone or tablet with Android 8.0 or newer.
- ioBroker with **ioBroker.assistant** (for voice) and/or **ioBroker.satellite-display** (for tiles). Each one
  works without the other.
- The device and ioBroker in the same local network. Both adapters connect **to the app** on TCP port 6053, so
  the device needs an IP address that does not change: set a DHCP reservation for it in your router.

## Install

Download `ioBrokerSatellite-<version>.apk` from the
[Releases page](https://github.com/smolo-de/ioBroker.SatelliteApp-Android/releases). It is the release build, signed
with the project's release key. Install it in one of these ways:

- Download it with the browser of the device and open it (or copy it to the device and open it with a file manager).
  Android asks once to allow "install unknown apps" for that app.
- From a computer with USB debugging: `adb install -r ioBrokerSatellite-<version>.apk`.
- An APK you built yourself (see [docs/BUILD.md](docs/BUILD.md)): run `python tools/serve-apk.py` on the build
  computer and open the address it prints (`http://<computer>:8765/`) in the browser of the device; tap
  "APK herunterladen" and open the file.

Android updates an installed app only with an APK of the same signature. A released APK and a self-built debug APK
(signed with the debug key of the computer that built it) have different signatures, and so do debug APKs from two
computers: to switch between them, uninstall the app first (this deletes its settings and history).

## Set up the app

1. Open **ioBroker Satellite**. Allow the microphone and (Android 13+) notifications.
2. The start screen shows a round microphone button and a small **Start** button at the right. Tap **Start**.
   The satellite now runs as a foreground service with a permanent notification, and the clock page appears.
3. Optional: open the settings (see below) and check **Name**. It is the name the adapters see; on a fresh install
   it is the device name from Android. A change of name or port takes effect after a restart of the satellite
   (System page, **Restart**).
4. Write down the IP address of the device: swipe right from the clock to the **System** page, it shows
   `IP: <address>:6053`.

## Set up ioBroker.assistant

These steps follow the documentation of ioBroker.assistant (ESPHome voice satellites).

1. In the instance settings, tab **Satellites**, switch on **Also drive ESPHome voice satellites**.
2. Add a row for the device: **address** = the IP address of the device, **port** empty (= 6053) or `6053`,
   **room** as you like. Leave the password and the encryption key empty: the app has neither.
3. Save. The adapter connects, logs the device name and its active wake word, and the device appears under
   `assistant.0.satellites.*`. On the System page of the app, "ioBroker.assistant ●" appears under "Connected"
   (the dot marks the client that holds the voice connection).
4. **Speech threshold:** phone microphones are quieter than the adapter's default (RMS 250). If the wake word
   reacts but nothing is recognised, set the **Speech threshold** of this row to about 100, or raise
   **Microphone gain** in the app (see [Troubleshooting](#troubleshooting)).
5. The device fetches every spoken answer over HTTP from the adapter's media server (**Media server port**,
   default 8099). That port on the ioBroker host must be reachable from the device (firewall).

**Wake words.** "ioBroker", "Hey Bro" and "Alisa" are already in the app; there is no need to install them from the
adapter. To choose the active ones, use the wake word chips in the device settings of the adapter (gear button in
tab **Satellites**), the state `assistant.0.satellites.<id>.wakeWords`, or the app settings. A wake word you upload in
the adapter (**Upload own wake word**, microWakeWord `.tflite` only) is downloaded by the app from the media server
when you activate it. If the download fails, the previous selection stays.

## Set up ioBroker.satellite-display

1. In the instance settings, tab **Satellites**, add a row: name (room), **IP address** of the device, API port
   `6053`. Leave the encryption key empty. Do **not** add the device under **Tablets**: that is the web app for
   browsers, not this app.
2. Save. On the System page of the app, "ioBroker.satellite-display satellite-display.0" appears under
   "Connected".
3. Tab **Tiles**: choose the device and a page, add tiles, save. "Show on the satellite" puts the tiles on the
   device without saving. Swipe left from the clock to see them.
4. Screen lock (optional): tab **Satellites**, "Screen lock" and "PIN (4-6 digits)"; tab **Authentication**,
   "Lock the screen again" chooses when it locks again.

Page titles stay empty: the adapter sends none to satellites. Questions from the adapter (`overlay_ask`) are off
by default, because the adapter cannot receive the answer from a satellite yet.

## First use

1. The clock page shows the time, the date and the talk button. Under the button: "Tap and speak". If it says
   "No assistant connected", ioBroker.assistant is not connected yet.
2. Say the wake word ("ioBroker") and your request, or tap the talk button and speak.
3. The screen shows "Listening …", then "One moment …", then the answer while it is spoken. The line at the bottom
   shows the timing. A tap on the answer text stops it, "Cancel" stops any phase.
4. If the assistant asks back ("… yes or no?"), say "yes" or "no", or tap **Yes** / **No**.
   While the microphone is open (after the wake word, the talk button and every follow-up question) a blue bar runs
   along the lower edge. It empties towards the moment the assistant gives up if nobody speaks ("4 s left"; the last
   two seconds are amber); once you speak it shows "speech heard" and how long you may still talk.
5. The history icon next to the gear on the clock page opens the last 5 requests with a play button for each
   recording.

The screen: swipe right from the clock for the **System** page (version, device, IP and port, uptime, connected
adapters, language, **App settings**, **Restart**), swipe left for the tile pages. Without a touch the screen goes
back to the clock after a minute. The microphone icon at the top right shows the state of the assistant.

## Settings

Open them from the System page (**App settings**), or from the gear on the clock page, then the gear at the top
right of the start screen.

| Group | Setting | Default | What it does |
|---|---|---|---|
| | Language | System language | System, Deutsch or English. "System" means German on a German device, English otherwise. Applies at once. |
| | Name | device name | The name the adapters see. Takes effect after a restart of the satellite. |
| | Wake word 1, Wake word 2 | ioBroker, Disabled | The active wake words. |
| | Custom wake words | none | A folder with your own microWakeWord models (`.tflite` and `.json`). |
| Display | Brightness | as the system | Day brightness 5–100 %. ioBroker can set it too. |
| | Night mode | off | While idle the screen uses the night brightness and the wake sound is off. A touch, the assistant or a timer lights it for 10 s. |
| | Night brightness | 0 % | 0 % = dark. |
| | Keep screen on | While charging | Never, While charging, Always; applies while the satellite screen is shown. |
| | Full screen | off | Hides the status and navigation bars on the satellite screen. Swipe from the edge to show them. |
| Voice & microphone | Listen for the wake word | on | Off: the microphone is only on during a request; start one with the talk button or the assist key. Saves energy (see [below](#using-the-app-without-a-wake-word)). Applies at once. |
| | Offer as digital assistant | off | Lets you choose the app as the digital assistant app of Android, so the assist key starts a request. Below it the settings show whether the app is the digital assistant and a button **Choose** that opens the Android page. While the app is the digital assistant, the device's own assistant ("Hey Google") is off. |
| | Microphone gain | 0 dB | 0–30 dB in 3 dB steps, digital. Amplifies the audio sent to the assistant; the wake word is not affected. |
| | Wake word sensitivity | Slightly sensitive | Slightly / Moderately / Very sensitive, or Custom. |
| | Wake word threshold | 0.90 | Only with "Custom": lower = more sensitive. |
| | Keep recordings | on | Keeps the audio of the last 5 requests in the history. |
| | Take the display language from the assistant | off | ioBroker.assistant sets the app language to its voice language. Restarts the satellite. |
| | Show questions from satellite-display (overlay_ask, experimental) | off | The adapter cannot receive the answer yet. Restarts the satellite. |
| Start | Start with the device | off | Starts the satellite when the app opens and after the device has started (see below). |
| | Offer as home screen | off | Lets you choose the app as the Android home app. |
| Sounds | Wake sound, Custom wake sound | on | Sound when the wake word is detected. |
| | Repeat timer sound, Custom timer sound | on | Repeat the timer sound until you say "stop" or touch the screen. |
| | Error sound, Custom error sound | off | Sound when a request fails. |
| Advanced | Audio processing | | Microphone source and modes, see [docs/AUDIO_PROCESSING.md](docs/AUDIO_PROCESSING.md). |
| | Port | 6053 | The port the adapters connect to. Takes effect after a restart of the satellite. |
| | Trust all SSL certificates | off | Allows HTTPS connections to servers with untrusted self-signed certificates. |

### Controls in ioBroker

ioBroker.assistant shows these controls of the device under `assistant.0.satellites.<id>.controls`:

| Control | Kind | Meaning |
|---|---|---|
| `microphone_mute` | switch | Microphone off (wake word and talk button do nothing). |
| `wake_sound` | switch | Sound when the wake word is detected. |
| `repeat_timer_sound` | switch | Repeat the timer sound until stopped. |
| `night_mode` | switch | Night mode, as in the settings. |
| `display_brightness` | number 5–100 % | Day brightness. |
| `display_night_brightness` | number 0–100 % | Night brightness. |
| `mic_gain` | number 0–30 dB | Microphone gain, as in the settings. |
| `wake_word_sensitivity` | select | Slightly / Moderately / Very sensitive / Custom. |
| `wake_word_threshold` | number 0.5–0.99 | The threshold under "Custom". |
| `timer_ringing` | switch | On while a timer rings; writing off stops it. |
| `next_timer` | sensor, s | Seconds until the next timer, -1 = none. |
| `next_timer_name` | text | Name of the next timer, `-` = none. |
| `restart` | button | Restarts the satellite service. |
| `media_title` | text | Title shown in the now-playing bar. |
| `confirm_answer` | event | A touch on Yes / No. |
| `display_language` | select | Only present while "Take the display language from the assistant" is on. |

## Wall tablet

1. **Settings → Display → Keep screen on:** "While charging" (default) for a tablet on a charger, otherwise
   "Always".
2. **Full screen:** on.
3. **Start → Start with the device:** on. On Android 10 and newer the app can open itself after a boot only with
   the permission "Display over other apps": the settings show a hint with **Allow** when it is missing. Without it
   a notification "Start ioBroker Satellite" appears after a boot; tap it.
4. **Start → Offer as home screen:** on, then press the home button and choose ioBroker Satellite and "Always".
   As the home app it comes up after every start by itself.
5. In the Android settings, exclude the app from battery optimisation (the place differs between manufacturers,
   usually Apps → ioBroker Satellite → Battery → Unrestricted).

## Using the app without a wake word

To hear its wake word, the app has to keep the microphone open and run the detection on the main processor all the
time. "Hey Google" does the same on a special low-power chip, which only the system's own assistant may use. On a
wall tablet on a charger that does not matter; on a **phone on battery** it does. For that case:

1. **Settings → Voice & microphone → Listen for the wake word:** off. While nothing happens the app does not record
   at all (Android's microphone indicator goes off). A request starts with the talk button on the clock page, the
   assist key (below), or from ioBroker (an announcement that asks something back). The microphone opens when the
   request starts and stays open until the assistant is idle again: while it listens, thinks and answers, for a
   follow-up question and while a timer rings, so "stop" during an answer or a ringing timer keeps working. The
   wake words stay configured and ioBroker.assistant still sees them. The hint under the talk button then reads
   "Tap only – no wake word".
2. Optionally **Offer as digital assistant:** on, then **Choose** and pick ioBroker Satellite as the digital
   assistant app (Android: Settings → Apps → Default apps → Digital assistant app; the names differ between
   manufacturers). From then on the device's assist key opens the app and starts a request, as if the wake word had
   been heard. What the assist key is depends on the device and the Android version: usually a long press on the
   home button or, with gesture navigation, a swipe up from a bottom corner; some devices also offer a long press on
   the power or side key (often it has to be switched to the assistant in the device settings first). Try what your
   device offers.
3. **The consequence:** while ioBroker Satellite is the digital assistant, the device's own assistant ("Hey Google",
   Google Assistant or Gemini) is off. To get it back, choose it again as the digital assistant app.

If the satellite is stopped when you press the assist key, the app starts it and starts the request as soon as
ioBroker.assistant has connected (it waits up to 15 seconds; otherwise "No assistant connected" stays). With the
microphone muted or the screen locked by the PIN, the assist key starts nothing and the screen shows why.

## Saving energy

The satellite listens all day: the microphone, the wake word detection and Wi-Fi keep running while it runs, also
with the screen off. A wall tablet belongs on the charger; a phone on battery runs down much faster than usual. What
you can do:

- **Use the released APK** (or a release build of your own, see [docs/BUILD.md](docs/BUILD.md)) instead of a debug
  build: it runs noticeably faster and logs less.
- **Night mode with night brightness 0 %:** while nothing happens the screen is black and nothing on it is updated;
  a touch, the assistant or a ringing timer lights it for 10 s. On an OLED screen black costs next to nothing; an LCD
  keeps its backlight on at the lowest level as long as the screen is on.
- **Keep screen on:** on a phone "While charging" (the default) or "Never". With "Never" Android switches the screen
  off after its usual timeout; the satellite keeps listening. While the screen is off or another app is in front,
  the satellite screen does no work at all.
- **Brightness:** full brightness only where it is needed; ioBroker can lower it at times (`display_brightness`).
- **One wake word instead of two:** every active wake word runs its own detection model on the microphone audio.
- **No wake word at all:** with **Listen for the wake word** off the microphone, the audio processing and the
  detection models run only during a request (see [above](#using-the-app-without-a-wake-word)). That saves the
  continuous audio processing; how much battery that is differs between devices and has not been measured yet. It
  does not let the device sleep: the processor and Wi-Fi stay awake as before, so the adapters can reach the app, tiles stay up to date and
  announcements and timers keep working.
- **Microphone off when it is not needed:** while `microphone_mute` is on (or ioBroker.assistant is not connected) the
  app does not record at all. Wake word, talk button and voice do nothing then; tiles keep working.
- **Battery optimisation:** the app must be excluded from it, otherwise Android stops the satellite after a while.
  The price is that Android cannot put the device to sleep while the satellite runs (it keeps the processor and Wi-Fi
  awake so the adapters can reach it). Stop the satellite (**Stop** on the start screen) when you do not need it.

## Troubleshooting

| Problem | What to do |
|---|---|
| The wake word reacts, but nothing is recognised. | Phone microphones are quieter than the adapter's default speech threshold (RMS 250). Raise **Microphone gain** in the app (or `mic_gain` in ioBroker), or lower the **Speech threshold** of the device row in ioBroker.assistant, e.g. to 100. The adapter log shows the levels. |
| The answer is not played. | The device must reach the media server of ioBroker.assistant (port 8099 by default) over HTTP. Check the firewall of the ioBroker host. |
| satellite-display logs "the firmware has no tile_set, …". | The app is an old build, or the satellite service is not running (tap **Start** in the app). |
| An adapter cannot connect. | Check the IP address on the System page. The address must not change: set a DHCP reservation. The device and ioBroker must be in the same network. Do not use encryption key or password in the adapter. |
| The satellite stops after a while. | Android battery optimisation stops the service: exclude the app from it. |
| The app does not open after a reboot. | "Start with the device" needs the permission "Display over other apps" or the app as home screen; otherwise tap the notification. |
| A newer APK does not install. | It has another signature (a released APK over a self-built debug APK or the other way round, or built on another computer): uninstall the app first. |
| A downloaded wake word does not appear. | The device must reach the media server of ioBroker.assistant. If the download or the model fails, the app keeps the previous selection. |

## Known limits

- Nothing has been tested on real hardware yet.
- Questions from satellite-display (`overlay_ask`) are off by default: the adapter cannot receive the answer from a
  satellite.
- Page titles stay empty: the adapter sends none to satellites.
- Microphone gain is digital (it scales the recorded signal), not a hardware gain.
- Writing `timer_ringing` on does nothing; only off (stop) works.
- `display_language` appears only with the setting "Take the display language from the assistant" and after a
  restart of the satellite (the setting restarts it).
- Ava's Tasker integration was removed: its library is GPL-3.0, this app is Apache-2.0.
- The node name drops non-ASCII letters: "Küche Tablet" becomes `k-che-tablet-xxxxxx`. The friendly name keeps them.
- Behaviour with Home Assistant after the fork's changes is untested.
- The countdown of the listening bar uses the times of ioBroker.assistant 1.19.0 (5 s after the wake word, 8 s
  after the talk button and a question, at most 12.6 s of recording); the adapter does not send them. "Speech heard"
  is the app's own estimate from the microphone level; if it is wrong, the bar corrects itself when the time runs out
  and the adapter is still listening.

## Security

The ESPHome native API on port 6053 is unencrypted and has no password, as with the ready-made Waveshare firmware.
Anyone in the same network can connect to it, control the tiles, start the microphone pipeline and offer wake word
downloads. Use the app only in a trusted home network and never forward port 6053 to the internet.

## Building

The app is built with Gradle (JDK 17, Android SDK 36, NDK): `./gradlew :app:assembleDebug`. Toolchain, tests,
versioning, signing and merging from upstream Ava are described in [docs/BUILD.md](docs/BUILD.md); the design is in
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Licence and credits

Apache License 2.0, see [LICENSE.md](LICENSE.md). Based on [Ava](https://github.com/brownard/Ava) by brownard. The
ioBroker wake word models come from
[esphome-waveshare-esp32-s3-audio-va](https://github.com/sadam6752-tech/esphome-waveshare-esp32-s3-audio-va) (MIT),
the icons from [Material Design Icons](https://pictogrammers.com/library/mdi/) (Apache-2.0). All third-party
material and its licences are listed in [NOTICE.md](NOTICE.md).
