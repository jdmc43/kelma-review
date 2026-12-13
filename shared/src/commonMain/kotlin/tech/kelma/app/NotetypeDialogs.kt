package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.kelma.app.assistant.AssistantCardPreview

/** Pick a starting point and a name for a new note type. */
@Composable
internal fun NewNotetypeDialog(
    existingNames: Set<String>,
    palette: DesignerPalette,
    onDismiss: () -> Unit,
    onCreate: (NotetypePreset, String) -> Unit,
) {
    var preset by remember { mutableStateOf(NotetypePreset.Basic) }
    var name by remember { mutableStateOf(uniqueName(NotetypePreset.Basic.label, existingNames)) }
    var nameEdited by remember { mutableStateOf(false) }
    val taken = name.trim().lowercase() in existingNames.map(String::lowercase)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text("New note type", color = palette.text, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NotetypePreset.entries.forEach { option ->
                    PresetRow(option, option == preset, palette) {
                        preset = option
                        if (!nameEdited) name = uniqueName(option.label, existingNames)
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        nameEdited = true
                    },
                    label = { Text("Name") },
                    singleLine = true,
                    isError = taken,
                    supportingText = { if (taken) Text("A note type already has this name") },
                    modifier = Modifier.fillMaxWidth().testTag("new-notetype-name"),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(preset, name.trim()) },
                enabled = name.isNotBlank() && !taken,
                modifier = Modifier.testTag("new-notetype-create"),
            ) { Text("Create", color = palette.accent, fontWeight = FontWeight.Bold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = palette.secondary) } },
    )
}

@Composable
private fun PresetRow(preset: NotetypePreset, selected: Boolean, palette: DesignerPalette, onClick: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth()
            .semantics {
                role = Role.RadioButton
                this.selected = selected
            }
            .clickable(onClick = onClick)
            .testTag("preset-${preset.name}"),
        color = if (selected) palette.surfaceHigh else palette.surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
            Text(preset.label, color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(preset.summary, color = palette.muted, fontSize = 12.sp)
        }
    }
}

internal fun uniqueName(base: String, existing: Set<String>): String {
    val taken = existing.map(String::lowercase).toSet()
    if (base.lowercase() !in taken) return base
    return generateSequence(2) { it + 1 }.map { "$base $it" }.first { it.lowercase() !in taken }
}

/** What saving will change, in words; the screen shows it before anything is written. */
internal fun notetypeChanges(
    original: NotetypeDraft,
    draft: NotetypeDraft,
    noteCount: Int,
    removedCards: (Int) -> Int = { 0 },
): List<String> = buildList {
    if (original.name != draft.name) add("Renames the note type to ${draft.name.trim()}.")
    val added = draft.fields.filter { it.baseIndex == null }.map(DraftField::name)
    val kept = draft.fields.mapNotNull(DraftField::baseIndex).toSet()
    val deleted = original.fields.filterIndexed { index, _ -> index !in kept }.map(DraftField::name)
    val renamed = draft.fields.mapNotNull { field ->
        field.baseIndex?.let { original.fields[it].name }?.takeIf { it != field.name }?.let { "$it → ${field.name}" }
    }
    if (added.isNotEmpty()) add("Adds ${added.joinToString()}.")
    if (deleted.isNotEmpty()) add("Deletes ${deleted.joinToString()} and what notes have in it.")
    if (renamed.isNotEmpty()) add("Renames ${renamed.joinToString()}.")
    if (draft.fieldsMoved) add("Moves the fields of $noteCount ${if (noteCount == 1) "note" else "notes"} to the new order.")
    draft.templates.forEach { template ->
        val before = original.templates.firstOrNull { it.ord != null && it.ord == template.ord }
        if (before == null) {
            add("Adds the card ${template.name}: a card for each note it shows something for.")
            return@forEach
        }
        if (before.name != template.name) add("Renames the card ${before.name} to ${template.name}.")
        val sides = listOfNotNull("front".takeIf { before.front != template.front }, "back".takeIf { before.back != template.back })
        if (sides.isNotEmpty()) add("Changes the ${sides.joinToString(" and ")} of ${template.name}.")
    }
    original.templates.filter { old -> draft.templates.none { it.ord == old.ord } }.forEach { removed ->
        val cards = removedCards(removed.ord ?: -1)
        val made = if (cards == 1) {
            "the card it made, with its scheduling"
        } else {
            "the $cards cards it made, with their scheduling"
        }
        add("Removes the card ${removed.name} and deletes $made.")
    }
    if (original.css != draft.css) add("Changes the styling (CSS).")
    if (original.definition.formattingRules() != draft.definition.formattingRules()) {
        add("Changes the formatting rules (${draft.definition.formattingRules().size} after saving).")
    }
    draft.fields.forEach { field ->
        val before = field.baseIndex?.let { original.fields[it].config.typing() }
        val after = field.config.typing()
        if (before != after) {
            add(after?.typingScheme()?.let { "Types ${field.name} as ${it.name}." } ?: "Turns typing conversion off for ${field.name}.")
        }
    }
    if (noteCount > 0) add("Affects the cards of $noteCount ${if (noteCount == 1) "note" else "notes"}.")
}

