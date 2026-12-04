package tech.kelma.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private data class TypingRow(val typed: String, val shown: String)

/**
 * A learner's own typing table: what you type → what appears, optionally on top of a built-in scheme, with a
 * box to try it before saving. Longer keys rewrite what their prefix produced, as in the built-in schemes.
 */
@Composable
internal fun TypingTableDialog(
    initial: FieldTypingSetting?,
    desktop: Boolean,
    onSave: (FieldTypingSetting?) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = assistantPalette(desktop)
    var base by remember { mutableStateOf(initial?.scheme?.takeIf { TypingSchemes.builtIn(it) != null }) }
    var rows by remember {
        mutableStateOf(initial?.map?.map { (typed, shown) -> TypingRow(typed, shown) }.orEmpty().ifEmpty { listOf(TypingRow("", "")) })
    }
    var trial by remember { mutableStateOf(TextFieldValue()) }
    val setting = FieldTypingSetting(
        base ?: TypingSchemes.CustomId,
        rows.filter { it.typed.isNotEmpty() }.associate { it.typed to it.shown },
    )
    val scheme = setting.typingScheme()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Custom typing table", color = palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Each row turns what you type into what appears. A longer row rewrites a shorter one as you " +
                        "type (a → α, then a' → ά).",
                    color = palette.secondary,
                    fontSize = 13.sp,
                )
                BaseSchemePicker(base, palette) { base = it }
                rows.forEachIndexed { index, row ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = row.typed,
                            onValueChange = { value -> rows = rows.replace(index, row.copy(typed = value.take(FieldTypingSetting.MaxKeyLength))) },
                            modifier = Modifier.weight(1f).testTag("typing-row-typed-$index"),
                            label = { Text("You type") },
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = row.shown,
                            onValueChange = { value -> rows = rows.replace(index, row.copy(shown = value.take(FieldTypingSetting.MaxValueLength))) },
                            modifier = Modifier.weight(1f).testTag("typing-row-shown-$index"),
                            label = { Text("Appears") },
                            singleLine = true,
                        )
                        IconButton(onClick = { rows = rows.filterIndexed { i, _ -> i != index }.ifEmpty { listOf(TypingRow("", "")) } }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Remove row", tint = palette.muted)
                        }
                    }
                }
                if (rows.size < FieldTypingSetting.MaxEntries) {
                    TextButton(onClick = { rows = rows + TypingRow("", "") }) { Text("Add row", color = palette.accent) }
                }
                OutlinedTextField(
                    value = trial,
                    onValueChange = { trial = it.typedWith(scheme, trial) },
                    modifier = Modifier.fillMaxWidth().testTag("typing-table-trial"),
                    label = { Text("Try it") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(scheme?.let { setting }) }, modifier = Modifier.testTag("typing-table-save")) {
                Text(if (scheme == null) "Turn off" else "Save", color = palette.accent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = palette.secondary) } },
    )
}

@Composable
private fun BaseSchemePicker(base: String?, palette: AssistantPalette, onPick: (String?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(
                "Start from: " + (TypingSchemes.builtIn(base)?.name ?: "nothing (only this table)"),
                Modifier.weight(1f),
                color = palette.text,
                fontSize = 13.sp,
            )
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, tint = palette.secondary, modifier = Modifier.width(20.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("Nothing (only this table)") }, onClick = { onPick(null); expanded = false })
            TypingSchemes.builtIns.forEach { scheme ->
                DropdownMenuItem(text = { Text(scheme.name) }, onClick = { onPick(scheme.id); expanded = false })
            }
        }
    }
}

private fun <T> List<T>.replace(index: Int, value: T): List<T> = mapIndexed { i, old -> if (i == index) value else old }
