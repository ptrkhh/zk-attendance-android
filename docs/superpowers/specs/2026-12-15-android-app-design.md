# Attendance app for Android: design

Date: 2026-12-15
Status: approved by the user on 2026-12-15.
Repo: `/mnt/d/git/zk-attendance-android`, with a private GitHub repository `ptrkhh/zk-attendance-android`. This document moves into the repository's `docs/superpowers/specs/` when the repository is created.

Related documents:

- Web version: `/mnt/d/git/zk-attendance` (server and static pages). Its design: `/mnt/d/git/zkteco_fp/docs/superpowers/specs/2026-12-02-attendance-server-design.md`. Its UI design: `/mnt/d/git/zk-attendance/docs/superpowers/specs/2026-12-03-ui-redesign-design.md`.
- Write methods: `/mnt/d/git/zkteco_fp/METHODS.html`, which describes `writeAttendanceToDevice()` and `markAttendance()` in `/mnt/d/git/zkteco_fp/repos/taha-rafi__php-zkteco/src/ZKTeco.php` (lines 1237 and 1347).
- The same two write methods in the web version: `/mnt/d/git/zk-attendance/docs/superpowers/specs/2026-12-15-mark-attendance-design.md` (a separate, small change).
- Mockups the user chose from: `/mnt/d/git/zkteco_fp/.superpowers/brainstorm/34418-1797306368/content/layout.html` (option C) and `connect.html` (option B).

## Intent

The user does not want to run a server that stays connected to the office network permanently. The web version needs one: a small Linux box on the office network plus a Cloudflare tunnel. This app removes that need. It is an Android app for phones and tablets that talks straight to the ZKTeco X100-C terminal over TCP port 4370 while someone has it open on the office Wi-Fi, and holds no connection otherwise.

The web version stays. This app is an additional client.

## Goals

1. The same statistics as the web version, from the same rules, with the same numbers.
2. Laid out for phones and for tablets.
3. Finds the terminal on the Wi-Fi by itself the first time. The address can also be typed in.
4. Shows the last download when the terminal is out of reach, for example away from the office.
5. A danger zone with both write methods from METHODS.html, guarded by the phone's screen lock.

## Non-goals

- iOS, the Play Store, any server or cloud service.
- Background work: no sync, notifications or scheduled jobs. The app touches the terminal only while open, and only when the user opens it, refreshes, scans or writes.
- Following the terminal to a new address automatically. The user said the setup is needed once. If the address changes, the user scans again.
- `markAttendance()` extras other than the terminal display and voice: no local JSON log, webhooks, HTTP POST or log-only punches. No batch write (`pushAttendance()`).
- Editing users, fingerprints or terminal settings. Deleting attendance.
- New statistics.

## Anti-goals

- Sending any write-path command to the real terminal (192.168.1.50:4370) during development: CMD_SET_DATA, CMD_REFRESHDATA, CMD_WRITE_LCD, CMD_TESTVOICE, or any delete. The user said on 2026-12-15: "for this development, we do not send any punches to the machine. You may perform read-only connections." Read-only sessions to the real terminal are allowed. Write paths are tested only against a fake terminal.
- Attendance data leaving the phone: no backup, no analytics, no crash reporting, no log lines with names or punches.
- Any number that differs from the web version for the same data and rule set.
- Weakening a danger zone safeguard that the web version has: review before write, the double-tap guard, the "form changed while waiting" check, and the exact outcome messages for unknown, unacknowledged and mismatched writes.

## Approaches

- **A. Native Kotlin and Jetpack Compose (chosen by the user).** Every screen is rebuilt natively. `policy.js` is ported to Kotlin and checked against the same regression numbers. Most code; the rules exist in two languages.
- **B. Kotlin shell around a WebView with the current web pages.** Same look and the same `policy.js`, least code. Rejected: it feels like a web page, it needs a JavaScript bridge for the danger zone (a WebView cannot read POST bodies), and the app-only parts need HTML edits that drift from the web copy.
- **Ruled out:** Python inside the APK (Chaquopy with pyzk-plus) adds 20 to 30 MB and still needs native screens. Flutter is only worth it for iOS. A web app installed from the browser cannot open raw TCP connections.
- **Terminal protocol:** there is no usable Java or Kotlin library. ZKTeco4J has no licence and has not changed since 2021. The app ports the commands it needs from taha-rafi/php-zkteco, which is MIT licensed.

