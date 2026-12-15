package io.github.ptrkhh.zkattendance.ui.records

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.ptrkhh.zkattendance.core.policy.Coverage
import io.github.ptrkhh.zkattendance.core.policy.Outcome
import io.github.ptrkhh.zkattendance.core.policy.ScoredDay
import io.github.ptrkhh.zkattendance.core.policy.clock
import io.github.ptrkhh.zkattendance.ui.DASH
import io.github.ptrkhh.zkattendance.ui.RecordsPage
import io.github.ptrkhh.zkattendance.ui.RecordsQuery
import io.github.ptrkhh.zkattendance.ui.StatsModel
import io.github.ptrkhh.zkattendance.ui.chipsOf
import io.github.ptrkhh.zkattendance.ui.fmtDate
import io.github.ptrkhh.zkattendance.ui.fmtWeekday
import io.github.ptrkhh.zkattendance.ui.hms
import io.github.ptrkhh.zkattendance.ui.plain
import io.github.ptrkhh.zkattendance.ui.span
import io.github.ptrkhh.zkattendance.ui.theme.ChipView
import io.github.ptrkhh.zkattendance.ui.theme.DateField
import io.github.ptrkhh.zkattendance.ui.theme.Panel
import io.github.ptrkhh.zkattendance.ui.theme.SectionHead
import io.github.ptrkhh.zkattendance.ui.theme.Select
import io.github.ptrkhh.zkattendance.ui.theme.WhoLabel
import io.github.ptrkhh.zkattendance.ui.theme.palette

/** Keeps the filters and the page through a rotation or a restart of the process. */
val RecordsQuerySaver: Saver<RecordsQuery, Any> = listSaver(
    save = { listOf(it.from, it.through, it.uid, it.coverage?.name.orEmpty(), it.outcome?.name.orEmpty(), it.page.toString()) },
    restore = { v ->
        RecordsQuery(
            v[0], v[1], v[2], Coverage.entries.firstOrNull { it.name == v[3] }, Outcome.entries.firstOrNull { it.name == v[4] }, v[5].toIntOrNull() ?: 0,
        )
    },
)

// The web's choices, in its order: the first of each is "no filter".
private val COVERAGES = listOf(
    "Any" to null, "Full day" to Coverage.PAIRED, "Arrival only" to Coverage.ARRIVAL_ONLY,
    "Departure only" to Coverage.DEPARTURE_ONLY, "Neither window" to Coverage.NEITHER,
)
private val OUTCOMES = listOf(
    "Any" to null, "Late" to Outcome.LATE, "At least 30 min late" to Outcome.LATE30, "Early" to Outcome.EARLY,
    "Late and early" to Outcome.BOTH, "Met both" to Outcome.MET, "Met target under nine hours" to Outcome.CAP,
)

// the strip of one day's punches runs from 06:00 to 22:00
private const val STRIP_START = 6 * 3600
private const val STRIP_END = 22 * 3600

/** Filters, then one card per day and person with its punches on a strip, 35 to a page. */
@Composable
fun RecordsScreen(model: StatsModel, query: RecordsQuery, onQuery: (RecordsQuery) -> Unit, modifier: Modifier = Modifier) {
    val page = remember(model, query) { model.records(query) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHead("Records", page.status)
        Filters(model, query, page, onQuery)
        Panel {
            if (page.rows.isEmpty()) {
                Text("No records match these filters.", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = palette.ink2)
            }
            page.rows.forEachIndexed { i, r ->
                if (i > 0) HorizontalDivider(color = palette.line)
                RecordCard(model, r)
            }
            if (page.rows.isNotEmpty()) HorizontalDivider(color = palette.line)
            Pager(page, onPage = { onQuery(query.copy(page = it)) })
        }
    }
}

