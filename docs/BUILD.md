# Building ioBroker Satellite

For developers. What the app does and why is in [ARCHITECTURE.md](ARCHITECTURE.md); user documentation is in the
[README](../README.md).

## Toolchain

| Component | Version | Notes |
|---|---|---|
| JDK | 17 | `JAVA_HOME` must point to it. Sources compile to Java 11 bytecode. |
| Gradle | 8.13 | through the wrapper (`gradlew`, `gradlew.bat`); nothing to install |
| Android Gradle Plugin | 8.12.3 | `gradle/libs.versions.toml` |
| Kotlin | 2.3.10 | |
| Android SDK platform | 36 | `compileSdk` and `targetSdk` 36, `minSdk` 26 (Android 8.0) |
| Android SDK Build-Tools | the version AGP 8.12 asks for | |
| NDK | 27.0.12077973 | for `:microfeatures` (native audio features of microWakeWord). Not pinned in the build files: this is the default NDK of AGP 8.12. |
| CMake | 3.22.1 | pinned in `microfeatures/build.gradle.kts` |
| Node.js | 20 or newer | only for the opt-in interop test |
| Python | 3 | only for `tools/serve-apk.py` |

Install the SDK parts with Android Studio's SDK Manager or `sdkmanager`. With the SDK licences accepted, Gradle can
also download missing platform, build-tools and NDK packages by itself.

`local.properties` in the repository root (not tracked) names the SDK:

```properties
sdk.dir=C\:\\Android\\sdk
```

On Linux or macOS: `sdk.dir=/home/<you>/Android/Sdk`. Android Studio writes this file when it opens the project.

## Build and test

```bash
export JAVA_HOME=/path/to/jdk-17
./gradlew :app:assembleDebug :app:testDebugUnitTest :display:test
```

On Windows use `gradlew.bat` (and `set JAVA_HOME=…` in `cmd`, `$env:JAVA_HOME = "…"` in PowerShell).

- `:app:assembleDebug` builds the APK:
  `app/build/outputs/apk/debug/ioBrokerSatellite-<version>-debug.apk`.
- `:app:testDebugUnitTest` runs the JVM tests of the app (server with real localhost sockets, sessions, entities,
  voice UI state, wake word download, settings, …). Ava's own tests are included.
- `:display:test` runs the tests of the pure JVM display module (tiles, actions, lock, overlays).

All three must pass before a change is merged (ARCHITECTURE.md §9). The GitHub workflow
`.github/workflows/test.yml` runs `testDebugUnitTest` and `:display:test` on every push to `master` and on pull
requests.

## Version

`app/build.gradle.kts` takes the version from Gradle properties and falls back to `versionName = "0.2.0"`,
`versionCode = 2`:

```bash
./gradlew :app:assembleDebug -PversionName=0.3.0 -PversionCode=3
```

The version name is part of the APK file name (`ioBrokerSatellite-0.2.0-debug.apk`) and is shown on the System page
of the app. Android installs an update only if its `versionCode` is not lower than the installed one.

## Signing

