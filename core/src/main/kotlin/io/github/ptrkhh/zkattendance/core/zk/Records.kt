package io.github.ptrkhh.zkattendance.core.zk

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.time.LocalDateTime

/** One attendance record: the user ID and the terminal's local time. */
data class Punch(val userId: String, val time: LocalDateTime)

private const val USER_SIZE = 72
private const val PUNCH_SIZE = 40

/**
 * User ID to name from a users block. A 72-byte record has the name at 11 and the user ID at 48, 24 bytes each
 * (zkteco-js `decodeUserData72`). An empty name reads as `NN-<user_id>`.
 */
fun parseUsers(blob: ByteArray): Map<String, String> =
    records(blob, USER_SIZE).associate { r ->
        val id = text(r, 48, 24)
        id to text(r, 11, 24).ifEmpty { "NN-$id" }
    }

/** Punches, in terminal order, from an attendance block of 40-byte records (zkteco-js `decodeRecordData40`). */
fun parseAttendance(blob: ByteArray): List<Punch> =
    records(blob, PUNCH_SIZE).map { Punch(text(it, 2, 24), decodeTime(le(it, 27, 4))) }

/** Splits a data block: the body length as 4 bytes LE, then fixed-size records. An empty block has none. */
private fun records(blob: ByteArray, size: Int): List<ByteArray> {
    if (blob.isEmpty()) return emptyList()
    if (blob.size < 4) throw ZkProtocolException("short data block")
    val body = le(blob, 0, 4)
    if (body > blob.size - 4) throw ZkProtocolException("data block is cut short: $body bytes announced, ${blob.size - 4} received")
    // only 72 and 40 are known; zkteco-js also has 28 and 16 byte formats for older firmware
    if (body % size != 0L) throw ZkProtocolException("unsupported record size (a $body-byte block is not a whole number of $size-byte records)")
    return (0 until body.toInt() step size).map { blob.copyOfRange(4 + it, 4 + it + size) }
}

/** UTF-8 text up to the first NUL (at most [n] bytes), malformed bytes dropped, blanks trimmed. */
private fun text(b: ByteArray, at: Int, n: Int): String {
    var end = at
    while (end < at + n && b[end] != 0.toByte()) end++
    return Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.IGNORE)
        .decode(ByteBuffer.wrap(b, at, end - at)).toString().trim()
}
