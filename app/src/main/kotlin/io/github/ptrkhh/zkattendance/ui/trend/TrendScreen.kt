package io.github.ptrkhh.zkattendance.ui.trend

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.ptrkhh.zkattendance.core.policy.MonthStats
import io.github.ptrkhh.zkattendance.ui.StatsModel
import io.github.ptrkhh.zkattendance.ui.TrendScale
import io.github.ptrkhh.zkattendance.ui.axisLabel
import io.github.ptrkhh.zkattendance.ui.fmtMonth
import io.github.ptrkhh.zkattendance.ui.fmtMonthYear
import io.github.ptrkhh.zkattendance.ui.int
import io.github.ptrkhh.zkattendance.ui.labelEvery
import io.github.ptrkhh.zkattendance.ui.pct
import io.github.ptrkhh.zkattendance.ui.theme.Dot
import io.github.ptrkhh.zkattendance.ui.theme.Palette
import io.github.ptrkhh.zkattendance.ui.theme.Panel
import io.github.ptrkhh.zkattendance.ui.theme.SectionHead
import io.github.ptrkhh.zkattendance.ui.theme.palette
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

private val TIP_WIDTH = 210.dp

/** Late rate and early rate by month on one axis. Tap or drag on the chart for a month's figures; the table below holds every value. */
@Composable
fun TrendScreen(model: StatsModel, modifier: Modifier = Modifier) {
    val scale = model.trend
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHead("Monthly trend", "Share of arrivals that were late, and of full days that ended early.")
        Legend()
        Panel {
            Column(Modifier.padding(12.dp)) {
                if (scale == null) {
                    Text("No data yet.", Modifier.padding(8.dp), style = MaterialTheme.typography.bodyMedium, color = palette.ink2)
                } else {
                    Chart(scale)
                    Text(
                        "Hollow markers and dotted lines are partial months: the first month of history and the current month.",
                        Modifier.padding(horizontal = 4.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = palette.ink3,
                    )
                    MonthTable(scale.months)
                }
            }
        }
    }
}

@Composable
private fun Legend() {
    val p = palette
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(true to "Late rate", false to "Early rate").forEach { (late, label) ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val color = if (late) p.late else p.early
                Canvas(Modifier.width(26.dp).height(10.dp)) {
                    val mid = Offset(size.width / 2, size.height / 2)
                    drawLine(color, Offset(0f, mid.y), Offset(size.width, mid.y), 2.dp.toPx())
                    marker(late, mid, color, p, hollow = false)
                }
                Text(label, style = MaterialTheme.typography.labelMedium, color = p.ink2)
            }
        }
    }
}

private fun DrawScope.marker(late: Boolean, c: Offset, color: Color, p: Palette, hollow: Boolean) {
    val r = 4.5.dp.toPx()
    val ring = 2.dp.toPx()
    fun shape(radius: Float, fill: Color) =
        if (late) drawCircle(fill, radius, c) else drawRect(fill, Offset(c.x - radius, c.y - radius), Size(radius * 2, radius * 2))
    if (hollow) { shape(r, color); shape(r - ring, p.surface) } else { shape(r + ring / 2, p.surface); shape(r, color) }
}