## Decisions the user made

1. Native Kotlin and Jetpack Compose.
2. Keep the last download on the phone. Show it, with the download time, when the terminal is out of reach.
3. Every write needs the phone's screen lock (fingerprint, face or PIN).
4. Both write methods. "Write record" is `writeAttendanceToDevice()`. "Mark attendance" is `markAttendance()` with the terminal display and voice and no other extras.
5. The web version gets the same two methods, as a separate small change.
6. Layout C from the mockups. Phone: bottom tabs Today, Overview, Trend, Records. Tablet: a rail with Dashboard and Records; the Dashboard shows Today, Overview and Trend on one screen.
7. Finding the terminal: a setup screen (mockup B), built the simplest way, because it is needed once.
8. Development sends no punches to the real terminal. Read-only connections to it are allowed.

## Design

### Platform

- Kotlin, Jetpack Compose, Material 3.
- Minimum Android 8.0 (API 26). Target Android 17 (API 37), so the app asks for the local network permission at runtime, as Android 17 requires for apps that target it. [my call]
- A sideloaded APK, signed with a release key that is kept outside the repository. [my call]
- App name "Attendance". Package `io.github.ptrkhh.zkattendance`. [my call]
- Dependencies: AndroidX and Compose, and `androidx.biometric`. Use the platform's `org.json` for the saved file and Compose `Canvas` for the charts. Add nothing else unless a task needs it.
- Font: Instrument Sans, as in the web version. Android cannot load the web's `.woff2`, so bundle the TTF version of the same font, with its OFL licence text.

### Screens

Phone (window narrower than 600 dp):

- Top bar: "Attendance", the status ("Updated 2 min ago", or "Offline · showing data from 14 Dec, 17:42" on an amber strip), refresh, the Strict / 5-min grace switch, and a ⋮ menu.
- Bottom tabs: Today, Overview, Trend, Records. Content as in the web version (UI design document, section "Statistics page"), adapted to the width.
- ⋮ menu: Hide people (fewer than N days on record), How the numbers work, Terminal connection, Write a punch (danger zone).

Tablet (window 600 dp or wider):

- A rail with Dashboard and Records. The same top bar and menu.
- Dashboard at 840 dp or wider: two columns. Left: Today. Right: Overview (figures and the per-person table), then Trend. Narrower than 840 dp: one column in the order Today, Overview, Trend. The Dashboard scrolls when needed. [my call]

Both:

- Tapping a person in the Overview table opens Records for that person and period, as in the web version.
- Strict or grace, and the hide threshold, are remembered on the phone, as the web version remembers them in the browser.
- Visual system from the web redesign: graphite text, white surfaces on light gray, hairline borders. Late is orange `#f47230` (dark mode `#e76624`). Early is blue `#257de0` (dark mode `#338ced`). Color carries only data meaning. Dark mode follows the system. Sentence case and tabular figures.

### Terminal connection (setup screen)

- Shown on the first open (no saved terminal) and from ⋮ › Terminal connection.
- When the screen opens, the app scans:
  - The phone's Wi-Fi IPv4 network, taken from its address and prefix. At most the 254 hosts of the /24 that holds the phone's address. [my call]
  - TCP port 4370 with a short timeout and limited parallelism, finishing in a few seconds.
  - Each open port gets the ZK connect command. A ZK reply (ACK_OK, or ACK_UNAUTH, which means a comm key is set) marks a terminal. The app then sends exit and closes. The scan sends no other command.
- Shows progress ("87 of 254"), the terminals found (address and port, "Use this terminal") and "Scan again".
- A manual form on the same screen: address, port (default 4370), comm key (default 0). "Connect" checks that the terminal answers (connect, authenticate when a comm key is set, exit) before it saves.
- Phone not on Wi-Fi: say so. The manual form still works.
- Local network permission denied: say what it is for. Saved data still shows.
- Saved settings: address, port and comm key. Nothing else.
- The same screen shows when the saved data was downloaded, and a "Forget data" button.

