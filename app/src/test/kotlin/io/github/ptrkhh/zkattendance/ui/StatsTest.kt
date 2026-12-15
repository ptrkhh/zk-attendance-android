package io.github.ptrkhh.zkattendance.ui

import io.github.ptrkhh.zkattendance.core.model.DayRow
import io.github.ptrkhh.zkattendance.core.model.Snapshot
import io.github.ptrkhh.zkattendance.core.policy.Coverage
import io.github.ptrkhh.zkattendance.core.policy.GRACE
import io.github.ptrkhh.zkattendance.core.policy.MonthStats
import io.github.ptrkhh.zkattendance.core.policy.Outcome
import io.github.ptrkhh.zkattendance.core.policy.STRICT
import io.github.ptrkhh.zkattendance.data.Saved
import io.github.ptrkhh.zkattendance.ui.rules.rules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** The display-level arithmetic of the statistics screens, worked out by hand on made-up people. */
class StatsTest {
    private fun t(h: Int, m: Int) = h * 3600 + m * 60
    private val names = mapOf("1" to "AYU TEST", "2" to "Budi Sample", "3" to "3")

    // Tuesday 15 Dec 2026, 10:30 on the terminal. People 9 and 10 have one day each: hidden at a threshold of 2.
    private val rows = listOf(
        DayRow("2026-12-10", "9", listOf(t(8, 0))),
        DayRow("2026-12-10", "10", listOf(t(8, 5))),
        DayRow("2026-12-13", "3", listOf(t(8, 20), t(17, 30))),
        DayRow("2026-12-14", "1", listOf(t(8, 0), t(17, 0))),
        DayRow("2026-12-14", "2", listOf(t(9, 10), t(17, 0))),
        DayRow("2026-12-14", "3", listOf(t(8, 20))),
        DayRow("2026-12-15", "1", listOf(t(7, 46))),
        DayRow("2026-12-15", "2", listOf(t(9, 10))),
    )
    private val saved = Saved(Snapshot(LocalDateTime.of(2026, 12, 15, 10, 30, 0), names, rows), 1_765_000_000_000L)

    private fun savedWith(terminal: LocalDateTime, vararg r: DayRow) = Saved(Snapshot(terminal, names, r.toList()), 0L)

    private fun model(grace: Int = STRICT, hideMin: Int = 2, now: LocalDateTime? = null, s: Saved = saved) =
        StatsModel(s, grace, hideMin, now ?: s.snapshot.terminalTime)

    @Test
    fun hiddenPeople() {
        val m = model()
        assertEquals(listOf("9", "10"), m.hiddenIds)
        assertEquals("2 people are hidden for having fewer than 2 days on record: ID 9, ID 10.", m.hiddenLine)
        assertEquals("Hidden everywhere on this page: ID 9, ID 10.", m.hiddenHint)
        assertEquals(listOf("1", "2", "3"), m.people)
        assertEquals(6, m.keep.size)
        val none = model(hideMin = 0)
        assertNull(none.hiddenLine); assertEquals("Nobody is hidden.", none.hiddenHint); assertEquals(8, none.keep.size)
        assertEquals(
            "5 people are hidden for having fewer than 3 days on record: Ayu Test (#1), Budi Sample (#2), ID 3, ID 9, ID 10.",
            model(hideMin = 3).hiddenLine,
        )
        val one = savedWith(saved.snapshot.terminalTime, DayRow("2026-12-15", "1", listOf(t(8, 0))), DayRow("2026-12-15", "2", listOf(t(8, 0))), DayRow("2026-12-14", "2", listOf(t(8, 0))))
        assertEquals("1 person is hidden for having fewer than 2 days on record: Ayu Test (#1).", model(s = one).hiddenLine)
    }

    @Test
    fun todayCounts() {
        val m = model()
        assertEquals("2026-12-15", m.today); assertEquals(t(10, 30), m.nowSeconds); assertEquals(32_400, m.lateAfter)
        assertEquals(
            listOf(Stat("Arrived", "2", "of 3"), Stat("Late", "1", null, Mark.LATE), Stat("Not in yet", "1"), Stat("Left", "0")),
            m.todayStats,
        )
        assertEquals(listOf("3"), m.missing)
        assertEquals(32_700, model(grace = GRACE).lateAfter)
    }

