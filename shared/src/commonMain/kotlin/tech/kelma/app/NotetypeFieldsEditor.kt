package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The note type's fields: rename, reorder, delete (with what it costs), add. Changes stay in the draft until
 * Save; templates follow renames and deletions at once, so the preview is always truthful.
 */
@Composable
internal fun NotetypeFieldsEditor(model: NotetypeEditorModel, host: NotetypeEditorHost, palette: DesignerPalette, modifier: Modifier = Modifier) {
    val draft = model.draft ?: return
    var expanded by remember(draft.id) { mutableStateOf<Int?>(null) }
    var deleting by remember { mutableStateOf<Int?>(null) }
    var newField by remember(draft.id) { mutableStateOf("") }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DesignerHeading("Fields", palette)
        Note("The order here is the order in Add and Browse. Templates show fields wherever their blocks are.", palette)
        draft.fields.forEachIndexed { index, field ->
            FieldRow(
                index = index,
                field = field,
                expanded = expanded == index,
                palette = palette,
                onToggle = { expanded = if (expanded == index) null else index },
                onRename = { name -> model.edit { it.renameField(index, name) } },
                onMove = { offset ->
                    model.edit { it.moveField(index, index + offset) }
                    expanded = index + offset
                },
                canMoveUp = index > 0,
                canMoveDown = index < draft.fields.lastIndex,
                onDelete = { deleting = index },
                onTyping = { setting -> model.edit { it.withFieldTyping(index, setting) } },
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = newField,
                onValueChange = { newField = it },
                label = { Text("New field") },
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("fields-new-name"),
            )
            DesignerChip("Add field", false, palette, bold = true, enabled = newField.isNotBlank(), modifier = Modifier.testTag("fields-add")) {
                val before = model.draft?.fields?.size
                model.edit { it.addField(newField) }
                if (model.draft?.fields?.size != before) newField = ""
            }
        }
        if (draft.fieldsMoved) {
            val count = host.noteCount(draft.id)
            Note("Saving moves the fields of ${if (count == 1) "1 note" else "$count notes"} of this type to match.", palette)
        }
    }
    deleting?.let { index ->
        DeleteFieldDialog(draft, index, host, palette, onDismiss = { deleting = null }) {
            model.edit { it.deleteField(index) }
            deleting = null
            expanded = null
        }
    }
}

@Composable
private fun FieldRow(
    index: Int,
    field: DraftField,
    expanded: Boolean,
    palette: DesignerPalette,
    onToggle: () -> Unit,
    onRename: (String) -> Unit,
    onMove: (Int) -> Unit,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onDelete: () -> Unit,
    onTyping: (FieldTypingSetting?) -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth().testTag("field-row-$index"),
        color = if (expanded) palette.surfaceHigh else palette.surface,
        shape = RoundedCornerShape(if (palette.desktop) 9.dp else 14.dp),
        border = BorderStroke(1.dp, if (expanded) palette.accent else palette.border),
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = palette.control + 8.dp).clickable(onClick = onToggle)
                    .semantics(mergeDescendants = true) { contentDescription = "Field ${index + 1}: ${field.name}" }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${index + 1}", Modifier.width(26.dp), color = palette.muted, fontSize = 13.sp)
                Text(field.name, Modifier.weight(1f), color = palette.text, fontSize = if (palette.desktop) 14.sp else 16.sp, fontWeight = FontWeight.Medium)
                field.config.typing()?.typingScheme()?.let { Text("⌨ ${it.shortName}", Modifier.padding(end = 8.dp), color = palette.muted, fontSize = 12.sp) }
                if (field.baseIndex == null) Text("new", color = palette.accent, fontSize = 12.sp)
            }
            if (expanded) {
                // Field settings: the name and position here; other features add their per-field settings below.
                Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    var name by remember(field.name) { mutableStateOf(field.name) }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.weight(1f).testTag("field-name-$index"))
                        DesignerChip("Rename", false, palette, enabled = name.isNotBlank() && name != field.name, modifier = Modifier.testTag("field-rename-$index")) {
                            onRename(name)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DesignerChip("Move up", false, palette, enabled = canMoveUp) { onMove(-1) }
                        DesignerChip("Move down", false, palette, enabled = canMoveDown) { onMove(1) }
                        DesignerChip("Delete…", false, palette, modifier = Modifier.testTag("field-delete-$index"), onClick = onDelete)
                    }
                    FieldTypingPicker(field.name, field.config.typing(), palette.semantic(), palette.desktop, onTyping)
                }
            }
        }
    }
}

@Composable
private fun DeleteFieldDialog(
    draft: NotetypeDraft,
    index: Int,
    host: NotetypeEditorHost,
    palette: DesignerPalette,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val field = draft.fields[index]
    val blocker = draft.deleteBlocker(index)
    val used = field.baseIndex?.let { host.notesUsingField(draft.id, it) } ?: 0
    val templates = draft.templatesUsing(index)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text(if (blocker == null) "Delete ${field.name}?" else "Can't delete ${field.name}", color = palette.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (blocker != null) {
                    Text(blocker, color = palette.secondary)
                } else {
                    Text(
                        when (used) {
                            0 -> "No note has anything in this field."
                            1 -> "1 note has text in this field. Deleting it removes that text when you save."
                            else -> "$used notes have text in this field. Deleting it removes that text from all of them when you save."
                        },
                        color = if (used > 0) palette.bad else palette.secondary,
                    )
                    if (templates.isNotEmpty()) {
                        Text("It disappears from the cards ${templates.joinToString()}, as if it were empty.", color = palette.secondary)
                    }
                }
            }
        },
        confirmButton = {
            if (blocker == null) TextButton(onClick = onConfirm, modifier = Modifier.testTag("field-delete-confirm")) { Text("Delete", color = palette.bad) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (blocker == null) "Cancel" else "OK", color = palette.secondary) } },
    )
}
