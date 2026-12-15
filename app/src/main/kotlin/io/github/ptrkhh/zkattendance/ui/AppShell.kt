package io.github.ptrkhh.zkattendance.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.ptrkhh.zkattendance.data.AppState
import io.github.ptrkhh.zkattendance.data.Saved
import io.github.ptrkhh.zkattendance.data.Status
import io.github.ptrkhh.zkattendance.ui.dashboard.DashboardScreen
import io.github.ptrkhh.zkattendance.ui.menu.HiddenNotice
import io.github.ptrkhh.zkattendance.ui.menu.HidePeopleDialog
import io.github.ptrkhh.zkattendance.ui.overview.OverviewScreen
import io.github.ptrkhh.zkattendance.ui.records.RecordsQuerySaver
import io.github.ptrkhh.zkattendance.ui.records.RecordsScreen
import io.github.ptrkhh.zkattendance.ui.rules.RulesScreen
import io.github.ptrkhh.zkattendance.ui.theme.PageColumn
import io.github.ptrkhh.zkattendance.ui.theme.palette
import io.github.ptrkhh.zkattendance.ui.today.TodayScreen
import io.github.ptrkhh.zkattendance.ui.trend.TrendScreen
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val PHONE_TABS = listOf("Today", "Overview", "Trend", "Records")
private val RAIL_DESTINATIONS = listOf("Dashboard", "Records")
private val DOWNLOADED = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH)
private const val GRACE_SECONDS = 300

/** "14 Dec, 17:42": when the phone downloaded the data, in the phone's time zone. */
fun downloadedLabel(millis: Long): String = DOWNLOADED.format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

internal fun updatedLabel(atMillis: Long, nowMillis: Long): String {
    val minutes = ((nowMillis - atMillis) / 60_000).coerceAtLeast(0)
    return when {
        minutes < 1 -> "Updated just now"
        minutes < 60 -> "Updated $minutes min ago"
        else -> "Updated ${minutes / 60} h ago"
    }
}

/**
 * The top bar, the menu, and the bottom tabs (window under 600 dp) or the rail (600 dp or wider), with the statistics
 * screens in the pages. "Hide people" and "How the numbers work" are handled here; the other two menu items only have a hook.
 */
@Composable
fun AppShell(
    state: AppState,
    permitted: Boolean,
    grace: Int,
    onGrace: (Int) -> Unit,
    hideMin: Int,
    onHideMin: (Int) -> Unit,
    onRefresh: () -> Unit,
    onTerminalConnection: () -> Unit,
    onWritePunch: () -> Unit = {},
) {
    var page by rememberSaveable { mutableStateOf("Today") }
    var query by rememberSaveable(stateSaver = RecordsQuerySaver) { mutableStateOf(RecordsQuery()) }
    var showRules by rememberSaveable { mutableStateOf(false) }
    var hiding by rememberSaveable { mutableStateOf(false) }
    val model = rememberStatsModel(state.saved, grace, hideMin)
    val holder = rememberSaveableStateHolder()
    // a name in Overview opens Records for that person and period
    val onPerson = { uid: String, from: String, through: String -> query = RecordsQuery().forPerson(uid, from, through); page = "Records" }
    // each page keeps its own filters and scroll position while another one is shown
    val content = @Composable { destination: String ->
        holder.SaveableStateProvider(destination) {
            if (model == null) NoData(state.status) else Page(destination, model, query, { query = it }, onPerson) { hiding = true }
        }
    }
    val topBar = @Composable {
        TopBar(state, permitted, grace, onGrace, onRefresh, { hiding = true }, { showRules = true }, onTerminalConnection, onWritePunch)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth < 600.dp) {
            Scaffold(
                topBar = topBar,
                bottomBar = {
                    NavigationBar {
                        PHONE_TABS.forEach { tab ->
                            NavigationBarItem(selected = page == tab, onClick = { page = tab }, icon = {}, label = { Text(tab) })
                        }
                    }
                },
            ) { padding -> Box(Modifier.padding(padding)) { content(page) } }
        } else {
            Row(Modifier.fillMaxSize()) {
                NavigationRail {
                    RAIL_DESTINATIONS.forEach { dest ->
                        val selected = if (dest == "Records") page == "Records" else page != "Records"
                        NavigationRailItem(
                            selected = selected,
                            onClick = { page = if (dest == "Dashboard") "Today" else dest },
                            icon = {},
                            label = { Text(dest) },
                        )
                    }
                }
                Scaffold(topBar = topBar) { padding -> Box(Modifier.padding(padding)) { content(if (page == "Records") page else "Dashboard") } }
            }
        }
        if (hiding) HidePeopleDialog(hideMin, model?.hiddenHint ?: "", onHideMin) { hiding = false }
        if (showRules) RulesScreen(grace) { showRules = false }
    }
}

