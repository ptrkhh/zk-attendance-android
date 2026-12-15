# Attendance App for Android Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A sideloaded Android app for phones and tablets that reads the ZKTeco X100-C directly over TCP 4370 and shows the web version's statistics. It finds the terminal on the Wi-Fi, keeps the last download on the phone, and writes punches (Write record or Mark attendance) behind the phone's screen lock.

**Architecture:**
- `:core` is a plain Kotlin/JVM module with no Android dependencies. It holds:
  - the terminal protocol client (`zk`): framing, reads, writes, and the display and voice commands;
  - the scanner (`scan`);
  - the port of `policy.js` (`policy`);
  - the danger zone rules and write session (`danger`);
  - a read-only `zkdump` CLI.
- `:app` is the Android application: Compose UI, settings, saved data, permission and screen lock.
- `tools/` holds a stdlib-Python fake terminal, used by the JVM tests and the emulator, plus a cross-check against pyzk-plus.

**Tech Stack:** Kotlin, Jetpack Compose, Material 3, kotlinx-coroutines, androidx.biometric, JUnit; Python 3 stdlib (fake terminal); pyzk-plus 0.10.0 (reference only, in `tools/`).

**Spec:** `docs/superpowers/specs/2026-12-15-android-app-design.md` in the new repository. The web version it mirrors is `/mnt/d/git/zk-attendance`.

**Before Task 1:** create `/mnt/d/git/zk-attendance-android` with `git init -b main`. Move this plan and the spec from `/mnt/d/git/zkteco_fp/docs/superpowers/` into its `docs/superpowers/plans/` and `docs/superpowers/specs/`, as the spec says. Run the plan from there.

**Status (2026-12-15):** stopped after a partial Task 1 on the first machine; the work continues on another machine.
- Committed: the Task 1 skeleton files (Gradle 9.9.4 wrapper; versions in `gradle/libs.versions.toml`: AGP 9.5.3, Kotlin 2.5.0, Compose BOM 2026.12.00). The build was never verified, and `core/.../cli/ZkDump.kt` is an empty stub.
- The private GitHub repository exists, so Task 1 Step 5 is done.
- Next: on the new machine, do Task 1 Step 1 (toolchain), then Task 1 Step 4 (verify the build) and fix what fails, then continue with Task 2.
- The corrections found while executing are already applied in the task text below (probe exit, NotWritten message, test CSV path, stamp format).

## Global Constraints

- Never send CMD_SET_DATA 3001, CMD_REFRESHDATA 1013, CMD_WRITE_LCD 66, CMD_TESTVOICE 1017 or any delete to the real terminal 192.168.1.50. Read-only sessions to it are allowed: connect, auth, free sizes, buffered reads, time, exit, scan hello. Delete any output holding personal data after use and never commit it.
- `attendance.csv` is personal data. Never commit it. Its path comes from `ATTENDANCE_CSV`; the default is `../zkteco_fp/attendance.csv` relative to the repo root. Committed fixtures use made-up names only.
- Platform values:
  - minSdk 26, compileSdk 37, targetSdk 37;
  - package `io.github.ptrkhh.zkattendance`, app name "Attendance";
  - JVM bytecode target 17.
- Dependencies are limited to AndroidX/Compose, androidx.biometric, kotlinx-coroutines and JUnit. Use the platform `org.json` for saved data; the real `org.json` artifact is allowed only as a unit-test dependency. Draw charts with Compose `Canvas`.
- Protocol code comes from taha-rafi/php-zkteco (MIT) and coding-libs/zkteco-js (MIT), both checked out under `/mnt/d/git/zkteco_fp/repos/`. Do not copy pyzk or pyzk-plus code (GPL-2.0). pyzk-plus is a black-box reference in `tools/` only.
- Debug builds send write-path commands (3001, 1013, 66, 1017) only to `127.0.0.1` or `10.0.2.2`. Release builds have no such limit.
- No network use other than the terminal. No analytics or crash reporting, and no log lines with names or punches. Saved data is excluded from backup and from device-to-device transfer.
- Numbers must equal `policy.js` for the same data and rule set: `STRICT = 0`, `GRACE = 300`, hide threshold default 30, grace default strict.
- Write constants:
  - ATT_LOG payload: `TableName=ATT_LOG\r\nUser_PIN={id}\tVerify_Type=1\tVerify_Time={yyyy-MM-ddTHH:mm:ss}\tStatus={0|1}\tWork_Code_ID=0\0`.
  - Display: line 0, text `"ID:<id> Check-In"` or `"ID:<id> Check-Out"` cut to 16 characters.
  - Voice: index 0 sent as 4 bytes.
  - Display and voice are sent only after an acknowledged write.
- Visual values:
  - Font: Instrument Sans TTF (OFL).
  - Late: `#f47230` (dark mode `#e76624`). Early: `#257de0` (dark mode `#338ced`). Color carries only data meaning, and dark mode follows the system.
- Layout:
  - Narrower than 600 dp: bottom tabs Today, Overview, Trend, Records.
  - 600 dp or wider: a rail with Dashboard and Records.
  - Dashboard at 840 dp or wider: two columns, Today on the left and Overview then Trend on the right. Narrower: one column, Today, Overview, Trend.
- Danger zone safeguards:
  - Person and method have no default.
  - Review before write. Any form change cancels the review.
  - Double-tap guard. The write uses exactly the reviewed values.
  - Screen lock before each write. If the phone has no screen lock, writes are blocked.
- Repo `/mnt/d/git/zk-attendance-android`, plus a private GitHub repository `ptrkhh/zk-attendance-android` created in Task 1. Commit locally after each task. Never push unless the user asks.
- Toolchain goes in user space with no sudo: JDK under `~/.local`, Android SDK under `~/Android/Sdk`.

## Review Focus

1. **Wi-Fi drops in the middle of a read.** Expected: the saved data stays as it was (atomic file replace), the offline strip shows the error, and nothing crashes. Tests: `SavedDataTest.partialTmpFileIsIgnored`, `RepositoryTest.failedRefreshKeepsSavedData` (Task 8).
2. **The terminal has a comm key.** Expected: with the right key, reads work; with the wrong one, a clear auth error; the scan still lists the terminal. Tests: `ReadTest.commKey`, `ScannerTest.probeFindsTerminalWithCommKey` (Tasks 5 and 6).
3. **The attendance data is larger than one chunk**, as with the real 11k records. Expected: several 1504 requests, reassembled in order, in both reply styles (one CMD_DATA, or PREPARE_DATA then DATA then ACK). Tests: `ReadTest.smallChunks`, `ReadTest.streamChunks` (Task 5).
4. **Write is tapped twice, or the screen lock prompt is cancelled.** Expected: no second write; after a cancel, nothing is sent and the review is kept. Test: `DangerStateTest` (Task 10).
5. **Saved data from an earlier day, or the terminal clock crossing midnight.** Expected: Today uses `terminal_time` plus the time elapsed, so it rolls to the new date and shows no punches rather than an old day. Test: `FormatTest.terminalNowCrossesMidnight` (Task 9).

---

### Task 1: Repository, toolchain and skeleton

