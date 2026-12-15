package io.github.ptrkhh.zkattendance.core.scan

import io.github.ptrkhh.zkattendance.core.zk.Cmd
import io.github.ptrkhh.zkattendance.core.zk.USHRT_START
import io.github.ptrkhh.zkattendance.core.zk.frame
import io.github.ptrkhh.zkattendance.core.zk.packet
import io.github.ptrkhh.zkattendance.core.zk.readFrame
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket

private fun ipv4(address: String): Long {
    val parts = address.split('.')
    require(parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) { "not an IPv4 address: $address" }
    return parts.fold(0L) { acc, p -> acc * 256 + p.toInt() }
}

private fun dotted(v: Long) = "${v shr 24 and 255}.${v shr 16 and 255}.${v shr 8 and 255}.${v and 255}"

/**
 * The hosts of the network of `max(prefixLength, 24)` that holds [address], ascending, without the network address, the
 * broadcast address or [address] itself. A /31 or /32 has none.
 */
fun hostsToScan(address: String, prefixLength: Int): List<String> {
    require(prefixLength in 0..32) { "bad prefix length $prefixLength" }
    val me = ipv4(address)
    val mask = (0xFFFFFFFFL shl (32 - maxOf(prefixLength, 24))) and 0xFFFFFFFFL
    val network = me and mask
    val broadcast = network or (mask.inv() and 0xFFFFFFFFL)
    return (network + 1 until broadcast).filter { it != me }.map(::dotted)
}

/**
 * True when [host] answers the ZK hello (1000) with 2000, or with 2005 (a comm key is set). Then it sends 1001 without
 * waiting for the answer, and closes. Nothing else is ever sent, not even 1102. Never throws.
 */
fun probe(host: String, port: Int = 4370, connectTimeoutMs: Int = 400, replyTimeoutMs: Int = 1000): Boolean =
    try {
        // shortcut: the reply timeout bounds each read, not the whole frame, so a host dribbling bytes can hold a probe;
        // upgrade to a deadline if a scan must always end in a fixed time
        Socket().use { s ->
            s.tcpNoDelay = true
            s.soTimeout = replyTimeoutMs
            s.connect(InetSocketAddress(host, port), connectTimeoutMs)
            val out = s.getOutputStream()
            out.write(frame(packet(Cmd.CONNECT, 0, USHRT_START, byteArrayOf())))
            val r = readFrame(DataInputStream(s.getInputStream()))
            val found = r.command == Cmd.ACK_OK || r.command == Cmd.ACK_UNAUTH
            if (found) out.write(frame(packet(Cmd.EXIT, r.session, r.replyId, byteArrayOf())))
            found
        }
    } catch (_: Exception) {
        false
    }

/**
 * Probes every host with at most [parallelism] at once and returns those that answered, ascending. [onProgress] gets
 * (done, total) after each host, one call at a time and in order, so the last call is always (total, total).
 */
suspend fun scan(
    hosts: List<String>,
    port: Int = 4370,
    parallelism: Int = 64,
    onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
): List<String> = coroutineScope {
    val slots = Semaphore(parallelism)
    val counting = Mutex()
    var done = 0
    hosts.map { host ->
        async(Dispatchers.IO) {
            val found = slots.withPermit { probe(host, port) }
            counting.withLock { onProgress(++done, hosts.size) }
            host.takeIf { found }
        }
    }.awaitAll().filterNotNull().sortedBy(::ipv4)
}