### Reading the terminal

- When the app comes to the foreground and when the user taps refresh, it runs one session: connect, read users, read attendance, read the terminal time, exit.
- It builds the same data the web's `/api/data` returns: `terminal_time`, `names` (user ID to name), and `rows` (`[date, user ID, sorted seconds since midnight]`). It saves that with the download time. All statistics are computed on the phone from it.
- Only one terminal session runs at a time. Refresh and write never overlap.
- If a read fails, the app keeps showing the saved data with the offline strip and the error.

### Saved data

- One file in the app's private storage, replaced after each successful read and deleted by "Forget data".
- Excluded from Android backup and device-to-device transfer.
- No encryption beyond Android's own storage encryption. [my call]

### Statistics

- Port `static/policy.js` from the web version to Kotlin, function by function: `median`, `clock`, `spanLabel`, `scoreDay`, `scoreAll`, `ignoredIds`, `totals`, `personStats`, `monthly`, `todayView`, `periodRange`, `filterDays`. `policy.js` is the source of truth for the rules.
- Port the checks in `test_policy.mjs` with the same expected numbers. They read `attendance.csv` from the path in `ATTENDANCE_CSV`. That file is personal data and never enters the repository.
- Today uses the terminal clock: the downloaded `terminal_time` plus the time elapsed since the download, as the web version does. With old saved data, Today simply has no punches for today; the offline strip explains why. [my call]

### Danger zone (Write a punch)

The web page's three steps, plus the method choice and the screen lock:

1. **Choose.**
   - Person, with no default.
   - Check-in or check-out.
   - Time: now, N minutes or hours earlier, or an exact time.
   - Method, with no default [my call]:
     - "Write record" writes the attendance record only (`writeAttendanceToDevice()`).
     - "Mark attendance" writes it. Then the terminal shows `ID:<user> Check-In` or `ID:<user> Check-Out` and plays voice prompt 0, "Thank you" (`markAttendance()` with display and voice).
2. **Review.** The app reads the terminal fresh and validates like the web server's `validate()`:
   - The user exists.
   - The state is 0 or 1.
   - The time is no later than the terminal clock plus 60 seconds.
   - No punch exists for that user at that exact second, of either type.

   It shows the person, type, method, resolved time, terminal address, and that day's punches with the new one marked.
3. **Confirm.** "Write" is enabled only after a review of the current form. Tapping it opens the Android screen lock prompt. After the user passes it, the app runs one session:
   1. Connect.
   2. Read users, attendance and the terminal time.
   3. Validate again against the terminal clock.
   4. Write the record and refresh.
   5. For "Mark attendance", and only if the terminal acknowledged the write: show the display text, then play the voice prompt.
   6. Exit.

   A second session then reads the attendance back and counts the records that match the user and time.

Rules:

- If the phone has no screen lock, writes are blocked with a message that says to set one.
- The result shows:
  - Whether the terminal acknowledged the write.
  - For "Mark attendance", whether the display and the voice prompt each succeeded, or that they were not sent because the write was not acknowledged. They never change the write's result.
  - The readback count. One match is green. Zero, more than one, or a failed readback is red, with advice to refresh or review again.
- The outcome messages for unknown, unacknowledged and mismatched writes keep the web page's meaning.
- Safeguards kept: review before write, any form change cancels the review, the double-tap guard, and the write uses exactly the reviewed values. "Now" and "earlier" resolve against the terminal clock at write time, as in the web version.

### Terminal protocol

- Kotlin, ported from taha-rafi/php-zkteco (MIT). The pyzk and pyzk-plus code (GPL-2.0) is not copied. pyzk-plus serves only as a test reference.
- TCP framing and the packet header: start bytes `0x5050 0x827d` and length, then command, checksum, session ID, reply ID and data.
- Commands:
  - Connect, authenticate with the comm key, exit, and read the time.
  - Read users and read attendance, including the buffered read the terminal uses for large data.
  - CMD_SET_DATA 3001 with the ATT_LOG payload (`Verify_Type=1`, `Work_Code_ID=0`), then CMD_REFRESHDATA 1013.
  - CMD_WRITE_LCD 66 on line 0, with the same bytes as PHP `writeLCD()`. The text is cut to 16 characters.
  - CMD_TESTVOICE 1017 with index 0 as 4 bytes, the packet that pyzk-plus `test_voice()` sends for the web version. PHP `testVoice()` sends 2 bytes. [my call]
