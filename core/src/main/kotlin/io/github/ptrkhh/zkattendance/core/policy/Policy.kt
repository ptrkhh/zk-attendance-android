package io.github.ptrkhh.zkattendance.core.policy

import io.github.ptrkhh.zkattendance.core.model.DayRow
import java.time.LocalDate

// Attendance rules. Pure functions, a port of zk-attendance/static/policy.js: the numbers must equal it.
const val STRICT = 0
const val GRACE = 300
private const val NINE = 32400
private const val SIX_PM = 64800
private const val NOON = 43200
private const val THREE_PM = 54000

private fun pad(n: Int) = n.toString().padStart(2, '0')

// Numbers by value, then ids that are not numbers as strings (policy.js leaves those undefined).
private val byUid = Comparator<String> { a, b ->
    val x = a.toDoubleOrNull()
    val y = b.toDoubleOrNull()
    when {
        x != null && y != null -> x.compareTo(y)
        x != null -> -1
        y != null -> 1
        else -> a.compareTo(b)
    }
}

private fun rate(n: Int, d: Int): Double? = if (d != 0) n.toDouble() / d else null

fun median(values: List<Int>): Double? {
    if (values.isEmpty()) return null
    val v = values.sorted()
    val m = v.size shr 1
    return if (v.size % 2 == 1) v[m].toDouble() else (v[m - 1] + v[m]) / 2.0
}

// Callers hand over whole seconds, so a median goes in as `toInt()`: for times of day that equals policy.js flooring.
fun clock(s: Int?): String = if (s == null) "—" else "${pad(s / 3600)}:${pad(s % 3600 / 60)}:${pad(s % 60)}"

fun spanLabel(s: Int?): String = if (s == null) "—" else "${s / 3600}h ${pad(s % 3600 / 60)}m"

enum class Coverage(val label: String) {
    PAIRED("Paired"), ARRIVAL_ONLY("Arrival only"), DEPARTURE_ONLY("Departure only"), NEITHER("Neither window"),
}

enum class Outcome { LATE, LATE30, EARLY, BOTH, MET, CAP }

data class ScoredDay(
    val date: String, val uid: String, val punches: List<Int>,
    val arrival: Int?, val departure: Int?, val paired: Boolean, val target: Int?, val allowed: Int?,
    val late: Boolean, val lateSeconds: Int, val early: Boolean, val metBoth: Boolean, val span: Int?,
    val coverage: Coverage, val late30: Boolean, val underNine: Boolean,
)

fun scoreDay(date: String, uid: String, punches: List<Int>, grace: Int): ScoredDay {
    val first = punches.firstOrNull()
    val last = punches.lastOrNull()
    val arrival = first?.takeIf { it < NOON }
    val departure = last?.takeIf { it > THREE_PM }
    val paired = arrival != null && departure != null
    val target = arrival?.let { minOf(it + NINE, SIX_PM) }
    val allowed = target?.let { it - grace }
    val lateSeconds = if (arrival == null) 0 else maxOf(0, arrival - (NINE + grace))
    // allowed is null exactly when arrival is, so these two test `paired` without `!!`
    val early = departure != null && allowed != null && departure < allowed
    val late = lateSeconds > 0
    val span = if (arrival != null && departure != null) departure - arrival else null
    return ScoredDay(
        date, uid, punches, arrival, departure, paired, target, allowed,
        late, lateSeconds, early, paired && !late && !early, span,
        coverage = when {
            paired -> Coverage.PAIRED
            arrival != null -> Coverage.ARRIVAL_ONLY
            departure != null -> Coverage.DEPARTURE_ONLY
            else -> Coverage.NEITHER
        },
        late30 = arrival != null && arrival >= NINE + grace + 1800,
        underNine = span != null && !early && span < NINE - grace,
    )
}

fun scoreAll(rows: List<DayRow>, grace: Int): List<ScoredDay> = rows.map { scoreDay(it.date, it.uid, it.punches, grace) }

fun ignoredIds(rows: List<DayRow>, minDates: Int): Set<String> =
    rows.groupBy({ it.uid }, { it.date }).filterValues { it.toSet().size < minDates }.keys

private class Counts(
    val idDays: Int, val arrivalDays: Int, val late: Int, val paired: Int, val early: Int, val metBoth: Int,
    val lateMinutes: Double,
)

private fun counts(days: List<ScoredDay>) = Counts(
    idDays = days.size, arrivalDays = days.count { it.arrival != null }, late = days.count { it.late },
    paired = days.count { it.paired }, early = days.count { it.early }, metBoth = days.count { it.metBoth },
    lateMinutes = days.sumOf { it.lateSeconds } / 60.0,
)

data class Totals(
    val ids: Int, val punches: Int, val idDays: Int, val arrivalDays: Int, val late: Int, val paired: Int,
    val early: Int, val metBoth: Int, val missing: Int, val lateMinutes: Double,
)

fun totals(days: List<ScoredDay>): Totals {
    val c = counts(days)
    return Totals(
        ids = days.map { it.uid }.toSet().size, punches = days.sumOf { it.punches.size },
        idDays = c.idDays, arrivalDays = c.arrivalDays, late = c.late, paired = c.paired,
        early = c.early, metBoth = c.metBoth, missing = c.idDays - c.paired, lateMinutes = c.lateMinutes,
    )
}