**Files:**
- Create: `/mnt/d/git/zk-attendance-android/` holding:
  - `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, the Gradle wrapper, `gradle.properties`;
  - `core/build.gradle.kts`;
  - `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/data_extraction_rules.xml`;
  - `app/src/main/kotlin/io/github/ptrkhh/zkattendance/MainActivity.kt`;
  - `.gitignore`, `README.md`, `THIRD_PARTY_NOTICES.md`.

**Interfaces:**
- Produces: modules `:core` (Kotlin JVM plus the `application` plugin, main class `io.github.ptrkhh.zkattendance.core.cli.ZkDumpKt`) and `:app` (Android application). `:app` depends on `project(":core")`.

- [ ] **Step 1: Install the toolchain in user space**

  - JDK 21 (Temurin): `https://api.adoptium.net/v3/binary/latest/21/ga/linux/x64/jdk/hotspot/normal/eclipse`, extracted to `~/.local/jdk-21`.
  - Android command-line tools (latest, from `https://developer.android.com/studio#command-tools`) into `~/Android/Sdk/cmdline-tools/latest`. Then install `platform-tools`, the API 37 platform and the matching build-tools with `sdkmanager`, using the package names `sdkmanager --list` shows, and accept the SDK licences.
  - A Gradle distribution from `services.gradle.org`, used once to generate the wrapper and then deleted.

  Put `JAVA_HOME`, `ANDROID_HOME` and the `PATH` lines in the README, not in `~/.bashrc`.

- [ ] **Step 2: Pin versions**

Pick:
- the newest stable Android Gradle Plugin that supports compileSdk 37 (`https://developer.android.com/build/releases/gradle-plugin`);
- the Kotlin and Compose compiler plugin versions it pairs with;
- the newest stable Compose BOM, `androidx.biometric`, `androidx.fragment`, `androidx.activity:activity-compose`, `kotlinx-coroutines` and JUnit 4.

Record them all in `gradle/libs.versions.toml`.

- [ ] **Step 3: Write the skeleton**

- `core`: `kotlin("jvm")` and `application`, Java and Kotlin target 17, and a JUnit test dependency.
- `app`: namespace and applicationId `io.github.ptrkhh.zkattendance`, `minSdk 26`, `compileSdk 37`, `targetSdk 37`, Compose on, `buildConfig = true`.
- Manifest:
  - permissions `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_LOCAL_NETWORK` (confirm the exact name on `https://developer.android.com/privacy-and-security/local-network-permission`) and `USE_BIOMETRIC`;
  - `<application android:allowBackup="false" android:fullBackupContent="false" android:dataExtractionRules="@xml/data_extraction_rules" android:label="Attendance">`, where the rules exclude the root domain for both `cloud-backup` and `device-transfer`.
- `MainActivity`: a `FragmentActivity` (BiometricPrompt needs it) that shows a Compose text "Attendance".
- `.gitignore`: `build/`, `.gradle/`, `local.properties`, `*.jks`, `*.keystore`, `*.csv` (except `!core/src/test/resources/sample.csv`, which holds made-up data), `.venv/`, `__pycache__/`, `.superpowers/`.
- `THIRD_PARTY_NOTICES.md`: the MIT texts of taha-rafi/php-zkteco ("Copyright (c) 2026 Taha Rafi") and coding-libs/zkteco-js ("Copyright (c) coding libs"), from their LICENSE files.

- [ ] **Step 4: Verify the build**

Run: `./gradlew :core:test :app:assembleDebug && $ANDROID_HOME/build-tools/<ver>/aapt2 dump badging app/build/outputs/apk/debug/app-debug.apk | grep -E "^package|sdkVersion|uses-permission"`
Expected: BUILD SUCCESSFUL. The output shows package `io.github.ptrkhh.zkattendance`, `sdkVersion:'26'`, `targetSdkVersion:'37'` and the four permissions.

- [ ] **Step 5: Create the repositories and commit**

```bash
cd /mnt/d/git/zk-attendance-android && git add -A && git commit -m "Android app skeleton: core and app modules, design and plan"
gh repo create ptrkhh/zk-attendance-android --private --source . --remote origin   # no --push
```

### Task 2: Port policy.js

**Files:**
- Create: `core/src/main/kotlin/io/github/ptrkhh/zkattendance/core/model/DayRow.kt`, `core/src/main/kotlin/io/github/ptrkhh/zkattendance/core/policy/Policy.kt`
- Test: `core/src/test/kotlin/io/github/ptrkhh/zkattendance/core/policy/PolicyTest.kt`, `core/src/test/kotlin/io/github/ptrkhh/zkattendance/core/RealData.kt` (CSV loader)

**Interfaces:**
- Produces (in `model`): `data class DayRow(val date: String, val uid: String, val punches: List<Int>)`. The date is `yyyy-MM-dd`; punches are seconds since midnight, sorted.
- Produces (in `policy`):
  - Constants: `STRICT = 0`, `GRACE = 300`.
  - `median(List<Int>): Double?`, `clock(Int?): String`, `spanLabel(Int?): String`.
  - `scoreDay(date, uid, punches, grace): ScoredDay` and `scoreAll(rows, grace)`.
  - `ignoredIds(rows, minDates): Set<String>`.
  - `totals(days): Totals`, `personStats(days): List<PersonStats>`, `monthly(days): List<MonthStats>`.
  - `todayView(days, today): TodayView`, `periodRange(PeriodKind, today): Pair<String, String>` with `enum class PeriodKind { THIS, LAST }`.
  - `filterDays(days, DayFilter): List<ScoredDay>` with `data class DayFilter(val from: String? = null, val through: String? = null, val uid: String? = null, val coverage: Coverage? = null, val outcome: Outcome? = null)`.
  - `enum Coverage(label)` with `"Paired"`, `"Arrival only"`, `"Departure only"`, `"Neither window"`, and `enum Outcome { LATE, LATE30, EARLY, BOTH, MET, CAP }`.

  Field names and types follow `policy.js` one to one. JS `null` becomes Kotlin `null`, and counts are `Int`. `lateMinutes`, rates and medians are `Double` or `Double?`. A uid sorts as a number when it parses as one; otherwise it sorts as a string after the numbers.

- [ ] **Step 1: Write `PolicyTest`**

Port every assertion of `/mnt/d/git/zk-attendance/test_policy.mjs` (lines 23–88) one for one, with the same values:
- 11047 punches up to `2026-11-25 09:39:53`.
- `ignoredIds(rows, 30)` is `{2, 20, 21, 35}`.
- Strict totals: ids 30, punches 10989, idDays 5447, late 427, paired 5208, early 248, metBoth 4592.
- Grace totals: late 276, early 148, metBoth 4828.
- Person 10: idDays 376, arrivalDays 371, late 49, paired 361, early 2, metBoth 313, lateMinutes 759.5, medianDeparture 72279.5.
- Month 2025-05: arrivalDays 199, late 5, paired 189, early 11.
- Every `scoreDay` boundary, the lone-person nulls, `totals([])`, the `todayView` case, the three `periodRange` cases, the `filterDays` cases, `median([3, 1, 2, 10]) == 2.5`, and the `spanLabel` and `clock` strings.

`RealData.kt` reads the CSV the way `test_policy.mjs` lines 9–25 do, from `ATTENDANCE_CSV` or the default path. Gradle runs the tests in `core/`, so resolve the default from the repo root (the parent of the test working directory). A missing file fails with a message that names both.

- [ ] **Step 2: Run it to verify it fails**

