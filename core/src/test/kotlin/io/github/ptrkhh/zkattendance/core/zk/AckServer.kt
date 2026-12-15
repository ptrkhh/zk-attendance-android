package io.github.ptrkhh.zkattendance.core.zk

import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/**
 * In-process port of test_write.py's fake terminal: answers every command with 2000 (session 4242, echoed reply ID),
 * or 2001 to 3001 when [refuseWrites]. Records each request and stops after 1001. With [dribble] each reply goes out
 * one byte at a time, so the client cannot rely on one read() per frame. With [silentOn] it records that command but
 * never answers it, and then it treats the end of that connection (EOF) as the end of the test, since no 1001 will
 * come. Binds to 127.0.0.1 only.
 */
class AckServer(
    private val refuseWrites: Boolean = false,
    private val dribble: Boolean = false,
    private val silentOn: Int? = null,
) : Closeable {
    class Seen(val cmd: Int, val checksum: Int, val replyId: Int, val data: ByteArray)

    val seen: MutableList<Seen> = CopyOnWriteArrayList()
    private val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = server.localPort
    private val worker = thread(isDaemon = true) { serve() }

    /** Waits for the 1001 and returns what the server saw. */
    fun finished(): List<Seen> {
        worker.join(5_000)
        check(!worker.isAlive) { "the client never sent 1001" }
        return seen.toList()
    }

    private fun serve() {
        var done = false
        while (!done) {
            val c = try { server.accept() } catch (_: SocketException) { return }
            c.tcpNoDelay = true
            c.soTimeout = 5_000
            c.use {
                try {
                    val input = DataInputStream(c.getInputStream())
                    while (!done) {
                        val head = ByteArray(8).also { input.readFully(it) }
                        val body = ByteArray(le(head, 4, 4)).also { input.readFully(it) }
                        val cmd = le(body, 0, 2)
                        val replyId = le(body, 6, 2)
                        seen.add(Seen(cmd, le(body, 2, 2), replyId, body.copyOfRange(8, body.size)))
                        if (cmd == silentOn) continue
                        val answer = if (refuseWrites && cmd == Cmd.SET_DATA) Cmd.ACK_ERROR else Cmd.ACK_OK
                        val reply = byteArrayOf(0x50, 0x50, 0x82.toByte(), 0x7d, 8, 0, 0, 0) +
                            u16(answer) + u16(0) + u16(4242) + u16(replyId)
                        val out = c.getOutputStream()
                        if (dribble) reply.forEach { out.write(it.toInt()); out.flush(); Thread.sleep(2) } else out.write(reply)
                        done = cmd == Cmd.EXIT
                    }
                } catch (_: EOFException) {
                    if (silentOn != null) done = true
                } catch (_: IOException) {
                }
            }
        }
    }

    override fun close() {
        server.close()
        worker.join(5_000)
    }

    private fun u16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())

    private fun le(b: ByteArray, at: Int, n: Int): Int =
        (0 until n).fold(0) { acc, i -> acc or ((b[at + i].toInt() and 0xff) shl (8 * i)) }
}