@Composable
private fun Chart(scale: TrendScale) {
    val ms = scale.months
    var selected by rememberSaveable { mutableIntStateOf(-1) }
    val measurer = rememberTextMeasurer()
    val label = MaterialTheme.typography.labelSmall
    val p = palette
    val dens = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth < 600.dp
        val height: Dp = if (narrow) 240.dp else 300.dp
        val w = with(dens) { maxWidth.toPx() }
        val h = with(dens) { height.toPx() }
        val left = with(dens) { 42.dp.toPx() }
        val right = with(dens) { (if (narrow) 14.dp else 104.dp).toPx() }
        val top = with(dens) { 22.dp.toPx() }
        val bottom = with(dens) { 46.dp.toPx() }
        val pw = w - left - right
        val ph = h - top - bottom
        fun x(i: Int): Float = left + if (ms.size == 1) pw / 2 else i * pw / (ms.size - 1)
        fun y(v: Double): Float = top + ph * (1 - min(v, scale.top) / scale.top).toFloat()
        fun nearest(px: Float): Int = if (ms.size == 1) 0 else ((px - left) / (pw / (ms.size - 1))).roundToInt().coerceIn(0, ms.size - 1)
        val description = "Late and early rate by month, ${fmtMonthYear(ms.first().month)} to ${fmtMonthYear(ms.last().month)}. The table below lists every value."

        Canvas(
            Modifier.fillMaxWidth().height(height).semantics { contentDescription = description }
                .pointerInput(ms.size, w) { detectTapGestures { selected = nearest(it.x).let { i -> if (i == selected) -1 else i } } }
                .pointerInput(ms.size, w) { detectHorizontalDragGestures(onDragStart = { selected = nearest(it.x) }) { change, _ -> selected = nearest(change.position.x) } },
        ) {
            drawAxes(scale, ::x, ::y, left, w - right, measurer, label, p, pw / dens.density, h, bottom)
            if (selected in ms.indices) drawLine(p.ink3, Offset(x(selected), top), Offset(x(selected), top + ph), 1.dp.toPx())
            drawSeries(scale, ::x, ::y, p)
            drawLabels(scale, ::x, ::y, w - right, measurer, label, p, narrow)
        }
        if (selected in ms.indices) {
            val cx = with(dens) { x(selected).toDp() }
            val tipLeft = if (cx + 16.dp + TIP_WIDTH < maxWidth) cx + 16.dp else maxOf(0.dp, cx - 16.dp - TIP_WIDTH)
            Tooltip(ms[selected], scale.isPartial(selected), Modifier.offset(tipLeft, 22.dp))
        }
    }
}

private fun DrawScope.drawAxes(
    scale: TrendScale, x: (Int) -> Float, y: (Double) -> Float, from: Float, to: Float,
    measurer: TextMeasurer, style: TextStyle, p: Palette, plotDp: Float, h: Float, bottom: Float,
) {
    scale.ticks.forEachIndexed { k, v ->
        drawLine(if (k == 0) p.line2 else p.grid, Offset(from, y(v)), Offset(to, y(v)), 1.dp.toPx())
        val t = measurer.measure(axisLabel(v), style)
        drawText(t, p.ink3, Offset(from - 10.dp.toPx() - t.size.width, y(v) - t.size.height / 2f))
    }
    val every = labelEvery(scale.months.size, plotDp.toDouble())
    var year = ""
    scale.months.forEachIndexed { i, r ->
        if (i % every != 0) return@forEachIndexed
        val m = measurer.measure(fmtMonth(r.month), style)
        drawText(m, p.ink2, Offset(x(i) - m.size.width / 2f, h - bottom + 8.dp.toPx()))
        if (r.month.take(4) != year) {
            year = r.month.take(4)
            val yt = measurer.measure(year, style.copy(fontWeight = FontWeight.SemiBold))
            drawText(yt, p.ink3, Offset(x(i) - yt.size.width / 2f, h - bottom + 26.dp.toPx()))
        }
    }
}

/** Solid lines between full months, dotted into a partial one; then the markers, hollow for a partial month. */
private fun DrawScope.drawSeries(scale: TrendScale, x: (Int) -> Float, y: (Double) -> Float, p: Palette) {
    val ms = scale.months
    val series = listOf<Pair<(MonthStats) -> Double?, Boolean>>({ r: MonthStats -> r.lateRate } to true, { r: MonthStats -> r.earlyRate } to false)
    for ((value, late) in series) {
        val color = if (late) p.late else p.early
        for (i in 1 until ms.size) {
            val a = value(ms[i - 1]) ?: continue
            val b = value(ms[i]) ?: continue
            val partial = scale.isPartial(i - 1) || scale.isPartial(i)
            drawLine(
                color, Offset(x(i - 1), y(a)), Offset(x(i), y(b)), 2.dp.toPx(), cap = StrokeCap.Round,
                pathEffect = if (partial) PathEffect.dashPathEffect(floatArrayOf(0.1f, 6.dp.toPx())) else null,
            )
        }
    }
    for ((value, late) in series) ms.forEachIndexed { i, r ->
        val v = value(r) ?: return@forEachIndexed
        marker(late, Offset(x(i), y(v)), if (late) p.late else p.early, p, hollow = scale.isPartial(i))
    }
}

