package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tech.kelma.app.assistant.AssistantCardPreview

internal const val FormattingWhy =
    "Colour or style fields by another field's value (der blue, die red, das green) on every card of this note type. " +
        "Kelma writes ordinary template markup and CSS for it, so it also shows in Anki and on kelma.tech."

/**
 * A note type's formatting rules with a rendered before/after preview, saved through the note-type outbox.
 * Desktop: a dialog with the rules beside the preview. Phones: a full screen with the preview below the rules.
 */
@Composable
internal fun FormattingRulesDialog(notetypeId: Long, desktop: Boolean = isDesktopApp, onDismiss: () -> Unit) {
    val host = LocalNotetypes.current ?: return
    val notetype = host.notetype(notetypeId) ?: return
    val palette = assistantPalette(desktop)
    var rules by remember(notetypeId) { mutableStateOf(notetype.definition.formattingRules()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val after = notetype.withCompiledFormatting(rules)
    val previews by produceState(emptyList<AssistantCardPreview>(), after) {
        value = withContext(Dispatchers.Default) { formattingPreviews(host.collection, notetype, after, rules) }
    }
    val noteCount = remember(host.collection, notetypeId) { host.collection.notes.values.count { it.notetypeId == notetypeId } }
    fun save() {
        if (saving) return
        if (after.definition == notetype.definition) return onDismiss()
        saving = true
        error = null
        scope.launch {
            val failure = host.save(after, null)
            saving = false
            if (failure == null) onDismiss() else error = failure
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = if (desktop) Modifier.width(1060.dp).heightIn(max = 820.dp) else Modifier.fillMaxSize(),
            color = palette.background,
            shape = RoundedCornerShape(if (desktop) 16.dp else 0.dp),
            border = if (desktop) BorderStroke(1.dp, palette.border) else null,
        ) {
            Column(
                Modifier.then(if (desktop) Modifier else Modifier.safeContentPadding().imePadding())
                    .padding(if (desktop) 22.dp else 16.dp)
                    .testTag("formatting-rules-dialog"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Formatting rules · ${notetype.name}", color = palette.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(FormattingWhy, color = palette.secondary, fontSize = 13.sp, lineHeight = 18.sp)
                val editor = @Composable { modifier: Modifier ->
                    FormattingRulesEditor(notetype, rules, host.collection, palette, desktop, modifier) { rules = it }
                }
                val preview = @Composable { modifier: Modifier ->
                    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (previews.isEmpty()) {
                            Text("Add a note of this type to see a preview.", color = palette.muted, fontSize = 13.sp)
                        } else {
                            AssistantCardPreviewPanel(previews, palette, desktop, host.loadMedia)
                        }
                    }
                }
                if (desktop) {
                    Row(Modifier.weight(1f, fill = false), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        editor(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()))
                        preview(Modifier.width(380.dp))
                    }
                } else {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        editor(Modifier.fillMaxWidth())
                        preview(Modifier.fillMaxWidth())
                    }
                }
                Footer(noteCount, error, saving, palette, onDismiss, ::save)
            }
        }
    }
}

/**
 * The rules of [notetype] being edited, with suggestions from the values its notes have. Shared by the
 * Formatting rules dialog (Browse) and the Note types screen's Formatting tab.
 */
@Composable
internal fun FormattingRulesEditor(
    notetype: SyncNotetype,
    rules: List<FormattingRule>,
    collection: SyncedCollection,
    palette: AssistantPalette,
    desktop: Boolean,
    modifier: Modifier = Modifier,
    onChange: (List<FormattingRule>) -> Unit,
) {
    val fieldNames = notetype.definition.formattingFieldNames()
    val suggestions by produceState(emptyMap<String, List<FieldValueCount>>(), collection, notetype.notetypeId, rules.map { it.field }) {
        value = withContext(Dispatchers.Default) {
            rules.map { it.field }.distinct().associateWith { field ->
                fieldValueCounts(collection, notetype.notetypeId, fieldNames.indexOf(field))
            }
        }
    }
    RulesColumn(notetype, rules, fieldNames, suggestions, palette, desktop, collection, modifier, onChange)
}

