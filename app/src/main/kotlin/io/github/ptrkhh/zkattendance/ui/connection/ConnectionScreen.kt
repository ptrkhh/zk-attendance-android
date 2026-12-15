package io.github.ptrkhh.zkattendance.ui.connection

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.ptrkhh.zkattendance.core.scan.hostsToScan
import io.github.ptrkhh.zkattendance.core.scan.scan
import io.github.ptrkhh.zkattendance.core.zk.ZkAuthException
import io.github.ptrkhh.zkattendance.data.Repository
import io.github.ptrkhh.zkattendance.data.Settings
import io.github.ptrkhh.zkattendance.data.Status
import io.github.ptrkhh.zkattendance.net.currentIpv4
import io.github.ptrkhh.zkattendance.newZkClient
import io.github.ptrkhh.zkattendance.ui.downloadedLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val SCAN_PORT = 4370

private sealed interface Phase {
    data object Idle : Phase
    data object NoWifi : Phase
    data class Running(val net: String, val progress: Pair<Int, Int>?) : Phase
    data class Done(val net: String, val found: List<String>) : Phase
}

private fun explain(e: Exception) = when (e) {
    is ZkAuthException -> "The terminal rejected the comm key. Enter the comm key set on the terminal and try again."
    else -> "Could not connect: ${e.message ?: e.javaClass.simpleName}"
}

/**
 * Finds the terminal and saves where it is. Scans the phone's /24 when it opens (not before the local network
 * permission is given), and has a manual form. Leaving the screen cancels a running scan.
 */
@Composable
fun ConnectionScreen(
    repo: Repository,
    settings: Settings,
    permitted: Boolean,
    onAllow: () -> Unit,
    onSaved: () -> Unit,
    onBack: (() -> Unit)?,
) {
    val context = LocalContext.current
    val data by repo.state.collectAsState()
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf<Phase>(Phase.Idle) }
    var scanRun by remember { mutableIntStateOf(0) }
    var host by rememberSaveable { mutableStateOf(settings.host ?: "") }
    var port by rememberSaveable { mutableStateOf(settings.port.toString()) }
    var commKey by rememberSaveable { mutableStateOf(settings.commKey.toString()) }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    // a new key cancels the scan that is still running, and leaving the screen cancels it too
    LaunchedEffect(scanRun, permitted) {
        if (!permitted) {
            phase = Phase.Idle
            return@LaunchedEffect
        }
        val ip = currentIpv4(context)
        if (ip == null) {
            phase = Phase.NoWifi
            return@LaunchedEffect
        }
        val hosts = hostsToScan(ip.first, ip.second)
        val net = ip.first.substringBeforeLast('.') + ".x"
        phase = Phase.Running(net, null)
        val found = repo.withTerminal {
            // set once the lock is ours, so an older scan's last progress cannot overwrite it
            phase = Phase.Running(net, 0 to hosts.size)
            scan(hosts, SCAN_PORT) { done, total -> phase = Phase.Running(net, done to total) }
        }
        // done when scan returns: an empty host list gets no progress call at all
        phase = Phase.Done(net, found)
    }

    /** The one check, for the form and for a found terminal: connect, authenticate, exit; saved only if it worked. */
    fun connect(address: String, portText: String) {
        if (checking) return
        val name = address.trim()
        val portNumber = portText.trim().toIntOrNull()
        val key = commKey.trim().toIntOrNull()
        if (!permitted) { error = "Allow local network access first."; return }
        if (name.isEmpty()) { error = "Enter the terminal's address."; return }
        if (portNumber == null || portNumber !in 1..65535) { error = "The port is a number from 1 to 65535."; return }
        if (key == null || key < 0) { error = "The comm key is a whole number, 0 when none is set."; return }
        checking = true
        error = null
        scope.launch {
            try {
                repo.withTerminal { newZkClient(name, portNumber, key).use { it.connect() } }
                settings.host = name
                settings.port = portNumber
                settings.commKey = key
                onSaved()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = explain(e)
            } finally {
                checking = false
            }
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .widthIn(max = 560.dp)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                Text("Terminal connection", style = MaterialTheme.typography.titleLarge)
            }

            if (!permitted) {
                Text(
                    "Android needs your permission to let this app reach the terminal on the Wi-Fi, so the app cannot look " +
                        "for it or read it yet. The saved data still shows. If the button does nothing, allow it in " +
                        "this app's permissions in the system settings.",
                )
                Button(onClick = onAllow) { Text("Allow") }
            }

            when (val p = phase) {
                Phase.Idle -> {}
                Phase.NoWifi -> Text("This phone is not on Wi-Fi. Join the office Wi-Fi, or enter the address.")
                is Phase.Running -> {
                    val progress = p.progress
                    Text("Checking this Wi-Fi (${p.net})…" + if (progress != null) " ${progress.first} of ${progress.second}" else "")
                    if (progress != null) {
                        LinearProgressIndicator(progress = { progress.first.toFloat() / maxOf(progress.second, 1) }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                }
                is Phase.Done ->
                    if (p.found.isEmpty()) {
                        Text("No terminal found on ${p.net}. Check that it is switched on, or enter its address below.")
                    } else {
                        Text("Found on ${p.net}:")
                        p.found.forEach { ip ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("$ip:$SCAN_PORT")
                                OutlinedButton(onClick = { connect(ip, SCAN_PORT.toString()) }, enabled = !checking) { Text("Use this terminal") }
                            }
                        }
                    }
            }
            if (phase is Phase.NoWifi || phase is Phase.Done) {
                OutlinedButton(onClick = { scanRun++ }) { Text("Scan again") }
            }

            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            HorizontalDivider()
            Text("Enter the address", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                host, { host = it }, Modifier.fillMaxWidth(), label = { Text("Address") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    port, { port = it }, Modifier.weight(1f), label = { Text("Port") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                OutlinedTextField(
                    commKey, { commKey = it }, Modifier.weight(1f), label = { Text("Comm key") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            Button(onClick = { connect(host, port) }, enabled = !checking) { Text(if (checking) "Connecting…" else "Connect") }

            HorizontalDivider()
            val saved = data.saved
            Text(if (saved != null) "Saved data: from ${downloadedLabel(saved.downloadedAtMillis)}" else "No saved data")
            // not while a read runs: it would save the data again a moment later
            OutlinedButton(onClick = repo::forget, enabled = saved != null && data.status !is Status.Loading) { Text("Forget data") }
        }
    }
}
