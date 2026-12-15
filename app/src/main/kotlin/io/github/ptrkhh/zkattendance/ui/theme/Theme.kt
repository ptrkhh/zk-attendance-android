package io.github.ptrkhh.zkattendance.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.ptrkhh.zkattendance.R
import io.github.ptrkhh.zkattendance.ui.Chip
import io.github.ptrkhh.zkattendance.ui.Mark
import io.github.ptrkhh.zkattendance.ui.fmtDate
import io.github.ptrkhh.zkattendance.ui.who
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** The colors of app.css, light and dark. Orange is late, blue is early, green is met both: color never carries text. */
@Immutable
class Palette(
    val paper: Color, val surface: Color, val sunken: Color, val hover: Color,
    val ink: Color, val ink2: Color, val ink3: Color,
    val line: Color, val line2: Color, val grid: Color,
    val late: Color, val early: Color, val present: Color, val good: Color,
    val future: Color,
) {
    fun of(mark: Mark?): Color = when (mark) {
        Mark.LATE -> late
        Mark.EARLY -> early
        Mark.MET -> good
        null -> ink3
    }
}

private val LightPalette = Palette(
    paper = Color(0xFFF5F6F8), surface = Color(0xFFFFFFFF), sunken = Color(0xFFEFF1F4), hover = Color(0xFFF8F9FA),
    ink = Color(0xFF14161B), ink2 = Color(0xFF5B616D), ink3 = Color(0xFF8B919C),
    line = Color(0xFFE6E8EC), line2 = Color(0xFFD3D7DD), grid = Color(0xFFEEF0F3),
    late = Color(0xFFF47230), early = Color(0xFF257DE0), present = Color(0xFFC4C9D2), good = Color(0xFF0A9F22),
    future = Color(0x0714161B),
)

private val DarkPalette = Palette(
    paper = Color(0xFF0D0E11), surface = Color(0xFF15161A), sunken = Color(0xFF1E2025), hover = Color(0xFF1A1C20),
    ink = Color(0xFFECECEF), ink2 = Color(0xFFA3A8B2), ink3 = Color(0xFF717783),
    line = Color(0xFF25272D), line2 = Color(0xFF363940), grid = Color(0xFF1F2126),
    late = Color(0xFFE76624), early = Color(0xFF338CED), present = Color(0xFF4A4F59), good = Color(0xFF35C159),
    future = Color(0x06FFFFFF),
)

private val LocalPalette = staticCompositionLocalOf { LightPalette }

/** The palette of the current theme. */
val palette: Palette
    @Composable @ReadOnlyComposable get() = LocalPalette.current

/** Instrument Sans (OFL), a variable font: one file, the weight axis set per entry. */
@OptIn(ExperimentalTextApi::class)
val InstrumentSans = FontFamily(
    listOf(400, 500, 600, 700).map { w ->
        Font(R.font.instrument_sans, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
    },
)

// Tabular figures for the text that holds numbers; the headings keep the proportional ones.
private fun typography(): Typography {
    val base = Typography()
    fun TextStyle.sans(tabular: Boolean = true) =
        copy(fontFamily = InstrumentSans, fontFeatureSettings = if (tabular) "tnum" else null)
    return Typography(
        displayLarge = base.displayLarge.sans(false), displayMedium = base.displayMedium.sans(false),
        displaySmall = base.displaySmall.sans(false), headlineLarge = base.headlineLarge.sans(false),
        headlineMedium = base.headlineMedium.sans(false), headlineSmall = base.headlineSmall.sans(false),
        titleLarge = base.titleLarge.sans(false), titleMedium = base.titleMedium.sans(), titleSmall = base.titleSmall.sans(),
        bodyLarge = base.bodyLarge.sans(), bodyMedium = base.bodyMedium.sans(), bodySmall = base.bodySmall.sans(),
        labelLarge = base.labelLarge.sans(), labelMedium = base.labelMedium.sans(), labelSmall = base.labelSmall.sans(),
    )
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val p = if (dark) DarkPalette else LightPalette
    // Buttons and controls stay black and white; the data colors are used only by the charts and chips.
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = p.ink, onPrimary = p.paper, background = p.paper, onBackground = p.ink,
        surface = p.surface, onSurface = p.ink, surfaceVariant = p.sunken, onSurfaceVariant = p.ink2,
        outline = p.line2, outlineVariant = p.line, surfaceContainer = p.surface, surfaceContainerHigh = p.surface,
        surfaceContainerHighest = p.sunken, secondaryContainer = p.sunken, onSecondaryContainer = p.ink,
    )
    CompositionLocalProvider(LocalPalette provides p) {
        MaterialTheme(colorScheme = scheme, typography = remember { typography() }, content = content)
    }
}

