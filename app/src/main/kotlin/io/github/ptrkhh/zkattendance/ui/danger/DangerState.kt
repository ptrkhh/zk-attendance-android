package io.github.ptrkhh.zkattendance.ui.danger

import io.github.ptrkhh.zkattendance.auth.NO_SCREEN_LOCK
import io.github.ptrkhh.zkattendance.core.danger.Method
import io.github.ptrkhh.zkattendance.core.danger.PunchForm
import io.github.ptrkhh.zkattendance.core.danger.Review
import io.github.ptrkhh.zkattendance.core.danger.TimeChoice
import io.github.ptrkhh.zkattendance.core.danger.WriteOutcome
import io.github.ptrkhh.zkattendance.ui.plain
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

// The rules and messages of danger.html (lines 116-248), kept here, free of Android, so that the unit test reaches them all.

/** A line for the screen: [ok] is green, otherwise red. */
data class Message(val text: String, val ok: Boolean)

enum class TimeMode { NOW, AGO, AT }

/**
 * What the form shows. Every field can be empty, and [toForm] is null until the ones that matter are filled: the person
 * and the method have no default. The other time fields are kept while another mode is chosen.
 */
data class Draft(
    val userId: String? = null,
    /** 0 is Check-in, 1 is Check-out; Check-in as on the web page. */
    val state: Int? = 0,
    val mode: TimeMode? = TimeMode.NOW,
    val amount: Int? = 30,
    val unit: ChronoUnit? = ChronoUnit.MINUTES,
    val date: LocalDate? = null,
    val clock: LocalTime? = null,
    val method: Method? = null,
) {
    fun toForm(): PunchForm? {
        val time = when (mode) {
            TimeMode.NOW -> TimeChoice.Now
            TimeMode.AGO -> TimeChoice.Ago(amount ?: return null, unit ?: return null)
            TimeMode.AT -> TimeChoice.At(LocalDateTime.of(date ?: return null, clock ?: return null))
            null -> return null
        }
        return PunchForm(userId ?: return null, state ?: return null, time, method ?: return null)
    }
}

private const val AFTER = " Before trying again, refresh from the terminal, or review again."
private val LONG_DATE = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.ENGLISH)
internal val CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ENGLISH)

/** "Wednesday 2 December 2026": the page asks the browser for en-GB; fixed English names here, as in Format.kt. */
fun longDate(t: LocalDateTime): String = LONG_DATE.format(t)

private fun stamp(t: LocalDateTime) = longDate(t) + " at " + CLOCK.format(t)

fun typeLabel(state: Int): String = if (state == 0) "Check-in" else "Check-out"

fun methodLabel(m: Method): String = if (m == Method.WRITE) "Write record" else "Mark attendance"

/** The line under the title of the screen lock prompt: what is about to be written. */
fun promptSubtitle(names: Map<String, String>, f: PunchForm): String =
    "${plain(names, f.userId)} · ${typeLabel(f.state)} · ${methodLabel(f.method)}"

/** What `mark()` returned, as the page tells it (danger.html 228-248). The MARK suffix is last, after [AFTER]. */
private fun outcomeMessage(o: WriteOutcome, method: Method?): Message = when (o) {
    is WriteOutcome.Invalid -> Message(o.message.replaceFirstChar { it.uppercase() } + ".", false)
    is WriteOutcome.NotWritten -> Message("Nothing was written: ${o.reason}.", false)
    is WriteOutcome.Unknown ->
        Message("The write outcome is unknown (${o.reason}). The punch may or may not be stored.$AFTER", false)
    is WriteOutcome.Done -> {
        val feedback = when {
            method != Method.MARK -> ""
            o.display == null && o.voice == null ->
                " The terminal screen and voice were not used, because the write was not acknowledged."
            else -> " Terminal screen: ${if (o.display == true) "shown" else "failed"}. Voice: ${if (o.voice == true) "played" else "failed"}."
        }
        val n = o.readbackMatches
        when {
            o.readbackError != null -> {
                val head = if (o.acknowledged) "The terminal acknowledged the write for ${stamp(o.timestamp)}, but"
                else "The terminal did not acknowledge the write for ${stamp(o.timestamp)}, and"
                Message("$head the readback failed (${o.readbackError}).$AFTER$feedback", false)
            }
            !o.acknowledged ->
                Message("The terminal did not acknowledge the write. Readback found $n matching record(s).$AFTER$feedback", false)
            n != 1 -> Message("Acknowledged, but the readback found $n matching records.$AFTER$feedback", false)
            else -> Message("Punch written for ${stamp(o.timestamp)}. The terminal confirmed it: 1 matching record on readback.$feedback", true)
        }
    }
}

/**
 * The danger zone form as a plain value; each method returns the next state. The screen never writes anything but the form in
 * [reviewed], which any edit cancels, and only once the screen lock has passed.
 */
data class DangerState(
    val draft: Draft = Draft(),
    /** The form the user has seen a receipt for: the only one that can be written. */
    val reviewed: PunchForm? = null,
    val receipt: Review? = null,
    /** The form being written now: [reviewed] moved here when the screen lock passed. */
    val writing: PunchForm? = null,
    /** A review, the screen lock prompt or a write is in progress. */
    val busy: Boolean = false,
    val message: Message? = null,
) {
    val canWrite get() = reviewed != null && !busy
    val canReview get() = draft.toForm() != null && !busy

    /** The screen lock prompt is open for [reviewed]. */
    private val awaitingLock get() = busy && reviewed != null && writing == null

    /** Any change of the form cancels the review. */
    fun edit(draft: Draft) = copy(draft = draft, reviewed = null, receipt = null)

    fun reviewStarted() = copy(busy = true, reviewed = null, receipt = null, message = null)

    /** Kept only when the form is still the one that was reviewed: it may have been edited while the terminal was read. */
    fun reviewDone(submitted: PunchForm, review: Review): DangerState =
        if (draft.toForm() == submitted) copy(busy = false, receipt = review, reviewed = submitted) else copy(busy = false)

    /** [text] is the [io.github.ptrkhh.zkattendance.core.danger.InvalidPunch] message, or "terminal unreachable: <reason>". */
    fun reviewFailed(text: String) = copy(busy = false, message = Message("Review failed: $text.", false))

    /** Busy while the screen lock prompt is open, so a second tap does nothing. */
    fun writeTapped() = if (canWrite) copy(busy = true) else this

    fun authCancelled() = copy(busy = false)

    /** The phone has no screen lock: nothing is written. */
    fun authBlocked() = copy(busy = false, message = Message(NO_SCREEN_LOCK, false))

    /** Only the first pass of an open prompt counts. [busy] stays set until [writeDone]. */
    fun authPassed(): DangerState = if (awaitingLock) copy(writing = reviewed, reviewed = null) else this

    fun writeDone(outcome: WriteOutcome) =
        copy(busy = false, writing = null, receipt = null, message = outcomeMessage(outcome, writing?.method))
}
