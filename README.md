# ZK Attendance
### Your attendance terminal, in your pocket.

See who's in, explore attendance history, and review a missed punch from your Android phone or tablet. ZK Attendance
connects directly to a ZKTeco terminal on your local network and keeps a copy of its records on your device.

[Download the APK](https://github.com/ptrkhh/zk-attendance-android/releases/latest) · [Get started](#get-started) · [Writing a punch](#writing-a-punch) · [Build from source](#build-from-source)

<img src="docs/screenshot.png" alt="Today screen showing attendance for fictional people" width="320">

On a tablet, the dashboard puts today’s attendance beside the overview and trends.

![Tablet dashboard showing fictional attendance data](docs/tablet.png)

*Real app screens; names and attendance records are fictional.*

## Why ZK Attendance

- **See the day at a glance.** Check arrivals, late punches and who's still in, with a timeline for each person.
- **Look beyond today.** Explore the overview and trends, or filter records by person, date and other criteria.
- **Connect directly.** Find a terminal on your local network or enter its address and communication key yourself.
- **Keep working offline.** The last downloaded copy stays on your device when the terminal is out of reach. Refresh when you're back on the network.
- **Make a correction carefully.** Review a manual check-in or check-out, authenticate with your phone's screen lock, and check the terminal readback.
- **Use the space you have.** On a tablet, navigation moves to the side and a wide screen brings Today, Overview and Trend together.

## Get started

You need Android 8.0 or later and network access to a compatible ZKTeco terminal.

1. [Download the latest APK](https://github.com/ptrkhh/zk-attendance-android/releases/latest) and install it on your device. You may need to allow installs from the source you used.
2. Open the app and allow local network access if Android asks. Pick a terminal from the scan, or enter its address, port (usually `4370`) and communication key (`0` when none is set).
3. Connect to download its users and attendance records. Tap refresh to update the saved copy.

The saved copy is excluded from Android backup and device transfer. Compatibility can vary by terminal model and firmware.

## Writing a punch

The **Write a punch** screen can add a check-in or check-out at the terminal's current time or a selected past time.
Review the details first; the app checks existing punches and asks for your device's screen lock before writing. It then
reads the terminal back and reports the result. If the outcome is uncertain, refresh or review again before retrying.

**A punch written to the terminal is permanent and cannot be undone in the app.** It can look like a real terminal punch.
A phone PIN, pattern or password is required; an enrolled fingerprint or face may be used to authenticate.

## Build from source

Built with Kotlin and Jetpack Compose. `:core` contains the protocol and rules; `:app` contains the Android UI.
Third-party licences are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

### Toolchain (user space, no sudo)

JDK 21 (Temurin) in `~/.local/jdk-21`, Android SDK in `~/Android/Sdk` (platform `android-37.2`, build-tools `37.0.0`).
Command-line tools 24 replace `sdkmanager` with the `android` CLI:
`android --no-metrics sdk install platform-tools platforms/android-37.2 build-tools/37.0.0`.
Add to your shell when building; nothing is written to `~/.bashrc`:

```bash
export JAVA_HOME=$HOME/.local/jdk-21
export ANDROID_HOME=$HOME/Android/Sdk
export PATH=$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH
```

### Build

```bash
./gradlew :core:test :app:assembleDebug
```

The debug APK is `app/build/outputs/apk/debug/app-debug.apk`. `./gradlew :app:assembleRelease` builds the release APK
(see "Release signing" below).

Versions are pinned in `gradle/libs.versions.toml`. Third-party licences: `THIRD_PARTY_NOTICES.md`.

## Development rule: read-only, no punches

Never send a write command (CMD_SET_DATA 3001, CMD_REFRESHDATA 1013, CMD_WRITE_LCD 66, CMD_TESTVOICE 1017) or any
delete to the real terminal, and never develop against it with anything but read-only sessions (connect, auth, free
sizes, buffered reads, time, exit, scan hello). A punch written to the terminal is permanent. Develop against
`tools/fake_terminal.py`. Never commit `attendance.csv` or any dump of it; committed fixtures use made-up names.

- The debug build sends the write commands only to `127.0.0.1` or `10.0.2.2` (the emulator's host). Against any other
  address, including the real terminal, it refuses every write.
- The release build has no such limit. It can write a permanent punch to the real terminal, after the screen lock.

## Tests

```bash
python3 -m venv .venv && .venv/bin/pip install -r tools/requirements.txt   # once
./gradlew :core:test :app:testDebugUnitTest
.venv/bin/python -I tools/test_fake_terminal.py   # prints "fake ok"
```

`ATTENDANCE_CSV` (default `../zkteco_fp/attendance.csv`) points to the real export for the tests that compare against it.

## Fake terminal and cross-check

`tools/fake_terminal.py --csv <file> --port 4370` is a fake terminal on TCP (standard library only). Use a made-up
CSV such as `core/src/test/resources/sample.csv`. Options include `--log` (the commands it received), `--now`,
`--refuse-writes` and `--drop-after-write`; see `--help`. From an Android emulator the host is `10.0.2.2`.

`tools/crosscheck.sh HOST [PORT] [COMMKEY]` dumps a terminal with the Kotlin reader and with pyzk-plus (a black-box
reference in `tools/`, installed in `.venv`) and compares the two. Both are read-only. It
prints counts and the result, never a line of data.

## Release signing

Debug and release share one application ID but have different signing keys. Uninstall the debug build before
installing the release build (or the reverse). This deletes the phone's saved copy, which a refresh downloads again.

- The keystore is `~/.android-keys/zk-attendance-release.jks`, outside the repo.
- The four `ZK_RELEASE_*` properties (`STORE_FILE`, `STORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`), including the
  password, are in `~/.gradle/gradle.properties` (mode 600). `app/build.gradle.kts` reads them from there.
- With any of the four missing, `assembleRelease` still succeeds but writes `app-release-unsigned.apk`; with all four it
  signs and writes `app-release.apk`. Check it with `$ANDROID_HOME/build-tools/37.0.0/apksigner verify --print-certs`.
- Back up both. Losing them means the next release cannot update an installed copy: it needs an uninstall first.

Never commit a keystore, the properties file or an APK.
