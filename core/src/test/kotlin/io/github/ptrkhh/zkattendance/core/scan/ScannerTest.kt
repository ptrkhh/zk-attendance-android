package io.github.ptrkhh.zkattendance.core.scan

import io.github.ptrkhh.zkattendance.core.FakeTerminal
import io.github.ptrkhh.zkattendance.core.zk.AckServer
import io.github.ptrkhh.zkattendance.core.zk.ZkClient
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList

class ScannerTest {
    @Test
    fun hostsAroundThePhone() {
        assertEquals(253, hostsToScan("192.168.1.37", 24).size) // .1..254 without .37
        assertTrue("10.0.2.2" in hostsToScan("10.0.2.16", 24))
        // a wider network is cut down to the /24 of the address
        assertEquals((1..254).map { "172.16.5.$it" } - "172.16.5.9", hostsToScan("172.16.5.9", 16))
        assertEquals((129..254).map { "192.168.1.$it" } - "192.168.1.130", hostsToScan("192.168.1.130", 25))
        assertEquals(emptyList<String>(), hostsToScan("10.0.0.1", 32))
        assertEquals(emptyList<String>(), hostsToScan("10.0.0.1", 31))
    }

    /** The fake logs a command when it reads it, a moment after probe has closed: wait for [n] of them. */
    private fun FakeTerminal.awaitCommands(n: Int): List<Int> {
        val end = System.nanoTime() + 2_000_000_000L
        while (commands().size < n && System.nanoTime() < end) Thread.sleep(10)
        return commands()
    }

    @Test
    fun probeFindsTerminal() {
        FakeTerminal().use { t ->
            assertTrue(probe("127.0.0.1", t.port))
            assertEquals(listOf(1000, 1001), t.awaitCommands(2))
        }
    }

    @Test
    fun probeFindsTerminalWithCommKey() {
        FakeTerminal("--commkey", "123456").use { t ->
            assertTrue(probe("127.0.0.1", t.port)) // 2005 counts, and the comm key is never needed or sent
            assertEquals(listOf(1000, 1001), t.awaitCommands(2))
        }
    }

    @Test
    fun helloIsByteIdenticalToTheClients() {
        fun sent(run: (Int) -> Unit) = AckServer().use { s ->
            run(s.port)
            s.finished().map { listOf(it.cmd, it.checksum, it.replyId, it.data.toList()) }
        }
        val fromClient = sent { ZkClient("127.0.0.1", it).use { c -> c.connect() } }
        val fromProbe = sent { assertTrue(probe("127.0.0.1", it)) }
        assertEquals(2, fromProbe.size)
        assertEquals(fromClient, fromProbe)
    }

    @Test
    fun closedPortIsFalseFast() {
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val t0 = System.nanoTime()
        assertFalse(probe("127.0.0.1", port))
        val ms = (System.nanoTime() - t0) / 1_000_000
        println("closed port: probe took $ms ms")
        assertTrue("took $ms ms", ms < 1500)
    }

    @Test
    fun silentServerIsFalseAfterTheReplyTimeout() {
        // the kernel completes the handshake from the backlog, so the server never has to accept
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val t0 = System.nanoTime()
            assertFalse(probe("127.0.0.1", server.localPort, replyTimeoutMs = 300))
            val ms = (System.nanoTime() - t0) / 1_000_000
            println("silent server: probe took $ms ms with replyTimeoutMs 300")
            assertTrue("took $ms ms", ms < 300 + 500)
        }
    }

    @Test
    fun scanFindsOnlyTheTerminal() {
        FakeTerminal().use { t ->
            val calls = CopyOnWriteArrayList<Pair<Int, Int>>()
            val found = runBlocking {
                scan(listOf("127.0.0.1", "127.0.0.2", "127.0.0.3"), t.port) { done, total -> calls.add(done to total) }
            }
            assertEquals(listOf("127.0.0.1"), found)
            assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), calls) // concurrent probes, yet counted in order
        }
    }

    @Test
    fun scanReturnsHostsInAscendingOrder() {
        FakeTerminal().use { a ->
            // the same port on two more loopback addresses; the later --port overrides the fake's own "--port 0"
            fun onPort(host: String) = FakeTerminal("--host", host, "--port", a.port.toString())
            onPort("127.0.0.2").use {
                onPort("127.0.0.10").use {
                    // numeric order: as text, .10 would come before .2
                    val found = runBlocking { scan(listOf("127.0.0.10", "127.0.0.2", "127.0.0.1"), a.port, parallelism = 2) }
                    assertEquals(listOf("127.0.0.1", "127.0.0.2", "127.0.0.10"), found)
                }
            }
        }
    }

    @Test
    fun realTerminalProbe() {
        val host = System.getenv("ZK_REAL_HOST")
        assumeTrue("ZK_REAL_HOST is not set", host != null)
        assertTrue(probe(host!!))
    }
}
