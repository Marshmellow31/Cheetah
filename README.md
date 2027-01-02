# Cheetah for XUV500

<img src="docs/logo/cheetah.webp" width="112" alt="A cheetah's face, the app's icon">

[![Android checks](https://github.com/Marshmellow31/Cheetah/actions/workflows/android.yml/badge.svg)](https://github.com/Marshmellow31/Cheetah/actions/workflows/android.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)

An independent, native Android app for Mahindra XUV500 owners. One 3D car stays on screen and shows what is happening: open doors, low tyres, airflow, lights. Phones and tablets, upright and sideways.

Cheetah was first called OpenSense, so its package name is still `org.opensense.app`. It is unofficial and is not affiliated with Mahindra or the original BlueSense developers.

**Status: 0.7.0 · in testing; 0.6.2 is the newest stable release.** A free, maintainable replacement for the newer
BlueSense app on compatible XUV500s, with live readings, media and climate.
**It connects to a real 2018 XUV500 W7 since 29 December 2026 and shows its readings.** Other
cars are unconfirmed; see [which XUV500 has what](docs/compatibility.md).

**Car health is beta.** It did not work when tried in that car and is still being tested.

**Download:** [Cheetah.apk for Android 8 and newer](https://github.com/Marshmellow31/Cheetah/releases/latest/download/Cheetah.apk),
always the newest version. To update, open the new file: it installs over 0.6.0 and later and keeps
everything you saved. [What is new](https://github.com/Marshmellow31/Cheetah/releases/latest).

## Screenshots

Drawn by the app's own screen test on **29 December 2026** in demo mode, with a picture of the
app's 3D car. No vehicle was connected for these pictures.

| Car | Health (beta) | Climate | Media | Garage |
| --- | --- | --- | --- | --- |
| ![Range, a low tyre marked on the car, doors and temperature](docs/screenshots/2026-12-29/car.webp) | ![A see-through car with its engine, battery, fuel tank and brakes glowing](docs/screenshots/2026-12-29/health.webp) | ![Temperature dial, fan, air direction and airflow in the see-through cabin](docs/screenshots/2026-12-29/climate.webp) | ![Sources, station, playback and volume](docs/screenshots/2026-12-29/media.webp) | ![Fuel economy, reminders, parked place, papers and owner](docs/screenshots/2026-12-29/garage.webp) |

## Progress at a glance

Last evidence update: **29 December 2026**. See [PROGRESS.md](PROGRESS.md) for the
full handoff, remaining issues and validation boundaries.

| Workstream | Progress | Evidence / remaining work |
| --- | --- | --- |
| Identify both original app families | Complete for two selected artifacts | Package/version, hashes, manifests and signing checks recorded |
| Static whole-package analysis | Inventory and export complete; semantics partial | REA/JADX inspection plus Java/resources and Smali exports; decompiler limitations documented |
| Bluetooth and framing investigation | Established from static APK paths | Classic SPP in both apps, with different packet formats; vehicle captures still needed |
| Independent protocol decoder | Implemented and locally tested | Newer BlueSense only; Legacy support was removed in 0.4.0 |
| Vehicle variant selection | Implemented in Settings | A label for the car; it does not change how the app connects |
| Demo car and app screens | Implemented | A demo that answers like the car, on phones and tablets, upright and sideways |
| Bluetooth discovery / service inspection | Implemented; physical radio validation pending | Permission-aware Classic discovery and standard SDP |
| Private ownership tools | Implemented | Fuel diary, reminders, records, documents/manual, parking, GPS trips and assistance; [scope](docs/phone-feature-parity.md) |
| Local validation | Passing | 225 JVM tests, including one that presses every button in four window sizes and one that fails if a screen needs scrolling; release build timed on a phone |
| Public CI / development APK | Check latest run | [Android checks](https://github.com/Marshmellow31/Cheetah/actions/workflows/android.yml) builds/tests/lints and provides `Cheetah-debug`; old artifact is historical |
| Real head-unit compatibility | One car | Readings arrive from a 2018 W7; firmware and other cars still to be recorded |
| Vehicle controls | Experimental implementation | Media and HVAC; effects need parked hardware confirmation |
| Design | New in 0.5.0 | New design in 0.5.0 with a live 3D car; screens drawn automatically in four window sizes, dark and light |

The table distinguishes static evidence, local test results and pending hardware
proof. Neither original app was installed or executed during this investigation.

## What works today

- **Car:** range, economy, doors, lamps, wipers, tyres, warnings and a large drive view.
- **Cabin:** climate (AC, econ, auto, recirculate, rear, fan, air direction, temperature) and
  media (sources, play, tracks, hold to run through a track, volume, bands, six stations).
  The car can start on Bluetooth, or another source you choose, instead of the radio.
- **One tap climate:** Cool down, Clear glass, or your own usual setting.
- **Habits (0.7.0), each with its own switch:** when you get in, set your climate, choose the sound, record the
  trip, offer directions; while you drive, warnings said aloud, a break reminder, louder as you go faster;
  when you get out, a word about an open door or lights left on, the parked place, a parking timer.
  Tested in the demo and by tests, not yet in a car.
- **Trips:** recorded GPS trips, EcoSense scores per driver.
- **Garage:** fuel log, reminders by date or distance, papers, owner details, find my car,
  petrol nearby, favourite places, backup and restore.
- **SOS:** a held button writes a message to up to five people, or one, with your place, and opens it
  in your messages app. You press Send.
  Ambulance 108 and emergency 112 open in the dialer. It does not start by itself after a crash.
- Notifications with your own limits, a widget, tiles and shortcuts.
- A demo mode that answers like the car, always labelled.
- Dark, light, or following the phone. Every screen fits without scrolling.

Every control of the newer original app has a counterpart here, except photos of the owner and
car, account sync and posting to social networks. [The list](docs/phone-feature-parity.md).

**Confirmed on one car only.** The app connects when the phone joins a head unit named MAHINDRA or XUV500, or when you pick one in Settings → Connection. Startup/status messages are automatic; media and climate commands are sent when you press something, and by the habits you switched on (the starting sound is on from the start). A foreground service keeps the connection running with the screen off. Readings clear when the session ends or nothing valid arrives for 20 seconds. See [what matches the originals and what remains](docs/live-integration.md).

The two research targets are the original `com.visteon` app, version `0.46`, and `com.contus.mahindra.xuv500`, version `3.5`. Use the research documentation for evidence and provenance; package names alone do not authenticate a publisher. Neither original app needs to be installed to build or run Cheetah.

## How this project was built

The investigation began with an empty workspace. Instead of assuming the two apps
shared a protocol, each artifact was identified and analyzed separately:

1. **Find and preserve the inputs.** Research manufacturer/developer documentation
   and archival version listings, then download the two selected APKs into a
   private input folder. Record source URLs, acquisition method, sizes and SHA-256.
2. **Check identity and declarations.** Use Android SDK `aapt2` for manifest/badging
   and `apksigner` for signature verification. A valid signature and matching archive
   fingerprint establish consistency, not independent publisher authentication.
3. **Inspect with [REA](https://github.com/morluto/rea).** Use its local CLI, version
   6.5.0, with JDK 21 and headless JADX 0.7.1. Verify the engine JAR against REA's
   pinned SHA-256 before use. Inspect package declarations, class inventories,
   selected methods and incoming references without launching either APK.
4. **Trace across the package.** Export the full Java/resources and class-level
   Smali privately, map application modules, then follow connection setup, socket
   reads/writes, framing, checksum and feature-dispatch paths. Keep decompiler errors
   explicit rather than treating generated Java as complete original source.
5. **Implement independently.** Write new Kotlin framing decoders and synthetic
   tests from the documented behavior. Build a separate Compose app, mock transport,
   lifecycle repository and capability model. Proprietary source and assets are
   not copied into the public implementation.
6. **Validate the foundation.** Exercise malformed/fragmented streams and connection
   lifecycle cases, build/lint the Android app, and test profile selection and
   simulation on an emulator. Hardware behavior remains a separate verification gate.

The legacy package has **268 class rows including inner classes / 58 top-level
classes**, with one Java decompilation error. The newer package has **4,170 rows /
2,095 top-level classes**, with eight errors and forty warnings. Smali exports
preserve further inspection paths. These counts describe inventory/export
coverage; they do not mean every method's behavior has been fully reconstructed.

### What the two protocols revealed

Both inspected connection paths use Bluetooth Classic serial communication and
the standard SPP UUID, but their wire formats are different:

| Family | Static connection evidence | Incoming framing / integrity |
| --- | --- | --- |
| Legacy `com.visteon` 0.46 | Secure RFCOMM socket factory | `ED` / `EE` binary envelope, length field and CRC-16 |
| New `com.contus.mahindra.xuv500` 3.5 | Insecure RFCOMM socket factory; legacy reflective fallback present | Nibble encoding with incoming 0x50 offset, length field and additive checksum |

Cheetah implements the framing as independently testable parsers. Sharing an SPP UUID does
not make the profiles interchangeable. Exact session requirements, telemetry
units, head-unit firmware behavior and per-variant support need corroborating
captures. The specifications include class/method anchors and REA Evidence IDs:
[protocol overview](docs/protocol.md), [legacy](docs/protocol-legacy.md),
[new BlueSense](docs/protocol-new.md).

## How the Cheetah APK works

Cheetah is a new native Android application, package `org.opensense.app`. It is
not a patched or repackaged BlueSense APK. It uses Kotlin, Jetpack Compose,
Material 3, a view model, coroutines and Flow, with four Gradle modules:

| Module | Responsibility |
| --- | --- |
| `app` | Screens, navigation, permissions, view model and theme/profile preferences |
| `core` | Live model, demo car, framing, command encoders, the connection engine and diagnostics |
| `bluetooth` | Android Classic discovery/SDP, RFCOMM sockets and finding the connected car |
| `car3d` | The 3D car, drawn with OpenGL ES 3.0 |

```mermaid
flowchart LR
    H[Head unit] <--> B[bluetooth: sockets, finding the car]
    B <--> E[core: VehicleEngine]
    E --> L[Live readings]
    D[Demo car] --> L
    L --> S[Screens and 3D car]
    L --> N[Notifications and widget]
    S --> A[CarActions]
    A --> E
    A --> D
```

**Demo:** switched on in Settings. A pretend car answers every control, so all screens can be
tried at home. Its values are sample values and are labelled as a demo everywhere.

**Bluetooth:** discovery/SDP and paired-head-unit selection are separate actions.
Paired names are visible locally for deliberate selection, while discovery labels
and diagnostic logs remain redacted. Connecting ends the demo, opens
insecure SPP (then secure SPP if that fails), says hello, answers the startup exchange,
and interprets checksum-valid messages. Socket connection alone is not a successful
application handshake. No BLE GATT or safety-critical ECU path is implemented.

**Capabilities:** selecting a trim records research context. Unsupported vehicle
features remain unavailable; demo values are labelled as a demo. TPMS, EcoSense
and parked-location support are not inferred from the car name or original UI.

**Parsing:** the recovered framing decoders are libraries exercised by synthetic
tests and used by the separate live session. Readings remain APK-derived until
checked against hardware. After damaged data the stream parser slides forward until
a frame with a valid checksum and a known shape appears.

**Storage and diagnostics:** theme, selected vehicle profile and user-created
garage records persist privately. Diagnostic events contain predefined codes and
timestamps, are capped at 100 entries, and stay in memory. The last 40 connection
attempts are kept in private storage as reasons, counts and message kinds, never
contents. Nothing leaves the phone by itself: the app has no internet permission. There is
no account or analytics. For testing and returning useful feedback, follow the
[first tester handoff](docs/tester-handoff.md).

## Get a development APK

To use the app, take the [released version](https://github.com/Marshmellow31/Cheetah/releases/latest)
instead. A development APK is signed with another key, so it does not install over that one.

Build locally using the instructions below, or open
[Android checks in GitHub Actions](https://github.com/Marshmellow31/Cheetah/actions/workflows/android.yml).
Select a successful run and download the **Cheetah-debug** artifact from its
Artifacts section. Unzip it to obtain `XUV 500-debug.apk`. Artifacts are generated
only when that run's checks pass and are retained for 14 days. GitHub may require
sign-in to download them.

This is a debug research build, not a production release or a verified vehicle
replacement. There is no published Play Store release. The original archival
APKs are not distributed in this repository or in CI artifacts.

The [first successful published build](https://github.com/Marshmellow31/Cheetah/actions/runs/38847498840)
is from commit `6c25274`, verified on 16 October 2026. Its `OpenSense-debug`
artifact is available until 30 October 2026; use a newer successful run after
that date or build locally. The final publication-status documentation update
does not change that tested application code.

## Build

Requirements: JDK 21, Android SDK platform 37, Build Tools 36.0.0, and Internet access for dependency downloads. The checked-in wrapper selects Gradle 9.5.0. The project uses AGP 9.3.0, Kotlin 2.3.21, and Compose BOM 2026.09.00. Minimum Android version is 8.0 (API 26); target and compile SDK are 37.

From PowerShell at the project root, substitute the actual installed JDK and SDK paths:

```powershell
$env:JAVA_HOME = 'C:\path\to\jdk-21'
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
& "$env:ANDROID_HOME\cmdline-tools\latest\bin\sdkmanager.bat" 'platforms;android-37.0' 'build-tools;36.0.0' 'platform-tools'
.\gradlew.bat :core:test :app:lintDebug :bluetooth:lintDebug :app:assembleDebug
```

If SDK licenses are requested, review and accept them using `sdkmanager.bat --licenses`. `ANDROID_HOME` can locate the SDK without checking in machine-specific `local.properties`. The debug APK is produced at `app/build/outputs/apk/debug/Cheetah-debug.apk`; it is a local development artifact, not a production release.

Android Studio must support AGP 9.3.0 for IDE sync. Use the command-line build if
your IDE version does not support the project's pinned plugin version.

On macOS/Linux, set `JAVA_HOME` and `ANDROID_HOME` to local installation paths and use `bash ./gradlew` with the same task names.

## Explore the app

1. Install the APK. Turn USB debugging off afterwards: with it on, Android Auto can refuse to start (error 8).
2. At home, choose **Look around first**, or switch on **Demo mode** in Settings.
3. In the parked car, pair the phone as usual and open Cheetah. It connects by itself; otherwise press **Connect**.
4. Check that readings match the car before relying on any control. If nothing arrives, use Settings → Connection → **Send a problem report**.

Discovery results use generic device labels. A listed device or returned UUID does not prove BlueSense support. Do not read demo values as measurements of your car.

## Validation and next milestones

The historical public baseline was **28 JVM tests**, **3 Python tests** and **3 Compose
UI tests** passing on an Android 16/API 36 emulator. App lint reported zero errors
and six warnings; Bluetooth lint reported zero errors and two warnings. These are
local results, distinct from the live CI badge above. The pipeline builds/lints
and runs JVM/Python tests; it currently does not run the emulator UI suite.

Current live-integration tests, build evidence and limits are recorded in
[PROGRESS.md](PROGRESS.md) and [live integration](docs/live-integration.md).
The old public CI artifact predates this milestone; select a successful run for
the current main revision to download its development APK.

Next milestones:

- [x] Build portrait phone features and verify normal/large-text layouts; resolve the native review's material fixes.
- [ ] Identify the primary W7's factory/replacement head unit and exact firmware.
- [ ] Corroborate both framing specifications with authorized parked captures.
- [ ] Confirm initialization effects, field validity, units and per-feature hardware.
- [x] Implement separate explicit vehicle sessions, command encoders and expiring live data.
- [ ] Validate those sessions, read mappings and command effects against actual head units.
- [ ] Verify physical-phone permissions, radio coexistence and reconnection.
- [ ] Enable individual features only after evidence-backed compatibility checks.

Start with the [vehicle evidence checklist](docs/vehicle-test-plan.md). Testing
must be limited to an owned or explicitly authorized vehicle while safely parked.
Newly reverse-engineered controls require explicit owner approval; firmware changes,
authentication bypass and safety-critical ECU access are outside this project scope.

## Privacy and research materials

What the app does with your data: [PRIVACY.md](PRIVACY.md). How a release is made: [docs/releasing.md](docs/releasing.md).

The app has no account, no analytics and no internet permission, so it cannot send anything by itself.
Theme/profile and user-created garage records persist privately. Explicit parking
location and user-started GPS trips also persist until removed; document links use
user-granted provider access. Diagnostics contain enum codes/timestamps and exclude
identifiers, raw packets, locations and exception text. Standard export excludes
identity fields, documents, parking coordinates and GPS traces.

Original APKs, decompiled source, packet captures, and private analysis stay outside public contributions. `apk-input/`, `private-analysis/`, and `tools-local/` are ignored. Do not attach those materials to public issues or releases. The optional static inventory utility is documented in [testing](docs/testing.md).

## Contribute

See [research](docs/research.md), [protocol findings](docs/protocol.md), [compatibility](docs/compatibility.md), [vehicle evidence needed](docs/vehicle-test-plan.md), [architecture](docs/architecture.md), [testing](docs/testing.md), [contribution guidance](CONTRIBUTING.md), and [security reporting](SECURITY.md). Current build and device validation evidence must be reported separately; a successful build does not establish real-car compatibility. Physical-device and vehicle verification remain pending.

Cheetah's original code is licensed under [MIT](LICENSE). This license does not grant rights to original BlueSense APKs, branding, or other third-party material. MIT was selected as a simple permissive license for the independently authored implementation.