Run: `./gradlew :core:test --tests '*PolicyTest*'`
Expected: compilation failure (no `Policy.kt`).

- [ ] **Step 3: Implement `Policy.kt`**, function by function, from `/mnt/d/git/zk-attendance/static/policy.js`.

- [ ] **Step 4: Run it to verify it passes**

Run: `./gradlew :core:test --tests '*PolicyTest*'`
Expected: PASS.

- [ ] **Step 5: Commit** (`git commit -m "Port the attendance rules from policy.js with its regression checks"`)

### Task 3: Fake terminal and its check against pyzk-plus

**Files:**
- Create: `tools/fake_terminal.py` (stdlib only), `tools/test_fake_terminal.py`, `tools/requirements.txt` (`pyzk-plus==0.10.0`), `core/src/test/resources/sample.csv`

**Interfaces:**
- Produces, as a CLI: `python3 tools/fake_terminal.py --csv PATH [--host 127.0.0.1] [--port 4370] [--commkey 0] [--now "YYYY-MM-DD HH:MM:SS"] [--refuse-writes] [--refuse-feedback] [--drop-after-write] [--max-direct 1024] [--stream-chunks] [--log PATH]`.
  - The first stdout line is `listening <host>:<port>`, flushed. `--port 0` picks a free port.
  - The terminal clock is fixed at `--now`. Without `--now`, it is the computer's local time.
  - It serves one connection at a time until it is killed.
  - The log has one line per received packet: `<command> <session> <reply_id> <payload hex>`.
- Produces: `sample.csv`, with the same header as the real export (`user_id,name,timestamp,punch,punch_code,verify,verify_code`) and made-up people:
  - `1` "ALEX TAN", `2` "Maya Lee", `10` "10" (name equals ID), `11` with an empty name;
  - about 40 punches between 2026-11-02 and 2026-12-02, including late, early, arrival-only, departure-only and two punches in the same second by different users.

- [ ] **Step 1: Write `tools/test_fake_terminal.py`**

It uses pyzk-plus `ZK("127.0.0.1", port, password=k, ommit_ping=True)` against a fake started as a subprocess. It checks:
1. `get_users()` maps user_id to name as in `sample.csv`, with an empty name read as `"NN-11"`.
2. `get_attendance()` returns exactly the CSV rows as `(user_id, timestamp)`.
3. `get_time()` equals `--now`.
4. Points 1 and 2 again with `--max-direct 0`, and with `--max-direct 0 --stream-chunks`.
5. With `--commkey 123456`, `password=123456` connects and `password=0` fails.
6. `set_attendance("1", datetime(2026, 12, 2, 18, 3, 12), punch=1, status=1)` returns True, and the next `get_attendance()` contains it. With `--refuse-writes`, it is refused and not stored.
7. The log lists 1000 first and 1001 last.

It prints `fake ok`.

- [ ] **Step 2: Run it to verify it fails**

Run: `python3 -m venv .venv && .venv/bin/pip install -r tools/requirements.txt && .venv/bin/python -I tools/test_fake_terminal.py`
Expected: the fake fails to start (no file).

- [ ] **Step 3: Implement `tools/fake_terminal.py`**

Framing: `50 50 82 7d` plus the LE length. Every reply echoes the request's reply ID, with session 4242.

| Command | Reply |
|---|---|
| 1000 | 2000, or 2005 when a comm key is set |
| 1102 | 2000 when the payload equals the comm key algorithm of PHP `makeCommKey` (`ZKTeco.php:129`) for (commkey, 4242), else 2005 |
| other commands before auth | 2005 |
| 1001 | 2000, then close, also before auth |
| 201 | 2000 + 4-byte LE time (PHP `encodeTime`, `ZKTeco.php:578`) |
| 50 | 2000 + 80 bytes of 20 LE int32; [4] users, [8] records, [15] users cap 1000, [16] records cap 100000, [18] free users, [19] free records |
| 1503 (payload `<bhii`: 1, cmd, fct, ext) | blob = `<I size>` + records (cmd 9: 72-byte users `<HB8s24sIx7sx24s`; cmd 13: 40-byte records `<H24sB4sB8x` with verify, encoded time, state). If the blob is at most `--max-direct` bytes: 1501 carrying the blob. Else 2000 with the blob size at data offset 1 as 4 bytes LE. Check this against what pyzk-plus reads (`data[1:5]`) and zkteco-js `readWithBuffer` (`src/ztcp.js:320`) |
| 1504 (payload `<ii`: start, size) | that slice as one 1501. With `--stream-chunks`: 1500 with `<I size>`, then 1501 with the slice, then 2000 |
| 1502, 1013 | 2000 |
| 3001 | parse the ATT_LOG payload, store the record, 2000. `--refuse-writes`: 2001 and store nothing. `--drop-after-write`: store the record, then close the connection without replying |
| 66, 1017 | 2000, or 2001 with `--refuse-feedback` |
| anything else | 2001 |

Seed from the CSV: the state is `punch_code` and the verify type is `verify_code`. Bind only to `--host`.

- [ ] **Step 4: Run it to verify it passes**

Run: `.venv/bin/python -I tools/test_fake_terminal.py`
Expected: `fake ok`.

- [ ] **Step 5: Commit** (`git commit -m "Fake ZK terminal for tests and the emulator, checked with pyzk-plus"`)

### Task 4: Protocol codec, session and write commands

**Files:**
- Create: `core/src/main/kotlin/io/github/ptrkhh/zkattendance/core/zk/Codec.kt`, `core/src/main/kotlin/io/github/ptrkhh/zkattendance/core/zk/ZkClient.kt`
- Test: `core/src/test/kotlin/io/github/ptrkhh/zkattendance/core/zk/CodecTest.kt`, `core/src/test/kotlin/io/github/ptrkhh/zkattendance/core/zk/WriteTest.kt`, `core/src/test/kotlin/io/github/ptrkhh/zkattendance/core/zk/AckServer.kt`

**Interfaces:**
- Produces (`Codec.kt`):
  - `object Cmd` with the command numbers in this plan, plus `ACK_OK = 2000`, `ACK_ERROR = 2001`, `ACK_UNAUTH = 2005`.
  - `checksum(ByteArray): Int`, `packet(command: Int, sessionId: Int, replyId: Int, data: ByteArray): ByteArray`, `frame(packet: ByteArray): ByteArray`.
  - `encodeTime(LocalDateTime): Long` and `decodeTime(Long): LocalDateTime`.
  - `commKey(key: Int, sessionId: Int, ticks: Int = 50): ByteArray`.
- Produces (`ZkClient.kt`):
  - `class ZkClient(host: String, port: Int = 4370, commKey: Int = 0, timeoutMs: Int = 10_000, maxChunk: Int = 65472, writeAllowed: (String) -> Boolean = { true }) : Closeable`, with:
    - `connect()`;
    - `writeRecord(userId: String, state: Int, time: LocalDateTime): Boolean`, which sends 3001 and, on 2000, 1013;
    - `writeLcd(text: String): Boolean` and `testVoice(index: Int = 0): Boolean`;
    - `close()`, which sends 1001 if connected, closes the socket and never throws;
    - `internal fun command(cmd: Int, data: ByteArray = byteArrayOf()): Reply`.
  - Exceptions: `ZkAuthException`, `ZkProtocolException` and `WriteBlockedException`. `WriteBlockedException` is thrown before anything is sent.
  - `fun debugWriteGuard(host: String): Boolean` is true only for `"127.0.0.1"` and `"10.0.2.2"`.
  - `fun lcdText(userId: String, state: Int): String`.
  - `fun feedback(c: ZkClient, userId: String, state: Int): Pair<Boolean, Boolean>` returns (display, voice). Each call catches its own exception and gives false.
