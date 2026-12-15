package io.github.ptrkhh.zkattendance.ui

import io.github.ptrkhh.zkattendance.core.policy.Coverage
import io.github.ptrkhh.zkattendance.core.policy.DayFilter
import io.github.ptrkhh.zkattendance.core.policy.MonthStats
import io.github.ptrkhh.zkattendance.core.policy.Outcome
import io.github.ptrkhh.zkattendance.core.policy.PeriodKind
import io.github.ptrkhh.zkattendance.core.policy.PersonStats
import io.github.ptrkhh.zkattendance.core.policy.ScoredDay
import io.github.ptrkhh.zkattendance.core.policy.byUid
import io.github.ptrkhh.zkattendance.core.policy.filterDays
import io.github.ptrkhh.zkattendance.core.policy.ignoredIds
import io.github.ptrkhh.zkattendance.core.policy.monthly
import io.github.ptrkhh.zkattendance.core.policy.periodRange
import io.github.ptrkhh.zkattendance.core.policy.personStats
import io.github.ptrkhh.zkattendance.core.policy.scoreAll
import io.github.ptrkhh.zkattendance.core.policy.todayView
import io.github.ptrkhh.zkattendance.core.policy.totals
import io.github.ptrkhh.zkattendance.data.Saved
import java.time.LocalDateTime
import kotlin.math.ceil

// What the statistics screens show, worked out from the policy functions. The rules live in Policy.kt; this file only
// ports the display-level arithmetic of index.html (percentages, period bounds, paging, the board's axis, the chart's scale).

/** The data colors: late is orange, early is blue, met both is green. Color never carries text. */
enum class Mark { LATE, EARLY, MET }

data class Stat(val label: String, val value: String, val small: String? = null, val mark: Mark? = null)
data class Chip(val mark: Mark?, val text: String)
data class Kpi(val label: String, val value: String, val context: String, val mark: Mark? = null)

fun chipsOf(r: ScoredDay, met: Boolean): List<Chip> = buildList {
    val allowed = r.allowed
    val departure = r.departure
    if (r.late) add(Chip(Mark.LATE, lateLabel(r.lateSeconds)))
    if (r.early && allowed != null && departure != null) add(Chip(Mark.EARLY, earlyLabel(allowed, departure)))
    if (met && r.metBoth) add(Chip(Mark.MET, "Met both"))
}

// Today's board

enum class BarKind { LATE, IN, EARLY }

/** A bar from [from] to [to] (seconds since midnight). The trims leave a 3 dp gap at the end that meets another bar. */
data class Bar(val kind: BarKind, val from: Int, val to: Int, val trimStart: Boolean = false, val trimEnd: Boolean = false)

/** [projection] is the dotted line from the clock to the target departure of someone still in. */
class Lane(val day: ScoredDay, val bars: List<Bar>, val projection: Pair<Int, Int>?, val chips: List<Chip>)

class Board(val start: Int, val end: Int, val threshold: Int, val now: Int, val lanes: List<Lane>) {
    val hours: List<Int> = (start..end step 3600).toList()

    /** 0 to 1 along the axis; a time outside it sits at the nearer end. */
    fun x(s: Int): Float = (s.coerceIn(start, end) - start).toFloat() / (end - start)
}

// Overview

enum class PeriodChoice(val label: String) { THIS("This month"), LAST("Last month"), CUSTOM("Custom") }

class Overview(val label: String, val kpis: List<Kpi>, val people: List<PersonStats>)

/** [text] with an optional bar (0 to 1) and the color of that bar; a zero or an empty value is faded. */
data class Cell(val text: String, val bar: Float? = null, val mark: Mark? = null, val faded: Boolean = false)

class PersonColumn(val header: String, val group: String, val sortValue: (PersonStats) -> Double?, val cell: (PersonStats) -> Cell)

private fun plainCell(text: String) = Cell(text, faded = text == "0" || text == "0%")
private fun count(n: Int) = plainCell(int(n))
private fun rateCell(v: Double?, mark: Mark) =
    if (v == null) Cell(DASH) else Cell(pct(v), bar = if (v == 0.0) null else minOf(1.0, v).toFloat(), mark = mark)

