package io.github.ptrkhh.zkattendance.ui.overview

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.ptrkhh.zkattendance.core.policy.PersonStats
import io.github.ptrkhh.zkattendance.ui.Cell
import io.github.ptrkhh.zkattendance.ui.Kpi
import io.github.ptrkhh.zkattendance.ui.PERSON_COLUMNS
import io.github.ptrkhh.zkattendance.ui.PeopleSort
import io.github.ptrkhh.zkattendance.ui.PeriodChoice
import io.github.ptrkhh.zkattendance.ui.StatsModel
import io.github.ptrkhh.zkattendance.ui.groupStart
import io.github.ptrkhh.zkattendance.ui.theme.DateField
import io.github.ptrkhh.zkattendance.ui.theme.Dot
import io.github.ptrkhh.zkattendance.ui.theme.Panel
import io.github.ptrkhh.zkattendance.ui.theme.Segmented
import io.github.ptrkhh.zkattendance.ui.theme.SectionHead
import io.github.ptrkhh.zkattendance.ui.theme.WhoLabel
import io.github.ptrkhh.zkattendance.ui.theme.palette

private val NAME_WIDTH = 156.dp
private val COLUMN_WIDTH = 88.dp
private val GROUP_HEIGHT = 28.dp
private val HEAD_HEIGHT = 40.dp
private val ROW_HEIGHT = 46.dp

/** This month, last month or a custom range: five figures, then the people table. [onPerson] opens Records for one person and the period. */
@Composable
fun OverviewScreen(model: StatsModel, onPerson: (uid: String, from: String, through: String) -> Unit, modifier: Modifier = Modifier) {
    var choice by rememberSaveable { mutableIntStateOf(PeriodChoice.THIS.ordinal) }
    var from by rememberSaveable { mutableStateOf("") }
    var through by rememberSaveable { mutableStateOf("") }
    var col by rememberSaveable { mutableIntStateOf(0) }
    var dir by rememberSaveable { mutableIntStateOf(1) }
    val period = PeriodChoice.entries[choice]
    val (a, b) = model.range(period, from, through)
    val overview = remember(model, a, b, col, dir) { model.overview(a, b, PeopleSort(col, dir)) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHead("Overview", overview.label)
        Segmented(PeriodChoice.entries.map { it.label }, choice, { choice = it })
        if (period == PeriodChoice.CUSTOM) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField("From", from, { from = it }, Modifier.weight(1f), empty = "Pick a date")
                DateField("Through", through, { through = it }, Modifier.weight(1f), empty = "Pick a date")
            }
        }
        Kpis(overview.kpis)
        PeopleTable(model.names, overview.people, PeopleSort(col, dir), { s -> col = s.col; dir = s.dir }) { onPerson(it, a, b) }
        Text("Select a name to see that person's records for this period.", style = MaterialTheme.typography.bodySmall, color = palette.ink3)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Kpis(kpis: List<Kpi>) {
    Panel {
        FlowRow(Modifier.padding(16.dp), maxItemsInEachRow = 2, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            kpis.forEach { k ->
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        if (k.mark != null) Dot(palette.of(k.mark), size = 7.dp)
                        Text(k.label, style = MaterialTheme.typography.labelMedium, color = palette.ink2)
                    }
                    Text(k.value, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold))
                    Text(k.context, style = MaterialTheme.typography.bodySmall, color = palette.ink3)
                }
            }
        }
    }
}

/** The name column stays put while the other sixteen scroll sideways; both sides use the same fixed row heights, so the rows line up. */
@Composable
private fun PeopleTable(
    names: Map<String, String>, people: List<PersonStats>, sort: PeopleSort, onSort: (PeopleSort) -> Unit, onPerson: (String) -> Unit,
) {
    Panel {
        if (people.isEmpty()) {
            Text("No records in this period.", Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = palette.ink2)
            return@Panel
        }
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.width(NAME_WIDTH).background(palette.surface)) {
                Box(Modifier.height(GROUP_HEIGHT))
                HeaderCell(0, sort, onSort, Modifier.width(NAME_WIDTH).height(HEAD_HEIGHT), Alignment.CenterStart)
                people.forEach { p ->
                    HorizontalDivider(color = palette.line)
                    Box(Modifier.width(NAME_WIDTH).height(ROW_HEIGHT).clickable { onPerson(p.uid) }.padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                        WhoLabel(names, p.uid)
                    }
                }
            }
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                Row(Modifier.height(GROUP_HEIGHT)) {
                    groups().forEach { (label, count) ->
                        Box(Modifier.width(COLUMN_WIDTH * count).height(GROUP_HEIGHT).hairlineLeft(true).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                            Text(label, style = MaterialTheme.typography.labelMedium, color = palette.ink3, maxLines = 1)
                        }
                    }
                }
                Row {
                    for (i in 1 until PERSON_COLUMNS.size) HeaderCell(i, sort, onSort, Modifier.width(COLUMN_WIDTH).height(HEAD_HEIGHT).hairlineLeft(groupStart(i)), Alignment.CenterEnd)
                }
                people.forEach { p ->
                    HorizontalDivider(color = palette.line)
                    Row {
                        for (i in 1 until PERSON_COLUMNS.size) {
                            Box(Modifier.width(COLUMN_WIDTH).height(ROW_HEIGHT).hairlineLeft(groupStart(i)).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterEnd) {
                                CellView(PERSON_COLUMNS[i].cell(p))
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Consecutive columns of the same group, after the person column: the group's name and how many columns it spans. */
private fun groups(): List<Pair<String, Int>> = buildList {
    for (i in 1 until PERSON_COLUMNS.size) {
        val g = PERSON_COLUMNS[i].group
        if (isNotEmpty() && last().first == g) set(lastIndex, g to last().second + 1) else add(g to 1)
    }
}

@Composable
private fun HeaderCell(i: Int, sort: PeopleSort, onSort: (PeopleSort) -> Unit, modifier: Modifier, align: Alignment) {
    val on = sort.col == i
    Box(modifier.clickable { onSort(sort.click(i)) }.padding(horizontal = if (i == 0) 12.dp else 10.dp), contentAlignment = align) {
        Text(
            PERSON_COLUMNS[i].header + if (on) (if (sort.dir > 0) " ▲" else " ▼") else "",
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium),
            color = if (on) palette.ink else palette.ink2, textAlign = if (i == 0) TextAlign.Start else TextAlign.End, maxLines = 2,
        )
    }
}

@Composable
private fun CellView(cell: Cell) {
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(cell.text, style = MaterialTheme.typography.bodyMedium, color = if (cell.faded) palette.ink3 else palette.ink, maxLines = 1)
        if (cell.bar != null) {
            Box(Modifier.width(48.dp).height(4.dp).background(palette.sunken, CircleShape)) {
                Box(Modifier.width(48.dp * cell.bar).height(4.dp).background(palette.of(cell.mark), CircleShape))
            }
        }
    }
}

@Composable
private fun Modifier.hairlineLeft(show: Boolean): Modifier {
    val color = palette.line
    return if (!show) this else drawBehind { drawLine(color, Offset(0f, 0f), Offset(0f, size.height), 1.dp.toPx()) }
}