/** The changes in words, any problems, and the card before and after; Save writes it. */
@Composable
internal fun SaveNotetypeDialog(
    model: NotetypeEditorModel,
    host: NotetypeEditorHost,
    palette: DesignerPalette,
    saving: Boolean,
    onDismiss: () -> Unit,
    onSave: () -> Unit,
) {
    val original = model.original ?: return
    val draft = model.draft ?: return
    val problems = draft.problems()
    val note = host.sampleNotes(draft.id, 1).firstOrNull()
    val previews = note?.let {
        val after = it.copy(fields = NotetypeFieldMap(draft.baseFieldCount, draft.fieldMap).apply(it.fields))
        draft.templates.indices.take(3).map { index ->
            AssistantCardPreview(
                draft.templates[index].name,
                original.templates.indexOfFirst { it.ord != null && it.ord == draft.templates[index].ord }
                    .takeIf { it >= 0 }?.let { previewCard(original, note, it, host) },
                previewCard(draft, after, index, host),
                answerSide = model.side == TemplateSide.Back,
            )
        }.take(if (draft.cloze) 1 else 3)
    }.orEmpty()
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        containerColor = palette.surface,
        title = { Text("Save ${draft.name.trim()}?", color = palette.text, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                problems.forEach { Text(it, color = palette.bad, fontSize = 13.sp) }
                notetypeChanges(original, draft, host.noteCount(draft.id)) { host.cardCount(draft.id, it) }.forEach {
                    Text("• $it", color = palette.secondary, fontSize = 13.sp)
                }
                if (previews.isNotEmpty()) {
                    AssistantCardPreviewPanel(previews, assistantPalette(palette.desktop), palette.desktop, host.loadMedia, showRichPreview = !palette.desktop)
                }
                Text("Saved on this device first; it syncs with your next sync.", color = palette.muted, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = onSave, enabled = problems.isEmpty() && !saving, modifier = Modifier.testTag("notetype-save-confirm")) {
                Text(if (saving) "Saving…" else "Save", color = palette.accent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text("Keep editing", color = palette.secondary) } },
    )
}

/** Whether a note type is one of Kelma's own, which every collection keeps. */
internal fun isBuiltInNotetype(id: Long): Boolean = id in NotetypeCatalog.definitions

/**
 * Deleting a note type: only one no note uses, so nothing is lost but the type itself. It goes from every device
 * with the next sync.
 */
@Composable
internal fun DeleteNotetypeDialog(
    name: String,
    noteCount: Int,
    palette: DesignerPalette,
    deleting: Boolean,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
) {
    val used = noteCount > 0
    AlertDialog(
        onDismissRequest = { if (!deleting) onDismiss() },
        containerColor = palette.surface,
        title = {
            Text(if (used) "$name is in use" else "Delete $name?", color = palette.text, fontWeight = FontWeight.Bold)
        },
        text = {
            Text(
                if (used) {
                    "${if (noteCount == 1) "A note uses" else "$noteCount notes use"} this note type. Delete them in " +
                        "Browse first (search note:\"$name\"); then the note type can go."
                } else {
                    "No notes use it. It's deleted on this device now, and on your other devices when you sync."
                },
                color = palette.secondary,
            )
        },
        confirmButton = {
            if (used) {
                TextButton(onClick = onDismiss) { Text("OK", color = palette.accent, fontWeight = FontWeight.Bold) }
            } else {
                TextButton(
                    onClick = onDelete,
                    enabled = !deleting,
                    modifier = Modifier.testTag("notetype-delete-confirm"),
                ) {
                    Text(if (deleting) "Deleting…" else "Delete", color = palette.bad, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            if (!used) TextButton(onClick = onDismiss, enabled = !deleting) { Text("Keep", color = palette.secondary) }
        },
    )
}
