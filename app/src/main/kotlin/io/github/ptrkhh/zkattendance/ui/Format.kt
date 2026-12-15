package io.github.ptrkhh.zkattendance.ui

import io.github.ptrkhh.zkattendance.core.policy.clock
import io.github.ptrkhh.zkattendance.core.policy.spanLabel
import io.github.ptrkhh.zkattendance.data.Saved
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.Collator
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// The formatting of index.html lines 198-235. Display text only: the numbers come from Policy.

const val DASH = "—"

/** JS `toFixed(1)`: rounds the exact binary value, ties up. `String.format` would round the decimal text instead (0.35 gives 0.4). */
fun fixed1(v: Double): String = BigDecimal(v).setScale(1, RoundingMode.HALF_UP).toPlainString()

fun int(v: Int): String = String.format(Locale.US, "%,d", v)

fun pct(v: Double?): String = when {
    v == null || !v.isFinite() -> DASH
    v == 0.0 -> "0%"
    else -> fixed1(v * 100) + "%"
}

/** JS `String(Math.round(v * 10) / 10)`: one decimal, dropped when it is zero. */
fun num(v: Double?): String {
    if (v == null || !v.isFinite()) return DASH
    val r = Math.round(v * 10) / 10.0   // Math.round rounds half up, as JS does
    return if (r == Math.floor(r)) r.toLong().toString() else r.toString()
}

fun hm(s: Int?): String = if (s == null) DASH else clock(s).take(5)
fun hms(s: Int?): String = if (s == null) DASH else clock(s)
fun span(s: Int?): String = spanLabel(s)

fun mins(minutes: Double): String {
    val m = Math.round(minutes)
    return if (m < 60) "$m min" else "${m / 60}h ${(m % 60).toString().padStart(2, '0')}m"
}

fun lateLabel(seconds: Int): String = seconds.div(60).let { if (it < 1) "Late <1 min" else "Late $it min" }

fun earlyLabel(allowed: Int, departure: Int): String =
    (allowed - departure).div(60).let { if (it < 1) "Left <1 min early" else "Left $it min early" }

// Names are stored in capitals on the terminal; shown in normal case. A name equal to the ID means unnamed.
private val WORD_START = Regex("(^|[\\s'.-])(\\p{L})")

fun titleCase(s: String): String = WORD_START.replace(s.lowercase()) { it.groupValues[1] + it.groupValues[2].uppercase() }

fun nameOf(names: Map<String, String>, uid: String): String? {
    val n = names[uid]
    return when {
        n.isNullOrEmpty() || n == uid -> null
        n == n.uppercase() -> titleCase(n)
        else -> n
    }
}

/** The name and the "#id" beside it, or "ID 12" alone for an unnamed person. */
fun who(names: Map<String, String>, uid: String): Pair<String, String?> =
    nameOf(names, uid)?.let { it to "#$uid" } ?: ("ID $uid" to null)

fun plain(names: Map<String, String>, uid: String): String = nameOf(names, uid)?.let { "$it (#$uid)" } ?: "ID $uid"

/** Named people by name, then the unnamed by ID (zero-padded, so 9 comes before 10). */
fun byName(names: Map<String, String>): Comparator<String> {
    val collator = Collator.getInstance(Locale.ENGLISH)
    return Comparator { a, b ->
        val x = nameOf(names, a)
        val y = nameOf(names, b)
        when {
            x != null && y != null -> collator.compare(x, y)
            x != null -> -1
            y != null -> 1
            else -> a.padStart(4, '0').compareTo(b.padStart(4, '0'))
        }
    }
}

// Fixed English names: the web page asks the browser for en-GB, whose "Sept" differs between ICU versions.
private fun pattern(p: String) = DateTimeFormatter.ofPattern(p, Locale.ENGLISH)
private val F_DAY = pattern("EEEE d MMMM")
private val F_WEEKDAY = pattern("EEE")
private val F_DATE = pattern("d MMM yyyy")
private val F_DAY_MONTH = pattern("d MMM")
private val F_MONTH = pattern("MMM")
private val F_MONTH_YEAR = pattern("MMMM yyyy")

fun fmtDay(date: String): String = F_DAY.format(LocalDate.parse(date))
fun fmtWeekday(date: String): String = F_WEEKDAY.format(LocalDate.parse(date))
fun fmtDate(date: String): String = F_DATE.format(LocalDate.parse(date))
fun fmtMonth(month: String): String = F_MONTH.format(LocalDate.parse("$month-01"))
fun fmtMonthYear(month: String): String = F_MONTH_YEAR.format(LocalDate.parse("$month-01"))

fun rangeText(a: String, b: String): String = when {
    a == b -> fmtDate(a)
    a.take(7) == b.take(7) -> "${LocalDate.parse(a).dayOfMonth}–${fmtDate(b)}"
    a.take(4) == b.take(4) -> "${F_DAY_MONTH.format(LocalDate.parse(a))} – ${fmtDate(b)}"
    else -> "${fmtDate(a)} – ${fmtDate(b)}"
}

/** The terminal clock now: the clock at the last read plus the time since this phone downloaded it. A phone clock set back does not run it backwards. */
fun terminalNow(saved: Saved, nowMillis: Long): LocalDateTime =
    saved.snapshot.terminalTime.plusSeconds(((nowMillis - saved.downloadedAtMillis).coerceAtLeast(0)) / 1000)