    @Test
    fun todayAfterMidnightWaitsForTheNextRead() {
        val m = model(now = LocalDateTime.of(2026, 12, 16, 0, 0, 5))
        assertEquals("2026-12-16", m.today); assertEquals(5, m.nowSeconds)
        assertNull(m.board)
        assertEquals("3 people are expected.", m.todayEmpty)
        assertEquals(
            listOf(Stat("Arrived", "0", "of 3"), Stat("Late", "0", null, Mark.LATE), Stat("Not in yet", "3"), Stat("Left", "0")),
            m.todayStats,
        )
        assertEquals("Nobody punched in the last 30 days.", model(now = LocalDateTime.of(2027, 2, 1, 9, 0, 0)).todayEmpty)
    }

    @Test
    fun board() {
        val b = model().board!!
        assertEquals(t(7, 0), b.start); assertEquals(t(19, 0), b.end); assertEquals(32_400, b.threshold); assertEquals(t(10, 30), b.now)
        assertEquals((7..19).map { it * 3600 }, b.hours)
        assertEquals(0.5f, b.x(t(13, 0)), 0.0001f); assertEquals(0f, b.x(0), 0f); assertEquals(1f, b.x(86_399), 0f)
        assertEquals(listOf("1", "2"), b.lanes.map { it.day.uid })   // in order of arrival

        // 07:46, one punch: presumed in until now, then a dotted line on to the target
        val ayu = b.lanes[0]
        assertEquals(listOf(Bar(BarKind.IN, t(7, 46), t(10, 30))), ayu.bars)
        assertEquals(t(10, 30) to t(7, 46) + 9 * 3600, ayu.projection)
        assertTrue(ayu.chips.isEmpty())

        // 09:10, late by 10 min: the orange bar runs from 09:00 to the arrival
        val budi = b.lanes[1]
        assertEquals(
            listOf(Bar(BarKind.LATE, 32_400, t(9, 10), trimEnd = true), Bar(BarKind.IN, t(9, 10), t(10, 30))),
            budi.bars,
        )
        assertEquals(t(10, 30) to 64_800, budi.projection)
        assertEquals(listOf(Chip(Mark.LATE, "Late 10 min")), budi.chips)
    }

    @Test
    fun boardOfAFullDayThatEndedEarly() {
        val day = savedWith(LocalDateTime.of(2026, 12, 15, 20, 15, 0), DayRow("2026-12-15", "2", listOf(t(9, 10), t(17, 0))))
        val b = model(s = day, hideMin = 0).board!!
        assertEquals(t(7, 0), b.start); assertEquals(t(21, 0), b.end)   // the clock at 20:15 stretches the axis to 21:00
        val lane = b.lanes.single()
        assertEquals(
            listOf(
                Bar(BarKind.LATE, 32_400, t(9, 10), trimEnd = true),
                Bar(BarKind.IN, t(9, 10), t(17, 0)),
                Bar(BarKind.EARLY, t(17, 0), 64_800, trimStart = true),
            ),
            lane.bars,
        )
        assertNull(lane.projection)
        assertEquals(listOf(Chip(Mark.LATE, "Late 10 min"), Chip(Mark.EARLY, "Left 60 min early")), lane.chips)
    }

    @Test
    fun overviewOfThisMonth() {
        val m = model()
        val (from, through) = m.range(PeriodChoice.THIS, "", "")
        assertEquals("2026-12-01" to "2026-12-15", from to through)
        val o = m.overview(from, through, PeopleSort())
        assertEquals("1–15 Dec 2026", o.label)
        assertEquals(
            listOf(
                Kpi("Late arrivals", "2", "33.3% of 6 arrivals", Mark.LATE),
                Kpi("Early departures", "1", "33.3% of 3 full days", Mark.EARLY),
                Kpi("Total lateness", "20 min", "3.3 min per person-day", null),
                Kpi("Incomplete days", "3", "Missing an arrival or a departure", null),
                Kpi("Person-days", "6", "3 people", null),
            ),
            o.kpis,
        )
        assertEquals(listOf("1", "2", "3"), o.people.map { it.uid })
        assertEquals("2026-11-01" to "2026-11-30", m.range(PeriodChoice.LAST, "", ""))
        assertEquals("2026-12-02" to "2026-12-03", m.range(PeriodChoice.CUSTOM, "2026-12-02", "2026-12-03"))
    }

    @Test
    fun overviewWithNothingInThePeriod() {
        val m = model()
        val o = m.overview("2026-11-01", "2026-11-30", PeopleSort())
        assertEquals("No arrivals", o.kpis[0].context); assertEquals("No full days", o.kpis[1].context)
        assertEquals("0 min", o.kpis[2].value); assertEquals("—", o.kpis[2].context)
        assertEquals("0", o.kpis[4].value); assertEquals("0 people", o.kpis[4].context)
        assertTrue(o.people.isEmpty())
        val unset = m.overview("", "2026-12-15", PeopleSort())
        assertEquals("Pick both dates.", unset.label); assertTrue(unset.people.isEmpty())
    }

