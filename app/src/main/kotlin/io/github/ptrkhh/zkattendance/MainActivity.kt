package io.github.ptrkhh.zkattendance

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import io.github.ptrkhh.zkattendance.data.Repository
import io.github.ptrkhh.zkattendance.data.Settings
import io.github.ptrkhh.zkattendance.data.Status
import io.github.ptrkhh.zkattendance.net.LOCAL_NETWORK_PERMISSION
import io.github.ptrkhh.zkattendance.net.localNetworkGranted
import io.github.ptrkhh.zkattendance.ui.AppShell
import io.github.ptrkhh.zkattendance.ui.connection.ConnectionScreen
import kotlinx.coroutines.launch

// FragmentActivity, not ComponentActivity: BiometricPrompt needs it.
class MainActivity : FragmentActivity() {
    private val app get() = application as App
    private var permitted by mutableStateOf(false)
    private val askPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permitted = granted
        refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        permitted = localNetworkGranted(this)
        // once per launch: a rotation must not ask again
        if (!permitted && savedInstanceState == null) askPermission.launch(LOCAL_NETWORK_PERMISSION)
        setContent {
            AppTheme {
                Surface(Modifier.fillMaxSize()) {
                    AppRoot(app.settings, app.repository, permitted, { askPermission.launch(LOCAL_NETWORK_PERMISSION) }, ::refresh)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // read again: the user may have allowed it in the system settings, which does not restart the app
        permitted = localNetworkGranted(this)
        refresh()
    }

    /** A read once a terminal is saved and the permission is given. On the app's scope: a rotation must not cancel it. */
    private fun refresh() {
        if (app.settings.host == null || !permitted || app.repository.state.value.status is Status.Loading) return
        app.scope.launch { app.repository.refresh() }
    }
}

@Composable
private fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme(), content = content)
}

@Composable
private fun AppRoot(settings: Settings, repo: Repository, permitted: Boolean, onAllow: () -> Unit, onRefresh: () -> Unit) {
    var connecting by rememberSaveable { mutableStateOf(settings.host == null) }
    var grace by remember { mutableIntStateOf(settings.grace) }
    val state by repo.state.collectAsState()
    if (connecting) {
        val hasHost = settings.host != null
        BackHandler(enabled = hasHost) { connecting = false }
        ConnectionScreen(
            repo, settings, permitted, onAllow,
            onSaved = { connecting = false; onRefresh() },
            onBack = if (hasHost) ({ connecting = false }) else null,
        )
    } else {
        AppShell(
            state, permitted, grace,
            onGrace = { grace = it; settings.grace = it },
            // without the permission nothing can be read: the button asks for it
            onRefresh = if (permitted) onRefresh else onAllow,
            onTerminalConnection = { connecting = true },
            // onHidePeople, onHowNumbersWork (Task 9) and onWritePunch (Task 10) are hooked here
        )
    }
}
