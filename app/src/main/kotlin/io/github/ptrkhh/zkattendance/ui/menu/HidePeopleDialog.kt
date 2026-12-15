package io.github.ptrkhh.zkattendance.ui.menu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.ptrkhh.zkattendance.ui.StatsModel
import io.github.ptrkhh.zkattendance.ui.theme.palette

/** People with fewer days on record than the number are hidden everywhere; every keystroke applies at once, and [hint] names who is hidden. */
@Composable
fun HidePeopleDialog(hideMin: Int, hint: String, onHideMin: (Int) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(hideMin.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Hide people") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { v ->
                        text = v.filter(Char::isDigit).take(4)
                        onHideMin(text.toIntOrNull() ?: 0)
                    },
                    label = { Text("Fewer than … days on record") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Text(hint, style = MaterialTheme.typography.bodyMedium, color = palette.ink2)
            }
        },
    )
}

/** The quiet line that names the hidden people, with a "Change" link that opens the dialog. Nothing when nobody is hidden. */
@Composable
fun HiddenNotice(model: StatsModel, onChange: () -> Unit, modifier: Modifier = Modifier) {
    val line = model.hiddenLine ?: return
    Column(modifier) {
        Text(line, style = MaterialTheme.typography.bodySmall, color = palette.ink2)
        TextButton(onClick = onChange, contentPadding = PaddingValues(0.dp)) { Text("Change") }
    }
}