// Small widgets shared by the screens

val PanelShape = RoundedCornerShape(16.dp)

/** A white card with a hairline border. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = PanelShape, color = palette.surface, border = BorderStroke(1.dp, palette.line)) {
        Column(content = content)
    }
}

/** One scrolling page: sections 24 dp apart on the page color. */
@Composable
fun PageColumn(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp), content = content,
    )
}

/** A section heading with a quieter line under it. */
@Composable
fun SectionHead(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold))
        if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = palette.ink2)
    }
}

@Composable
fun Dot(color: Color, modifier: Modifier = Modifier, size: Dp = 8.dp, hollow: Boolean = false) {
    Box(
        modifier.size(size).clip(CircleShape).then(
            if (hollow) Modifier.border(1.5.dp, color, CircleShape) else Modifier.background(color),
        ),
    )
}

/** A small tag: the dot carries the data color, the text stays ink. A hollow dot marks a person who is not in yet. */
@Composable
fun ChipText(text: String, mark: Mark?, modifier: Modifier = Modifier, hollow: Boolean = false) {
    Row(
        modifier.clip(CircleShape).background(palette.sunken).padding(start = 7.dp, end = 9.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Dot(palette.of(mark), size = 7.dp, hollow = hollow)
        Text(text, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium), maxLines = 1)
    }
}

@Composable
fun ChipView(chip: Chip, modifier: Modifier = Modifier) = ChipText(chip.text, chip.mark, modifier)

/** A person: the name, then "#id" beside it. An unnamed person shows as "ID 12" in the quieter color. */
@Composable
fun WhoLabel(names: Map<String, String>, uid: String, modifier: Modifier = Modifier) {
    val (name, id) = who(names, uid)
    Row(modifier, verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            name, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = if (id != null) FontWeight.Medium else FontWeight.Normal),
            color = if (id != null) palette.ink else palette.ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
        )
        if (id != null) Text(id, style = MaterialTheme.typography.bodySmall, color = palette.ink3, maxLines = 1)
    }
}

/** One choice out of a few, as a pill: the chosen one is raised on a sunken track. */
@Composable
fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.clip(CircleShape).background(palette.sunken).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier.clip(CircleShape).background(if (on) palette.surface else Color.Transparent)
                    .selectable(selected = on, onClick = { onSelect(i) }, role = Role.RadioButton).heightIn(min = 36.dp).padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                    color = if (on) palette.ink else palette.ink2, maxLines = 1,
                )
            }
        }
    }
}

/** A labelled box that shows a value and opens [menu] on a tap, or whatever [onClick] does. */
@Composable
internal fun FieldBox(label: String, value: String, modifier: Modifier, onClick: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = palette.ink2)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(11.dp)).background(palette.surface)
                .border(1.dp, palette.line2, RoundedCornerShape(11.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(value, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            trailing()
        }
    }
}

/** A pick from a short list; [onSelect] gets the index, 0 being the "no filter" entry. */
@Composable
fun Select(label: String, options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        FieldBox(label, options.getOrElse(selected) { options.first() }, Modifier.fillMaxWidth(), { open = true }) {
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = palette.ink3)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEachIndexed { i, text -> DropdownMenuItem(text = { Text(text) }, onClick = { open = false; onSelect(i) }) }
        }
    }
}

/** A date as "2026-12-15", or empty. A tap opens the system-style date picker, which can also clear it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, empty: String = "Any") {
    var open by remember { mutableStateOf(false) }
    FieldBox(label, if (value.isEmpty()) empty else fmtDate(value), modifier, { open = true })
    if (open) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = runCatching { LocalDate.parse(value).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull(),
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(onClick = {
                    open = false
                    state.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) }
                }) { Text("OK") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { open = false; onChange("") }) { Text("Clear") }
                    TextButton(onClick = { open = false }) { Text("Cancel") }
                }
            },
        ) { DatePicker(state) }
    }
}
