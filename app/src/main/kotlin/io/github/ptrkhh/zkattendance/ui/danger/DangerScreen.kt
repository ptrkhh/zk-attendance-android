package io.github.ptrkhh.zkattendance.ui.danger

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import io.github.ptrkhh.zkattendance.auth.confirmWithScreenLock
import io.github.ptrkhh.zkattendance.core.danger.InvalidPunch
import io.github.ptrkhh.zkattendance.core.danger.Method
import io.github.ptrkhh.zkattendance.core.danger.PunchForm
import io.github.ptrkhh.zkattendance.core.danger.Review
import io.github.ptrkhh.zkattendance.core.danger.WriteOutcome
import io.github.ptrkhh.zkattendance.core.danger.review
import io.github.ptrkhh.zkattendance.core.danger.write
import io.github.ptrkhh.zkattendance.data.Repository
import io.github.ptrkhh.zkattendance.data.Saved
import io.github.ptrkhh.zkattendance.data.Settings
import io.github.ptrkhh.zkattendance.newZkClient
import io.github.ptrkhh.zkattendance.ui.byName
import io.github.ptrkhh.zkattendance.ui.plain
import io.github.ptrkhh.zkattendance.ui.terminalNow
import io.github.ptrkhh.zkattendance.ui.theme.ChipText
import io.github.ptrkhh.zkattendance.ui.theme.DateField
import io.github.ptrkhh.zkattendance.ui.theme.FieldBox
import io.github.ptrkhh.zkattendance.ui.theme.Segmented
import io.github.ptrkhh.zkattendance.ui.theme.Select
import io.github.ptrkhh.zkattendance.ui.theme.WhoLabel
import io.github.ptrkhh.zkattendance.ui.theme.palette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * The danger zone's [DangerState] and the terminal sessions behind it. One for the whole process, on the main thread: a
 * write that a rotation interrupts must still end in a message on the screen, and the screen only draws [state].
 */
