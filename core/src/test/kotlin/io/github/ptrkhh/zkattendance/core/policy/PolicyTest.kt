package io.github.ptrkhh.zkattendance.core.policy

import io.github.ptrkhh.zkattendance.core.RealData
import io.github.ptrkhh.zkattendance.core.model.DayRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ports test_policy.mjs one for one. The real-data methods read the exported log (see RealData). */
class PolicyTest {
    private fun row(date: String, uid: String, vararg punches: Int) = DayRow(date, uid, punches.toList())

    // --- real data (test_policy.mjs lines 23-41 and 72-83) ---

    @Test
    fun realDataStatistics() {
        val data = RealData.load()
        assertEquals(11047, data.punchCount)
        val rows = data.rows

        val ign = ignoredIds(rows, 30)
        assertEquals(setOf("2", "20", "21", "35"), ign)
        assertEquals(0, ignoredIds(rows, 0).size)
        val kept = rows.filter { it.uid !in ign }
        val strict = scoreAll(kept, STRICT)
        val grace = scoreAll(kept, GRACE)

        val t = totals(strict)
        assertEquals(30, t.ids)
        assertEquals(10989, t.punches)
        assertEquals(5447, t.idDays)
        assertEquals(427, t.late)
        assertEquals(5208, t.paired)
        assertEquals(248, t.early)
        assertEquals(4592, t.metBoth)
        val g = totals(grace)
        assertEquals(276, g.late)
        assertEquals(148, g.early)
        assertEquals(4828, g.metBoth)

        val p10 = personStats(strict).first { it.uid == "10" }
        assertEquals(376, p10.idDays)
        assertEquals(371, p10.arrivalDays)
        assertEquals(49, p10.late)
        assertEquals(361, p10.paired)
        assertEquals(2, p10.early)
        assertEquals(313, p10.metBoth)
        assertEquals(759.5, p10.lateMinutes, 0.0)
        assertEquals(72279.5, p10.medianDeparture!!, 0.0)

        val may = monthly(strict).first { it.month == "2025-05" }
        assertEquals(199, may.arrivalDays)
        assertEquals(5, may.late)
        assertEquals(189, may.paired)
        assertEquals(11, may.early)
    }

    @Test
    fun realDataFilterDays() {
        val rows = RealData.load().rows
        val ign = ignoredIds(rows, 30)
        val strict = scoreAll(rows.filter { it.uid !in ign }, STRICT)

        assertEquals("2026-11-25", filterDays(strict, DayFilter())[0].date)
        assertTrue(filterDays(strict, DayFilter(outcome = Outcome.LATE30)).all { r -> r.arrival.let { it != null && it >= 34200 } })
        assertTrue(
            filterDays(strict, DayFilter(from = "2026-11-24", through = "2026-11-24")).all { it.date == "2026-11-24" },
        )
        val oc = { k: Outcome -> filterDays(strict, DayFilter(outcome = k)) }
        for (k in Outcome.entries) assertTrue(k.name, oc(k).isNotEmpty())
        assertTrue(oc(Outcome.LATE).all { it.late })
        assertTrue(oc(Outcome.EARLY).all { it.early })
        assertTrue(oc(Outcome.BOTH).all { it.late && it.early })
        assertTrue(oc(Outcome.MET).all { it.paired && !it.late && !it.early })
        assertEquals(4592, oc(Outcome.MET).size)
        assertTrue(oc(Outcome.CAP).all { it.underNine })
    }

    // --- scoreDay boundaries (lines 43-56) ---

    private fun d(vararg punches: Int, grace: Int = STRICT) = scoreDay("2026-01-05", "1", punches.toList(), grace)

    @Test
    fun scoreDayBoundaries() {
        assertFalse(d(32400, 64800).late)
        assertEquals(1, d(32401, 64800).lateSeconds)
        assertFalse(d(32700, 64800, grace = GRACE).late)
        assertEquals(1, d(32701, 64800, grace = GRACE).lateSeconds)
        assertFalse(d(28800, 61200).early)
        assertTrue(d(28800, 61199).early)
        assertFalse(d(28800, 60900, grace = GRACE).early)
        assertTrue(d(28800, 60899, grace = GRACE).early)
        assertEquals(64800, d(34200, 64800).target)
        assertFalse(d(34200, 64800).early)
        assertNull(d(43200).arrival)
        assertNull(d(54000).departure)
        assertEquals("Neither window", d(43200).coverage.label)
    }

    // --- lone person and empty totals (lines 58-61) ---

    @Test
    fun lonePersonHasNullRatesAndMedians() {
        val lone = personStats(scoreAll(listOf(row("2026-01-05", "7", 50000)), STRICT))[0]
        assertNull(lone.lateRate)
        assertNull(lone.earlyRate)
        assertNull(lone.medianArrival)
    }

    @Test
    fun totalsOfNothingAreZero() {
        assertEquals(Totals(0, 0, 0, 0, 0, 0, 0, 0, 0, 0.0), totals(emptyList()))
    }

    // --- todayView and periodRange (lines 63-70) ---

