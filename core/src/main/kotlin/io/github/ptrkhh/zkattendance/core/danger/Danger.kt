package io.github.ptrkhh.zkattendance.core.danger

import io.github.ptrkhh.zkattendance.core.zk.Punch
import io.github.ptrkhh.zkattendance.core.zk.WriteBlockedException
import io.github.ptrkhh.zkattendance.core.zk.ZkClient
import io.github.ptrkhh.zkattendance.core.zk.feedback
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

// The rules and the write session of the web version's danger zone (server.py `resolve_time`, `validate`, `review`, `mark`).

/** WRITE only stores the punch. MARK also shows its text on the terminal screen and plays the voice prompt. */
enum class Method { WRITE, MARK }

sealed interface TimeChoice {
    /** The terminal clock. */
    data object Now : TimeChoice

    /** [value] [unit] before the terminal clock. [unit] must be MINUTES or HOURS. */
    data class Ago(val value: Int, val unit: ChronoUnit) : TimeChoice

    data class At(val time: LocalDateTime) : TimeChoice
}

data class PunchForm(val userId: String, val state: Int, val time: TimeChoice, val method: Method)

/** The form breaks a rule. The message is the web version's and is shown to the user as it is. */
class InvalidPunch(message: String) : Exception(message)

data class Review(
    val timestamp: LocalDateTime,
    val resolvesAtWrite: Boolean,
    /** `HH:mm:ss` of the user's punches on [timestamp]'s date, in time order. */
    val punchesThatDay: List<String>,
    val terminalTime: LocalDateTime,
)

sealed interface WriteOutcome {
    /** A rule failed. Nothing was sent. */
    data class Invalid(val message: String) : WriteOutcome

    /** Nothing was written: the terminal could not be reached, or the build does not allow writing to this host. */
    data class NotWritten(val reason: String) : WriteOutcome

    /** The session failed after connecting, so the punch may or may not be stored. [reason] is the exception's class name. Never retry blindly. */
    data class Unknown(val reason: String) : WriteOutcome

    /** The write session finished. [display] and [voice] are null unless the method was MARK and the write was acknowledged. */
    data class Done(
        val acknowledged: Boolean,
        val timestamp: LocalDateTime,
        val display: Boolean?,
        val voice: Boolean?,
        /** How many punches with this user ID and time the terminal holds afterwards, or null when the readback failed. */
        val readbackMatches: Int?,
        val readbackError: String?,
    ) : WriteOutcome
}

private val DAY_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

/** The time to store, and whether it is the terminal clock at write time (now and ago) rather than a fixed time (at). */
fun resolveTime(choice: TimeChoice, terminalNow: LocalDateTime): Pair<LocalDateTime, Boolean> = when (choice) {
    TimeChoice.Now -> terminalNow to true
    is TimeChoice.Ago -> {
        if (choice.value <= 0 || (choice.unit != ChronoUnit.MINUTES && choice.unit != ChronoUnit.HOURS)) {
            throw InvalidPunch("ago needs a positive whole number and unit minutes or hours")
        }
        // the terminal's time code holds only 2000 to 2099
        val t = terminalNow.minus(choice.value.toLong(), choice.unit)
        if (t.year < 2000) throw InvalidPunch("ago value is too large")
        t to true
    }
    is TimeChoice.At -> {
        if (choice.time.year !in 2000..2099) throw InvalidPunch("time must be between 2000 and 2099")
        // the terminal stores whole seconds: cut here, so the duplicate check, the write and the readback agree
        choice.time.truncatedTo(ChronoUnit.SECONDS) to false
    }
}

/** The rules, in the web version's order. Returns the time to store and whether it resolves at write; throws [InvalidPunch]. */
fun validate(
    form: PunchForm,
    names: Map<String, String>,
    punches: List<Punch>,
    terminalNow: LocalDateTime,
): Pair<LocalDateTime, Boolean> {
    if (form.userId !in names) throw InvalidPunch("unknown user")
    if (form.state != 0 && form.state != 1) throw InvalidPunch("state must be 0 or 1")
    val resolved = resolveTime(form.time, terminalNow)
    if (resolved.first > terminalNow.plusSeconds(60)) throw InvalidPunch("time is later than the terminal clock")
    if (punches.any { it.userId == form.userId && it.time == resolved.first }) {
        throw InvalidPunch("this punch already exists on the terminal")
    }
    return resolved
}

/**
 * Reads the terminal and validates [form], sending nothing that writes. [open] returns a new client that is not connected
 * yet; it is connected here and always closed. Throws [InvalidPunch], or the client's exception when the terminal fails.
 */
fun review(open: () -> ZkClient, form: PunchForm): Review = open().use { c ->
    c.connect()
    val names = c.readUsers()
    val punches = c.readAttendance()
    val now = c.readTime()
    val (timestamp, atWrite) = validate(form, names, punches, now)
    val that = punches.filter { it.userId == form.userId && it.time.toLocalDate() == timestamp.toLocalDate() }
    Review(timestamp, atWrite, that.map { it.time }.sorted().map { it.format(DAY_TIME) }, now)
}

private fun unreachable(e: Exception) = WriteOutcome.NotWritten("terminal unreachable (${e.javaClass.simpleName})")

/**
 * `mark()` of the web version, without the password. Session 1 connects, reads, validates, writes and, for MARK after an
 * acknowledged write, sends the screen text and voice. Session 2 reads the punches back and counts the ones that match.
 * A failure after the connect is [WriteOutcome.Unknown] and is never retried: a second write could store the punch twice.
 * [open] returns a new client that is not connected yet; every client it returns is closed here.
 */
fun write(open: () -> ZkClient, form: PunchForm): WriteOutcome {
    val timestamp: LocalDateTime
    val acknowledged: Boolean
    var display: Boolean? = null
    var voice: Boolean? = null
    try {
        // not connected means nothing was sent, whatever went wrong, an auth failure included
        val client = try { open() } catch (e: Exception) { return unreachable(e) }
        client.use { c ->
            try { c.connect() } catch (e: Exception) { return unreachable(e) }
            val names = c.readUsers()
            val punches = c.readAttendance()
            timestamp = validate(form, names, punches, c.readTime()).first
            acknowledged = c.writeRecord(form.userId, form.state, timestamp)
            if (acknowledged && form.method == Method.MARK) {
                feedback(c, form.userId, form.state).let { (d, v) -> display = d; voice = v }
            }
        }
    } catch (e: InvalidPunch) {
        return WriteOutcome.Invalid(e.message.orEmpty())
    } catch (e: WriteBlockedException) {
        return WriteOutcome.NotWritten("debug builds write only to 127.0.0.1 or 10.0.2.2")
    } catch (e: Exception) {
        return WriteOutcome.Unknown(e.javaClass.simpleName)
    }

    var matches: Int? = null
    var readbackError: String? = null
    try {
        open().use { c ->
            c.connect()
            matches = c.readAttendance().count { it.userId == form.userId && it.time == timestamp }
        }
    } catch (e: Exception) {
        readbackError = "${e.javaClass.simpleName}: ${e.message.orEmpty()}"
    }
    return WriteOutcome.Done(acknowledged, timestamp, display, voice, matches, readbackError)
}