val PERSON_COLUMNS = listOf(
    PersonColumn("Person", "", { it.uid.toDoubleOrNull() }) { Cell(it.uid) },
    PersonColumn("Days on record", "", { it.idDays.toDouble() }) { count(it.idDays) },
    PersonColumn("Days", "Arrivals", { it.arrivalDays.toDouble() }) { count(it.arrivalDays) },
    PersonColumn("Late", "Arrivals", { it.late.toDouble() }) { count(it.late) },
    PersonColumn("Rate", "Arrivals", { it.lateRate }) { rateCell(it.lateRate, Mark.LATE) },
    PersonColumn("Minutes", "Arrivals", { it.lateMinutes }) { plainCell(num(it.lateMinutes)) },
    PersonColumn("Min per day", "Arrivals", { it.lateMinutesPerDay }) { plainCell(num(it.lateMinutesPerDay)) },
    // a median goes in as a whole number of seconds: for times of day that equals policy.js flooring
    PersonColumn("Median", "Arrivals", { it.medianArrival }) { plainCell(hm(it.medianArrival?.toInt())) },
    PersonColumn("Days", "Full days", { it.paired.toDouble() }) { count(it.paired) },
    PersonColumn("Early", "Full days", { it.early.toDouble() }) { count(it.early) },
    PersonColumn("Rate", "Full days", { it.earlyRate }) { rateCell(it.earlyRate, Mark.EARLY) },
    PersonColumn("Met both", "Full days", { it.metBoth.toDouble() }) { count(it.metBoth) },
    PersonColumn("Rate", "Full days", { it.metBothRate }) { plainCell(pct(it.metBothRate)) },
    PersonColumn("Median span", "Full days", { it.medianSpan }) { plainCell(span(it.medianSpan?.toInt())) },
    PersonColumn("Median", "Departures", { it.medianDeparture }) { plainCell(hm(it.medianDeparture?.toInt())) },
    PersonColumn("Arrival only", "Incomplete", { it.arrivalOnly.toDouble() }) { count(it.arrivalOnly) },
    PersonColumn("Departure only", "Incomplete", { it.departureOnly.toDouble() }) { count(it.departureOnly) },
)

/** A column starts a new group (a hairline on its left edge). The second column does too, after the person. */
fun groupStart(i: Int): Boolean = i == 1 || (i > 0 && PERSON_COLUMNS[i].group != PERSON_COLUMNS[i - 1].group)

/** [dir] is 1 for ascending, -1 for descending. A first tap sorts the person column ascending and any number biggest first. */
data class PeopleSort(val col: Int = 0, val dir: Int = 1) {
    fun click(c: Int) = PeopleSort(c, if (c == col) -dir else if (c == 0) 1 else -1)
}

/** A person without a value goes last in either direction; equal values keep their order by ID. */
fun sortPeople(people: List<PersonStats>, s: PeopleSort): List<PersonStats> {
    val value = PERSON_COLUMNS[s.col].sortValue
    return people.sortedWith { a, b ->
        val x = value(a)
        val y = value(b)
        when {
            x == null && y == null -> 0
            x == null -> 1
            y == null -> -1
            else -> x.compareTo(y) * s.dir
        }
    }
}

// Trend

/** The chart's scale. It follows the full months, so one partial month cannot flatten the rest. */
class TrendScale(val months: List<MonthStats>, val current: String) {
    fun isPartial(i: Int) = i == 0 || months[i].month == current

    val max: Double
    val step: Double
    val top: Double
    val ticks: List<Double>

    init {
        val values = months.flatMapIndexed { i, r -> if (isPartial(i) && months.size > 2) emptyList() else listOf(r.lateRate, r.earlyRate) }
            .filterNotNull()
        max = maxOf(0.05, values.maxOrNull() ?: 0.0) * 1.05
        step = listOf(0.01, 0.02, 0.025, 0.05, 0.1, 0.2, 0.25, 0.5).firstOrNull { max / it <= 5 } ?: 1.0
        top = ceil(max / step) * step
        ticks = generateSequence(0) { it + 1 }.takeWhile { it * step <= top + 1e-9 }.map { it * step }.toList()
    }
}