    @Test
    fun todayViewListsArrivalsOtherPunchesAndMissing() {
        val days = scoreAll(
            listOf(
                row("2026-11-20", "5", 30000, 65000), row("2026-12-02", "5", 33000),
                row("2026-11-25", "6", 31000, 64000), row("2026-12-02", "7", 50000), row("2026-10-01", "8", 30000),
            ),
            STRICT,
        )
        val expected = TodayView(
            arrived = listOf(TodayArrival("5", 33000, true)),
            otherPunch = listOf(TodayOtherPunch("7", 50000)),
            left = emptyList(),
            missing = listOf("6"),
        )
        assertEquals(expected, todayView(days, "2026-12-02"))
    }

    @Test
    fun periodRanges() {
        assertEquals("2026-12-01" to "2026-12-02", periodRange(PeriodKind.THIS, "2026-12-02"))
        assertEquals("2025-12-01" to "2025-12-31", periodRange(PeriodKind.LAST, "2026-01-15"))
        assertEquals("2026-02-01" to "2026-02-28", periodRange(PeriodKind.LAST, "2026-03-31"))
    }

    // --- filterDays on a small fixture, so it is covered without the real log ---

    @Test
    fun filterDaysOnAFixture() {
        val days = scoreAll(
            listOf(
                row("2026-01-05", "10", 32400, 64800), // met
                row("2026-01-05", "2", 34500, 64800), // late, late30
                row("2026-01-06", "2", 28800, 61000), // early
                row("2026-01-06", "10", 34500, 60000), // late and early
                row("2026-01-07", "2", 30000), // arrival only
                row("2026-01-07", "10", 60000), // departure only
                row("2026-01-08", "2", 43200), // neither window
                row("2026-01-08", "10", 33000, 64800), // late, under nine hours
            ),
            STRICT,
        )
        fun keys(f: DayFilter) = filterDays(days, f).map { it.date to it.uid }

        // newest date first, then uid as a number ("2" before "10")
        assertEquals(
            listOf(
                "2026-01-08" to "2", "2026-01-08" to "10", "2026-01-07" to "2", "2026-01-07" to "10",
                "2026-01-06" to "2", "2026-01-06" to "10", "2026-01-05" to "2", "2026-01-05" to "10",
            ),
            keys(DayFilter()),
        )
        assertEquals(listOf("2026-01-07" to "2", "2026-01-07" to "10"), keys(DayFilter(from = "2026-01-07", through = "2026-01-07")))
        assertEquals(4, keys(DayFilter(uid = "10")).size)
        assertEquals(listOf("2026-01-07" to "2"), keys(DayFilter(coverage = Coverage.ARRIVAL_ONLY)))
        assertEquals(listOf("2026-01-07" to "10"), keys(DayFilter(coverage = Coverage.DEPARTURE_ONLY)))
        assertEquals(listOf("2026-01-08" to "2"), keys(DayFilter(coverage = Coverage.NEITHER)))
        assertEquals(5, keys(DayFilter(coverage = Coverage.PAIRED)).size)
        assertEquals(listOf("2026-01-08" to "10", "2026-01-06" to "10", "2026-01-05" to "2"), keys(DayFilter(outcome = Outcome.LATE)))
        assertEquals(listOf("2026-01-06" to "10", "2026-01-05" to "2"), keys(DayFilter(outcome = Outcome.LATE30)))
        assertEquals(listOf("2026-01-06" to "2", "2026-01-06" to "10"), keys(DayFilter(outcome = Outcome.EARLY)))
        assertEquals(listOf("2026-01-06" to "10"), keys(DayFilter(outcome = Outcome.BOTH)))
        assertEquals(listOf("2026-01-05" to "10"), keys(DayFilter(outcome = Outcome.MET)))
        assertEquals(listOf("2026-01-08" to "10", "2026-01-05" to "2"), keys(DayFilter(outcome = Outcome.CAP)))
        // an empty string means "not set", as it does in policy.js
        assertEquals(8, keys(DayFilter(from = "", through = "", uid = "")).size)
    }

    // --- uid order: numbers by value, then other ids as strings (policy.js leaves the latter undefined) ---

    @Test
    fun uidsSortAsNumbersThenAsStrings() {
        val days = scoreAll(
            listOf(row("2026-01-05", "b", 50000), row("2026-01-05", "10", 50000), row("2026-01-05", "2", 50000), row("2026-01-05", "a", 50000)),
            STRICT,
        )
        assertEquals(listOf("2", "10", "a", "b"), personStats(days).map { it.uid })
    }

    // --- median, spanLabel, clock (lines 75, 84-88) ---

    @Test
    fun median() {
        assertEquals(2.5, median(listOf(3, 1, 2, 10))!!, 0.0)
        assertEquals(2.0, median(listOf(3, 1, 2))!!, 0.0)
        assertNull(median(emptyList()))
    }

    @Test
    fun spanLabelAndClock() {
        assertEquals("9h 05m", spanLabel(9 * 3600 + 300))
        assertEquals("9h 37m", spanLabel(34620))
        assertEquals("—", spanLabel(null))
        assertEquals("08:54:26", clock(32066))
        assertEquals("—", clock(null))
    }
}
