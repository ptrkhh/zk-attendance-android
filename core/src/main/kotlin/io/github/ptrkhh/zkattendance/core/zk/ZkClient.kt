package io.github.ptrkhh.zkattendance.core.zk

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class ZkAuthException(message: String) : IOException(message)
class ZkProtocolException(message: String) : IOException(message)

/** Thrown before any byte is sent, when [ZkClient]'s `writeAllowed` refuses the host for a write-path command. */
class WriteBlockedException(message: String) : RuntimeException(message)

/** One reply frame: the command (an ACK number or data command), session, reply ID and payload. */
class Reply(val command: Int, val session: Int, val replyId: Int, val data: ByteArray)

/** The reply ID a session starts from. The scanner's probe uses it too, so both hellos are the same bytes. */
internal const val USHRT_START = 65534
private const val MAX_FRAME = 16 shl 20 // far above any reply; stops a garbled length from allocating gigabytes

private fun u(b: ByteArray, at: Int, n: Int): Int = le(b, at, n).toInt()

/** Reads exactly one frame: the 8-byte header, then as many bytes as it announces. */
internal fun readFrame(inp: DataInputStream): Reply {
    try {
        val head = ByteArray(8).also { inp.readFully(it) }
        if (!head.copyOf(4).contentEquals(byteArrayOf(0x50, 0x50, 0x82.toByte(), 0x7d))) {
            throw ZkProtocolException("not a ZK frame")
        }
        val len = u(head, 4, 4)
        if (len < 8 || len > MAX_FRAME) throw ZkProtocolException("bad frame length $len")
        val body = ByteArray(len).also { inp.readFully(it) }
        return Reply(u(body, 0, 2), u(body, 4, 2), u(body, 6, 2), body.copyOfRange(8, len))
    } catch (e: EOFException) {
        throw ZkProtocolException("the terminal closed the connection mid-frame")
    }
}

/** Debug builds send write-path commands only to the host machine and the emulator's alias for it. */
fun debugWriteGuard(host: String): Boolean = host == "127.0.0.1" || host == "10.0.2.2"

/** The terminal screen text of the web version: `ID:<id> Check-In` or `Check-Out` (any non-zero state), cut to 16. */
fun lcdText(userId: String, state: Int): String =
    "ID:$userId ${if (state != 0) "Check-Out" else "Check-In"}".take(16)

/** Screen line 0, then voice 0, each attempted on its own: (display, voice). A failure of either is just false. */
fun feedback(c: ZkClient, userId: String, state: Int): Pair<Boolean, Boolean> {
    fun attempt(call: () -> Boolean) = try { call() } catch (_: Exception) { false }
    val display = attempt { c.writeLcd(lcdText(userId, state)) }
    val voice = attempt { c.testVoice(0) }
    return display to voice
}