data class PersonStats(
    val uid: String, val idDays: Int, val arrivalDays: Int, val late: Int, val lateRate: Double?,
    val lateMinutes: Double, val lateMinutesPerDay: Double, val paired: Int, val early: Int, val earlyRate: Double?,
    val metBoth: Int, val metBothRate: Double?, val medianArrival: Double?, val medianDeparture: Double?,
    val medianSpan: Double?, val arrivalOnly: Int, val departureOnly: Int,
)

fun personStats(days: List<ScoredDay>): List<PersonStats> {
    val groups = days.groupBy { it.uid }
    return groups.keys.sortedWith(byUid).map { uid ->
        val g = groups.getValue(uid)
        val c = counts(g)
        PersonStats(
            uid = uid, idDays = c.idDays, arrivalDays = c.arrivalDays, late = c.late,
            lateRate = rate(c.late, c.arrivalDays), lateMinutes = c.lateMinutes,
            lateMinutesPerDay = c.lateMinutes / c.idDays, paired = c.paired, early = c.early,
            earlyRate = rate(c.early, c.paired), metBoth = c.metBoth, metBothRate = rate(c.metBoth, c.paired),
            medianArrival = median(g.mapNotNull { it.arrival }),
            medianDeparture = median(g.mapNotNull { it.departure }),
            medianSpan = median(g.mapNotNull { it.span }),
            arrivalOnly = g.count { it.coverage == Coverage.ARRIVAL_ONLY },
            departureOnly = g.count { it.coverage == Coverage.DEPARTURE_ONLY },
        )
    }
}

data class MonthStats(
    val month: String, val arrivalDays: Int, val late: Int, val lateRate: Double?, val paired: Int, val early: Int,
    val earlyRate: Double?,
)

fun monthly(days: List<ScoredDay>): List<MonthStats> {
    val groups = days.groupBy { it.date.take(7) }
    return groups.keys.sorted().map { month ->
        val c = counts(groups.getValue(month))
        MonthStats(
            month = month, arrivalDays = c.arrivalDays, late = c.late, lateRate = rate(c.late, c.arrivalDays),
            paired = c.paired, early = c.early, earlyRate = rate(c.early, c.paired),
        )
    }
}

private fun shift(date: String, n: Int): String = LocalDate.parse(date).plusDays(n.toLong()).toString()

data class TodayArrival(val uid: String, val arrival: Int, val late: Boolean)
data class TodayOtherPunch(val uid: String, val first: Int)
data class TodayDeparture(val uid: String, val departure: Int)
data class TodayView(
    val arrived: List<TodayArrival>, val otherPunch: List<TodayOtherPunch>, val left: List<TodayDeparture>,
    val missing: List<String>,
)

fun todayView(days: List<ScoredDay>, today: String): TodayView {
    val from = shift(today, -30)
    val prev = shift(today, -1)
    val expected = days.filter { it.date >= from && it.date <= prev }.map { it.uid }.toSet()
    val now = days.filter { it.date == today }
    val seen = now.map { it.uid }.toSet()
    return TodayView(
        arrived = now.mapNotNull { r -> r.arrival?.let { TodayArrival(r.uid, it, r.late) } }.sortedBy { it.arrival },
        otherPunch = now.filter { it.arrival == null }.map { TodayOtherPunch(it.uid, it.punches[0]) },
        left = now.mapNotNull { r -> r.departure?.let { TodayDeparture(r.uid, it) } }.sortedBy { it.departure },
        missing = expected.filter { it !in seen }.sortedWith(byUid),
    )
}

enum class PeriodKind { THIS, LAST }

fun periodRange(kind: PeriodKind, today: String): Pair<String, String> {
    val first = today.take(8) + "01"
    if (kind == PeriodKind.THIS) return first to today
    val end = shift(first, -1)
    return (end.take(8) + "01") to end
}

private fun Outcome.matches(r: ScoredDay): Boolean = when (this) {
    Outcome.LATE -> r.late
    Outcome.LATE30 -> r.late30
    Outcome.EARLY -> r.early
    Outcome.BOTH -> r.late && r.early
    Outcome.MET -> r.metBoth
    Outcome.CAP -> r.underNine
}

data class DayFilter(
    val from: String? = null, val through: String? = null, val uid: String? = null,
    val coverage: Coverage? = null, val outcome: Outcome? = null,
)

// As in policy.js, an empty from, through or uid means "not set".
fun filterDays(days: List<ScoredDay>, f: DayFilter = DayFilter()): List<ScoredDay> =
    days
        .filter { r ->
            (f.from.isNullOrEmpty() || r.date >= f.from) && (f.through.isNullOrEmpty() || r.date <= f.through) &&
                (f.uid.isNullOrEmpty() || r.uid == f.uid) && (f.coverage == null || r.coverage == f.coverage) &&
                (f.outcome == null || f.outcome.matches(r))
        }
        .sortedWith(compareByDescending<ScoredDay> { it.date }.thenBy(byUid) { it.uid })
