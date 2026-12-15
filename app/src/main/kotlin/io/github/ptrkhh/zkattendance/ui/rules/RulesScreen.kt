package io.github.ptrkhh.zkattendance.ui.rules

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.ptrkhh.zkattendance.ui.theme.PageColumn
import io.github.ptrkhh.zkattendance.ui.theme.Panel
import io.github.ptrkhh.zkattendance.ui.theme.SectionHead
import io.github.ptrkhh.zkattendance.ui.theme.palette

/** The wording of renderRules in index.html, for the active rule set. */
fun rules(grace: Int): List<Pair<String, String>> {
    val g = grace != 0
    return listOf(
        "Arrival" to "The first punch of the day, if it is before 12:00.",
        "Late" to "The arrival is after ${if (g) "09:05" else "09:00"}.${if (g) " That is 09:00 plus 5 minutes of grace." else ""}",
        "Departure" to "The last punch of the day, if it is after 15:00.",
        "Target departure" to "Arrival plus 9 hours, capped at 18:00.${if (g) " Leaving up to 5 minutes before the target is allowed." else ""}",
        "Early" to "Leaving before the target${if (g) ", less the 5 minutes of grace" else ""}. Only full days count: days with both an arrival and a departure.",
        "Clock" to "Today and every period use the terminal clock, not the clock on this device.",
    )
}

/** "How the numbers work": a page over the statistics, closed by the button or the back gesture. */
@Composable
fun RulesScreen(grace: Int, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Surface(Modifier.fillMaxSize(), color = palette.paper) {
        Column(Modifier.statusBarsPadding()) {
            TextButton(onClick = onClose, modifier = Modifier.padding(start = 8.dp)) { Text("Close") }
            PageColumn {
                SectionHead("How the numbers work", if (grace != 0) "Showing the 5-minute grace rules." else "Showing the strict rules.")
                Panel {
                    rules(grace).forEachIndexed { i, (term, text) ->
                        if (i > 0) HorizontalDivider(color = palette.line)
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(term, style = MaterialTheme.typography.titleSmall)
                            Text(text, style = MaterialTheme.typography.bodyMedium, color = palette.ink2)
                        }
                    }
                }
            }
        }
    }
}