- Reply IDs and checksums follow PHP `createHeader` and `execCommand` (`ZKTeco.php:612-700`):
  - The reply ID starts at 65534.
  - The checksum is computed over the header carrying the current reply ID. The packet then carries that reply ID plus 1, where 65535 wraps to 0.
  - After each reply, the next packet's reply ID continues from the reply's reply ID.
  - The session ID is 0 until the CONNECT reply, then the session ID from that reply.

- [ ] **Step 1: Write the failing tests**

`AckServer` is an in-process port of `/mnt/d/git/zk-attendance/test_write.py:24-57`. It accepts connections in a loop and records (cmd, checksum, replyId, data). It answers 2000 with session 4242 and the echoed reply ID, or 2001 to 3001 when refusing, and stops after 1001.

```kotlin
// CodecTest
assertEquals(865274592L, encodeTime(LocalDateTime.of(2026, 12, 2, 18, 3, 12)))
assertEquals(LocalDateTime.of(2026, 12, 2, 18, 3, 12), decodeTime(865274592L))
assertArrayEquals(byteArrayOf(38, 127, 50, 233.toByte()), commKey(123456, 4242))
assertArrayEquals(byteArrayOf(97, 125, 50, 105), commKey(0, 4242))
// WriteTest, fresh connection to AckServer, write("10", 1, 2026-12-02T18:03:12)
assertEquals(listOf(1000, 3001, 1013, 1001), seen.map { it.cmd })
assertEquals(23650 to 1, seen[1].checksum to seen[1].replyId)
assertArrayEquals("TableName=ATT_LOG\r\nUser_PIN=10\tVerify_Type=1\tVerify_Time=2026-12-02T18:03:12\tStatus=1\tWork_Code_ID=0\u0000".toByteArray(), seen[1].data)
// refused: false, and listOf(1000, 3001, 1001)
// mark: writeRecord true, then feedback(c, "10", 1) == (true to true):
assertEquals(listOf(1000, 3001, 1013, 66, 1017, 1001), seen.map { it.cmd })
assertArrayEquals(byteArrayOf(0, 0, 0, 0x20) + "ID:10 Check-Out".toByteArray(), seen[3].data)
assertArrayEquals(byteArrayOf(0, 0, 0, 0), seen[4].data)
assertEquals("ID:12345 Check-O", lcdText("12345", 1))
// guard: ZkClient(..., writeAllowed = { false }) -> writeRecord throws WriteBlockedException; seen == [1000, 1001]
assertTrue(debugWriteGuard("127.0.0.1") && debugWriteGuard("10.0.2.2") && !debugWriteGuard("192.168.1.50"))
```

- [ ] **Step 2: Run them to verify they fail**

Run: `./gradlew :core:test --tests '*CodecTest*' --tests '*WriteTest*'`
Expected: compilation failure.

- [ ] **Step 3: Implement `Codec.kt` and `ZkClient.kt`**

Port from:
- PHP `ZKTeco.php`: `makeCommKey` :129, `encodeTime` :578, `decodeTime` :591, `checkSum`/`createHeader` :612-669, `execCommand` :684, `writeAttendanceToDevice` :1237, `testVoice` :825, `writeLCD` :861.
- zkteco-js `src/helper/utils.js`: `createTCPHeader` :75, `removeTcpHeader` :100.

`connect()` sends 1000. On 2005, it sends 1102 with `commKey(key, session)`; if that reply is not 2000, it throws `ZkAuthException`.

The voice payload is the index as 4 bytes LE.

- [ ] **Step 4: Run them to verify they pass**

Run: the same command. Expected: PASS.

- [ ] **Step 5: Commit** (`git commit -m "ZK protocol codec and write commands, byte-identical to the web version"`)

### Task 5: Reads, snapshot, zkdump and cross-check

**Files:**
- Create: `core/src/main/kotlin/io/github/ptrkhh/zkattendance/core/zk/Records.kt`, `core/src/main/kotlin/io/github/ptrkhh/zkattendance/core/model/Snapshot.kt`, `core/src/main/kotlin/io/github/ptrkhh/zkattendance/core/cli/ZkDump.kt`, `tools/pyzk_dump.py`, `tools/crosscheck.sh`
- Modify: `ZkClient.kt` (reads)
- Test: `core/src/test/kotlin/io/github/ptrkhh/zkattendance/core/zk/RecordsTest.kt`, `core/src/test/kotlin/io/github/ptrkhh/zkattendance/core/zk/ReadTest.kt`, `core/src/test/kotlin/io/github/ptrkhh/zkattendance/core/FakeTerminal.kt` (starts `../tools/fake_terminal.py` with `python3`, reads the port, exposes `commands(): List<Int>` from the log, and closes by killing the process)

**Interfaces:**
- Produces:
  - `data class Punch(val userId: String, val time: LocalDateTime)`.
  - `ZkClient.readUsers(): Map<String, String>`, `ZkClient.readAttendance(): List<Punch>`, `ZkClient.readTime(): LocalDateTime`.
  - `data class Snapshot(val terminalTime: LocalDateTime, val names: Map<String, String>, val rows: List<DayRow>)`.
  - `fun buildRows(punches: List<Punch>): List<DayRow>`, which matches `server.py` `build_payload` :64: rows sorted by (date, uid) as strings, seconds sorted.
  - `fun readSnapshot(c: ZkClient): Snapshot`, which reads users, then attendance, then time.
- The buffered read is ported from zkteco-js `readWithBuffer` (`src/ztcp.js:320`), `getUsers` :463 and `getAttendances` :517:
  - 1503 with `<bhii`: (1, 9, 5, 0) for users, (1, 13, 0, 0) for attendance.
  - A 1501 reply means the data is direct.
  - A 2000 reply gives the size at data offset 1. The client then sends 1504 `<ii` (start, min(remaining, maxChunk)) and accepts either reply style.
  - Then 1502.
  - The blob's first 4 bytes are the total size.
- Record formats:
  - Users are 72 bytes (zkteco-js `decodeUserData72`, `utils.js:128`).
  - Attendance records are 40 bytes (`decodeRecordData40`, `utils.js:152`): user_id is the 24-byte field at offset 2, and the time is 4 bytes at offset 27.
  - Strings are decoded up to the first NUL as UTF-8, with malformed bytes dropped, then trimmed. An empty name becomes `"NN-<user_id>"`, as pyzk-plus does. Other record sizes throw `ZkProtocolException("unsupported record size N")`.
- `zkdump HOST [PORT] [COMMKEY]` builds its client with `writeAllowed = { false }`. It prints `user,<id>,<name>` sorted by numeric ID, then `punch,<id>,<yyyy-MM-dd HH:mm:ss>` sorted, and nothing else. On the real terminal its output is personal data: run it there only through `crosscheck.sh`. `tools/pyzk_dump.py` prints the same format using only pyzk-plus `get_users()` and `get_attendance()`.
- `tools/crosscheck.sh HOST [PORT] [COMMKEY]`:
  - Runs both dumps into a `mktemp -d` directory, with a trap that deletes it.
  - Prints line counts and `crosscheck ok`, or `crosscheck FAILED` plus the number of differing lines.
  - Never prints names or punches.