fun axisLabel(v: Double): String = fixed1(v * 100).removeSuffix(".0") + "%"

/** Label every n-th month so that labels 40 dp apart fit in [plotWidth]. */
fun labelEvery(count: Int, plotWidth: Double): Int = maxOf(1, ceil(count * 40 / plotWidth).toInt())

// Records

const val PAGE = 35

/** The Records filters. Empty text and null mean "not set"; [page] counts from 0. */
data class RecordsQuery(
    val from: String = "", val through: String = "", val uid: String = "",
    val coverage: Coverage? = null, val outcome: Outcome? = null, val page: Int = 0,
) {
    /** What a tap on a name in Overview asks for: that person in that period, nothing else. */
    fun forPerson(uid: String, from: String, through: String) = RecordsQuery(from = from, through = through, uid = uid)
}

class RecordsPage(
    val rows: List<ScoredDay>, val total: Int, val page: Int, val pages: Int, val status: String, val info: String,
    val filtered: Boolean,
) {
    val hasPrev get() = page > 0
    val hasNext get() = page < pages - 1
}

/**
 * Everything the screens show, for one saved read, one rule set, one hide threshold and one terminal clock [now].
 * Built again when any of them changes: nothing here reads the terminal.
 */
class StatsModel(saved: Saved, val grace: Int, val hideMin: Int, val now: LocalDateTime) {
    val names: Map<String, String> = saved.snapshot.names
    private val rows = saved.snapshot.rows
    val days = scoreAll(rows, grace)
    val ignored: Set<String> = ignoredIds(rows, hideMin)
    val keep: List<ScoredDay> = days.filter { it.uid !in ignored }

    // Hidden people
    val hiddenIds: List<String> = ignored.sortedWith(byUid)
    private val hiddenList = hiddenIds.joinToString(", ") { plain(names, it) }
    val hiddenLine: String? = hiddenIds.takeIf { it.isNotEmpty() }?.let {
        "${it.size} ${if (it.size == 1) "person is" else "people are"} hidden for having fewer than $hideMin days on record: $hiddenList."
    }
    val hiddenHint: String = if (hiddenIds.isEmpty()) "Nobody is hidden." else "Hidden everywhere on this page: $hiddenList."

    /** The people who can be picked in the Records filter: those not hidden, by name. */
    val people: List<String> = keep.map { it.uid }.distinct().sortedWith(byName(names))

    // Today: the date and the clock follow the terminal clock, so they roll over at midnight with no read
    val today: String = now.toLocalDate().toString()
    val nowSeconds: Int = now.toLocalTime().toSecondOfDay()
    val lateAfter: Int = 9 * 3600 + grace

    private val view = todayView(keep, today)
    val missing: List<String> = view.missing.sortedWith(byName(names))
    val todayStats: List<Stat> = run {
        val seen = view.arrived.size + view.otherPunch.size
        listOf(
            Stat("Arrived", "${view.arrived.size}", "of ${seen + view.missing.size}"),
            Stat("Late", "${view.arrived.count { it.late }}", null, Mark.LATE),
            Stat("Not in yet", "${view.missing.size}"),
            Stat("Left", "${view.left.size}"),
        )
    }
    private val todayDays = keep.filter { it.date == today }
        .sortedWith(compareBy<ScoredDay>({ it.arrival ?: 1_000_000_000 }, { it.punches[0] }))
    val todayEmpty: String? = if (todayDays.isNotEmpty()) null else
        if (view.missing.isNotEmpty()) "${view.missing.size} people are expected." else "Nobody punched in the last 30 days."

    /** One lane per person with a punch today, against an axis that runs from 07:00 to 19:00 and stretches to hold every punch and the clock. */
    val board: Board? = todayDays.takeIf { it.isNotEmpty() }?.let { recs ->
        val punches = recs.flatMap { it.punches }
        val start = minOf(7 * 3600, punches.min()) / 3600 * 3600
        val end = minOf(86400, (maxOf(19 * 3600, punches.max(), nowSeconds) + 3599) / 3600 * 3600)
        val empty = Board(start, end, lateAfter, nowSeconds, emptyList())
        Board(start, end, lateAfter, nowSeconds, recs.map { lane(it, empty) })
    }

