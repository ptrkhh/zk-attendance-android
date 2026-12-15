package io.github.ptrkhh.zkattendance.core.zk

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime

class CodecTest {
    private val sample = LocalDateTime.of(2026, 12, 2, 18, 3, 12)

    @Test
    fun timeRoundTrip() {
        assertEquals(865274592L, encodeTime(sample))
        assertEquals(sample, decodeTime(865274592L))
    }

    @Test
    fun commKeyMatchesPhp() {
        assertArrayEquals(byteArrayOf(38, 127, 50, 233.toByte()), commKey(123456, 4242))
        assertArrayEquals(byteArrayOf(97, 125, 50, 105), commKey(0, 4242))
    }

    @Test
    fun checksumOddLengthAddsLastByteAlone() {
        // words 1 and 0, then the lone byte 5: sum 6, checksum 65535 - 6 - 1
        assertEquals(65528, checksum(byteArrayOf(1, 0, 0, 0, 5)))
    }

    @Test
    fun firstConnectFrameIsTheKnownWireBytes() {
        // reply ID 65534 goes into the checksum, the packet carries 65534 + 1 wrapped to 0
        val expected = byteArrayOf(0x50, 0x50, 0x82.toByte(), 0x7d, 8, 0, 0, 0,
            0xe8.toByte(), 0x03, 0x17, 0xfc.toByte(), 0, 0, 0, 0)
        assertArrayEquals(expected, frame(packet(Cmd.CONNECT, 0, 65534, byteArrayOf())))
    }
}