- Display and voice are sent only after an acknowledged write. PHP `markAttendance()` sends them even when the write failed. [my call]
- How the X100-C answers display and voice is untested. That includes whether the text stays on the screen: PHP never clears it.
- Debug builds refuse to send CMD_SET_DATA, CMD_REFRESHDATA, CMD_WRITE_LCD or CMD_TESTVOICE to any address other than the fake terminal's (`127.0.0.1` or `10.0.2.2`). This makes the development anti-goal a code check, not only a habit. Release builds have no such limit. [my call]

### Testing

- JVM unit tests:
  - Writing on a fresh connection, as `test_write.py` in the web repo does, sends commands 1000, 3001, 1013, 1001, with checksum 23650, reply ID 1 and the same payload bytes for the same input.
  - For "Mark attendance" on a fresh connection, an acknowledged write sends 1000, 3001, 1013, 66, 1017, 1001. A refused write sends neither 66 nor 1017.
  - The full Confirm session also reads users, attendance and the time between 1000 and 3001, to validate again. These orders do not permit dropping those reads.
  - The display packet matches PHP `writeLCD()`. The voice packet matches the web version's: four zero bytes.
  - Record parsing.
  - The policy numbers.
- A fake terminal:
  - Standalone, seeded from `attendance.csv` (path in `ATTENDANCE_CSV`).
  - Answers connect, authenticate, users, attendance, time, set data, refresh, display, voice and exit, and records what it received.
  - Listens only on the development machine. The builder chooses its language.
- Cross-check: pyzk-plus and the Kotlin client read the fake terminal and get the same users and records.
- Read-only check against the real terminal, which the user allows: the Kotlin client and pyzk-plus read the same users and records. No write-path command is sent. Outputs with personal data are deleted afterwards and never committed.
- Emulator smoke test:
  - Setup: the fake terminal runs on the development machine. The emulator reaches it at `10.0.2.2`. The scan finds it there only if the emulator's Wi-Fi address is in 10.0.2.0/24 (check with `adb shell ip addr show wlan0`). Otherwise the smoke test uses the manual form, and the scan is first tried on the office Wi-Fi, where it sends only connect and exit.
  - Covers: read, offline, and both write methods with readback.
  - Needs `/dev/kvm`. User `p` is not in the `kvm` group yet, which takes one `sudo` command from the user.
- On the real terminal, only the user writes. The first real write uses an exact time and checks the readback.

### Repository

- New git repository at `/mnt/d/git/zk-attendance-android`. A private GitHub repository `ptrkhh/zk-attendance-android` is created at the same time (the user decided). Commits and pushes happen only when the user asks.
- Ignore build outputs, `local.properties`, keystores and `*.csv`.

## Left to the builder

- Module and file layout, state handling, and navigation within Compose.
- The fake terminal's language and location.
- The scan's timeout and parallelism, within "a few seconds for 254 hosts".
- How the Today board, the trend chart and the tables are drawn, within the visual system.
- The toolchain: JDK and Android SDK in WSL, or the existing Windows SDK (`C:\Users\p\AppData\Local\Android\Sdk`: platforms 36 and 37, build-tools 36 and 37, no emulator).

## Calls I made (please check)

1. Minimum Android 8.0. Target Android 17, with the runtime local network permission.
2. App name "Attendance". Package `io.github.ptrkhh.zkattendance`.
3. A sideloaded release APK, with the signing key outside the repository.
4. The scan covers only the /24 around the phone's address.
5. Tablet layout from 600 dp. Two Dashboard columns from 840 dp.
6. Display and voice only after an acknowledged write.
7. The method has no default, like the person.
8. No extra encryption of saved data beyond Android's own.
9. With old saved data, Today shows no punches rather than an old day.
10. Debug builds can write only to the fake terminal.
11. The voice prompt index goes out as 4 bytes, as the web version sends it, not as the 2 bytes of PHP.
