package io.github.ptrkhh.zkattendance.ui.today

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.ptrkhh.zkattendance.core.policy.ScoredDay
import io.github.ptrkhh.zkattendance.ui.Bar
import io.github.ptrkhh.zkattendance.ui.BarKind
import io.github.ptrkhh.zkattendance.ui.Board
import io.github.ptrkhh.zkattendance.ui.Lane
import io.github.ptrkhh.zkattendance.ui.Stat
import io.github.ptrkhh.zkattendance.ui.StatsModel
import io.github.ptrkhh.zkattendance.ui.fmtDay
import io.github.ptrkhh.zkattendance.ui.hm
import io.github.ptrkhh.zkattendance.ui.theme.ChipText
import io.github.ptrkhh.zkattendance.ui.theme.ChipView
import io.github.ptrkhh.zkattendance.ui.theme.Dot
import io.github.ptrkhh.zkattendance.ui.theme.Panel
import io.github.ptrkhh.zkattendance.ui.theme.SectionHead
import io.github.ptrkhh.zkattendance.ui.theme.WhoLabel
import io.github.ptrkhh.zkattendance.ui.theme.palette
import io.github.ptrkhh.zkattendance.ui.who

/** The date, the four counts and the board: one lane per person who punched today, drawn against the terminal clock. */
@Composable
fun TodayScreen(model: StatsModel, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHead("Today", "${fmtDay(model.today)} · Terminal clock ${hm(model.nowSeconds)}")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            model.todayStats.forEach { StatView(it, Modifier.weight(1f)) }
        }
        Panel {
            Column(Modifier.padding(12.dp)) {
                val board = model.board
                if (board == null) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("No punches yet today", style = MaterialTheme.typography.titleSmall)
                        Text(model.todayEmpty.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = palette.ink2)
                    }
                } else {
                    BoardAxis(board)
                    board.lanes.forEach { lane ->
                        HorizontalDivider(color = palette.line)
                        LaneView(model.names, board, lane)
                    }
                }
                NotInYet(model)
            }
        }
        if (model.board != null) Legend(model.lateAfter)
    }
}

@Composable
private fun StatView(stat: Stat, modifier: Modifier) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            if (stat.mark != null) Dot(palette.of(stat.mark), size = 7.dp)
            Text(stat.label, style = MaterialTheme.typography.labelMedium, color = palette.ink2, maxLines = 1)
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stat.value, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.SemiBold))
            if (stat.small != null) Text(stat.small, style = MaterialTheme.typography.bodySmall, color = palette.ink3, modifier = Modifier.padding(bottom = 5.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotInYet(model: StatsModel) {
    if (model.missing.isEmpty()) return
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Not in yet", style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            model.missing.forEach { uid ->
                val (name, id) = who(model.names, uid)
                ChipText(if (id != null) "$name $id" else name, null, hollow = true)
            }
        }
    }
}

private class AxisLabel(val center: Float, val text: String, val color: Color, val weight: FontWeight)

/** Hour labels, with the late threshold and the clock on top of them. A label that would touch a stronger one is left out. */
@Composable
private fun BoardAxis(board: Board) {
    val measurer = rememberTextMeasurer()
    val base = MaterialTheme.typography.labelSmall
    val p = palette
    Canvas(Modifier.fillMaxWidth().height(20.dp)) {
        val w = size.width
        val step = if (board.hours.size * 34.dp.toPx() > w) 2 else 1
        val labels = buildList {
            add(AxisLabel(board.x(board.now) * w, hm(board.now), p.ink, FontWeight.SemiBold))
            add(AxisLabel(board.x(board.threshold) * w, hm(board.threshold), p.late, FontWeight.Medium))
            board.hours.filter { it / 3600 % step == 0 }.forEach { add(AxisLabel(board.x(it) * w, (it / 3600).toString().padStart(2, '0'), p.ink3, FontWeight.Normal)) }
        }
        val taken = mutableListOf<ClosedFloatingPointRange<Float>>()
        val gap = 6.dp.toPx()
        for (l in labels) {
            val layout = measurer.measure(l.text, base.copy(fontWeight = l.weight))
            val left = (l.center - layout.size.width / 2f).coerceIn(0f, maxOf(0f, w - layout.size.width))
            val span = (left - gap)..(left + layout.size.width + gap)
            if (taken.any { it.start < span.endInclusive && span.start < it.endInclusive }) continue
            taken += left..(left + layout.size.width)
            // the late threshold keeps the ink text: orange never colors text
            drawText(layout, if (l.color == p.late) p.ink2 else l.color, Offset(left, 2.dp.toPx()))
        }
    }
}