/** "9.6% ↑" above a value that is off the scale, and at the right edge the last value of each series, apart when they would touch. */
private fun DrawScope.drawLabels(
    scale: TrendScale, x: (Int) -> Float, y: (Double) -> Float, plotRight: Float,
    measurer: TextMeasurer, style: TextStyle, p: Palette, narrow: Boolean,
) {
    val ms = scale.months
    val last = ms.lastIndex
    val series = listOf<Triple<String, (MonthStats) -> Double?, Boolean>>(
        Triple("Late", { r: MonthStats -> r.lateRate }, true), Triple("Early", { r: MonthStats -> r.earlyRate }, false),
    )
    class End(val name: String, val y: Float, val v: Double, var ly: Float)
    val ends = mutableListOf<End>()
    for ((name, value, _) in series) {
        ms.forEachIndexed { i, r ->
            val v = value(r) ?: return@forEachIndexed
            if (v > scale.top && !(i == last && !narrow)) {
                val t = measurer.measure("${pct(v)} ↑", style)
                val tx = if (i == 0) x(i) else x(i) - t.size.width / 2f
                drawText(t, p.ink2, Offset(tx, y(scale.top) - 10.dp.toPx() - t.size.height))
            }
        }
        val v = value(ms[last])
        if (v != null && !narrow) ends += End(name, y(v), v, y(v))
    }
    if (ends.size == 2 && abs(ends[0].y - ends[1].y) < 18.dp.toPx()) {
        val (a, b) = if (ends[0].y <= ends[1].y) ends[0] to ends[1] else ends[1] to ends[0]
        val mid = (a.y + b.y) / 2
        a.ly = mid - 9.dp.toPx(); b.ly = mid + 9.dp.toPx()
    }
    val x0 = x(last)
    for (e in ends) {
        if (e.ly != e.y) {
            val path = Path().apply {
                moveTo(x0 + 7.dp.toPx(), e.y); lineTo(x0 + 14.dp.toPx(), e.ly); lineTo(x0 + 18.dp.toPx(), e.ly)
            }
            drawPath(path, p.ink3, style = Stroke(1.dp.toPx()))
        }
        val t = measurer.measure("${e.name} ${pct(e.v)}", style.copy(fontWeight = FontWeight.Medium))
        drawText(t, p.ink, Offset(x0 + 22.dp.toPx(), e.ly - t.size.height / 2f))
    }
}

@Composable
private fun Tooltip(r: MonthStats, partial: Boolean, modifier: Modifier) {
    Surface(modifier.width(TIP_WIDTH), shape = MaterialTheme.shapes.medium, color = palette.surface, shadowElevation = 6.dp, border = androidx.compose.foundation.BorderStroke(1.dp, palette.line)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                Text(fmtMonthYear(r.month), style = MaterialTheme.typography.titleSmall)
                if (partial) Text("Partial month", style = MaterialTheme.typography.labelSmall, color = palette.ink3)
            }
            TipLine(palette.late, pct(r.lateRate), "late, ${int(r.late)} of ${int(r.arrivalDays)} arrivals")
            TipLine(palette.early, pct(r.earlyRate), "early, ${int(r.early)} of ${int(r.paired)} full days")
        }
    }
}

@Composable
private fun TipLine(color: Color, value: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Dot(color, size = 8.dp)
        Text(value, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
        Text(text, style = MaterialTheme.typography.bodySmall, color = palette.ink2)
    }
}

@Composable
private fun MonthTable(months: List<MonthStats>) {
    var show by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { show = !show }) { Text(if (show) "Hide table" else "Show as table") }
    if (!show) return
    val cols = listOf("Month", "Arrivals", "Late", "Late rate", "Full days", "Early", "Early rate")
    Column(Modifier.horizontalScroll(rememberScrollState())) {
        Row { cols.forEachIndexed { i, c -> TableCell(c, i, header = true) } }
        months.forEach { r ->
            HorizontalDivider(color = palette.line)
            Row {
                listOf(fmtMonthYear(r.month), int(r.arrivalDays), int(r.late), pct(r.lateRate), int(r.paired), int(r.early), pct(r.earlyRate))
                    .forEachIndexed { i, v -> TableCell(v, i, header = false) }
            }
        }
    }
}

@Composable
private fun TableCell(text: String, col: Int, header: Boolean) {
    Box(Modifier.width(if (col == 0) 140.dp else 84.dp).height(40.dp).padding(horizontal = 8.dp), contentAlignment = if (col == 0) Alignment.CenterStart else Alignment.CenterEnd) {
        Text(
            text, style = if (header) MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium) else MaterialTheme.typography.bodyMedium,
            color = if (header) palette.ink2 else palette.ink, maxLines = 1,
        )
    }
}
