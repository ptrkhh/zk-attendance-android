package io.github.ptrkhh.zkattendance.core.danger

import io.github.ptrkhh.zkattendance.core.FakeTerminal
import io.github.ptrkhh.zkattendance.core.danger.TimeChoice.Ago
import io.github.ptrkhh.zkattendance.core.danger.TimeChoice.At
import io.github.ptrkhh.zkattendance.core.danger.TimeChoice.Now
import io.github.ptrkhh.zkattendance.core.zk.Punch
import io.github.ptrkhh.zkattendance.core.zk.ZkClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit.DAYS
import java.time.temporal.ChronoUnit.HOURS
import java.time.temporal.ChronoUnit.MINUTES

/** The rules are tested on typed inputs; the sessions against the fake terminal (tools/fake_terminal.py) seeded with sample.csv. */
class DangerTest {
    private val now = LocalDateTime.of(2026, 12, 2, 18, 3, 12)
    private val stamp = LocalDateTime.of(2026, 12, 2, 18, 0, 0)

    private fun form(user: String = "1", state: Int = 1, time: TimeChoice = At(stamp), method: Method = Method.WRITE) =
        PunchForm(user, state, time, method)

    private fun invalid(message: String, call: () -> Unit) =
        assertEquals(message, assertThrows(InvalidPunch::class.java) { call() }.message)

    @Test
    fun resolveTimeFollowsTheWebVersion() {
        val late = LocalDateTime.of(2026, 12, 2, 0, 10)
        assertEquals(late to true, resolveTime(Now, late))
        assertEquals(LocalDateTime.of(2026, 12, 1, 23, 40) to true, resolveTime(Ago(30, MINUTES), late))
        assertEquals(LocalDateTime.of(2026, 12, 1, 0, 10) to true, resolveTime(Ago(24, HOURS), late))
        val at = LocalDateTime.of(2026, 12, 1, 18, 0)
        assertEquals(at to false, resolveTime(At(at), late))
        // the terminal stores whole seconds, so that is the time that gets written
        val (cut, _) = resolveTime(At(LocalDateTime.of(2026, 12, 2, 12, 0, 0, 750_000_000)), now)
        assertEquals(LocalDateTime.of(2026, 12, 2, 12, 0, 0), cut)
        assertEquals(0, cut.nano)
    }

    @Test
    fun resolveTimeRejections() {
        val tooLarge = "ago value is too large"
        val badAgo = "ago needs a positive whole number and unit minutes or hours"
        invalid(tooLarge) { resolveTime(Ago(99999999, HOURS), now) }
        invalid(tooLarge) { resolveTime(Ago(Int.MAX_VALUE, HOURS), now) }
        invalid(tooLarge) { resolveTime(Ago(30, MINUTES), LocalDateTime.of(2000, 1, 1, 0, 10)) } // lands in 1999
        for (v in listOf(0, -5)) invalid(badAgo) { resolveTime(Ago(v, MINUTES), now) }
        invalid(badAgo) { resolveTime(Ago(30, DAYS), now) }
        val range = "time must be between 2000 and 2099"
        invalid(range) { resolveTime(At(LocalDateTime.of(1999, 12, 31, 23, 59, 59)), now) }
        invalid(range) { resolveTime(At(LocalDateTime.of(2100, 1, 1, 0, 0, 0)), now) }
        assertEquals(LocalDateTime.of(2000, 1, 1, 0, 0) to false, resolveTime(At(LocalDateTime.of(2000, 1, 1, 0, 0)), now))
    }