@Composable
private fun RulesColumn(
    notetype: SyncNotetype,
    rules: List<FormattingRule>,
    fieldNames: List<String>,
    suggestions: Map<String, List<FieldValueCount>>,
    palette: AssistantPalette,
    desktop: Boolean,
    collection: SyncedCollection,
    modifier: Modifier,
    onChange: (List<FormattingRule>) -> Unit,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        notetype.definition.brokenFormattingRules().takeIf { it.isNotEmpty() }?.let { broken ->
            Text(
                "Some rules name fields this note type no longer has (${broken.joinToString { it.field }}); fix or remove them.",
                color = palette.bad,
                fontSize = 13.sp,
            )
        }
        if (rules.isEmpty()) {
            Text("No rules yet. Add one: Kelma suggests the field and values from your notes.", color = palette.muted, fontSize = 14.sp)
        }
        rules.forEachIndexed { index, rule ->
            FormattingRuleEditor(
                index = index,
                rule = rule,
                fieldNames = fieldNames,
                suggestions = suggestions[rule.field].orEmpty(),
                palette = palette,
                desktop = desktop,
                onChange = { updated -> onChange(rules.mapIndexed { i, old -> if (i == index) updated else old }) },
                onRemove = { onChange(rules.filterIndexed { i, _ -> i != index }) },
            )
        }
        OutlinedButton(
            onClick = {
                val next = if (rules.isEmpty()) suggestedRule(notetype, collection) else null
                onChange(rules + (next ?: FormattingRule(fieldNames.lastOrNull().orEmpty(), fieldNames.take(1))))
            },
            modifier = Modifier.testTag("formatting-add-rule"),
            border = BorderStroke(1.dp, palette.border),
        ) { Text("Add rule", color = palette.accent) }
    }
}

@Composable
private fun Footer(
    noteCount: Int,
    error: String?,
    saving: Boolean,
    palette: AssistantPalette,
    onCancel: () -> Unit,
    onSave: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        error?.let { Text(it, color = palette.bad, fontSize = 13.sp) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Affects ${noteCount.notesLabel()} of this type", Modifier.weight(1f), color = palette.muted, fontSize = 12.sp)
            TextButton(onClick = onCancel, enabled = !saving) { Text("Cancel", color = palette.secondary) }
            Spacer(Modifier.width(6.dp))
            Button(
                onClick = onSave,
                enabled = !saving,
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                modifier = Modifier.testTag("formatting-save"),
            ) { Text(if (saving) "Saving…" else "Save", fontWeight = FontWeight.Bold) }
        }
    }
}

private fun Int.notesLabel(): String = if (this == 1) "1 note" else "$this notes"

/** Rendered before/after cards for notes showing the rules' different values. */
internal fun formattingPreviews(
    collection: SyncedCollection,
    before: SyncNotetype,
    after: SyncNotetype,
    rules: List<FormattingRule>,
): List<AssistantCardPreview> = formattingPreviewNotes(collection, before, rules).map { note ->
    val card = collection.cards.values.firstOrNull { it.noteGuid == note.guid }
        ?: SyncCard(-1, note.guid, "", 0)
    val title = note.fields.firstOrNull().orEmpty().asPlainCardText().take(40)
    AssistantCardPreview(
        title = title,
        before = CardTemplateRenderer.render(card, note, before, collection.media),
        after = CardTemplateRenderer.render(card, note, after, collection.media),
    )
}

/**
 * Formatting rules on the Note types screen (Styling, above the raw CSS): they edit the open draft, and the screen's
 * preview and Save show them.
 */
@Composable
internal fun FormattingPane(model: NotetypeEditorModel, host: NotetypeEditorHost, palette: DesignerPalette) {
    val draft = model.draft ?: return
    DesignerHeading("Formatting rules", palette)
    Note(FormattingWhy, palette)
    FormattingRulesEditor(draft.toNotetype { 0L }, draft.definition.formattingRules(), host.collection, palette.semantic(), palette.desktop) { rules ->
        model.edit { it.withFormattingRules(rules) }
    }
}