class DangerSession(
    private val repo: Repository,
    private val settings: Settings,
    private val scope: CoroutineScope,
) {
    var state by mutableStateOf(DangerState())
        private set
    private var reviewJob: Job? = null

    /** Not while a write runs: its outcome is for this screen to show. */
    val canLeave get() = state.writing == null

    /** Back to an empty form for the next visit. */
    fun leave() {
        reviewJob?.cancel()
        state = DangerState()
    }

    fun edit(draft: Draft) {
        state = state.edit(draft)
    }

    fun startReview() {
        val form = state.draft.toForm()
        if (form == null || state.busy) return
        state = state.reviewStarted()
        val port = settings.port
        val key = settings.commKey
        reviewJob = scope.launch {
            // the state is read again after the wait: the form may have been edited meanwhile
            try {
                val host = settings.host ?: throw IOException("no terminal is set")
                val r = repo.withTerminal { review({ newZkClient(host, port, key) }, form) }
                state = state.reviewDone(form, r)
            } catch (e: CancellationException) {
                throw e
            } catch (e: InvalidPunch) {
                state = state.reviewFailed(e.message.orEmpty())
            } catch (e: Exception) {
                val why = e.message?.trimEnd('.')?.ifBlank { null } ?: e.javaClass.simpleName
                state = state.reviewFailed("terminal unreachable: $why")
            }
        }
    }

    /** Write tapped: the screen lock first, then the one write of the reviewed form. */
    fun startWrite(activity: FragmentActivity, subtitle: String) {
        if (!state.canWrite) return
        state = state.writeTapped()
        confirmWithScreenLock(
            activity, subtitle,
            onPassed = ::lockPassed,
            onCancelled = { state = state.authCancelled() },
            onBlocked = { state = state.authBlocked() },
        )
    }

    private fun lockPassed() {
        val before = state
        state = state.authPassed()
        // authPassed returns the same state when no prompt is open: a second callback cannot write again
        if (state === before) return
        val form = state.writing ?: return
        val port = settings.port
        val key = settings.commKey
        scope.launch {
            val outcome = try {
                val host = settings.host
                if (host == null) WriteOutcome.NotWritten("no terminal is set")
                else repo.withTerminal { write({ newZkClient(host, port, key) }, form) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                WriteOutcome.Unknown(e.javaClass.simpleName)
            }
            state = state.writeDone(outcome)
            // withTerminal has returned, so its lock is free for the read
            if (outcome is WriteOutcome.Done || outcome is WriteOutcome.Unknown) repo.refresh()
        }
    }
}

private const val TIME_HINT_NOW = "Uses the terminal clock at the moment you press Write."
private const val TIME_HINT_AGO =
    "Counted back from the terminal clock at the moment you press Write. It can cross midnight into the previous day."
private const val TIME_HINT_AT = "A date and time on the terminal clock, to the second. It cannot be later than the terminal clock."

/** Write a punch, in the web page's three steps: choose, review, confirm with the screen lock. Red is the accent. */
@Composable
fun DangerScreen(session: DangerSession, saved: Saved?, settings: Settings, onBack: () -> Unit) {
    val activity = LocalContext.current as FragmentActivity
    val state = session.state
    val draft = state.draft
    val names = saved?.snapshot?.names.orEmpty()
    val people = remember(names) { names.keys.sortedWith(byName(names)) }
    val red = MaterialTheme.colorScheme.error
    fun change(f: (Draft) -> Draft) = session.edit(f(session.state.draft))
    val leave = { if (session.canLeave) { session.leave(); onBack() } }
    BackHandler(onBack = leave)

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 560.dp).statusBarsPadding().navigationBarsPadding().imePadding()
                .verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = leave, enabled = session.canLeave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                Text("Write a punch", style = MaterialTheme.typography.titleLarge, color = red)
            }
            Callout(red) {
                Text("This writes a permanent punch to the terminal.", fontWeight = FontWeight.SemiBold)
                Text("It looks exactly like a real fingerprint scan, and there is no undo.")
            }

            Step(1, "Choose the punch") {
                if (people.isEmpty()) Hint("No people yet. Go back and refresh from the terminal first.")
                Select(
                    "Person", listOf("Choose a person") + people.map { plain(names, it) }, people.indexOf(draft.userId) + 1,
                    { i -> change { it.copy(userId = people.getOrNull(i - 1)) } },
                )
                Labelled("Type") {
                    Segmented(listOf(typeLabel(0), typeLabel(1)), draft.state ?: -1, { i -> change { it.copy(state = i) } })
                }
                Labelled("Time") {
                    Segmented(listOf("Now", "Earlier", "Exact time"), draft.mode?.ordinal ?: -1, { i ->
                        val mode = TimeMode.entries[i]
                        // the exact time starts at the terminal clock, as on the web page
                        val clock = if (mode == TimeMode.AT && saved != null) terminalNow(saved, System.currentTimeMillis()) else null
                        change {
                            it.copy(
                                mode = mode,
                                date = it.date ?: clock?.toLocalDate(),
                                clock = it.clock ?: clock?.toLocalTime()?.truncatedTo(ChronoUnit.SECONDS),
                            )
                        }
                    })
                }
                when (draft.mode) {
                    TimeMode.AGO -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            draft.amount?.toString() ?: "",
                            { t -> change { it.copy(amount = t.filter(Char::isDigit).take(6).toIntOrNull()) } },
                            Modifier.weight(1f), label = { Text("Amount") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                        Select(
                            "Unit", listOf("minutes ago", "hours ago"), if (draft.unit == ChronoUnit.HOURS) 1 else 0,
                            { i -> change { it.copy(unit = if (i == 1) ChronoUnit.HOURS else ChronoUnit.MINUTES) } },
                            Modifier.weight(1f),
                        )
                    }
                    TimeMode.AT -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DateField(
                            "Date", draft.date?.toString() ?: "",
                            { s -> change { it.copy(date = runCatching { LocalDate.parse(s) }.getOrNull()) } },
                            Modifier.weight(1f), empty = "Choose a date",
                        )
                        TimeField("Time", draft.clock, { t -> change { it.copy(clock = t) } }, Modifier.weight(1f))
                    }
                    else -> {}
                }
                when (draft.mode) {
                    TimeMode.NOW -> Hint(TIME_HINT_NOW)
                    TimeMode.AGO -> Hint(TIME_HINT_AGO)
                    TimeMode.AT -> Hint(TIME_HINT_AT)
                    null -> {}
                }
                Labelled("Method") {
                    Segmented(listOf(methodLabel(Method.WRITE), methodLabel(Method.MARK)), draft.method?.ordinal ?: -1, { i ->
                        change { it.copy(method = Method.entries[i]) }
                    })
                }
                when (draft.method) {
                    Method.WRITE -> Hint("Writes the record only.")
                    Method.MARK -> Hint("Writes the record, then the terminal shows the ID and type on its screen and says “Thank you”.")
                    null -> {}
                }
            }

            Step(2, "Review") {
                Hint("Reads the terminal and shows exactly what will be written. Nothing is written yet.")
                OutlinedButton(onClick = session::startReview, enabled = state.canReview) { Text("Review punch") }
                val form = state.reviewed ?: state.writing
                val receipt = state.receipt
                if (form != null && receipt != null) Receipt(form, receipt, names, "${settings.host}:${settings.port}")
            }

            Step(3, "Confirm") {
                Hint("Asks for your fingerprint, face or screen lock first.")
                Button(
                    onClick = { state.reviewed?.let { session.startWrite(activity, promptSubtitle(names, it)) } },
                    enabled = state.canWrite,
                    colors = ButtonDefaults.buttonColors(containerColor = red, contentColor = MaterialTheme.colorScheme.onError),
                ) { Text("Write permanent punch") }
            }

            if (state.busy && state.reviewed == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Hint(if (state.writing != null) "Writing to the terminal…" else "Reading the terminal…")
            }
            state.message?.let { m ->
                Callout(if (m.ok) palette.good else red, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { Text(m.text) }
            }
        }
    }
}