    private fun lane(r: ScoredDay, axis: Board): Lane {
        val bars = mutableListOf<Bar>()
        fun bar(kind: BarKind, a: Int, b: Int, trimStart: Boolean = false, trimEnd: Boolean = false) {
            if (axis.x(b) - axis.x(a) > 0) bars += Bar(kind, a, b, trimStart, trimEnd)
        }
        var projection: Pair<Int, Int>? = null
        val first = r.punches.first()
        val last = r.punches.last()
        val arrival = r.arrival
        if (arrival != null) {
            if (r.late) bar(BarKind.LATE, lateAfter, arrival, trimEnd = true)
            val end = r.departure ?: maxOf(last, nowSeconds)   // no departure yet: presumed in until now
            bar(BarKind.IN, arrival, end)
            val departure = r.departure
            val allowed = r.allowed
            if (r.early && departure != null && allowed != null) bar(BarKind.EARLY, departure, allowed, trimStart = true)
            val target = r.target
            if (departure == null && target != null && target > end) projection = end to target
        } else if (last > first) bar(BarKind.IN, first, last)
        return Lane(r, bars, projection, chipsOf(r, met = false))
    }

    // Overview
    fun range(choice: PeriodChoice, from: String, through: String): Pair<String, String> = when (choice) {
        PeriodChoice.THIS -> periodRange(PeriodKind.THIS, today)
        PeriodChoice.LAST -> periodRange(PeriodKind.LAST, today)
        PeriodChoice.CUSTOM -> from to through
    }

    fun overview(from: String, through: String, sort: PeopleSort): Overview {
        val set = from.isNotEmpty() && through.isNotEmpty()
        val pd = if (set) filterDays(keep, DayFilter(from = from, through = through)) else emptyList()
        val t = totals(pd)
        val kpis = listOf(
            Kpi("Late arrivals", int(t.late), if (t.arrivalDays > 0) "${pct(t.late.toDouble() / t.arrivalDays)} of ${int(t.arrivalDays)} arrivals" else "No arrivals", Mark.LATE),
            Kpi("Early departures", int(t.early), if (t.paired > 0) "${pct(t.early.toDouble() / t.paired)} of ${int(t.paired)} full days" else "No full days", Mark.EARLY),
            Kpi("Total lateness", mins(t.lateMinutes), if (t.idDays > 0) "${fixed1(t.lateMinutes / t.idDays)} min per person-day" else DASH),
            Kpi("Incomplete days", int(t.missing), "Missing an arrival or a departure"),
            Kpi("Person-days", int(t.idDays), "${int(t.ids)} ${if (t.ids == 1) "person" else "people"}"),
        )
        return Overview(if (set) rangeText(from, through) else "Pick both dates.", kpis, sortPeople(personStats(pd), sort))
    }

    // Trend
    val months: List<MonthStats> = monthly(keep)
    val trend: TrendScale? = if (months.isEmpty()) null else TrendScale(months, today.take(7))

    // Records
    fun records(q: RecordsQuery): RecordsPage {
        // a person who is hidden is no choice: the filter falls back to everyone
        val uid = if (q.uid in people) q.uid else ""
        val rows = filterDays(keep, DayFilter(q.from, q.through, uid, q.coverage, q.outcome))
        val pages = maxOf(1, ceil(rows.size / PAGE.toDouble()).toInt())
        val page = q.page.coerceIn(0, pages - 1)
        return RecordsPage(
            rows = rows.drop(page * PAGE).take(PAGE), total = rows.size, page = page, pages = pages,
            status = "${int(rows.size)} ${if (rows.size == 1) "record" else "records"}${if (uid.isNotEmpty()) " for ${plain(names, uid)}" else ""}",
            info = if (rows.isEmpty()) "No records" else "${int(page * PAGE + 1)}–${int(minOf(rows.size, (page + 1) * PAGE))} of ${int(rows.size)}",
            filtered = q.from.isNotEmpty() || q.through.isNotEmpty() || uid.isNotEmpty() || q.coverage != null || q.outcome != null,
        )
    }
}
