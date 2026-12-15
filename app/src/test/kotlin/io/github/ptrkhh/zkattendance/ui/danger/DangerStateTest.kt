package io.github.ptrkhh.zkattendance.ui.danger

import io.github.ptrkhh.zkattendance.core.danger.Method
import io.github.ptrkhh.zkattendance.core.danger.PunchForm
import io.github.ptrkhh.zkattendance.core.danger.Review
import io.github.ptrkhh.zkattendance.core.danger.TimeChoice
import io.github.ptrkhh.zkattendance.core.danger.WriteOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** The rules and messages of the danger zone, with the web page's strings (danger.html) and the app's AFTER sentence. */
class DangerStateTest {
    private val at = LocalDateTime.of(2026, 12, 2, 18, 3, 12)
    private val stamp = "Wednesday 2 December 2026 at 18:03:12"
    private val after = " Before trying again, refresh from the terminal, or review again."
    private val chosen = Draft(userId = "12", state = 1, method = Method.MARK)
    private val form = PunchForm("12", 1, TimeChoice.Now, Method.MARK)
    private val receipt = Review(at, true, listOf("08:01:02"), at)

    private fun reviewed(d: Draft = chosen) = DangerState().edit(d).reviewStarted().reviewDone(d.toForm()!!, receipt)

    private fun done(
        ack: Boolean = true, display: Boolean? = true, voice: Boolean? = true, matches: Int? = 1, error: String? = null,
    ) = WriteOutcome.Done(ack, at, display, voice, matches, error)

    /** A reviewed form, written: the state after the screen lock, which writeDone ends. */
    private fun writing(method: Method) =
        reviewed(chosen.copy(method = method)).writeTapped().authPassed()

    private fun message(outcome: WriteOutcome, method: Method = Method.WRITE) = writing(method).writeDone(outcome).message

    // the draft

    @Test
    fun nothingIsChosenAtFirst() {
        val s = DangerState()
        assertNull(s.draft.userId); assertNull(s.draft.method)
        assertNull(s.draft.toForm())
        assertFalse(s.canWrite); assertFalse(s.canReview); assertFalse(s.busy)
        assertNull(s.reviewed); assertNull(s.receipt); assertNull(s.writing); assertNull(s.message)
    }

    @Test
    fun aPersonAndAMethodAreNeededForAForm() {
        assertNull(Draft(userId = "12").toForm())
        assertNull(Draft(method = Method.WRITE).toForm())
        assertEquals(PunchForm("12", 0, TimeChoice.Now, Method.WRITE), Draft(userId = "12", method = Method.WRITE).toForm())
    }

    @Test
    fun theTimeFieldsFollowTheChosenMode() {
        val base = chosen.copy(amount = 45, unit = ChronoUnit.HOURS, date = LocalDate.of(2026, 12, 1), clock = LocalTime.of(8, 5, 9))
        assertEquals(TimeChoice.Now, base.copy(mode = TimeMode.NOW).toForm()!!.time)
        assertEquals(TimeChoice.Ago(45, ChronoUnit.HOURS), base.copy(mode = TimeMode.AGO).toForm()!!.time)
        assertEquals(TimeChoice.At(LocalDateTime.of(2026, 12, 1, 8, 5, 9)), base.copy(mode = TimeMode.AT).toForm()!!.time)
        // a field the mode needs and the user left empty: no form
        assertNull(base.copy(mode = TimeMode.AGO, amount = null).toForm())
        assertNull(base.copy(mode = TimeMode.AT, date = null).toForm())
        assertNull(base.copy(mode = TimeMode.AT, clock = null).toForm())
        assertNull(base.copy(mode = null).toForm())
        // a field of another mode does not matter
        assertEquals(TimeChoice.Now, chosen.copy(mode = TimeMode.NOW, amount = null, date = null).toForm()!!.time)
    }

    @Test
    fun editSetsTheDraftAndCancelsTheReview() {
        val s = reviewed()
        assertEquals(form, s.reviewed); assertEquals(receipt, s.receipt)
        val e = s.edit(chosen.copy(state = 0))
        assertEquals(chosen.copy(state = 0), e.draft)
        assertNull(e.reviewed); assertNull(e.receipt)
        assertFalse(e.canWrite)
    }

    // review

    @Test
    fun reviewStartedSetsBusyAndClearsTheLastReviewAndMessage() {
        val r = reviewed().copy(message = Message("old", false)).reviewStarted()
        assertTrue(r.busy); assertNull(r.reviewed); assertNull(r.receipt); assertNull(r.message)
        assertFalse(r.canWrite); assertFalse(r.canReview)
    }

