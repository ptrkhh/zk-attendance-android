package io.github.ptrkhh.zkattendance.core.zk

import io.github.ptrkhh.zkattendance.core.FakeTerminal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDateTime

/** Reads from the fake terminal (tools/fake_terminal.py) seeded with sample.csv. */
class ReadTest {
    private val rows = File("src/test/resources/sample.csv").readLines().drop(1).map { it.split(',') }
    private val names = rows.associate { it[0] to it[1].ifEmpty { "NN-${it[0]}" } }
    private val punches = rows.map { Punch(it[0], LocalDateTime.parse(it[2].replace(' ', 'T'))) }
    private val now = LocalDateTime.of(2026, 12, 2, 18, 3, 12)

    /** Reads everything with a fresh client and returns the commands the fake saw. */
    private fun readAll(vararg fake: String, maxChunk: Int = 65472, commKey: Int = 0): List<Int> =
        FakeTerminal("--now", "2026-12-02 18:03:12", *fake).use { t ->
            ZkClient("127.0.0.1", t.port, commKey = commKey, maxChunk = maxChunk).use { c ->
                c.connect()
                assertEquals(names, c.readUsers())
                assertEquals(punches, c.readAttendance())
                assertEquals(now, c.readTime())
            }
            t.commands()
        }

    @Test
    fun defaultFake() {
        // users fit in one 1501; the attendance block is over 1024 bytes and comes as one chunk
        assertEquals(listOf(1000, 1503, 1502, 1503, 1504, 1502, 201, 1001), readAll())
    }

    @Test
    fun smallChunks() {
        val seen = readAll("--max-direct", "0", maxChunk = 64)
        assertTrue(seen.toString(), seen.count { it == 1504 } >= 2)
    }

    @Test
    fun streamChunks() {
        readAll("--max-direct", "0", "--stream-chunks")
        // several streamed chunks in a row: the closing 2000 of each must be consumed before the next request
        val seen = readAll("--max-direct", "0", "--stream-chunks", maxChunk = 64)
        assertTrue(seen.toString(), seen.count { it == 1504 } >= 2)
    }

    @Test
    fun splitStreamedSlices() {
        // 25-byte frames cut through records, and even a 64-byte slice arrives as several 1501 frames
        readAll("--max-direct", "0", "--stream-chunks", "--split-data", "25")
        val seen = readAll("--max-direct", "0", "--stream-chunks", "--split-data", "25", maxChunk = 64)
        assertTrue(seen.toString(), seen.count { it == 1504 } >= 2)
    }

    @Test
    fun commKey() {
        FakeTerminal("--commkey", "123456").use { t ->
            ZkClient("127.0.0.1", t.port, commKey = 123456).use { c ->
                c.connect()
                assertEquals(names, c.readUsers())
            }
            assertThrows(ZkAuthException::class.java) { ZkClient("127.0.0.1", t.port, commKey = 0).connect() }
        }
    }

    @Test
    fun aReadSessionSendsOnlyReadCommands() {
        val seen = readAll("--max-direct", "0", "--stream-chunks", "--commkey", "123456", commKey = 123456)
        assertEquals(setOf(1000, 1102, 1503, 1504, 1502, 201, 1001), seen.toSet())
    }
}
