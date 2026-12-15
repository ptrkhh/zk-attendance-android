package io.github.ptrkhh.zkattendance

import android.app.Application
import io.github.ptrkhh.zkattendance.core.model.readSnapshot
import io.github.ptrkhh.zkattendance.core.zk.ZkClient
import io.github.ptrkhh.zkattendance.core.zk.debugWriteGuard
import io.github.ptrkhh.zkattendance.data.Repository
import io.github.ptrkhh.zkattendance.data.SavedData
import io.github.ptrkhh.zkattendance.data.Settings
import io.github.ptrkhh.zkattendance.ui.danger.DangerSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob

/** Every [ZkClient] of the app is built here, so debug builds keep write commands away from real terminals. */
fun newZkClient(host: String, port: Int, commKey: Int) =
    ZkClient(host, port, commKey, writeAllowed = if (BuildConfig.DEBUG) ::debugWriteGuard else { _ -> true })

/** One [Settings] and one [Repository] for the whole process, so one lock covers every terminal session. */
class App : Application() {
    lateinit var settings: Settings
        private set
    lateinit var repository: Repository
        private set

    /** The danger zone form and its terminal sessions, here so that a rotation cannot lose the outcome of a write. */
    lateinit var danger: DangerSession
        private set

    /** Work that must outlive the activity, such as a read that a rotation interrupts. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        repository = Repository(
            SavedData(noBackupFilesDir), // never in a backup or a device transfer
            read = {
                // one session: connect, read, then exit through close()
                newZkClient(settings.host ?: error("no terminal is set"), settings.port, settings.commKey).use { c ->
                    c.connect()
                    readSnapshot(c)
                }
            },
            clock = System::currentTimeMillis,
        )
        danger = DangerSession(repository, settings, MainScope())
    }
}