- [ ] **Step 1: Write the failing tests**

- `RecordsTest`:
  - A hand-built 72-byte record (uid 1, name `ALEX TAN`, user_id `1`) parses to `"1" to "ALEX TAN"`.
  - An empty name parses to `"NN-11"`.
  - A 40-byte record with user_id `10` and time 865274592 parses to `Punch("10", 2026-12-02T18:03:12)`.
  - `buildRows` on punches (`"10"` at 2026-12-02 08:54:26 and 18:26:18, `"3"` at 2026-12-01 09:00:01) gives `[("2026-12-01", "3", [32401]), ("2026-12-02", "10", [32066, 66378])]`.
- `ReadTest`, with a fake on `sample.csv` and `--now "2026-12-02 18:03:12"`:
  - `readUsers()` equals the CSV's map with the NN rule, `readAttendance()` equals the CSV rows, and `readTime()` equals now.
  - `smallChunks`: `--max-direct 0` with `maxChunk = 64`. The same results, and the log holds at least two 1504.
  - `streamChunks`: `--max-direct 0 --stream-chunks`. The same results.
  - `commKey`: the fake has `--commkey 123456`. The client with 123456 reads; the client with 0 throws `ZkAuthException`.
  - The fake log of a read session holds only 1000, 1102, 1503, 1504, 1502, 201 and 1001.

- [ ] **Step 2: Run them to verify they fail**

Run: `./gradlew :core:test --tests '*RecordsTest*' --tests '*ReadTest*'`. Expected: compilation failure.

- [ ] **Step 3: Implement the reads, `Snapshot.kt`, `ZkDump.kt`, `pyzk_dump.py` and `crosscheck.sh`.**

- [ ] **Step 4: Run them to verify they pass**

Run: the same command. Expected: PASS.

- [ ] **Step 5: Cross-check on the fake with the real data**

Run: `python3 tools/fake_terminal.py --csv "$ATTENDANCE_CSV" --port 4380 & sleep 1; time tools/crosscheck.sh 127.0.0.1 4380; kill %1`
Expected: `crosscheck ok`, and the Kotlin read takes under 10 s.

- [ ] **Step 6: Read-only cross-check on the real terminal (allowed by the user)**

Run: `tools/crosscheck.sh 192.168.1.50 4370 0`
Expected: `crosscheck ok`. Both tools send only read commands, and the temporary directory is deleted.

If the terminal uses another record size, add that format in this task, ported from zkteco-js `decodeRecordData16`/`decodeUserData28`, add a `RecordsTest` case, and rerun.

- [ ] **Step 7: Commit** (`git commit -m "Read users, attendance and time with the buffered read; zkdump and pyzk-plus cross-check"`)

### Task 6: Scanner

**Files:**
- Create: `core/src/main/kotlin/io/github/ptrkhh/zkattendance/core/scan/Scanner.kt`
- Test: `core/src/test/kotlin/io/github/ptrkhh/zkattendance/core/scan/ScannerTest.kt`

**Interfaces:**
- Produces:
  - `fun hostsToScan(address: String, prefixLength: Int): List<String>`. It covers the network of `max(prefixLength, 24)` that holds `address`, without the network address, the broadcast address or `address` itself, in ascending order. A /31 or /32 gives an empty list.
  - `fun probe(host: String, port: Int = 4370, connectTimeoutMs: Int = 400, replyTimeoutMs: Int = 1000): Boolean`. It sends 1000 and reads one reply. The result is true when the reply is 2000 or 2005. In both cases it then sends 1001 (it need not read that reply) and closes, as the spec says. It never throws.
  - `suspend fun scan(hosts: List<String>, port: Int = 4370, parallelism: Int = 64, onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }): List<String>`, which returns the hosts found in ascending order.

- [ ] **Step 1: Write the failing tests**

```kotlin
assertEquals(253, hostsToScan("192.168.1.37", 24).size)            // .1..254 without .37
assertTrue("10.0.2.2" in hostsToScan("10.0.2.16", 24))
assertEquals((1..254).map { "172.16.5.$it" } - "172.16.5.9", hostsToScan("172.16.5.9", 16))
assertEquals((129..254).map { "192.168.1.$it" } - "192.168.1.130", hostsToScan("192.168.1.130", 25))
assertEquals(emptyList<String>(), hostsToScan("10.0.0.1", 32))
```

- `probe` against the fake gives true, and the fake log is exactly [1000, 1001].
- `probeFindsTerminalWithCommKey`: a fake with `--commkey 123456` gives true.
- A closed port gives false in under 1.5 s.
- A server that accepts but never answers gives false in under `replyTimeoutMs` + 500 ms.
- `scan(listOf("127.0.0.1", "127.0.0.2", "127.0.0.3"), fakePort)` gives `["127.0.0.1"]`, and the last progress call is (3, 3).
- `realTerminalProbe` runs only when `ZK_REAL_HOST` is set: `probe(System.getenv("ZK_REAL_HOST"))` is true.

- [ ] **Step 2: Run them to verify they fail**, with `./gradlew :core:test --tests '*ScannerTest*'`.

- [ ] **Step 3: Implement `Scanner.kt`**, using coroutines with a `Semaphore(parallelism)` on `Dispatchers.IO`.

- [ ] **Step 4: Run them to verify they pass, then run the read-only real probe once**

Run: `./gradlew :core:test --tests '*ScannerTest*' && ZK_REAL_HOST=192.168.1.50 ./gradlew :core:test --tests '*ScannerTest.realTerminalProbe*'`
Expected: PASS. The real terminal receives connect and exit only.

- [ ] **Step 5: Commit** (`git commit -m "LAN scanner: /24 around the phone, read-only ZK hello"`)

### Task 7: Danger zone rules and write session

**Files:**
- Create: `core/src/main/kotlin/io/github/ptrkhh/zkattendance/core/danger/Danger.kt`
- Test: `core/src/test/kotlin/io/github/ptrkhh/zkattendance/core/danger/DangerTest.kt`

**Interfaces:**
- Produces:
  - `enum class Method { WRITE, MARK }`.
  - `sealed interface TimeChoice` with `Now`, `Ago(value: Int, unit: ChronoUnit)` (MINUTES or HOURS) and `At(time: LocalDateTime)`.
  - `data class PunchForm(val userId: String, val state: Int, val time: TimeChoice, val method: Method)`.
  - `class InvalidPunch(message: String) : Exception(message)`.
  - `fun resolveTime(choice: TimeChoice, terminalNow: LocalDateTime): Pair<LocalDateTime, Boolean>`, which returns the time and whether it resolves at write.
  - `fun validate(form: PunchForm, names: Map<String, String>, punches: List<Punch>, terminalNow: LocalDateTime): Pair<LocalDateTime, Boolean>`.
  - `data class Review(val timestamp: LocalDateTime, val resolvesAtWrite: Boolean, val punchesThatDay: List<String>, val terminalTime: LocalDateTime)`. `punchesThatDay` holds `HH:mm:ss` strings in time order.
  - `fun review(open: () -> ZkClient, form: PunchForm): Review`. It throws `InvalidPunch` when validation fails, and the client's exception when the terminal fails.
  - In `review` and `write`, `open` returns a new client that is not connected yet. The function connects it and always closes it.
  - `sealed interface WriteOutcome` with:
    - `Invalid(message)`;
    - `NotWritten(reason)`, when the connect failed (`"terminal unreachable (<ExceptionType>)"`) or the write was blocked;
    - `Unknown(reason)`, for any failure after connect;
    - `Done(acknowledged: Boolean, timestamp: LocalDateTime, display: Boolean?, voice: Boolean?, readbackMatches: Int?, readbackError: String?)`.
  - `fun write(open: () -> ZkClient, form: PunchForm): WriteOutcome`.