    @Test
    fun validateRules() {
        val names = mapOf("10" to "A", "11" to "B")
        val seen = LocalDateTime.of(2026, 12, 2, 8, 54, 26)
        val punches = listOf(Punch("10", seen), Punch("11", LocalDateTime.of(2026, 12, 2, 12, 0)))
        fun at(s: String, user: String = "10", state: Int = 1) = form(user, state, At(LocalDateTime.parse(s)))
        // exactly 60 s ahead of the terminal clock is allowed, one second more is not
        assertEquals(LocalDateTime.parse("2026-12-02T18:04:12") to false, validate(at("2026-12-02T18:04:12"), names, punches, now))
        assertEquals(now to true, validate(form("10", 0, Now), names, punches, now))
        invalid("time is later than the terminal clock") { validate(at("2026-12-02T18:04:13"), names, punches, now) }
        invalid("this punch already exists on the terminal") { validate(at("2026-12-02T08:54:26"), names, punches, now) }
        invalid("this punch already exists on the terminal") { validate(at("2026-12-02T08:54:26.5"), names, punches, now) }
        invalid("unknown user") { validate(at("2026-12-02T12:00:00", user = "99"), names, punches, now) }
        for (state in listOf(2, -1)) invalid("state must be 0 or 1") { validate(at("2026-12-02T12:00:00", state = state), names, punches, now) }
        // another user's punch at the same second is no duplicate
        validate(at("2026-12-02T12:00:00"), names, punches, now)
        // the checks run in the web version's order: user, state, time
        invalid("unknown user") { validate(at("2026-12-02T12:00:00", user = "99", state = 2), names, punches, now) }
        invalid("state must be 0 or 1") { validate(at("1999-01-01T00:00:00", state = 2), names, punches, now) }
        invalid("time must be between 2000 and 2099") { validate(at("1999-01-01T00:00:00"), names, punches, now) }
    }

    // ---- sessions against the fake terminal ----

    private fun <T> fake(vararg args: String, body: (FakeTerminal) -> T): T =
        FakeTerminal("--now", "2026-12-02 18:03:12", *args).use(body)

    private fun opener(t: FakeTerminal, writeAllowed: (String) -> Boolean = { true }): () -> ZkClient =
        { ZkClient("127.0.0.1", t.port, timeoutMs = 5_000, writeAllowed = writeAllowed) }

