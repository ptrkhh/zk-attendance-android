package io.github.ptrkhh.zkattendance.data

import io.github.ptrkhh.zkattendance.core.model.Snapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface Status {
    data object NoTerminal : Status
    data object Loading : Status
    data class Updated(val atMillis: Long) : Status
    data class Offline(val error: String?) : Status
}

data class AppState(val saved: Saved?, val status: Status)

/**
 * The data the screens show, and the one door to the terminal: [refresh] and every [withTerminal] session (a scan, a
 * connection check, a review, a write) take the same lock, so only one runs at a time.
 */
class Repository(
    private val saved: SavedData,
    private val read: suspend () -> Snapshot,
    private val clock: () -> Long,
) {
    private val lock = Mutex()
    private val _state = MutableStateFlow(AppState(saved.load(), Status.NoTerminal))
    val state: StateFlow<AppState> = _state.asStateFlow()

    /** Runs [block] on the IO threads while no other terminal session runs. */
    suspend fun <T> withTerminal(block: suspend () -> T): T = lock.withLock { withContext(Dispatchers.IO) { block() } }

    /** One read. A failure of any kind keeps the saved data and ends as [Status.Offline] with its message. */
    suspend fun refresh() = withTerminal {
        val before = _state.value.status
        _state.update { it.copy(status = Status.Loading) }
        try {
            val s = Saved(read(), clock())
            saved.save(s)
            _state.value = AppState(s, Status.Updated(s.downloadedAtMillis))
        } catch (e: CancellationException) {
            _state.update { it.copy(status = before) }
            throw e
        } catch (e: Exception) {
            _state.update { it.copy(status = Status.Offline(e.message)) }
        }
    }

    /** Deletes the saved file. The screens turn to "no data" at once. */
    fun forget() {
        saved.forget()
        _state.update { it.copy(saved = null) }
    }
}
