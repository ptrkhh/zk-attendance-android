package io.github.ptrkhh.zkattendance.core.zk

import io.github.ptrkhh.zkattendance.core.model.DayRow
import io.github.ptrkhh.zkattendance.core.model.buildRows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class RecordsTest {
    private fun le(v: Long, n: Int) = ByteArray(n) { (v shr (8 * it)).toByte() }

    /** A terminal data block: the body length as 4 bytes LE, then the records. */
    private fun blob(vararg records: ByteArray): ByteArray =
        le(records.sumOf { it.size }.toLong(), 4) + records.fold(byteArrayOf()) { a, b -> a + b }

    /** Same layout as the fake terminal (checked against pyzk-plus): uid at 0, name at 11, user ID at 48. */
    private fun user(uid: Int, name: ByteArray, userId: String) = ByteArray(72).also {
        le(uid.toLong(), 2).copyInto(it, 0)
        name.copyInto(it, 11)
        userId.toByteArray().copyInto(it, 48)
    }

    private fun punch(userId: String, terminalTime: Long) = ByteArray(40).also {
        userId.toByteArray().copyInto(it, 2)
        le(terminalTime, 4).copyInto(it, 27)
    }

    @Test
    fun userRecord() {
        assertEquals(mapOf("1" to "ALEX TAN"), parseUsers(blob(user(1, "ALEX TAN".toByteArray(), "1"))))
    }

    @Test
    fun emptyNameBecomesNN() {
        assertEquals(mapOf("11" to "NN-11"), parseUsers(blob(user(4, byteArrayOf(), "11"))))
    }

    @Test
    fun nameStopsAtNulDropsMalformedBytesAndIsTrimmed() {
        // the text is cut at the NUL, the lone 0xFF is not UTF-8 and is dropped, "é" survives, the blanks are trimmed
        val name = "  An".toByteArray() + byteArrayOf(0xff.toByte()) + "é ".toByteArray() + byteArrayOf(0) + "junk".toByteArray()
        assertEquals(mapOf("7" to "Ané"), parseUsers(blob(user(7, name, "7"))))
    }

    @Test
    fun attendanceRecord() {
        assertEquals(
            listOf(Punch("10", LocalDateTime.of(2026, 12, 2, 18, 3, 12))),
            parseAttendance(blob(punch("10", 865274592))),
        )
    }

    @Test
    fun noRecords() {
        assertTrue(parseAttendance(blob()).isEmpty())
        assertTrue(parseUsers(byteArrayOf()).isEmpty())
    }

    @Test
    fun otherRecordSizesAreRejected() {
        val e = assertThrows(ZkProtocolException::class.java) { parseAttendance(blob(ByteArray(28), ByteArray(28))) }
        assertTrue(e.message, e.message!!.startsWith("unsupported record size"))
        assertThrows(ZkProtocolException::class.java) { parseUsers(blob(ByteArray(28), ByteArray(28))) }
    }

    @Test
    fun truncatedBlockIsRejected() {
        assertThrows(ZkProtocolException::class.java) { parseAttendance(blob(punch("10", 865274592)).copyOf(30)) }
    }

    @Test
    fun rowsAreSortedByDateThenUidAsStringsWithSortedSeconds() {
        val day1 = LocalDateTime.of(2026, 12, 1, 9, 0, 1)
        val day2 = LocalDateTime.of(2026, 12, 2, 8, 54, 26)
        val rows = buildRows(
            listOf(
                Punch("10", LocalDateTime.of(2026, 12, 2, 18, 26, 18)),
                Punch("10", day2),
                Punch("3", day1),
            ),
        )
        assertEquals(listOf(DayRow("2026-12-01", "3", listOf(32401)), DayRow("2026-12-02", "10", listOf(32066, 66378))), rows)
    }

    @Test
    fun uidsSortAsStringsWithinADay() {
        val t = LocalDateTime.of(2026, 12, 2, 8, 0, 0)
        assertEquals(listOf("10", "3"), buildRows(listOf(Punch("3", t), Punch("10", t))).map { it.uid })
    }
}
