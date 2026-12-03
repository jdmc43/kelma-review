package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * One formatting rule: "When [field] [is/starts with]", which fields it styles, and a row per value with its
 * colour, highlight and bold/italic/underline. Common values of the field are one click away.
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun FormattingRuleEditor(
    index: Int,
    rule: FormattingRule,
    fieldNames: List<String>,
    suggestions: List<FieldValueCount>,
    palette: AssistantPalette,
    desktop: Boolean,
    onChange: (FormattingRule) -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("formatting-rule-$index"),
        color = palette.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, palette.border),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("When", color = palette.secondary, fontSize = 14.sp)
                ChoiceButton(rule.field, fieldNames, palette, "formatting-field-$index") { onChange(rule.copy(field = it)) }
                ChoiceButton(rule.match.label, FormattingMatch.entries.map { it.label }, palette, "formatting-match-$index") { label ->
                    onChange(rule.copy(match = FormattingMatch.entries.first { it.label == label }))
                }
                Box(Modifier.weight(1f))
                TextButton(onClick = onRemove) { Text("Remove rule", color = palette.muted, fontSize = 13.sp) }
            }
            Text("Style these fields", color = palette.secondary, fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                fieldNames.forEach { name ->
                    val selected = name in rule.targets
                    FilterChip(
                        selected = selected,
                        onClick = { onChange(rule.copy(targets = if (selected) rule.targets - name else rule.targets + name)) },
                        label = { Text(name, fontSize = 13.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = palette.accent.copy(alpha = 0.18f),
                            selectedLabelColor = palette.text,
                            labelColor = palette.secondary,
                        ),
                    )
                }
            }
            rule.styles.forEachIndexed { rowIndex, row ->
                ValueRow(index, rowIndex, row, palette, desktop, onChange = { updated ->
                    onChange(rule.copy(styles = rule.styles.mapIndexed { i, old -> if (i == rowIndex) updated else old }))
                }, onRemove = { onChange(rule.copy(styles = rule.styles.filterIndexed { i, _ -> i != rowIndex })) })
            }
            val offered = suggestions.filter { value -> rule.styles.none { row -> row.values.any { it.equals(value.value, ignoreCase = true) } } }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { onChange(rule.copy(styles = rule.styles + FormattingValueStyle(listOf(""), color = nextColor(rule)))) }) {
                    Text("Add value", color = palette.accent, fontSize = 13.sp)
                }
                if (offered.isNotEmpty()) {
                    Text("In your notes:", Modifier.align(Alignment.CenterVertically), color = palette.muted, fontSize = 12.sp)
                }
                offered.forEach { value ->
                    Surface(
                        modifier = Modifier.align(Alignment.CenterVertically).clickable { onChange(rule.withValueRow(value.value)) },
                        color = palette.surfaceHigh,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text("${value.value} · ${value.count}", Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = palette.text, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

private fun nextColor(rule: FormattingRule): String =
    FieldStylePresets.sequence.firstOrNull { color -> rule.styles.none { it.color == color } } ?: FieldStylePresets.sequence.first()

@Composable
private fun ValueRow(
    ruleIndex: Int,
    rowIndex: Int,
    row: FormattingValueStyle,
    palette: AssistantPalette,
    desktop: Boolean,
    onChange: (FormattingValueStyle) -> Unit,
    onRemove: () -> Unit,
) {
    var text by remember(row.values) { mutableStateOf(row.values.joinToString(", ")) }
    val values = @Composable { modifier: Modifier ->
        OutlinedTextField(
            value = text,
            onValueChange = { value ->
                text = value
                onChange(row.copy(values = value.split(',').map(String::trim)))
            },
            modifier = modifier.testTag("formatting-values-$ruleIndex-$rowIndex"),
            singleLine = true,
            placeholder = { Text("der, m") },
            textStyle = androidx.compose.ui.text.TextStyle(
                color = FieldStylePresets.swatch(row.color, dark = true)?.let(::cssColor) ?: palette.text,
                fontWeight = if (row.bold) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (row.italic) FontStyle.Italic else FontStyle.Normal,
                textDecoration = if (row.underline) TextDecoration.Underline else null,
                background = (FieldStylePresets.preset(row.highlight)?.highlight ?: row.highlight)?.let(::cssColor)?.copy(alpha = 0.32f)
                    ?: Color.Unspecified,
                fontSize = 15.sp,
            ),
        )
    }
    val controls = @Composable {
        ColorMenu("Colour", row.color, palette, "formatting-color-$ruleIndex-$rowIndex") { onChange(row.copy(color = it)) }
        ColorMenu("Highlight", row.highlight, palette, "formatting-highlight-$ruleIndex-$rowIndex") { onChange(row.copy(highlight = it)) }
        StyleToggle("B", "Bold", row.bold, palette, FontWeight.Bold) { onChange(row.copy(bold = !row.bold)) }
        StyleToggle("I", "Italic", row.italic, palette, fontStyle = FontStyle.Italic) { onChange(row.copy(italic = !row.italic)) }
        StyleToggle("U", "Underline", row.underline, palette, decoration = TextDecoration.Underline) {
            onChange(row.copy(underline = !row.underline))
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Rounded.Close, contentDescription = "Remove value", tint = palette.muted, modifier = Modifier.size(18.dp))
        }
    }
    if (desktop) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            values(Modifier.weight(1f))
            controls()
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            values(Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { controls() }
        }
    }
}

@Composable
private fun ColorMenu(label: String, value: String?, palette: AssistantPalette, tag: String, onPick: (String?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf(false) }
    val swatch = if (label == "Highlight") FieldStylePresets.preset(value)?.highlight ?: value else FieldStylePresets.swatch(value, dark = true)
    Box {
        Row(
            Modifier.clickable { expanded = true }.border(1.dp, palette.border, RoundedCornerShape(8.dp)).padding(horizontal = 6.dp, vertical = 6.dp)
                .testTag(tag),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Swatch(swatch, palette)
            Text(label, Modifier.padding(start = 5.dp), color = palette.secondary, fontSize = 12.sp)
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, tint = palette.muted, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("None") }, leadingIcon = { Swatch(null, palette) }, onClick = { onPick(null); expanded = false })
            FieldStylePresets.colors.forEach { preset ->
                DropdownMenuItem(
                    text = { Text(preset.label) },
                    leadingIcon = { Swatch(if (label == "Highlight") preset.highlight else preset.dark, palette) },
                    onClick = { onPick(preset.id); expanded = false },
                )
            }
            DropdownMenuItem(text = { Text("Custom…") }, onClick = { expanded = false; custom = true })
        }
    }
    if (custom) CustomColorDialog(value, palette, onPick = { onPick(it); custom = false }, onDismiss = { custom = false })
}