- `write()` mirrors `server.py` `mark()` :223-260, without the password:
  - Session 1: connect; read users, attendance and time; validate; `writeRecord`; `feedback` only if MARK and acknowledged; close.
  - Session 2: read the attendance back and count the punches with the same user ID and time.
  - A `WriteBlockedException` becomes `NotWritten("debug builds write only to 127.0.0.1 or 10.0.2.2")`.
- Error messages are copied from `server.py` :167-198: `unknown user`, `state must be 0 or 1`, `ago needs a positive whole number and unit minutes or hours`, `ago value is too large`, `time is later than the terminal clock`, `this punch already exists on the terminal`.
- The terminal time code holds only years 2000–2099:
  - An `Ago` that resolves before year 2000 gives `ago value is too large`.
  - An `At` outside 2000–2099 gives `time must be between 2000 and 2099`.

- [ ] **Step 1: Write the failing tests**

Port `test_server.py` `test_resolve_time` :174 and `test_validate_rules` :186 to typed inputs. Use the same times, the +60 s boundary, the duplicate, the unknown user, state 2, and ago values 0, −5 and 99999999 hours.

Against a fake on `sample.csv` with `--now "2026-12-02 18:03:12"`:
- WRITE at `2026-12-02 18:00:00` for `"1"` gives `Done(true, …, display = null, voice = null, readbackMatches = 1, readbackError = null)`. The log has 3001 and 1013, and no 66 or 1017.
- MARK gives `display = true` and `voice = true`. The log holds `…, 3001, 1013, 66, 1017, 1001`.
- MARK with `--refuse-writes` gives `acknowledged = false`, display and voice null, `readbackMatches = 0`, and no 66 or 1017 in the log.
- MARK with `--refuse-feedback` gives `acknowledged = true`, `display = false`, `voice = false`, `readbackMatches = 1`.
- A duplicate gives `Invalid("this punch already exists on the terminal")` and no 3001.
- No fake running gives `NotWritten`.
- `writeAllowed = { false }` gives `NotWritten` and no 3001.
- `--drop-after-write` gives `Unknown`.
- `review` returns that day's punches. The midnight case mirrors `test_review_crosses_midnight` :201: ago 30 minutes from `00:10` falls on the previous day.

- [ ] **Step 2: Run them to verify they fail**, with `./gradlew :core:test --tests '*DangerTest*'`.

- [ ] **Step 3: Implement `Danger.kt`.**

- [ ] **Step 4: Run them to verify they pass**, with the same command.

- [ ] **Step 5: Commit** (`git commit -m "Danger zone rules and write session with readback, as in the web server"`)

### Task 8: App data layer, shell and terminal connection screen

**Files:**
- Create, under `app/src/main/kotlin/io/github/ptrkhh/zkattendance/`:
  - `data/Settings.kt`, `data/SavedData.kt`, `data/Repository.kt`;
  - `net/NetworkInfo.kt`;
  - `ui/AppShell.kt`, `ui/connection/ConnectionScreen.kt`.
- Modify: `MainActivity.kt`, `app/build.gradle.kts` (`testImplementation` of `org.json:json`)
- Test, under `app/src/test/kotlin/io/github/ptrkhh/zkattendance/`: `data/SavedDataTest.kt`, `data/RepositoryTest.kt`

**Interfaces:**
- Consumes: `readSnapshot`, `ZkClient`, `debugWriteGuard`, `hostsToScan`, `scan`, `probe` (Tasks 4–6).
- Produces:
  - `Settings(context)`: `host: String?`, `port` (4370), `commKey` (0), `grace` (0), `hideMin` (30). Stored in SharedPreferences `"settings"`.
  - `data class Saved(val snapshot: Snapshot, val downloadedAtMillis: Long)`.
  - `SavedData(dir: File)`:
    - `save(Saved)` writes `attendance.json.tmp`, then renames it over `attendance.json`.
    - `load(): Saved?` ignores a leftover `.tmp`.
    - `forget()`.
    - JSON shape: `{"downloaded_at": <ms>, "terminal_time": "yyyy-MM-dd HH:mm:ss", "names": {…}, "rows": [[date, uid, [secs…]]]}`.
  - `Repository(saved: SavedData, read: suspend () -> Snapshot, clock: () -> Long)`:
    - `state: StateFlow<AppState>`, where `AppState(saved: Saved?, status: Status)` and `Status` is `Loading`, `Updated(atMillis)`, `Offline(error: String?)` or `NoTerminal`.
    - `suspend fun refresh()`.
    - `suspend fun <T> withTerminal(block: suspend () -> T): T`.
    - One `Mutex` covers every terminal session, including scan, review and write.
  - `fun currentIpv4(context): Pair<String, Int>?` returns (address, prefix) for the active Wi-Fi or Ethernet network, else null.
- Clients built by the app pass `writeAllowed = if (BuildConfig.DEBUG) ::debugWriteGuard else { _ -> true }`.

- [ ] **Step 1: Write the failing tests**

- `SavedDataTest` (temp dir):
  - A round trip returns an equal value.
  - After `forget()`, `load()` gives null.
  - `partialTmpFileIsIgnored`: a junk `attendance.json.tmp` next to a good file leaves `load()` equal to the good file.
- `RepositoryTest`:
  - `failedRefreshKeepsSavedData`: `read` throws `IOException("unreachable")`. `state.saved` stays as it was, the status is `Offline("unreachable")`, and the file is unchanged.
  - A successful refresh saves the snapshot, and the status is `Updated(clock())`.

- [ ] **Step 2: Run them to verify they fail**, with `./gradlew :app:testDebugUnitTest`.

- [ ] **Step 3: Implement the data layer**

`Repository.refresh()` runs `read` on `Dispatchers.IO` under the mutex.

- [ ] **Step 4: Implement the shell and the connection screen** (spec "Screens" and "Terminal connection")

`AppShell`:
- Top bar: "Attendance", then the status:
  - "Updated N min ago";
  - "Reading terminal…" while reading;
  - an amber strip "Offline · showing data from 14 Dec, 17:42", using the `downloaded_at` time.
- Then refresh, the Strict / 5-min grace switch, and the ⋮ menu: Hide people, How the numbers work, Terminal connection, Write a punch.
- Window width below 600 dp: `NavigationBar` with Today, Overview, Trend, Records. Otherwise `NavigationRail` with Dashboard and Records. Measure the width with `BoxWithConstraints` at the root, with no adaptive library. The destinations are placeholders until Task 9.

`MainActivity`:
- With no saved host, open the connection screen.
- On each `ON_START` with a host, call `refresh()`.
- On API 37 and later, request the local network permission before any scan or refresh. Below API 37, skip the request.

