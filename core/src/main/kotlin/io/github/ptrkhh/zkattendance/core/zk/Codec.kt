package io.github.ptrkhh.zkattendance.core.zk

import java.time.DateTimeException
import java.time.LocalDateTime

/** Command and reply numbers. Ported from php-zkteco `Constants.php` (MIT, see THIRD_PARTY_NOTICES.md). */
object Cmd {
    const val CONNECT = 1000
    const val EXIT = 1001
    const val REFRESH_DATA = 1013
    const val TEST_VOICE = 1017
    const val AUTH = 1102
    const val PREPARE_DATA = 1500
    const val DATA = 1501
    const val FREE_DATA = 1502
    const val PREPARE_BUFFER = 1503
    const val READ_BUFFER = 1504
    const val FREE_SIZES = 50
    const val GET_TIME = 201
    const val WRITE_LCD = 66
    const val SET_DATA = 3001
    const val ACK_OK = 2000
    const val ACK_ERROR = 2001
    const val ACK_UNAUTH = 2005
}

private const val USHRT_MAX = 65535
private val TCP_MAGIC = byteArrayOf(0x50, 0x50, 0x82.toByte(), 0x7d)

/** Checksum of a header-plus-data buffer whose checksum field is zero (php-zkteco `checkSum`, zkteco-js `createChkSum`). */
fun checksum(b: ByteArray): Int {
    var sum = 0
    var i = 0
    while (i < b.size) {
        sum += if (i == b.size - 1) b[i].toInt() and 0xff else (b[i].toInt() and 0xff) or ((b[i + 1].toInt() and 0xff) shl 8)
        sum %= USHRT_MAX
        i += 2
    }
    return USHRT_MAX - sum - 1
}

/**
 * One command packet (php-zkteco `createHeader`): the checksum is computed with [replyId], but the packet carries
 * replyId + 1, where 65535 wraps to 0.
 */
fun packet(command: Int, sessionId: Int, replyId: Int, data: ByteArray): ByteArray {
    val buf = ByteArray(8 + data.size)
    putU16(buf, 0, command)
    putU16(buf, 4, sessionId)
    putU16(buf, 6, replyId)
    data.copyInto(buf, 8)
    putU16(buf, 2, checksum(buf))
    putU16(buf, 6, (replyId + 1) % USHRT_MAX)
    return buf
}

/** TCP framing (zkteco-js `createTCPHeader`): magic, then the packet length as 4 bytes LE. */
fun frame(packet: ByteArray): ByteArray {
    val head = TCP_MAGIC.copyOf(8)
    for (i in 0 until 4) head[4 + i] = (packet.size shr (8 * i)).toByte()
    return head + packet
}

/** Terminal time: seconds with 31-day months and 12-month years from 2000 (php-zkteco `encodeTime`). */
fun encodeTime(t: LocalDateTime): Long =
    (((t.year % 100) * 12L * 31 + (t.monthValue - 1) * 31 + t.dayOfMonth - 1) * 86400
        + (t.hour * 60 + t.minute) * 60 + t.second)

/** Inverse of [encodeTime]. A value that is not a real calendar date throws [ZkProtocolException]. */
fun decodeTime(t: Long): LocalDateTime {
    val second = (t % 60).toInt()
    val minute = (t / 60 % 60).toInt()
    val hour = (t / 3600 % 24).toInt()
    val days = t / 86400
    val day = (days % 31).toInt() + 1
    val month = (days / 31 % 12).toInt() + 1
    val year = (days / 31 / 12).toInt() + 2000
    try {
        return LocalDateTime.of(year, month, day, hour, minute, second)
    } catch (e: DateTimeException) {
        throw ZkProtocolException("terminal time $t is not a calendar date")
    }
}

/** The 4-byte AUTH payload for a comm key and session (php-zkteco `makeCommKey`). */
fun commKey(key: Int, sessionId: Int, ticks: Int = 50): ByteArray {
    var k = 0L // the key's 32 bits, reversed
    for (i in 0 until 32) k = (k shl 1) or (if (key and (1 shl i) != 0) 1L else 0L)
    k = (k + sessionId) and 0xFFFFFFFFL
    val k1 = ((k shr 8 and 0xff).toInt()) xor 'K'.code
    val k2 = ((k shr 16 and 0xff).toInt()) xor 'S'.code
    val k3 = ((k shr 24 and 0xff).toInt()) xor 'O'.code
    val b = ticks and 0xff
    return byteArrayOf((k2 xor b).toByte(), (k3 xor b).toByte(), b.toByte(), (k1 xor b).toByte())
}

/** [n] bytes of [b] from [at] as an unsigned little-endian number. */
internal fun le(b: ByteArray, at: Int, n: Int): Long =
    (0 until n).fold(0L) { acc, i -> acc or ((b[at + i].toLong() and 0xff) shl (8 * i)) }

private fun putU16(b: ByteArray, at: Int, v: Int) {
    b[at] = v.toByte()
    b[at + 1] = (v shr 8).toByte()
}
