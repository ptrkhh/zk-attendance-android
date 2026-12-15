package io.github.ptrkhh.zkattendance.ui

import io.github.ptrkhh.zkattendance.core.model.Snapshot
import io.github.ptrkhh.zkattendance.data.Saved
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

/** The formatting of index.html lines 198-235, with its expected strings. */
class FormatTest {
    @Test
    fun percentAndNumbers() {
        assertEquals("9.6%", pct(0.0962)); assertEquals("0%", pct(0.0)); assertEquals("—", pct(null))
        assertEquals("100.0%", pct(1.0)); assertEquals("—", pct(Double.NaN))
        assertEquals("100.5%", pct(1.005)); assertEquals("0.1%", pct(0.0005))
        // JS toFixed rounds the exact binary value: 0.35 is a hair below the tie, 0.45 a hair above, 0.25 is a tie
        assertEquals("0.3", fixed1(0.35)); assertEquals("0.5", fixed1(0.45)); assertEquals("0.3", fixed1(0.25))
        assertEquals("12", num(12.04)); assertEquals("12.5", num(12.46)); assertEquals("—", num(null)); assertEquals("0", num(0.0))
        assertEquals("5,509", int(5509)); assertEquals("0", int(0))
    }

    @Test
    fun times() {
        assertEquals("08:05", hm(29_100)); assertEquals("—", hm(null))
        assertEquals("08:05:09", hms(29_109)); assertEquals("—", hms(null))
        assertEquals("9h 05m", span(32_700)); assertEquals("—", span(null))
    }

    @Test
    fun minutes() {
        assertEquals("45 min", mins(45.2)); assertEquals("1h 15m", mins(75.0))
        assertEquals("0 min", mins(0.0)); assertEquals("1h 00m", mins(59.5)); assertEquals("2h 05m", mins(125.0))
    }

    @Test
    fun lateAndEarlyLabels() {
        assertEquals("Late <1 min", lateLabel(59)); assertEquals("Late 1 min", lateLabel(61))
        assertEquals("Left <1 min early", earlyLabel(allowed = 64800, departure = 64741))
        assertEquals("Left 4 min early", earlyLabel(allowed = 64800, departure = 64560))
    }

    @Test
    fun names() {
        assertEquals("Jane Doe", titleCase("JANE DOE")); assertEquals("O'Neil-Smith", titleCase("O'NEIL-SMITH"))
        assertNull(nameOf(mapOf("12" to "12"), "12")); assertEquals("Jane doe", nameOf(mapOf("6" to "Jane doe"), "6"))
        assertEquals("Ayu Test", nameOf(mapOf("1" to "AYU TEST"), "1"))
        assertNull(nameOf(mapOf("7" to ""), "7")); assertNull(nameOf(emptyMap(), "8"))
        val names = mapOf("1" to "AYU TEST", "2" to "Budi Sample", "3" to "3")
        assertEquals("Ayu Test (#1)", plain(names, "1")); assertEquals("ID 3", plain(names, "3"))
        assertEquals("Ayu Test" to "#1", who(names, "1")); assertEquals("ID 3" to null, who(names, "3"))
    }

    @Test
    fun byNameOrder() {
        val names = mapOf("1" to "ZED TEST", "2" to "amy sample", "3" to "BEN SAMPLE", "10" to "10", "9" to "")
        // named people by name regardless of case, then the unnamed by zero-padded ID
        assertEquals(listOf("2", "3", "1", "9", "10"), listOf("10", "1", "9", "3", "2").sortedWith(byName(names)))
    }

    @Test
    fun ranges() {
        assertEquals("1–15 Dec 2026", rangeText("2026-12-01", "2026-12-15"))
        assertEquals("20 Nov – 15 Dec 2026", rangeText("2026-11-20", "2026-12-15"))
        assertEquals("20 Dec 2025 – 5 Jan 2026", rangeText("2025-12-20", "2026-01-05"))
        assertEquals("15 Dec 2026", rangeText("2026-12-15", "2026-12-15"))
        assertEquals("5 Sep 2026", rangeText("2026-09-05", "2026-09-05"))
        assertEquals("Tuesday 15 December", fmtDay("2026-12-15")); assertEquals("Tue", fmtWeekday("2026-12-15"))
        assertEquals("December 2026", fmtMonthYear("2026-12")); assertEquals("Sep", fmtMonth("2026-09")) // fixed English names: en-GB in a browser says "Sept", Android ICU versions differ
    }

    @Test
    fun terminalNowCrossesMidnight() {
        val saved = Saved(Snapshot(LocalDateTime.of(2026, 12, 2, 23, 59, 0), emptyMap(), emptyList()), 1_765_000_000_000L)
        assertEquals(LocalDateTime.of(2026, 12, 3, 0, 1, 0), terminalNow(saved, saved.downloadedAtMillis + 120_000))
        assertEquals(saved.snapshot.terminalTime, terminalNow(saved, saved.downloadedAtMillis))
        // a phone clock set back never moves the terminal clock back
        assertEquals(saved.snapshot.terminalTime, terminalNow(saved, saved.downloadedAtMillis - 5_000))
    }
}