`ConnectionScreen`:
- Scans `hostsToScan(currentIpv4())` on open, showing "Checking this Wi-Fi (192.168.1.x)… 87 of 254".
- Lists what it finds with "Use this terminal". "Scan again" repeats the scan.
- Manual form: address, port 4370, comm key 0. "Connect" connects, authenticates and exits before it saves, and shows the error on failure.
- When `currentIpv4()` is null: "This phone is not on Wi-Fi. Join the office Wi-Fi, or enter the address."
- When the permission is denied, explain that it is needed to reach the terminal on the Wi-Fi. Saved data still shows.
- Shows "Saved data: from <time>" with a "Forget data" button.

- [ ] **Step 5: Run the tests and build**

Run: `./gradlew :app:testDebugUnitTest :app:assembleDebug`
Expected: PASS and BUILD SUCCESSFUL.

- [ ] **Step 6: Commit** (`git commit -m "App shell, saved data, settings and terminal connection screen"`)

### Task 9: Statistics screens

**Files:**
- Create, under `app/src/main/kotlin/io/github/ptrkhh/zkattendance/`:
  - `ui/theme/Theme.kt`, plus `app/src/main/res/font/instrument_sans.ttf` (the variable TTF `InstrumentSans[wdth,wght].ttf` from `github.com/google/fonts/tree/main/ofl/instrumentsans`), with its OFL text added to `THIRD_PARTY_NOTICES.md`;
  - `ui/Format.kt`, `ui/Stats.kt`;
  - `ui/today/TodayScreen.kt`, `ui/overview/OverviewScreen.kt`, `ui/trend/TrendScreen.kt`, `ui/records/RecordsScreen.kt`, `ui/rules/RulesScreen.kt`;
  - `ui/menu/HidePeopleDialog.kt`, `ui/dashboard/DashboardScreen.kt`.
- Test: `app/src/test/kotlin/io/github/ptrkhh/zkattendance/ui/FormatTest.kt`

**Interfaces:**
- Consumes: the `policy` functions (Task 2), `AppState` and `Settings` (Task 8).
- Produces:
  - `fun terminalNow(saved: Saved, nowMillis: Long): LocalDateTime`, which is `terminal_time` plus (`nowMillis` − `downloaded_at`).
  - `class StatsModel`, built from (`saved`, `grace`, `hideMin`, `terminalNow`). It holds the kept rows, the ignored IDs, the scored days, today, and the Today, Overview, Trend and Records inputs.
  - Formatting ported from `index.html` :198-235: `pct`, `num`, `hm`, `hms`, `span`, `mins`, `rangeText`, `lateLabel` (JS `late`), `earlyLabel` (JS `early`), `titleCase` (JS `tc`), `nameOf`, the `who`/`plain` labels and the `byName` order.

- [ ] **Step 1: Write `FormatTest`**

```kotlin
assertEquals("9.6%", pct(0.0962)); assertEquals("0%", pct(0.0)); assertEquals("—", pct(null))
assertEquals("45 min", mins(45.2)); assertEquals("1h 15m", mins(75.0))
assertEquals("Late <1 min", lateLabel(59)); assertEquals("Late 1 min", lateLabel(61))
assertEquals("Left <1 min early", earlyLabel(allowed = 64800, departure = 64741))
assertEquals("Left 4 min early", earlyLabel(allowed = 64800, departure = 64560))
assertEquals("Jane Doe", titleCase("JANE DOE")); assertEquals("O'Neil-Smith", titleCase("O'NEIL-SMITH"))
assertNull(nameOf(mapOf("12" to "12"), "12")); assertEquals("Jane doe", nameOf(mapOf("6" to "Jane doe"), "6"))
assertEquals("1–15 Dec 2026", rangeText("2026-12-01", "2026-12-15"))
assertEquals("20 Nov – 15 Dec 2026", rangeText("2026-11-20", "2026-12-15"))
assertEquals("20 Dec 2025 – 5 Jan 2026", rangeText("2025-12-20", "2026-01-05"))
// terminalNowCrossesMidnight: terminal_time "2026-12-02 23:59:00", downloaded 120 s ago
assertEquals(LocalDateTime.of(2026, 12, 3, 0, 1, 0), terminalNow(saved, saved.downloadedAtMillis + 120_000))
```

- [ ] **Step 2: Run it to verify it fails**, with `./gradlew :app:testDebugUnitTest --tests '*FormatTest*'`.

- [ ] **Step 3: Implement `Format.kt`, `Stats.kt` and `Theme.kt`**

Light and dark colors come from the Global Constraints. Use tabular figures (`fontFeatureSettings = "tnum"`) for numbers, times and axes.

- [ ] **Step 4: Implement the screens**

Behavior and wording follow the web page; the visual rules follow the UI design spec (`/mnt/d/git/zk-attendance/docs/superpowers/specs/2026-12-03-ui-redesign-design.md`, "Statistics page"):

| Screen | Web source | Notes |
|---|---|---|
| Today | `renderToday` :310 | Board on a `Canvas`, legend, "Not in yet" list |
| Overview | `renderPeriod` :404 | This month / Last month / Custom, five figures, per-person table with grouped columns and a sticky name column. Tapping a name opens Records for that person and period |
| Trend | `renderTrend` :458 | `Canvas` chart, partial months dotted and hollow, "Show as table" |
| Records | `renderExplorerFilters` :555, `renderExplorer` :561 | Filters, 35 per page, "1–35 of 5,509" |
| Rules | `renderRules` :591 | |
| Hidden-people line | `renderIgnored` :300 | |

Layout:
- `DashboardScreen` shows Today, Overview and Trend: two columns at 840 dp or wider, else one column. It is used on the rail's Dashboard destination.
- The phone tabs show one screen each.

Settings:
- Grace and the hide threshold come from `Settings`, with defaults strict and 30. Changing them recomputes without a terminal read.

- [ ] **Step 5: Run the tests and build**

Run: `./gradlew :app:testDebugUnitTest :app:assembleDebug`. Expected: PASS and BUILD SUCCESSFUL.

- [ ] **Step 6: Commit** (`git commit -m "Statistics screens for phone and tablet"`)

### Task 10: Danger zone screen

**Files:**
- Create, under `app/src/main/kotlin/io/github/ptrkhh/zkattendance/`: `ui/danger/DangerState.kt`, `ui/danger/DangerScreen.kt`, `auth/ScreenLock.kt`
- Test: `app/src/test/kotlin/io/github/ptrkhh/zkattendance/ui/danger/DangerStateTest.kt`