@Composable
private fun LaneView(names: Map<String, String>, board: Board, lane: Lane) {
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
            WhoLabel(names, lane.day.uid, Modifier.weight(1f))
            Text(laneTimes(lane.day), style = MaterialTheme.typography.bodyMedium)
        }
        LaneTrack(board, lane)
        if (lane.chips.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { lane.chips.forEach { ChipView(it) } }
        }
    }
}

@Composable
private fun laneTimes(day: ScoredDay) = buildAnnotatedString {
    val quiet = SpanStyle(color = palette.ink3)
    val arrival = day.arrival
    if (arrival != null) {
        append("${hm(arrival)} – ")
        val departure = day.departure
        if (departure != null) append(hm(departure)) else withStyle(quiet) { append("now") }
    } else {
        withStyle(quiet) { append("First punch ") }
        append(hm(day.punches.first()))
    }
}

/** The day against the axis: bars (late, in, early), the dotted line to the target, the clock, the threshold and the punches. */
@Composable
private fun LaneTrack(board: Board, lane: Lane) {
    val p = palette
    Canvas(Modifier.fillMaxWidth().height(18.dp)) {
        val w = size.width
        val h = size.height
        fun px(s: Int) = board.x(s) * w
        val nowX = px(board.now)
        drawRect(p.future, Offset(nowX, 0f), Size(w - nowX, h))
        board.hours.forEach { drawLine(p.grid, Offset(px(it), 0f), Offset(px(it), h), 1.dp.toPx()) }
        val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))
        drawLine(p.late, Offset(px(board.threshold), 0f), Offset(px(board.threshold), h), 1.dp.toPx(), pathEffect = dash)
        drawLine(p.ink, Offset(nowX, 0f), Offset(nowX, h), 1.5.dp.toPx())
        val barH = 10.dp.toPx()
        val top = (h - barH) / 2
        lane.bars.forEach { b -> drawBar(b, ::px, top, barH, p.of(b.kind)) }
        lane.projection?.let { (a, b) ->
            drawLine(p.ink3, Offset(px(a), h / 2), Offset(px(b), h / 2), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx())))
        }
        lane.day.punches.forEach {
            drawCircle(p.surface, 4.5.dp.toPx(), Offset(px(it), h / 2))
            drawCircle(p.ink, 3.dp.toPx(), Offset(px(it), h / 2))
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawBar(b: Bar, px: (Int) -> Float, top: Float, barH: Float, color: Color) {
    val trim = 3.dp.toPx()
    val left = px(b.from) + if (b.trimStart) trim else 0f
    val right = px(b.to) - if (b.trimEnd) trim else 0f
    drawRoundRect(color, Offset(left, top), Size(maxOf(3.dp.toPx(), right - left), barH), CornerRadius(3.dp.toPx()))
}

private fun io.github.ptrkhh.zkattendance.ui.theme.Palette.of(kind: BarKind) = when (kind) {
    BarKind.LATE -> late
    BarKind.IN -> present
    BarKind.EARLY -> early
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend(lateAfter: Int) {
    val p = palette
    val style: TextStyle = MaterialTheme.typography.labelMedium
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("Present" to p.present, "Late" to p.late, "Left early" to p.early, "Punch" to p.ink).forEach { (label, color) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Dot(color, size = 8.dp)
                Text(label, style = style, color = p.ink2)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Canvas(Modifier.width(18.dp).height(8.dp)) {
                drawLine(p.ink3, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 3.dp.toPx())))
            }
            Text("Until target time", style = style, color = p.ink2)
        }
        Text("Late after ${hm(lateAfter)}", style = style, color = p.ink2)
    }
}
