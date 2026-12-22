# ZK Attendance

An Android app that connects directly to a ZKTeco attendance terminal over the local network. Browse attendance
records on your phone, keep an offline copy, and review and write a manual punch when needed.

[Download the latest APK](https://github.com/ptrkhh/zk-attendance-android/releases/latest)

![ZK Attendance running with fictional sample data](docs/screenshot.png)

Built with Kotlin and Jetpack Compose. Modules: `:core` (protocol and rules) and `:app` (Android UI).

## Toolchain (user space, no sudo)

JDK 21 (Temurin) in `~/.local/jdk-21`, Android SDK in `~/Android/Sdk` (platform `android-37.2`, build-tools `37.0.0`).
Command-line tools 24 replace `sdkmanager` with the `android` CLI:
`android --no-metrics sdk install platform-tools platforms/android-37.2 build-tools/37.0.0`.
Add to your shell when building; nothing is written to `~/.bashrc`:

```bash
export JAVA_HOME=$HOME/.local/jdk-21
export ANDROID_HOME=$HOME/Android/Sdk
export PATH=$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH
```

## Build

```bash
./gradlew :core:test :app:assembleDebug
```

The debug APK is `app/build/outputs/apk/debug/app-debug.apk`. `./gradlew :app:assembleRelease` builds the release APK
(see "Release signing" below).

Versions are pinned in `gradle/libs.versions.toml`. Third-party licences: `THIRD_PARTY_NOTICES.md`.

## Install and first run

The app is sideloaded: copy the APK to the phone (or `adb install -r <apk>`) and allow installs from that source.
It reads from the terminal over the office Wi-Fi and uses no other network.

1. Open the app. The first screen is the terminal connection. Android asks for permission to reach devices on the
   local network: allow it, or the app cannot find or reach the terminal.
2. Pick the terminal from the scan, or enter its address, port (4370) and comm key (0 when none is set), then Connect.
3. The data is downloaded once and kept on the phone. A refresh downloads it again. If the terminal cannot be reached,
   the saved copy stays on screen with an offline notice. Saved data is excluded from backup and device transfer.

Writing a record (the danger zone) needs a screen lock on the phone (PIN, pattern or password). Each write asks for
it first (fingerprint or face if enrolled), and with no screen lock set the app writes nothing.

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