/** A boxed notice with a colored edge. */
@Composable
private fun Callout(color: Color, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = palette.surface, border = BorderStroke(1.5.dp, color)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodySmall, color = palette.ink2)

@Composable
private fun Labelled(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = palette.ink2)
        content()
    }
}

@Composable
private fun Step(n: Int, title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = palette.surface, border = BorderStroke(1.dp, palette.line)) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(26.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error), contentAlignment = Alignment.Center) {
                Text("$n", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onError)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold))
                content()
            }
        }
    }
}

/** What will be written, exactly: the person, type, method, the resolved time, where it goes and that day's punches. */
@Composable
private fun Receipt(form: PunchForm, r: Review, names: Map<String, String>, terminal: String) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(palette.sunken).padding(12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        WhoLabel(names, form.userId)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChipText(typeLabel(form.state), null)
            ChipText(methodLabel(form.method), null)
        }
        Text(CLOCK.format(r.timestamp), style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold))
        Hint(
            longDate(r.timestamp) + if (r.resolvesAtWrite) {
                ". The exact time is taken from the terminal clock when you press Write, not now, so it can move by a few seconds."
            } else ".",
        )
        Hint("Terminal: $terminal")
        DayStrip(r.punchesThatDay.map { LocalTime.parse(it).toSecondOfDay() }, r.timestamp.toLocalTime().toSecondOfDay())
        Hint(
            (if (r.punchesThatDay.isEmpty()) "No punches on the terminal that day yet."
            else "Already on the terminal that day: ${r.punchesThatDay.joinToString(", ")}.") + " The new punch is the red mark.",
        )
    }
}

private const val STRIP_FROM = 6 * 3600
private const val STRIP_TO = 22 * 3600

/** 06:00 to 22:00: the punches already there as grey ticks, the new one in red. The text under it says the same. */
@Composable
private fun DayStrip(punches: List<Int>, added: Int) {
    val track = palette.line2
    val tick = palette.ink2
    val red = MaterialTheme.colorScheme.error
    Column(Modifier.clearAndSetSemantics {}) {
        Canvas(Modifier.fillMaxWidth().height(28.dp)) {
            fun x(s: Int) = (s.coerceIn(STRIP_FROM, STRIP_TO) - STRIP_FROM).toFloat() / (STRIP_TO - STRIP_FROM) * size.width
            drawLine(track, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx())
            punches.forEach { drawLine(tick, Offset(x(it), size.height * 0.25f), Offset(x(it), size.height * 0.75f), 2.dp.toPx()) }
            drawLine(red, Offset(x(added), 0f), Offset(x(added), size.height), 3.dp.toPx())
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("06:00", "10:00", "14:00", "18:00", "22:00").forEach {
                Text(it, style = MaterialTheme.typography.labelSmall, color = palette.ink3)
            }
        }
    }
}

/** A time of day to the second: hour and minute by the Material time input, the seconds beside it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeField(label: String, value: LocalTime?, onChange: (LocalTime) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    FieldBox(label, value?.let(CLOCK::format) ?: "Choose a time", modifier, { open = true })
    if (open) {
        val t = value ?: LocalTime.MIDNIGHT
        val picker = rememberTimePickerState(t.hour, t.minute, is24Hour = true)
        var seconds by remember { mutableStateOf(t.second.toString().padStart(2, '0')) }
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    open = false
                    onChange(LocalTime.of(picker.hour, picker.minute, (seconds.toIntOrNull() ?: 0).coerceIn(0, 59)))
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    TimeInput(picker)
                    OutlinedTextField(
                        seconds, { seconds = it.filter(Char::isDigit).take(2) }, label = { Text("Seconds") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
            },
        )
    }
}