    @Test
    fun reviewDoneKeepsTheReviewOnlyForTheFormThatWasReviewed() {
        val s = DangerState().edit(chosen).reviewStarted().reviewDone(form, receipt)
        assertFalse(s.busy); assertEquals(form, s.reviewed); assertEquals(receipt, s.receipt)
        assertTrue(s.canWrite)
    }

    @Test
    fun reviewDoneForAFormEditedWhileTheReviewRanLeavesNothingReviewed() {
        val s = DangerState().edit(chosen).reviewStarted().edit(chosen.copy(state = 0)).reviewDone(form, receipt)
        assertFalse(s.busy); assertNull(s.reviewed); assertNull(s.receipt)
        assertFalse(s.canWrite)
        // the same when the edit leaves the draft without a form
        val t = DangerState().edit(chosen).reviewStarted().edit(chosen.copy(method = null)).reviewDone(form, receipt)
        assertNull(t.reviewed); assertNull(t.receipt)
    }

    @Test
    fun reviewFailedShowsTheTextAndStopsBeingBusy() {
        assertEquals(
            Message("Review failed: this punch already exists on the terminal.", false),
            DangerState().edit(chosen).reviewStarted().reviewFailed("this punch already exists on the terminal").message,
        )
        val s = DangerState().edit(chosen).reviewStarted().reviewFailed("terminal unreachable: no terminal is set")
        assertEquals("Review failed: terminal unreachable: no terminal is set.", s.message!!.text)
        assertFalse(s.busy); assertNull(s.reviewed)
    }

    // the screen lock

    @Test
    fun writeTappedNeedsAReviewAndSetsBusy() {
        val none = DangerState().edit(chosen)
        assertSame(none, none.writeTapped())
        val s = reviewed().writeTapped()
        assertTrue(s.busy); assertEquals(form, s.reviewed); assertNull(s.writing)
    }

    @Test
    fun aSecondWriteTappedWhileBusyChangesNothing() {
        val once = reviewed().writeTapped()
        assertSame(once, once.writeTapped())
        // also while a review is running
        val reviewing = reviewed().reviewStarted()
        assertSame(reviewing, reviewing.writeTapped())
    }

    @Test
    fun afterAuthCancelledWriteIsPossibleAgain() {
        val s = reviewed().writeTapped().authCancelled()
        assertFalse(s.busy); assertEquals(form, s.reviewed); assertEquals(receipt, s.receipt)
        assertTrue(s.canWrite)
    }

    @Test
    fun withoutAScreenLockTheWriteIsBlockedAndTheReviewStays() {
        val s = reviewed().writeTapped().authBlocked()
        assertEquals(Message("Set a screen lock in Android settings to write punches.", false), s.message)
        assertFalse(s.busy); assertEquals(form, s.reviewed)
    }

    @Test
    fun authPassedMovesTheReviewedFormToWriting() {
        val s = reviewed().writeTapped().authPassed()
        assertEquals(form, s.writing); assertNull(s.reviewed); assertEquals(receipt, s.receipt)
        assertTrue(s.busy); assertFalse(s.canWrite)
        // a second callback cannot start a second write
        assertSame(s, s.authPassed())
    }

    @Test
    fun authPassedWithoutAPromptOrAReviewDoesNothing() {
        val idle = reviewed()
        assertSame(idle, idle.authPassed())
        val empty = DangerState().reviewStarted()
        assertSame(empty, empty.authPassed())
    }

    @Test
    fun theWrittenFormIsTheReviewedOneWhateverTheDraftBecomes() {
        val s = reviewed().writeTapped().authPassed().edit(chosen.copy(userId = "99", method = Method.WRITE))
        assertEquals(form, s.writing)
    }

    // the outcome

    @Test
    fun writeDoneClearsTheWriteAndTheReceipt() {
        val s = writing(Method.WRITE).writeDone(done())
        assertFalse(s.busy); assertNull(s.writing); assertNull(s.receipt); assertNull(s.reviewed)
        assertEquals(chosen.copy(method = Method.WRITE), s.draft)
        assertFalse(s.canWrite)
    }

    @Test
    fun writtenAndConfirmed() {
        val ok = "Punch written for $stamp. The terminal confirmed it: 1 matching record on readback."
        assertEquals(Message(ok, true), message(done()))
        assertEquals(Message("$ok Terminal screen: shown. Voice: played.", true), message(done(), Method.MARK))
        assertEquals("$ok Terminal screen: failed. Voice: played.", message(done(display = false), Method.MARK)!!.text)
        assertEquals("$ok Terminal screen: failed. Voice: failed.", message(done(display = false, voice = false), Method.MARK)!!.text)
        assertEquals("$ok Terminal screen: shown. Voice: failed.", message(done(voice = false), Method.MARK)!!.text)
    }

