package io.github.ptrkhh.zkattendance.core.zk

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.time.LocalDateTime
import kotlin.concurrent.thread

class WriteTest {
    private val stamp = LocalDateTime.of(2026, 12, 2, 18, 3, 12)

    private fun session(
        refuse: Boolean = false,
        dribble: Boolean = false,
        silentOn: Int? = null,
        timeoutMs: Int = 5_000,
        writeAllowed: (String) -> Boolean = { true },
        body: (ZkClient) -> Unit,
    ): List<AckServer.Seen> = AckServer(refuse, dribble, silentOn).use { server ->
        ZkClient("127.0.0.1", server.port, timeoutMs = timeoutMs, writeAllowed = writeAllowed).use { c ->
            c.connect()
            body(c)
        }
        server.finished()
    }

    @Test
    fun packetMatchesPhp() {
        var ok = false
        val seen = session { ok = it.writeRecord("10", 1, stamp) }
        assertTrue(ok)
        assertEquals(listOf(1000, 3001, 1013, 1001), seen.map { it.cmd })
        assertEquals(listOf(0, 1, 2, 3), seen.map { it.replyId })
        assertEquals(23650 to 1, seen[1].checksum to seen[1].replyId)
        assertArrayEquals(
            "TableName=ATT_LOG\r\nUser_PIN=10\tVerify_Type=1\tVerify_Time=2026-12-02T18:03:12\tStatus=1\tWork_Code_ID=0\u0000".toByteArray(),
            seen[1].data,
        )
    }

    @Test
    fun stateZeroKeepsVerifyTypeOne() {
        val seen = session { assertTrue(it.writeRecord("10", 0, stamp)) }
        assertArrayEquals(
            "TableName=ATT_LOG\r\nUser_PIN=10\tVerify_Type=1\tVerify_Time=2026-12-02T18:03:12\tStatus=0\tWork_Code_ID=0\u0000".toByteArray(),
            seen[1].data,
        )
    }

    @Test
    fun refusedWriteSkipsRefresh() {
        var ok = true
        val seen = session(refuse = true) { ok = it.writeRecord("10", 1, stamp) }
        assertFalse(ok)
        assertEquals(listOf(1000, 3001, 1001), seen.map { it.cmd })
    }

    @Test
    fun markFeedbackPackets() {
        var fb: Pair<Boolean, Boolean>? = null
        val seen = session {
            assertTrue(it.writeRecord("10", 1, stamp))
            fb = feedback(it, "10", 1)
        }
        assertEquals(true to true, fb)
        assertEquals(listOf(1000, 3001, 1013, 66, 1017, 1001), seen.map { it.cmd })
        assertArrayEquals(byteArrayOf(0, 0, 0, 0x20) + "ID:10 Check-Out".toByteArray(), seen[3].data)
        assertArrayEquals(byteArrayOf(0, 0, 0, 0), seen[4].data)
    }

    @Test
    fun lcdTextIsCutToSixteenAndNonZeroMeansCheckOut() {
        assertEquals("ID:12345 Check-O", lcdText("12345", 1))
        assertEquals("ID:7 Check-In", lcdText("7", 0))
        assertEquals("ID:7 Check-Out", lcdText("7", 2))
    }

    @Test
    fun blockedWriteSendsNothing() {
        var fb: Pair<Boolean, Boolean>? = null
        val seen = session(writeAllowed = { false }) {
            assertThrows(WriteBlockedException::class.java) { it.writeRecord("10", 1, stamp) }
            fb = feedback(it, "10", 1)
        }
        assertEquals(false to false, fb)
        assertEquals(listOf(1000, 1001), seen.map { it.cmd })
    }

    @Test
    fun debugGuardAllowsOnlyLocalHosts() {
        assertTrue(debugWriteGuard("127.0.0.1") && debugWriteGuard("10.0.2.2") && !debugWriteGuard("192.168.1.50"))
    }

    @Test
    fun repliesSplitIntoSingleBytesAreReassembled() {
        var ok = false
        val seen = session(dribble = true) { ok = it.writeRecord("10", 1, stamp) }
        assertTrue(ok)
        assertEquals(listOf(1000, 3001, 1013, 1001), seen.map { it.cmd })
    }

    @Test
    fun unansweredCommandClosesTheSessionWithoutExit() {
        var ok = false
        var fb: Pair<Boolean, Boolean>? = null
        var later: Exception? = null
        // 66 is recorded but never answered: the read times out, and nothing more may be sent on that connection
        val seen = session(silentOn = Cmd.WRITE_LCD, timeoutMs = 300) {
            ok = it.writeRecord("10", 1, stamp)
            fb = feedback(it, "10", 1)
            later = try { it.testVoice(); null } catch (e: Exception) { e }
        }
        assertTrue(ok)
        assertEquals(false to false, fb)
        assertEquals(listOf(1000, 3001, 1013, 66), seen.map { it.cmd })
        assertEquals("not connected", later?.message)
        assertTrue(later is IOException)
    }

    @Test
    fun commandBeforeConnectIsAnIoFailure() {
        val e = assertThrows(IOException::class.java) { ZkClient("127.0.0.1", 1).testVoice() }
        assertEquals("not connected", e.message)
    }

    @Test
    fun badMagicIsAProtocolError() {
        val port = serveOnce(ByteArray(16) { 7 })
        assertThrows(ZkProtocolException::class.java) { ZkClient("127.0.0.1", port, timeoutMs = 5_000).connect() }
    }

    @Test
    fun connectionClosedMidFrameIsAProtocolError() {
        // a good header promising 8 bytes, then only 3 of them
        val port = serveOnce(byteArrayOf(0x50, 0x50, 0x82.toByte(), 0x7d, 8, 0, 0, 0, 1, 2, 3))
        assertThrows(ZkProtocolException::class.java) { ZkClient("127.0.0.1", port, timeoutMs = 5_000).connect() }
    }

    /** Accepts one connection on 127.0.0.1, reads the request, sends [bytes] and closes. Returns the port. */
    private fun serveOnce(bytes: ByteArray): Int {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            server.use { s ->
                s.accept().use { c ->
                    c.soTimeout = 5_000
                    c.getInputStream().read(ByteArray(64))
                    c.getOutputStream().write(bytes)
                }
            }
        }
        return server.localPort
    }
}