@Composable
private fun CustomColorDialog(value: String?, palette: AssistantPalette, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(value?.takeIf { it.startsWith("#") } ?: "#") }
    val valid = hexRgb(text) != null
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("Custom colour", color = palette.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(text, { text = it.take(7) }, singleLine = true, label = { Text("#rrggbb") }, isError = !valid)
                Text("On dark cards Kelma uses a lighter shade of it, so it stays readable.", color = palette.secondary, fontSize = 12.sp)
            }
        },
        confirmButton = { TextButton(onClick = { onPick(text.lowercase()) }, enabled = valid) { Text("Use", color = palette.accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = palette.secondary) } },
    )
}

@Composable
private fun Swatch(color: String?, palette: AssistantPalette) {
    val fill = color?.let(::cssColor)
    Box(
        Modifier.size(14.dp).background(fill ?: Color.Transparent, CircleShape).border(1.dp, palette.border, CircleShape),
    )
}

@Composable
private fun StyleToggle(
    letter: String,
    description: String,
    active: Boolean,
    palette: AssistantPalette,
    weight: FontWeight = FontWeight.Normal,
    fontStyle: FontStyle = FontStyle.Normal,
    decoration: TextDecoration? = null,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.size(32.dp).clickable(onClick = onClick).testTag("formatting-$description"),
        color = if (active) palette.accent.copy(alpha = 0.2f) else Color.Transparent,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (active) palette.accent else palette.border),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                letter,
                color = if (active) palette.accent else palette.secondary,
                fontWeight = if (weight == FontWeight.Normal) FontWeight.SemiBold else weight,
                fontStyle = fontStyle,
                textDecoration = decoration,
                fontSize = 14.sp,
            )
        }
    }
}

@Composable
internal fun ChoiceButton(value: String, options: List<String>, palette: AssistantPalette, tag: String, onPick: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.clickable { expanded = true }.border(1.dp, palette.border, RoundedCornerShape(8.dp))
                .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp).testTag(tag),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(value, color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Icon(Icons.Rounded.ArrowDropDown, contentDescription = null, tint = palette.muted, modifier = Modifier.width(20.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(option) }, onClick = { onPick(option); expanded = false })
            }
        }
    }
}

/** A `#rrggbb` colour for Compose. */
internal fun cssColor(hex: String): Color? = hexRgb(hex)?.let { Color(it.red, it.green, it.blue) }