Published APKs (`ioBrokerSatellite-<version>.apk` on the
[Releases page](https://github.com/smolo-de/ioBroker.SatelliteApp-Android/releases)) are the **release** variant,
signed with `apksigner` and the project's release key. The key is kept outside the repository; the build files have
no signing config for it. The steps, with placeholders:

```bash
./gradlew :app:assembleRelease -PversionName=<version> -PversionCode=<code>
# writes app/build/outputs/apk/release/ioBrokerSatellite-<version>-release-unsigned.apk
apksigner sign --ks <keystore.jks> --ks-key-alias <alias> \
  --out ioBrokerSatellite-<version>.apk \
  app/build/outputs/apk/release/ioBrokerSatellite-<version>-release-unsigned.apk
apksigner verify --print-certs ioBrokerSatellite-<version>.apk
```

`apksigner` is part of the Android Build-Tools and asks for the passwords. Android does not install the unsigned APK.
The release variant is not debuggable and therefore much faster (Compose in particular), and it logs only warnings
and errors to logcat (`logging/AppLog.kt`). R8 stays off (`isMinifyEnabled = false`, as upstream): the release APK
contains the same classes as the tested debug build, not shrunk or renamed. `assembleRelease` also runs
`lintVitalRelease`, which stops the build on fatal lint findings.

A debug APK (`:app:assembleDebug`) is signed with the debug key of the machine that built it
(`~/.android/debug.keystore`, created by the Android tools). Android updates an installed app only with an APK of the
same signature, so:

- a self-built debug APK cannot update a released APK, and a released APK cannot update a debug build: uninstall the
  app first (this deletes its settings and history);
- a debug APK built on another machine cannot update one from this machine either. Keep building on the same machine
  (or copy its debug keystore) if testers should be able to update in place.

Ava's `.github/workflows/release.yml` is still in the repository; it expects keystore secrets that this fork does
not have. Its tag trigger is therefore removed: it runs only when started by hand (`workflow_dispatch`), and a
release tag does not start a build that would fail.

## Opt-in tests

Two test classes are skipped unless an environment variable switches them on. Gradle treats the variables as task
inputs, so setting one reruns the tests instead of reporting them up to date.

### Interop test against ioBroker.satellite-display

`app/src/test/java/com/example/ava/SatelliteInteropTest.kt` starts the real `EspHomeDevice` on a localhost port and
runs `tools/interop/satellite-interop.js` with Node.js against it. The script opens two connections at the same
time, as in a real installation:

1. a raw socket that performs the handshake of ioBroker.assistant (hello, authentication, device info, entity list,
   state and voice subscription, wake word configuration);
2. the adapter's own `lib/satellite.js` of ioBroker.satellite-display: list the actions, call every mandatory tile
   action and `page_title` with the arguments the adapter sends, and receive the `esphome.tile_input` event of a
   touch made on the JVM side.

| Variable | Meaning |
|---|---|
| `SAT_INTEROP=1` | runs the test; anything else skips it |
| `SAT_DISPLAY_DIR` | a clone of ioBroker.satellite-display with its dependencies installed (`lib/satellite.js` and `node_modules/@2colors/esphome-native-api` must exist) |
| `SAT_REF_DIR` | alternative to `SAT_DISPLAY_DIR`: the folder that contains the clone as `satellite-display` (the reference folder of ARCHITECTURE.md §2) |
| `SAT_NODE` | optional: the Node.js executable; default `node` from `PATH` |

The test is skipped (not failed) when the clone or the script is not found.

```bash
git clone https://github.com/sadam6752-tech/ioBroker.satellite-display ref/satellite-display
(cd ref/satellite-display && npm install --omit=dev)
SAT_INTEROP=1 SAT_REF_DIR=$PWD/ref ./gradlew :app:testDebugUnitTest --tests com.example.ava.SatelliteInteropTest
```

The contract was written against satellite-display 0.5.0 (commit `7d9490b`, see ARCHITECTURE.md §2).

### Screenshots

`SAT_SCREENSHOTS=1` renders every screen of the device UI (phone portrait and tablet landscape, satellite screens
and settings in German and English) with Robolectric and Roborazzi on the JVM and writes PNG files to
`app/build/satellite-screenshots/`:

```bash
SAT_SCREENSHOTS=1 ./gradlew :app:testDebugUnitTest --tests "com.example.ava.ui.*ScreenshotTest"
```

These are renderings with sample data, not pictures of a device.

## Modules

| Module | Kind | Content |
|---|---|---|
| `:app` | Android | server, ESPHome device and sessions, entities, user actions, voice (Ava), wake words, Compose UI, settings |
| `:display` | pure JVM | tile model, action catalogue, touch input to events, screen lock, overlays; no Android, no protobuf |
| `:esphomeproto` | JVM | ESPHome protobuf messages and framing (Ava, unchanged) |
| `:microfeatures` | Android + NDK | audio features for microWakeWord (Ava, unchanged; TensorFlow Lite micro frontend and KISS FFT in C) |

The Kotlin packages stay `com.example.ava…` (only `applicationId` is `app.iobsat.satellite`). Package layout,
protocol contracts and the reasons behind them: [ARCHITECTURE.md](ARCHITECTURE.md) §5–§8.

## Merging from upstream Ava

The repository has Ava as the remote `upstream`. The package names, file layout and most of Ava's files are kept
on purpose, so that Ava's changes can still be merged:

```bash
git remote add upstream https://github.com/brownard/Ava   # once, if it is missing
git fetch upstream
git merge upstream/master
```

Conflicts are expected in the files the fork changed (listed in [NOTICE.md](../NOTICE.md)). After a merge, build and
run all tests; keep the fork's changes to upstream files small (ARCHITECTURE.md §10).

## Installing a build on a device

- `adb install -r app/build/outputs/apk/debug/ioBrokerSatellite-<version>-debug.apk` (a self-built debug APK), or
  `adb install -r ioBrokerSatellite-<version>.apk` (a released one)
- or serve the newest APK in the LAN and download it with the browser of the phone:

  ```bash
  python tools/serve-apk.py            # default: port 8765, all interfaces
  python tools/serve-apk.py --port 8765 --bind 192.168.1.10
  ```

  The script prints `APK download page: http://<address>:8765/` for each local address. The page (in German) has a
  download button and installation hints. It serves only the APK, nothing else of the project, and always the newest
  file of `app/build/outputs/apk/debug/` and `app/build/outputs/apk/release/` (by modification time), so an old link
  keeps working after a rebuild. Allow the port in the firewall of the build machine. Stop it with Ctrl+C.

  An unsigned release APK is never offered (it cannot be installed); sign it first (see Signing).

App log: the app logs through Timber to logcat (`adb logcat`).
