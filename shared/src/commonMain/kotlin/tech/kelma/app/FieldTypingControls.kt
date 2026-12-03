package tech.kelma.app

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One editor field's typing conversion: its stored setting and whether it is on in this editing session. */
data class FieldTypingUi(val setting: FieldTypingSetting? = null, val on: Boolean = true) {
    /** The scheme typing goes through now, or null when the field has none or it is switched off. */
    val activeScheme: TypingScheme? get() = setting?.takeIf { on }?.typingScheme()
}

/**
 * Keyboard options for a field that converts: no auto-capitalisation or autocorrect, since a keyboard's capital
 * picks another letter in Hebrew or Arabic and its "corrections" would rewrite the converted text.
 */
internal fun FieldTypingUi?.keyboardOptions(): KeyboardOptions =
    if (this?.activeScheme == null) KeyboardOptions.Default
    else KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false)

/**
 * The typing button of an editor field: a keyboard icon, with the scheme's short name when the field converts
 * ("Cyrillic", struck through while switched off). Its menu switches conversion off for now, picks a scheme
 * for the field (saved with the note type, so every device and the web convert the same way) or opens a
 * custom table, and shows the keys.
 */
@Composable
internal fun FieldTypingButton(
    fieldName: String,
    typing: FieldTypingUi,
    onToggle: () -> Unit,
    onChoose: (FieldTypingSetting?) -> Unit,
    modifier: Modifier = Modifier,
    desktop: Boolean = isDesktopApp,
) {
    val palette = assistantPalette(desktop)
    var expanded by remember { mutableStateOf(false) }
    var editingTable by remember { mutableStateOf(false) }
    val scheme = typing.setting?.typingScheme()
    val active = scheme != null && typing.on
    val label = scheme?.shortName
    Box(modifier) {
        Surface(
            modifier = Modifier
                .padding(start = 4.dp)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable { expanded = true }
                .semantics { contentDescription = typingDescription(fieldName, label, typing.on) }
                .testTag("field-typing-$fieldName"),
            color = if (active) palette.accent.copy(alpha = 0.18f) else Color.Transparent,
            shape = RoundedCornerShape(8.dp),
        ) {
            Row(Modifier.padding(horizontal = 7.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Keyboard,
                    contentDescription = null,
                    tint = if (active) palette.accent else palette.muted,
                    modifier = Modifier.size(if (desktop) 16.dp else 17.dp),
                )
                label?.let {
                    Text(
                        it,
                        modifier = Modifier.padding(start = 5.dp),
                        color = if (active) palette.accent else palette.muted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        textDecoration = if (typing.on) null else TextDecoration.LineThrough,
                    )
                }
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            FieldTypingMenu(fieldName, typing, scheme, palette, onToggle, onChoose) { action ->
                expanded = false
                if (action == TypingMenuAction.EditTable) editingTable = true
            }
        }
    }
    if (editingTable) {
        TypingTableDialog(
            initial = typing.setting,
            desktop = desktop,
            onSave = { setting -> editingTable = false; onChoose(setting) },
            onDismiss = { editingTable = false },
        )
    }
}

private enum class TypingMenuAction { Close, EditTable }

@Composable
private fun FieldTypingMenu(
    fieldName: String,
    typing: FieldTypingUi,
    scheme: TypingScheme?,
    palette: AssistantPalette,
    onToggle: () -> Unit,
    onChoose: (FieldTypingSetting?) -> Unit,
    close: (TypingMenuAction) -> Unit,
) {
    Text(
        "Typing in $fieldName",
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
        color = palette.muted,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
    )
    if (scheme != null) {
        MenuChoice("Convert as I type", typing.on, palette) { onToggle(); close(TypingMenuAction.Close) }
        HorizontalDivider(color = palette.border)
    }
    MenuChoice("Off", typing.setting == null, palette) { onChoose(null); close(TypingMenuAction.Close) }
    TypingSchemes.builtIns.forEach { option ->
        MenuChoice(option.name, typing.setting?.scheme == option.id && typing.setting.map.isEmpty(), palette) {
            onChoose(FieldTypingSetting(option.id))
            close(TypingMenuAction.Close)
        }
    }
    val custom = typing.setting?.let { it.scheme == TypingSchemes.CustomId || it.map.isNotEmpty() } == true
    MenuChoice(if (custom) "Custom table (edit)…" else "Custom table…", custom, palette) { close(TypingMenuAction.EditTable) }
    scheme?.let {
        HorizontalDivider(color = palette.border)
        Text(
            listOfNotNull(it.samples.firstOrNull()?.let { (typed, shown) -> "$typed → $shown" }, it.help.ifBlank { null })
                .joinToString("\n"),
            modifier = Modifier.widthIn(max = 340.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            color = palette.secondary,
            fontSize = 12.sp,
            lineHeight = 17.sp,
        )
    }
}

@Composable
private fun MenuChoice(label: String, selected: Boolean, palette: AssistantPalette, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, color = palette.text, fontSize = 14.sp) },
        trailingIcon = if (selected) {
            { Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = palette.accent, modifier = Modifier.size(16.dp)) }
        } else {
            null
        },
        onClick = onClick,
    )
}