**Interfaces:**
- Consumes: `review`, `write`, `PunchForm`, `Review`, `WriteOutcome`, `InvalidPunch` (Task 7), and `Repository.withTerminal`, `Repository.refresh` (Task 8).
- Produces: `data class DangerState`, a pure reducer. Each method returns a new state.
  - Fields: `draft: Draft` (every field nullable), `reviewed: PunchForm?`, `receipt: Review?`, `writing: PunchForm?`, `busy: Boolean`, `message: Message?` (text, plus ok or bad). `val canWrite = reviewed != null && !busy`.
  - `edit(draft)` sets the draft and clears `reviewed` and `receipt`.
  - `reviewStarted()` sets `busy` and clears `reviewed`, `receipt` and `message`.
  - `reviewDone(submitted, review)` clears `busy`. Only when `draft.toForm() == submitted` does it set `receipt = review` and `reviewed = submitted`.
  - `reviewFailed(text)` clears `busy` and shows `"Review failed: <text>."`. `text` is the `InvalidPunch` message, or `"terminal unreachable: <reason>"`.
  - `writeTapped()` does nothing unless `canWrite`. Otherwise it sets `busy` while the screen lock prompt is open.
  - `authCancelled()` clears `busy`. `reviewed` and `receipt` stay, so Write is enabled again.
  - `authPassed()` moves `reviewed` to `writing`. `busy` stays set.
  - `writeDone(outcome)` clears `busy`, `writing` and `receipt`, and builds `message`. The MARK suffix depends on `writing.method`.
- Messages, from `danger.html` :181 and :205-221, with app wording for the AFTER sentence. `stamp` follows `danger.html:108-109`: `"Wednesday, 2 December 2026 at 18:03:12"`, as Chrome renders it.
  - `AFTER` = `" Before trying again, refresh from the terminal, or review again."`
  - Done with a readback error, acknowledged: `"The terminal acknowledged the write for <stamp>, but the readback failed (<err>)." + AFTER`
  - Done with a readback error, not acknowledged: `"The terminal did not acknowledge the write for <stamp>, and the readback failed (<err>)." + AFTER`
  - Done, not acknowledged: `"The terminal did not acknowledge the write. Readback found <n> matching record(s)." + AFTER`
  - Done, readback not 1: `"Acknowledged, but the readback found <n> matching records." + AFTER`
  - Done, OK: `"Punch written for <stamp>. The terminal confirmed it: 1 matching record on readback."`
  - Unknown: `"The write outcome is unknown (<reason>). The punch may or may not be stored." + AFTER`
  - NotWritten: `"Nothing was written: <reason>."`
  - Invalid: the message with a capital first letter, plus `"."`
  - MARK suffix:
    - when display and voice are both null: `" The terminal screen and voice were not used, because the write was not acknowledged."`;
    - otherwise: `" Terminal screen: shown|failed. Voice: played|failed."`.

- [ ] **Step 1: Write `DangerStateTest`**

Cover every rule above. Every message must match exactly, including both MARK suffixes. A second `writeTapped()` while busy changes nothing. After `authCancelled()`, `canWrite` is true. A `reviewDone` for a form that was edited while the review ran leaves `reviewed` null.

- [ ] **Step 2: Run it to verify it fails**, with `./gradlew :app:testDebugUnitTest --tests '*DangerStateTest*'`.

- [ ] **Step 3: Implement `DangerState.kt`, `ScreenLock.kt` and `DangerScreen.kt`**

`ScreenLock`:
- When `KeyguardManager.isDeviceSecure` is false, block writes with "Set a screen lock in Android settings to write punches."
- Otherwise, show a `BiometricPrompt` with `BIOMETRIC_WEAK or DEVICE_CREDENTIAL`, titled "Write a permanent punch", with the subtitle `<person> · <Check-in|Check-out> · <Write record|Mark attendance>`.

`DangerScreen` follows the web page's three steps and red accent:
- Person list sorted by name (`byName`), with no default.
- Time: Now, Earlier (minutes or hours), or Exact time (date and time pickers, to the second).
- Method radios with no default. Hints: "Writes the record only." and "Writes the record, then the terminal shows the ID and type on its screen and says “Thank you”."
- The receipt shows the person, type, method, resolved time, terminal address, and that day's punches with the new one in red.
- Review and Write each run under `withTerminal` on `Dispatchers.IO`.
- After a `Done` or `Unknown` outcome, call `repository.refresh()`, so the statistics include the new punch.

- [ ] **Step 4: Run the tests and build**

Run: `./gradlew :app:testDebugUnitTest :app:assembleDebug`. Expected: PASS and BUILD SUCCESSFUL.

- [ ] **Step 5: Commit** (`git commit -m "Danger zone: review, screen lock, Write record or Mark attendance"`)

### Task 11: Emulator smoke test, release build and README

**Files:**
- Modify: `app/build.gradle.kts` (release signing from `~/.gradle/gradle.properties`, keys `ZK_RELEASE_STORE_FILE`, `ZK_RELEASE_STORE_PASSWORD`, `ZK_RELEASE_KEY_ALIAS`, `ZK_RELEASE_KEY_PASSWORD`; a missing key skips signing instead of failing), `README.md`

- [ ] **Step 1: User step: KVM access**

Ask the user to run `sudo usermod -aG kvm p`, then `wsl --shutdown` from Windows, then reopen. Verify with `id | grep -c kvm` (expected `1`) and `test -r /dev/kvm -a -w /dev/kvm && echo ok`.

- [ ] **Step 2: Emulators**

Install `emulator` and an API 37 x86_64 Google APIs system image with `sdkmanager` (the newest API level available, if 37 has none yet). Create two AVDs, a phone (`pixel_8`) and a tablet (`pixel_tablet`). Run each headless (`-no-window -no-audio -gpu swiftshader_indirect`).

- [ ] **Step 3: Smoke test against the fake**

Run `python3 tools/fake_terminal.py --csv core/src/test/resources/sample.csv --port 4370 --log /tmp/…/fake.log`. Use the made-up data, so screenshots hold no personal data. Then install the debug APK and run these checks with `adb`. Keep the screenshots in the session scratchpad.
1. The first open shows the connection screen. If `adb shell ip addr show wlan0` is in 10.0.2.0/24, the scan lists `10.0.2.2`; otherwise use the manual form with `10.0.2.2`.
2. Data loads. Each phone tab renders. The tablet shows the rail and the two-column dashboard in landscape, and one column in portrait.
3. Stop the fake and refresh: the amber offline strip appears and the data stays. Restart the fake.
4. Set a PIN (`adb shell locksettings set-pin 1234`). Write with "Write record", then with "Mark attendance", passing the prompt with the PIN. Each result shows a readback of 1. The fake log holds 66 and 1017 only after the Mark write.
5. Clear the PIN (`adb shell locksettings clear --old 1234`): writes are blocked with the screen-lock message.
6. No crash in `adb logcat -b crash`. `adb logcat` holds no names from `sample.csv`.

Then time a load with a fake seeded from `$ATTENDANCE_CSV` (expected under 15 s), and take no screenshots of it.

- [ ] **Step 4: Release APK**

Create the keystore with `keytool` at `~/.android-keys/zk-attendance-release.jks` (outside the repo). Generate its password with `openssl rand -base64 24` straight into the properties file, and never print it. Put the four properties in `~/.gradle/gradle.properties` (mode 600). Run `./gradlew :app:assembleRelease`, then `apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk`. Tell the user where the keystore and password are, and that losing them means future updates need an uninstall first.

- [ ] **Step 5: README**

Cover:
- install (sideload), first run, the permission, the screen lock requirement;
- the read-only and no-punch development rule;
- toolchain setup, tests (`./gradlew :core:test :app:testDebugUnitTest`, `.venv/bin/python -I tools/test_fake_terminal.py`);
- the fake terminal, `tools/crosscheck.sh`, and the release signing locations.

- [ ] **Step 6: Commit** (`git commit -m "Emulator-checked build, release signing outside the repo, README"`)
