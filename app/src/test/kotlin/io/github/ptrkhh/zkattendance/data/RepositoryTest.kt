package io.github.ptrkhh.zkattendance.data

import io.github.ptrkhh.zkattendance.core.model.DayRow
import io.github.ptrkhh.zkattendance.core.model.Snapshot
import io.github.ptrkhh.zkattendance.core.zk.ZkAuthException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.util.concurrent.atomic.AtomicInteger

class RepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun snapshot(name: String) =
        Snapshot(LocalDateTime.of(2026, 12, 14, 17, 42, 5), mapOf("1" to name), listOf(DayRow("2026-12-14", "1", listOf(28_800))))

    private fun repo(data: SavedData, read: suspend () -> Snapshot) = Repository(data, read, clock = { 1_000L })

    @Test
    fun failedRefreshKeepsSavedData() = runBlocking {
        val data = SavedData(tmp.root)
        val old = Saved(snapshot("Ayu Test"), 500L)
        data.save(old)
        val before = File(tmp.root, "attendance.json").readText()
        val r = repo(data) { throw IOException("unreachable") }
        r.refresh()
        assertEquals(old, r.state.value.saved)
        assertEquals(Status.Offline("unreachable"), r.state.value.status)
        assertEquals(before, File(tmp.root, "attendance.json").readText())
    }

    @Test
    fun anyFailureBecomesOffline() = runBlocking {
        val r = repo(SavedData(tmp.root)) { throw ZkAuthException("the terminal rejected the comm key") }
        r.refresh()
        assertEquals(Status.Offline("the terminal rejected the comm key"), r.state.value.status)
        val boom = repo(SavedData(tmp.root)) { error("boom") }
        boom.refresh()
        assertEquals(Status.Offline("boom"), boom.state.value.status)
    }

    @Test
    fun successfulRefreshSavesAndReportsUpdated() = runBlocking {
        val data = SavedData(tmp.root)
        lateinit var r: Repository
        var statusWhileReading: Status? = null
        r = repo(data) { statusWhileReading = r.state.value.status; snapshot("Ayu Test") }
        assertEquals(Status.NoTerminal, r.state.value.status)
        assertNull(r.state.value.saved)
        r.refresh()
        val expected = Saved(snapshot("Ayu Test"), 1_000L)
        assertEquals(Status.Loading, statusWhileReading)
        assertEquals(AppState(expected, Status.Updated(1_000L)), r.state.value)
        assertEquals(expected, data.load())
    }

    @Test
    fun startsFromTheFile() {
        val data = SavedData(tmp.root)
        val old = Saved(snapshot("Ayu Test"), 500L)
        data.save(old)
        assertEquals(AppState(old, Status.NoTerminal), repo(data) { snapshot("x") }.state.value)
    }

    @Test
    fun forgetDeletesTheFileAndTheState() = runBlocking {
        val data = SavedData(tmp.root)
        val r = repo(data) { snapshot("Ayu Test") }
        r.refresh()
        r.forget()
        assertNull(r.state.value.saved)
        assertNull(data.load())
        assertFalse(File(tmp.root, "attendance.json").exists())
    }

    @Test
    fun cancelledRefreshRestoresTheStatus() = runBlocking {
        val reading = CompletableDeferred<Unit>()
        val r = repo(SavedData(tmp.root)) { reading.complete(Unit); awaitCancellation() }
        val job = launch(Dispatchers.Default) { r.refresh() }
        reading.await()
        assertEquals(Status.Loading, r.state.value.status)
        job.cancelAndJoin()
        assertEquals(Status.NoTerminal, r.state.value.status)
    }

    @Test
    fun sessionsNeverOverlap() = runBlocking {
        val active = AtomicInteger()
        val worst = AtomicInteger()
        suspend fun session() {
            worst.accumulateAndGet(active.incrementAndGet(), { a, b -> maxOf(a, b) })
            Thread.sleep(5)
            active.decrementAndGet()
        }
        val r = repo(SavedData(tmp.root)) { session(); snapshot("Ayu Test") }
        (1..4).flatMap {
            listOf(
                async(Dispatchers.Default) { r.refresh() },
                async(Dispatchers.Default) { r.withTerminal { session() } },
            )
        }.awaitAll()
        assertEquals(1, worst.get())
    }

    @Test
    fun withTerminalRunsOffTheCallingThread() = runBlocking {
        val r = repo(SavedData(tmp.root)) { snapshot("Ayu Test") }
        val caller = Thread.currentThread()
        assertTrue(r.withTerminal { Thread.currentThread() !== caller })
    }
}