    @Test
    fun overviewOfOnePerson() {
        val one = savedWith(saved.snapshot.terminalTime, DayRow("2026-12-15", "1", listOf(t(8, 0), t(17, 30))))
        val o = model(s = one, hideMin = 0).overview("2026-12-01", "2026-12-15", PeopleSort())
        assertEquals("1 person", o.kpis[4].context)
        assertEquals("0% of 1 full days", o.kpis[1].context)
    }

    @Test
    fun peopleTableCells() {
        val o = model().overview("2026-12-01", "2026-12-15", PeopleSort())
        val (ayu, budi) = o.people
        fun cell(col: Int, p: io.github.ptrkhh.zkattendance.core.policy.PersonStats) = PERSON_COLUMNS[col].cell(p)
        assertEquals(Cell("0%", null, Mark.LATE), cell(4, ayu))                 // no late arrival: no bar
        assertEquals(Cell("0", faded = true), cell(3, ayu))
        assertEquals(Cell("07:53"), cell(7, ayu))                               // median of 07:46 and 08:00
        assertEquals(Cell("9h 00m"), cell(13, ayu))
        assertEquals(Cell("100.0%", 1f, Mark.LATE), cell(4, budi))
        assertEquals(Cell("20"), cell(5, budi)); assertEquals(Cell("10"), cell(6, budi))
        assertEquals(Cell("100.0%", 1f, Mark.EARLY), cell(10, budi))   // her one full day was an early departure
    }

    @Test
    fun peopleTableSorting() {
        val o = model().overview("2026-12-01", "2026-12-15", PeopleSort())
        fun order(s: PeopleSort, people: List<io.github.ptrkhh.zkattendance.core.policy.PersonStats> = o.people) =
            sortPeople(people, s).map { it.uid }
        assertEquals(listOf("2", "1", "3"), order(PeopleSort().click(3)))                 // late: most first, ties by ID
        assertEquals(listOf("1", "3", "2"), order(PeopleSort().click(3).click(3)))        // again: fewest first
        assertEquals(listOf("3", "2", "1"), order(PeopleSort().click(0)))                 // the person column starts ascending, so a tap reverses it
        assertEquals(PeopleSort(0, 1), PeopleSort(3, -1).click(0))
        // a median span that does not exist (person 3 has no full day from the 14th) goes last in both directions
        val spanCol = PERSON_COLUMNS.indexOfFirst { it.header == "Median span" }
        val twoDays = model().overview("2026-12-14", "2026-12-15", PeopleSort()).people
        assertEquals(listOf("2", "1", "3"), order(PeopleSort(spanCol, 1), twoDays))
        assertEquals(listOf("1", "2", "3"), order(PeopleSort(spanCol, -1), twoDays))
        assertEquals(listOf(1, 2, 8, 14, 15), PERSON_COLUMNS.indices.filter { groupStart(it) })
    }

    @Test
    fun trendScale() {
        fun ms(month: String, late: Double?, early: Double?) = MonthStats(month, 10, 1, late, 10, 1, early)
        val months = listOf(ms("2026-09", .30, .02), ms("2026-10", .12, .04), ms("2026-11", .18, .10), ms("2026-12", .50, 0.0))
        val s = TrendScale(months, "2026-12")
        assertEquals(listOf(true, false, false, true), months.indices.map { s.isPartial(it) })
        assertEquals(0.05, s.step, 1e-9); assertEquals(0.2, s.top, 1e-9)      // the partial months do not set the scale
        assertEquals(listOf("0%", "5%", "10%", "15%", "20%"), s.ticks.map { axisLabel(it) })
        val two = TrendScale(months.take(2), "2026-12")                       // two months: both count
        assertEquals(0.3 * 1.05, two.max, 1e-9); assertEquals(0.1, two.step, 1e-9); assertEquals(0.4, two.top, 1e-9)
        val flat = TrendScale(listOf(ms("2026-12", null, null)), "2026-12")
        assertEquals(0.05 * 1.05, flat.max, 1e-9); assertEquals("2.5%", axisLabel(0.025))
        assertEquals(4, labelEvery(24, 300.0)); assertEquals(1, labelEvery(5, 500.0))
        assertNull(model(s = savedWith(saved.snapshot.terminalTime)).trend)
        assertNotNull(model().trend)
    }