    private fun deadPort(): Int = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }

    // what the fake sees: hello, users, attendance, time, [the write], bye. A readback is hello, attendance, bye.
    private val reads = listOf(1503, 1502, 1503, 1504, 1502, 201)
    private val readback = listOf(1000, 1503, 1504, 1502, 1001)

    @Test
    fun reviewListsThatDaysPunchesAndCrossesMidnight() {
        // 30 minutes before 00:10 is on the previous day, where user 10 has two punches
        fake("--now", "2026-12-02 00:10:00") { t ->
            val r = review(opener(t), form("10", 1, Ago(30, MINUTES)))
            assertEquals(
                Review(LocalDateTime.of(2026, 12, 1, 23, 40), true, listOf("08:59:59", "18:30:30"), LocalDateTime.of(2026, 12, 2, 0, 10)),
                r,
            )
            assertEquals(listOf(1000) + reads + 1001, t.commands())
        }
    }

    @Test
    fun reviewOfAnAtTimeDoesNotResolveAtWrite() {
        fake { t ->
            val r = review(opener(t), form("1", 0, At(LocalDateTime.of(2026, 12, 2, 12, 0))))
            assertEquals(listOf("08:50:45"), r.punchesThatDay)
            assertEquals(false, r.resolvesAtWrite)
            assertEquals(now, r.terminalTime)
        }
    }

    @Test
    fun reviewRejectsAnInvalidFormAndStillClosesTheSession() {
        fake { t ->
            invalid("unknown user") { review(opener(t), form("99")) }
            assertEquals(listOf(1000) + reads + 1001, t.commands())
        }
    }

    @Test
    fun reviewPassesTheClientsExceptionOn() {
        val open = { ZkClient("127.0.0.1", deadPort(), timeoutMs = 5_000) }
        assertThrows(IOException::class.java) { review(open, form()) }
    }

    @Test
    fun writeStoresThePunchAndReadsItBack() {
        fake { t ->
            assertEquals(WriteOutcome.Done(true, stamp, null, null, 1, null), write(opener(t), form()))
            assertEquals(listOf(1000) + reads + listOf(3001, 1013, 1001) + readback, t.commands())
        }
    }

    @Test
    fun markAddsDisplayAndVoice() {
        fake { t ->
            assertEquals(WriteOutcome.Done(true, stamp, true, true, 1, null), write(opener(t), form(method = Method.MARK)))
            assertEquals(listOf(1000) + reads + listOf(3001, 1013, 66, 1017, 1001) + readback, t.commands())
        }
    }

    @Test
    fun aRefusedWriteIsDoneButNotAcknowledgedAndGetsNoFeedback() {
        fake("--refuse-writes") { t ->
            assertEquals(WriteOutcome.Done(false, stamp, null, null, 0, null), write(opener(t), form(method = Method.MARK)))
            assertEquals(listOf(1000) + reads + listOf(3001, 1001) + readback, t.commands())
        }
    }

    @Test
    fun refusedFeedbackNeverChangesTheWrite() {
        fake("--refuse-feedback") { t ->
            assertEquals(WriteOutcome.Done(true, stamp, false, false, 1, null), write(opener(t), form(method = Method.MARK)))
            assertEquals(listOf(1000) + reads + listOf(3001, 1013, 66, 1017, 1001) + readback, t.commands())
        }
    }

    @Test
    fun aDuplicateIsInvalidAndSendsNothing() {
        fake { t ->
            val dup = form(time = At(LocalDateTime.of(2026, 12, 2, 8, 50, 45)))
            assertEquals(WriteOutcome.Invalid("this punch already exists on the terminal"), write(opener(t), dup))
            assertEquals(listOf(1000) + reads + 1001, t.commands())
        }
    }

    @Test
    fun noTerminalMeansNotWritten() {
        val open = { ZkClient("127.0.0.1", deadPort(), timeoutMs = 5_000) }
        assertEquals(WriteOutcome.NotWritten("terminal unreachable (ConnectException)"), write(open, form()))
    }

    @Test
    fun aWrongCommKeyMeansNotWritten() {
        fake("--commkey", "123456") { t ->
            assertEquals(WriteOutcome.NotWritten("terminal unreachable (ZkAuthException)"), write(opener(t), form()))
            assertEquals(listOf(1000, 1102), t.commands())
        }
    }

    @Test
    fun aBlockedHostIsNotWrittenAndSendsNoWriteCommand() {
        fake { t ->
            val out = write(opener(t, writeAllowed = { false }), form(method = Method.MARK))
            assertEquals(WriteOutcome.NotWritten("debug builds write only to 127.0.0.1 or 10.0.2.2"), out)
            assertEquals(listOf(1000) + reads + 1001, t.commands())
        }
    }

    @Test
    fun aConnectionLostAtTheWriteIsUnknownAndNeverRetried() {
        // the fake stores the punch, then closes without answering: the write may well have happened
        fake("--drop-after-write") { t ->
            assertEquals(WriteOutcome.Unknown("ZkProtocolException"), write(opener(t), form()))
            assertEquals(listOf(1000) + reads + 3001, t.commands())
        }
    }

    @Test
    fun aFailedReadbackIsReportedAndNeverChangesTheWrite() {
        fake { t ->
            var sessions = 0
            val open = { ZkClient("127.0.0.1", if (++sessions == 1) t.port else deadPort(), timeoutMs = 5_000) }
            val out = write(open, form()) as WriteOutcome.Done
            assertEquals(WriteOutcome.Done(true, stamp, null, null, null, out.readbackError), out)
            assertTrue(out.readbackError, out.readbackError!!.startsWith("ConnectException: "))
            assertEquals(listOf(1000) + reads + listOf(3001, 1013, 1001), t.commands())
        }
    }
}