/** The statistics model for the saved read: made again every 30 s, as the terminal clock moves, and whenever the rules or the threshold change. */
@Composable
private fun rememberStatsModel(saved: Saved?, grace: Int, hideMin: Int): StatsModel? {
    val tick by produceState(0L) {
        while (true) {
            delay(30_000)
            value++
        }
    }
    return remember(saved, grace, hideMin, tick) { saved?.let { StatsModel(it, grace, hideMin, terminalNow(it, System.currentTimeMillis())) } }
}

@Composable
private fun Page(
    destination: String, model: StatsModel, query: RecordsQuery, onQuery: (RecordsQuery) -> Unit,
    onPerson: (String, String, String) -> Unit, onChangeHidden: () -> Unit,
) {
    when (destination) {
        "Dashboard" -> DashboardScreen(model, onPerson, onChangeHidden)
        else -> PageColumn {
            HiddenNotice(model, onChangeHidden)
            when (destination) {
                "Today" -> TodayScreen(model)
                "Overview" -> OverviewScreen(model, onPerson)
                "Trend" -> TrendScreen(model)
                else -> RecordsScreen(model, query, onQuery)
            }
        }
    }
}

@Composable
private fun NoData(status: Status) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("No data yet", style = MaterialTheme.typography.titleMedium)
        Text(
            if (status is Status.Loading) "Reading the terminal. This takes a few seconds." else "Press Refresh to read the terminal, or check the terminal connection in the menu.",
            style = MaterialTheme.typography.bodyMedium, color = palette.ink2,
        )
    }
}

@Composable
private fun TopBar(
    state: AppState,
    permitted: Boolean,
    grace: Int,
    onGrace: (Int) -> Unit,
    onRefresh: () -> Unit,
    onHidePeople: () -> Unit,
    onHowNumbersWork: () -> Unit,
    onTerminalConnection: () -> Unit,
    onWritePunch: () -> Unit,
) {
    val status = state.status
    // a clock for "N min ago": it restarts, and so reads the time again, with every new status
    val now by produceState(System.currentTimeMillis(), status) {
        while (true) {
            value = System.currentTimeMillis()
            delay(30_000)
        }
    }
    var menuOpen by remember { mutableStateOf(false) }
    Surface(Modifier.fillMaxWidth()) {
        Column(Modifier.statusBarsPadding()) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Attendance", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = onRefresh, enabled = status !is Status.Loading) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Menu") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        listOf(
                            "Hide people" to onHidePeople,
                            "How the numbers work" to onHowNumbersWork,
                            "Terminal connection" to onTerminalConnection,
                            "Write a punch" to onWritePunch,
                        ).forEach { (label, action) ->
                            DropdownMenuItem(text = { Text(label) }, onClick = { menuOpen = false; action() })
                        }
                    }
                }
            }
            if (status is Status.Offline) {
                Surface(Modifier.fillMaxWidth(), color = Color(0xFFFFC857), contentColor = Color(0xFF1B1B1B)) {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        val from = state.saved?.let { "showing data from ${downloadedLabel(it.downloadedAtMillis)}" } ?: "no saved data"
                        Text("Offline · $from", style = MaterialTheme.typography.bodyMedium)
                        status.error?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    when {
                        !permitted -> "Local network access is off"
                        status is Status.Loading -> "Reading terminal…"
                        status is Status.Updated -> updatedLabel(status.atMillis, now)
                        else -> ""
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Strict", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = grace != 0, onCheckedChange = { onGrace(if (it) GRACE_SECONDS else 0) })
                    Text("5-min grace", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