    @Test
    fun recordsFilter() {
        val m = model()
        val all = m.records(RecordsQuery())
        assertEquals(6, all.total); assertEquals("6 records", all.status); assertEquals("1–6 of 6", all.info)
        assertEquals(
            listOf("2026-12-15" to "1", "2026-12-15" to "2", "2026-12-14" to "1", "2026-12-14" to "2", "2026-12-14" to "3", "2026-12-13" to "3"),
            all.rows.map { it.date to it.uid },
        )
        assertFalse(all.filtered)
        val three = m.records(RecordsQuery(uid = "3"))
        assertEquals("2 records for ID 3", three.status); assertTrue(three.filtered)
        assertEquals("1 record for Ayu Test (#1)", m.records(RecordsQuery(uid = "1", through = "2026-12-14")).status)
        // a person who is hidden is no choice: the filter falls back to everyone
        assertEquals(6, m.records(RecordsQuery(uid = "9")).total)
        assertEquals(3, m.records(RecordsQuery(coverage = Coverage.PAIRED)).total)
        assertEquals(listOf("2026-12-15", "2026-12-14"), m.records(RecordsQuery(outcome = Outcome.LATE)).rows.map { it.date })
        val none = m.records(RecordsQuery(from = "2027-01-01"))
        assertEquals("No records", none.info); assertEquals("0 records", none.status); assertEquals(1, none.pages)
        assertFalse(none.hasPrev); assertFalse(none.hasNext)
    }

    @Test
    fun recordsPaging35ARow() {
        val start = LocalDate.of(2025, 1, 1)
        val big = (0 until 276).flatMap { d -> (1..20).map { u -> DayRow(start.plusDays(d.toLong()).toString(), u.toString(), listOf(t(8, 0), t(17, 0))) } }.take(5509)
        val m = model(s = savedWith(saved.snapshot.terminalTime, *big.toTypedArray()), hideMin = 0)
        val first = m.records(RecordsQuery())
        assertEquals("5,509 records", first.status); assertEquals("1–35 of 5,509", first.info)
        assertEquals(35, first.rows.size); assertEquals(158, first.pages); assertFalse(first.hasPrev); assertTrue(first.hasNext)
        assertEquals("36–70 of 5,509", m.records(RecordsQuery(page = 1)).info)
        val last = m.records(RecordsQuery(page = 157))
        assertEquals("5,496–5,509 of 5,509", last.info); assertEquals(14, last.rows.size); assertFalse(last.hasNext); assertTrue(last.hasPrev)
        assertEquals(157, m.records(RecordsQuery(page = 900)).page)      // a page beyond the end shows the last
        assertEquals(0, m.records(RecordsQuery(page = -3)).page)
    }

    @Test
    fun recordsQueryFromOverview() {
        val q = RecordsQuery(coverage = Coverage.PAIRED, page = 4).forPerson("2", "2026-12-01", "2026-12-15")
        assertEquals(RecordsQuery(from = "2026-12-01", through = "2026-12-15", uid = "2"), q)
    }

    @Test
    fun outcomeChips() {
        val m = model()
        val budi = m.keep.first { it.date == "2026-12-14" && it.uid == "2" }
        assertEquals(listOf(Chip(Mark.LATE, "Late 10 min"), Chip(Mark.EARLY, "Left 60 min early")), chipsOf(budi, met = true))
        val ayu = m.keep.first { it.date == "2026-12-14" && it.uid == "1" }
        assertEquals(listOf(Chip(Mark.MET, "Met both")), chipsOf(ayu, met = true))
        assertTrue(chipsOf(ayu, met = false).isEmpty())
    }

    @Test
    fun rulesWording() {
        val full = " Only full days count: days with both an arrival and a departure."
        assertEquals("The arrival is after 09:00.", rules(STRICT)[1].second)
        assertEquals("The arrival is after 09:05. That is 09:00 plus 5 minutes of grace.", rules(GRACE)[1].second)
        assertEquals("Arrival plus 9 hours, capped at 18:00.", rules(STRICT)[3].second)
        assertEquals("Arrival plus 9 hours, capped at 18:00. Leaving up to 5 minutes before the target is allowed.", rules(GRACE)[3].second)
        assertEquals("Leaving before the target.$full", rules(STRICT)[4].second)
        assertEquals("Leaving before the target, less the 5 minutes of grace.$full", rules(GRACE)[4].second)
    }
}