private fun typingDescription(fieldName: String, label: String?, on: Boolean): String = when {
    label == null -> "Typing conversion for $fieldName: off"
    on -> "Typing conversion for $fieldName: $label"
    else -> "Typing conversion for $fieldName: $label, switched off"
}

/**
 * A field's typing conversion as a field setting (the Note types screen): the scheme it uses, chosen from the
 * built-in ones or a custom table, with an example and the keys.
 */
@Composable
internal fun FieldTypingPicker(
    fieldName: String,
    setting: FieldTypingSetting?,
    palette: AssistantPalette,
    desktop: Boolean,
    onChoose: (FieldTypingSetting?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var editingTable by remember { mutableStateOf(false) }
    val scheme = setting?.typingScheme()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Typing", color = palette.secondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Box {
            Row(
                Modifier.border(1.dp, palette.border, RoundedCornerShape(8.dp)).clickable { expanded = true }
                    .padding(horizontal = 10.dp, vertical = 8.dp).testTag("field-typing-setting-$fieldName"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Keyboard, contentDescription = null, tint = if (scheme != null) palette.accent else palette.muted, modifier = Modifier.size(16.dp))
                Text(
                    scheme?.name ?: "Off: letters as typed",
                    Modifier.padding(start = 8.dp),
                    color = palette.text,
                    fontSize = 14.sp,
                )
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                FieldTypingMenu(fieldName, FieldTypingUi(setting), null, palette, onToggle = {}, onChoose = onChoose) { action ->
                    expanded = false
                    if (action == TypingMenuAction.EditTable) editingTable = true
                }
            }
        }
        Text(
            scheme?.let { listOfNotNull(it.samples.firstOrNull()?.let { (typed, shown) -> "$typed → $shown" }, it.help).joinToString(" · ") }
                ?: "Convert what you type into another alphabet as you type, e.g. chislo → число.",
            color = palette.muted,
            fontSize = 12.sp,
            lineHeight = 16.sp,
        )
    }
    if (editingTable) {
        TypingTableDialog(setting, desktop, onSave = { editingTable = false; onChoose(it) }, onDismiss = { editingTable = false })
    }
}

/** [this] edit of a text field after [previous], with one typed character converted by [scheme]. */
internal fun TextFieldValue.typedWith(scheme: TypingScheme?, previous: TextFieldValue): TextFieldValue {
    if (scheme == null) return this
    val current = TypedText(text, selection.start, selection.end)
    val result = scheme.afterEdit(TypedText(previous.text, previous.selection.start, previous.selection.end), current)
    return if (result == current) this else TextFieldValue(result.text, TextRange(result.selectionStart, result.selectionEnd))
}