@Composable
private fun Filters(model: StatsModel, query: RecordsQuery, page: RecordsPage, onQuery: (RecordsQuery) -> Unit) {
    // any change of a filter goes back to the first page
    fun change(q: RecordsQuery) = onQuery(q.copy(page = 0))
    val people = listOf("Everyone") + model.people.map { plain(model.names, it) }
    val person = @Composable { m: Modifier ->
        Select("Person", people, model.people.indexOf(query.uid) + 1, { change(query.copy(uid = if (it == 0) "" else model.people[it - 1])) }, m)
    }
    val coverage = @Composable { m: Modifier ->
        Select("Coverage", COVERAGES.map { it.first }, COVERAGES.indexOfFirst { it.second == query.coverage }, { change(query.copy(coverage = COVERAGES[it].second)) }, m)
    }
    val outcome = @Composable { m: Modifier ->
        Select("Outcome", OUTCOMES.map { it.first }, OUTCOMES.indexOfFirst { it.second == query.outcome }, { change(query.copy(outcome = OUTCOMES[it].second)) }, m)
    }
    BoxWithConstraints {
        val dates = @Composable { m: Modifier ->
            DateField("From", query.from, { change(query.copy(from = it)) }, m)
            DateField("Through", query.through, { change(query.copy(through = it)) }, m)
        }
        val wide = maxWidth >= 720.dp
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    dates(Modifier.weight(1f)); person(Modifier.weight(1.4f)); coverage(Modifier.weight(1f)); outcome(Modifier.weight(1.4f))
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { dates(Modifier.weight(1f)) }
                person(Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { coverage(Modifier.weight(1f)); outcome(Modifier.weight(1f)) }
            }
            if (page.filtered) TextButton(onClick = { onQuery(RecordsQuery()) }) { Text("Clear filters") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecordCard(model: StatsModel, r: ScoredDay) {
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = palette.ink3)) { append(fmtWeekday(r.date) + " ") }
                    append(fmtDate(r.date))
                },
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            )
            WhoLabel(model.names, r.uid, Modifier.weight(1f))
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Labeled("Arrival", hms(r.arrival), r.arrival == null)
            Labeled("Departure", hms(r.departure), r.departure == null)
            Labeled(
                if (model.grace != 0) "Target (allowed)" else "Target",
                if (r.target == null) DASH else if (model.grace != 0) "${hms(r.target)} ${hms(r.allowed)}" else hms(r.target), r.target == null,
            )
            Labeled("Span", span(r.span), r.span == null)
        }
        val chips = chipsOf(r, met = true)
        if (chips.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { chips.forEach { ChipView(it) } }
        PunchStrip(r.punches, 9 * 3600 + model.grace)
        Text(r.punches.joinToString("  ") { clock(it) }, style = MaterialTheme.typography.bodySmall, color = palette.ink2)
    }
}

@Composable
private fun Labeled(label: String, value: String, faded: Boolean) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.ink3)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = if (faded) palette.ink3 else palette.ink)
    }
}

/** A day's punches as dots on a 06:00 to 22:00 line, with a dashed mark where lateness begins. */
@Composable
private fun PunchStrip(punches: List<Int>, lateAfter: Int) {
    val p = palette
    Canvas(Modifier.fillMaxWidth().height(14.dp)) {
        fun px(s: Int) = (s.coerceIn(STRIP_START, STRIP_END) - STRIP_START).toFloat() / (STRIP_END - STRIP_START) * size.width
        drawRoundRect(p.sunken, Offset(0f, size.height / 2 - 2.dp.toPx()), Size(size.width, 4.dp.toPx()), CornerRadius(2.dp.toPx()))
        drawLine(
            p.late, Offset(px(lateAfter), 0f), Offset(px(lateAfter), size.height), 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx())),
        )
        punches.forEach {
            drawCircle(p.surface, 4.5.dp.toPx(), Offset(px(it), size.height / 2))
            drawCircle(p.ink, 3.dp.toPx(), Offset(px(it), size.height / 2))
        }
    }
}

@Composable
private fun Pager(page: RecordsPage, onPage: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(page.info, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
        Row {
            TextButton(onClick = { onPage(page.page - 1) }, enabled = page.hasPrev) { Text("Previous") }
            TextButton(onClick = { onPage(page.page + 1) }, enabled = page.hasNext) { Text("Next") }
        }
    }
}