    @Test
    fun readbackFailedAfterAnAcknowledgement() {
        val t = "The terminal acknowledged the write for $stamp, but the readback failed (SocketTimeoutException: timed out).$after"
        val o = done(matches = null, error = "SocketTimeoutException: timed out")
        assertEquals(Message(t, false), message(o))
    }

    @Test
    fun readbackFailedWithoutAnAcknowledgement() {
        val t = "The terminal did not acknowledge the write for $stamp, and the readback failed (EOFException: ).$after"
        assertEquals(Message(t, false), message(done(ack = false, matches = null, error = "EOFException: ")))
    }

    @Test
    fun notAcknowledged() {
        val t = "The terminal did not acknowledge the write. Readback found 0 matching record(s).$after"
        assertEquals(Message(t, false), message(done(ack = false, display = null, voice = null, matches = 0)))
        val one = "The terminal did not acknowledge the write. Readback found 1 matching record(s).$after"
        assertEquals(Message(one, false), message(done(ack = false, display = null, voice = null, matches = 1)))
    }

    @Test
    fun acknowledgedButTheReadbackIsNotOne() {
        assertEquals(Message("Acknowledged, but the readback found 0 matching records.$after", false), message(done(matches = 0)))
        assertEquals(Message("Acknowledged, but the readback found 2 matching records.$after", false), message(done(matches = 2)))
    }

    @Test
    fun theMarkSuffixComesLastAfterTheAfterSentence() {
        val screenAndVoice = " Terminal screen: shown. Voice: played."
        val notUsed = " The terminal screen and voice were not used, because the write was not acknowledged."
        assertEquals(
            "The terminal did not acknowledge the write. Readback found 0 matching record(s).$after$notUsed",
            message(done(ack = false, display = null, voice = null, matches = 0), Method.MARK)!!.text,
        )
        assertEquals(
            "Acknowledged, but the readback found 2 matching records.$after$screenAndVoice",
            message(done(matches = 2), Method.MARK)!!.text,
        )
        assertEquals(
            "The terminal acknowledged the write for $stamp, but the readback failed (x).$after$screenAndVoice",
            message(done(matches = null, error = "x"), Method.MARK)!!.text,
        )
        // WRITE adds nothing
        assertEquals(
            "The terminal did not acknowledge the write. Readback found 0 matching record(s).$after",
            message(done(ack = false, display = null, voice = null, matches = 0), Method.WRITE)!!.text,
        )
    }

    @Test
    fun unknownAndNotWrittenAndInvalid() {
        assertEquals(
            Message("The write outcome is unknown (EOFException). The punch may or may not be stored.$after", false),
            message(WriteOutcome.Unknown("EOFException"), Method.MARK),
        )
        assertEquals(
            Message("Nothing was written: terminal unreachable (ConnectException).", false),
            message(WriteOutcome.NotWritten("terminal unreachable (ConnectException)"), Method.MARK),
        )
        assertEquals(
            Message("This punch already exists on the terminal.", false),
            message(WriteOutcome.Invalid("this punch already exists on the terminal")),
        )
        val s = writing(Method.MARK).writeDone(WriteOutcome.Unknown("EOFException"))
        assertFalse(s.busy); assertNull(s.writing); assertNull(s.receipt)
    }

    // the text of the screen

    @Test
    fun theLabelsOfTypeAndMethod() {
        assertEquals("Check-in", typeLabel(0)); assertEquals("Check-out", typeLabel(1))
        assertEquals("Write record", methodLabel(Method.WRITE)); assertEquals("Mark attendance", methodLabel(Method.MARK))
    }

    @Test
    fun theScreenLockPromptNamesWhatIsWritten() {
        val names = mapOf("12" to "ANN LEE", "7" to "7")
        assertEquals("Ann Lee (#12) · Check-out · Mark attendance", promptSubtitle(names, form))
        assertEquals("ID 7 · Check-in · Write record", promptSubtitle(names, PunchForm("7", 0, TimeChoice.Now, Method.WRITE)))
    }

    @Test
    fun theLongDate() {
        assertEquals("Wednesday 2 December 2026", longDate(at))
        assertEquals("Thursday 1 January 2026", longDate(LocalDateTime.of(2026, 1, 1, 0, 0)))
    }
}