/** A TCP session with a ZKTeco terminal. One command at a time, not thread-safe. */
class ZkClient(
    private val host: String,
    private val port: Int = 4370,
    private val commKey: Int = 0,
    private val timeoutMs: Int = 10_000,
    internal val maxChunk: Int = 65472,
    private val writeAllowed: (String) -> Boolean = { true },
) : Closeable {
    private var socket: Socket? = null
    private var input: DataInputStream? = null
    private var output: OutputStream? = null
    private var sessionId = 0
    private var replyId = USHRT_START

    /** Sends 1000, and 1102 with the comm key when the terminal answers 2005. */
    fun connect() {
        check(socket == null) { "already connected" }
        val s = Socket()
        try {
            s.tcpNoDelay = true
            s.soTimeout = timeoutMs
            s.connect(InetSocketAddress(host, port), timeoutMs)
            socket = s
            input = DataInputStream(s.getInputStream())
            output = s.getOutputStream()
            sessionId = 0
            replyId = USHRT_START
            var r = command(Cmd.CONNECT)
            if (r.command == Cmd.ACK_UNAUTH) {
                r = command(Cmd.AUTH, commKey(commKey, sessionId))
                if (r.command != Cmd.ACK_OK) throw ZkAuthException("the terminal rejected the comm key")
            } else if (r.command != Cmd.ACK_OK) {
                throw ZkProtocolException("connect refused with reply ${r.command}")
            }
        } catch (e: Throwable) {
            drop()
            try { s.close() } catch (_: IOException) {}
            throw e
        }
    }

    /** Stores an ATT_LOG record (3001), and on 2000 refreshes the terminal (1013). False when not acknowledged. */
    fun writeRecord(userId: String, state: Int, time: LocalDateTime): Boolean {
        // a tab or line break would split the payload into other fields
        require(userId.isNotEmpty() && userId.none { it.isISOControl() }) { "bad user id" }
        val payload = "TableName=ATT_LOG\r\n" +
            "User_PIN=$userId\tVerify_Type=1\tVerify_Time=${time.format(ATT_TIME)}\tStatus=$state\tWork_Code_ID=0\u0000"
        if (command(Cmd.SET_DATA, payload.toByteArray()).command != Cmd.ACK_OK) return false
        // the record is stored once 3001 is acknowledged, so a failed refresh does not turn this into a failure (as PHP)
        try { command(Cmd.REFRESH_DATA) } catch (_: IOException) {}
        return true
    }

    /** Shows [text] on screen line 0 (php-zkteco `writeLCD`: 3 bytes, a space, the text). */
    fun writeLcd(text: String): Boolean =
        command(Cmd.WRITE_LCD, byteArrayOf(0, 0, 0, 0x20) + text.toByteArray()).command == Cmd.ACK_OK

    /** Plays voice prompt [index], sent as 4 bytes LE. */
    fun testVoice(index: Int = 0): Boolean =
        command(Cmd.TEST_VOICE, ByteArray(4) { (index shr (8 * it)).toByte() }).command == Cmd.ACK_OK

    /** User ID to name. The terminal's buffered read (1503, 1504, 1502), as zkteco-js `getUsers`. */
    fun readUsers(): Map<String, String> = parseUsers(readBuffer(USERS, 5))

    /** Every punch in the terminal's log, in the terminal's order (zkteco-js `getAttendances`). */
    fun readAttendance(): List<Punch> = parseAttendance(readBuffer(ATTENDANCE, 0))

    /** The terminal clock (201). */
    fun readTime(): LocalDateTime {
        val r = command(Cmd.GET_TIME)
        if (r.command != Cmd.ACK_OK || r.data.size < 4) throw ZkProtocolException("bad reply ${r.command} to the time request")
        return decodeTime(le(r.data, 0, 4))
    }

    /**
     * zkteco-js `readWithBuffer`: 1503, then the data is either the reply itself (1501) or announced by 2000 or 1500 with
     * its size at data offset 1, and is fetched with 1504 in slices of at most [maxChunk] bytes. Ends with 1502. Frames
     * are read from the stream, never assumed to match TCP reads. Any IOException ends the session, as in [command].
     */
    private fun readBuffer(what: Int, fct: Int): ByteArray {
        try {
            val head = command(
                Cmd.PREPARE_BUFFER,
                ByteBuffer.allocate(11).order(ByteOrder.LITTLE_ENDIAN).put(1).putShort(what.toShort()).putInt(fct).putInt(0).array(),
            )
            val blob = when (head.command) {
                Cmd.DATA -> head.data
                Cmd.ACK_OK, Cmd.PREPARE_DATA -> {
                    if (head.data.size < 5) throw ZkProtocolException("short reply to the read request")
                    readSlices(le(head.data, 1, 4))
                }
                else -> throw ZkProtocolException("the terminal refused the read with reply ${head.command}")
            }
            command(Cmd.FREE_DATA)
            return blob
        } catch (e: IOException) {
            drop()
            throw e
        }
    }

    private fun readSlices(size: Long): ByteArray {
        if (size > MAX_BLOB) throw ZkProtocolException("the terminal announced $size bytes")
        val blob = ByteArrayOutputStream()
        while (blob.size() < size) {
            val want = minOf(size - blob.size(), maxChunk.toLong()).toInt()
            val slice = readSlice(blob.size(), want)
            // an empty or oversized slice would loop forever or leave frames behind in the stream
            if (slice.isEmpty() || slice.size > want) throw ZkProtocolException("a slice of ${slice.size} bytes for $want asked")
            blob.write(slice)
        }
        return blob.toByteArray()
    }

    /** 1504 for [want] bytes from [start], answered by one 1501, or by 1500 (size), 1501 frames and a closing 2000. */
    private fun readSlice(start: Int, want: Int): ByteArray {
        send(Cmd.READ_BUFFER, ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(start).putInt(want).array())
        var f = nextFrame()
        if (f.command == Cmd.DATA) return f.data
        if (f.command != Cmd.PREPARE_DATA || f.data.size < 4) throw ZkProtocolException("bad reply ${f.command} to a slice request")
        val size = le(f.data, 0, 4)
        if (size > want) throw ZkProtocolException("a slice of $size bytes for $want asked")
        val slice = ByteArrayOutputStream()
        while (slice.size() < size) {
            f = nextFrame()
            if (f.command != Cmd.DATA) throw ZkProtocolException("reply ${f.command} in the middle of a slice")
            slice.write(f.data)
        }
        if (nextFrame().command != Cmd.ACK_OK) throw ZkProtocolException("a slice did not end with 2000")
        return slice.toByteArray()
    }

    /**
     * Sends one command and reads its single reply frame. An ACK_ERROR reply is returned, not thrown. Any IOException
     * (a timeout or a [ZkProtocolException] included) ends the session: the socket is closed without a 1001, so a late
     * reply can never be read as the answer to the next command. Every later call then fails with "not connected".
     */
    internal fun command(cmd: Int, data: ByteArray = byteArrayOf()): Reply {
        send(cmd, data)
        return nextFrame()
    }

    private fun send(cmd: Int, data: ByteArray) {
        if (cmd in WRITE_COMMANDS && !writeAllowed(host)) throw WriteBlockedException("writes to $host are blocked")
        val out = output ?: throw IOException("not connected")
        try {
            out.write(frame(packet(cmd, sessionId, replyId, data)))
            out.flush()
        } catch (e: IOException) {
            drop()
            throw e
        }
    }

    /** Reads the next frame and continues the session and reply ID from it. Same failure rule as [command]. */
    private fun nextFrame(): Reply {
        val inp = input ?: throw IOException("not connected")
        try {
            val r = readFrame(inp)
            sessionId = r.session
            replyId = r.replyId
            return r
        } catch (e: IOException) {
            drop()
            throw e
        }
    }

    /** Sends 1001 if the session is still open, then closes the socket. Never throws. */
    override fun close() {
        val s = socket ?: return
        try {
            s.soTimeout = EXIT_WAIT_MS
            command(Cmd.EXIT)
        } catch (_: Exception) {
        } finally {
            drop()
        }
    }

    private fun drop() {
        val s = socket
        socket = null
        input = null
        output = null
        try { s?.close() } catch (_: IOException) {}
    }

    private companion object {
        const val MAX_BLOB = 256L shl 20 // a data block announced larger than this is a garbled size
        const val EXIT_WAIT_MS = 1_000
        const val USERS = 9 // data kinds of 1503 (zkteco-js REQUEST_DATA)
        const val ATTENDANCE = 13
        val WRITE_COMMANDS = setOf(Cmd.SET_DATA, Cmd.REFRESH_DATA, Cmd.WRITE_LCD, Cmd.TEST_VOICE)
        val ATT_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")
    }
}
