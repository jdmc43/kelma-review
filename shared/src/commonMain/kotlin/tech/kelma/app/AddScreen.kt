package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.launch

private val TagSeparators = Regex("[,\\s]+")

/**
 * Add: a note of any note type, with one editor per field. [onSave] stores the note and returns how many
 * cards it made, or the reason it couldn't (a cloze note without a deletion, an empty first field).
 */
@Composable
fun AddScreen(
    deckNames: List<String>,
    notetypes: List<AddNotetype> = NotetypeCatalog.builtIns,
    syncing: Boolean = false,
    initialDeckName: String? = null,
    /** The note type to start with (the one last used, when coming back from Note types). */
    initialNotetypeId: Long? = null,
    onBack: () -> Unit,
    onSync: () -> Unit = {},
    onOpenSync: () -> Unit = onSync,
    onBrowse: () -> Unit = {},
    onOptions: () -> Unit = {},
    /** Opens the note type's fields or card design (the Fields… and Cards… buttons). */
    onEditNotetype: (Long, Boolean) -> Unit = { _, _ -> },
    /** All note types (the Note types screen's list), beside Add. */
    onNoteTypes: () -> Unit = {},
    mediaPicker: MediaPicker? = null,
    onAttach: suspend (PickedMediaFile) -> String = { it.filename },
    /** Set when KelmaSync's storage is full: attached media then waits on this device. */
    storageFull: KelmaStorageFull? = null,
    /** A note to fill the open screen with (a plugin's), applied once; [onPrefilled] then clears it. */
    prefill: AddPrefill? = null,
    onPrefilled: () -> Unit = {},
    /** After a save: what a learning path added with the note, or null. */
    savedNotice: () -> AddedNotice? = { null },
    onSave: suspend (NewNoteDraft) -> Result<Int>,
) {
    var notetypeId by remember { mutableStateOf(initialNotetypeId) }
    // Follows the collection: a note type renamed or given other fields on the Note types screen shows as it is now.
    val notetype = notetypes.firstOrNull { it.id == notetypeId }
        ?: notetypes.firstOrNull { it.id == NotetypeCatalog.BasicId }
        ?: notetypes.firstOrNull { it.name == NotetypeCatalog.basic.name }
        ?: notetypes.firstOrNull()
        ?: NotetypeCatalog.basic
    var deckName by remember {
        mutableStateOf(
            initialDeckName?.takeIf { requested ->
                deckNames.any { it.equals(requested, ignoreCase = true) }
            } ?: deckNames.firstOrNull().orEmpty(),
        )
    }
    var fields by remember { mutableStateOf(notetype.fieldNames.map { AddFieldState(it) }) }
    LaunchedEffect(notetype.fieldNames) {
        if (notetype.fieldNames != fields.map(AddFieldState::name)) fields = notetype.fieldNames.withValuesFrom(fields)
    }
    var focusedField by remember { mutableStateOf(0) }
    var tags by remember { mutableStateOf(emptyList<String>()) }
    var tagInput by remember { mutableStateOf("") }
    LaunchedEffect(prefill) {
        val note = prefill ?: return@LaunchedEffect
        val target = notetypes.firstOrNull { it.id == note.notetypeId } ?: notetype
        val kept = if (note.newNote) {
            target.fieldNames.map(::AddFieldState)
        } else {
            target.fieldNames.withValuesFrom(fields)
        }
        notetypeId = target.id
        note.deck?.let { requested -> deckNames.firstOrNull { it.equals(requested, ignoreCase = true) } }
            ?.let { deckName = it }
        fields = kept.map { field ->
            val given = note.fields[field.name] ?: return@map field
            val text = if (note.append) field.value.text + given else given
            field.copy(value = TextFieldValue(text, TextRange(text.length)))
        }
        tags = when {
            note.newNote -> note.tags
            note.append -> (tags + note.tags).distinct()
            else -> note.tags.ifEmpty { tags }
        }
        onPrefilled()
    }
    PluginAddHook(
        PluginAddDraft(
            deck = deckName,
            notetypeId = notetype.id,
            fields = fields.associate { it.name to it.value.text },
            tags = (tags + tagInput.split(TagSeparators).map(String::trim).filter(String::isNotEmpty)).distinct(),
        ),
    )
    var saving by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var messageIsError by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<AddedNotice?>(null) }
    var history by remember { mutableStateOf(emptyList<String>()) }
    val scope = rememberCoroutineScope()
    val notetypeHost = LocalNotetypes.current
    var typingOff by remember(notetype.id) { mutableStateOf(emptySet<Int>()) }
    val fieldTyping = if (notetypeHost == null) {
        emptyList()
    } else {
        fields.indices.map { index -> FieldTypingUi(notetypeHost.typing(notetype.id, index), on = index !in typingOff) }
    }
    val platformMediaPicker = rememberMediaPicker()
    val attachmentPicker = mediaPicker ?: platformMediaPicker

    fun parseTags(raw: String): List<String> =
        raw.split(TagSeparators).map(String::trim).filter(String::isNotEmpty)

    fun commitTags(): List<String> {
        val merged = (tags + parseTags(tagInput)).distinct()
        tags = merged
        tagInput = ""
        return merged
    }

    fun attach(kind: AttachmentKind) {
        if (saving) return
        scope.launch {
            try {
                val picked = attachmentPicker.pick(kind) ?: return@launch
                val filename = normalizeMediaFilename(picked.filename)
                val normalized = picked.copy(filename = filename)
                val savedFilename = onAttach(normalized)
                val field = fields.getOrNull(focusedField) ?: return@launch
                val marker = if (kind == AttachmentKind.Image) {
                    "<img src=\"${savedFilename.asHtmlAttribute()}\">"
                } else {
                    "[sound:$savedFilename]"
                }
                val start = field.value.selection.min
                val end = field.value.selection.max
                val updatedText = field.value.text.replaceRange(start, end, marker)
                val updated = TextFieldValue(updatedText, androidx.compose.ui.text.TextRange(start + marker.length))
                fields = fields.mapIndexed { index, value ->
                    if (index == focusedField) value.copy(value = updated) else value
                }
                message = storageFull?.let { "Attached $savedFilename. ${it.message}" } ?: "Attached $savedFilename"
                messageIsError = storageFull != null
            } catch (exception: Exception) {
                message = exception.message ?: "Could not attach media"
                messageIsError = true
            }
        }
    }

    val save = {
        if (!saving) {
            val values = fields.map { it.value.text.trim() }
            val allTags = (tags + parseTags(tagInput)).distinct()
            val validation = when {
                deckName.isBlank() -> "Choose or enter a deck"
                values.firstOrNull().isNullOrBlank() -> "Fill in ${notetype.fieldNames.firstOrNull() ?: "the first field"}"
                notetype.cloze && clozeNumbers(values).isEmpty() ->
                    "Add a cloze deletion: select text and press […] (or type {{c1::text}})"
                else -> null
            }
            if (validation != null) {
                message = validation
                messageIsError = true
            } else {
                saving = true
                message = null
                scope.launch {
                    val result = onSave(NewNoteDraft(notetype.id, deckName.trim(), values, allTags))
                    saving = false
                    result.onSuccess { count ->
                        notice = savedNotice()
                        message = notice?.text
                            ?: if (count > 1) "Added $count cards to ${deckName.trim()}" else "Added to ${deckName.trim()}"
                        history = (listOf("${values.first()}  ·  ${deckName.trim()}") + history).take(20)
                        tags = allTags
                        tagInput = ""
                        fields = fields.map { if (it.sticky) it else it.copy(value = TextFieldValue()) }
                        focusedField = 0
                        messageIsError = false
                    }.onFailure { failure ->
                        message = failure.message ?: "Could not save the note"
                        messageIsError = true
                    }
                }
            }
        }
    }

    val state = AddUiState(
        notetypes = notetypes,
        notetype = notetype,
        deckNames = deckNames,
        deckName = deckName,
        fields = fields,
        focusedField = focusedField,
        tags = tags,
        tagInput = tagInput,
        saving = saving,
        message = message,
        messageIsError = messageIsError,
        history = history,
        fieldTyping = fieldTyping,
        undo = notice?.takeIf { it.text == message }?.let { added ->
            {
                notice = null
                message = null
                scope.launch {
                    runCatching { added.undo() }
                        .onSuccess { message = "Taken back" }
                        .onFailure {
                            message = it.message ?: "It couldn't be taken back"
                            messageIsError = true
                        }
                }
            }
        },
    )
    val actions = AddActions(
        onSelectNotetype = { selected ->
            if (selected.fieldNames != fields.map(AddFieldState::name)) {
                fields = selected.fieldNames.withValuesFrom(fields)
                focusedField = 0
            }
            notetypeId = selected.id
            message = null
        },
        onDeckNameChange = { deckName = it; message = null },
        onFieldChange = { index, value ->
            val scheme = fieldTyping.getOrNull(index)?.activeScheme
            fields = fields.mapIndexed { i, field -> if (i == index) field.copy(value = value.typedWith(scheme, field.value)) else field }
            message = null
        },
        onFocusField = { focusedField = it },
        onToggleSticky = { index ->
            fields = fields.mapIndexed { i, field -> if (i == index) field.copy(sticky = !field.sticky) else field }
        },
        onTogglePreview = { index ->
            fields = fields.mapIndexed { i, field -> if (i == index) field.copy(showPreview = !field.showPreview) else field }
        },
        onClearFields = {
            fields = fields.map { it.copy(value = TextFieldValue()) }
            tags = emptyList()
            tagInput = ""
            message = null
        },
        onAttachImage = { attach(AttachmentKind.Image) },
        onAttachAudio = { attach(AttachmentKind.Audio) },
        onTagInputChange = { tagInput = it },
        onCommitTag = { commitTags() },
        onRemoveTag = { tag -> tags = tags - tag },
        onSave = save,
        onBack = { if (!saving) onBack() },
        onSync = { if (!saving) onSync() },
        onOpenSync = { if (!saving) onOpenSync() },
        onBrowse = { if (!saving) onBrowse() },
        onOptions = { if (!saving) onOptions() },
        onToggleTyping = { index -> typingOff = if (index in typingOff) typingOff - index else typingOff + index },
        onChooseTyping = { index, setting ->
            typingOff = typingOff - index
            scope.launch {
                notetypeHost?.saveTyping(notetype.id, index, setting)?.let { failure ->
                    message = failure
                    messageIsError = true
                }
            }
        },
        onEditFields = { if (!saving) onEditNotetype(notetype.id, false) },
        onEditCards = { if (!saving) onEditNotetype(notetype.id, true) },
        onNoteTypes = { if (!saving) onNoteTypes() },
    )

    if (isDesktopApp) {
        DesktopAddScreen(state, actions, syncing || saving)
    } else {
        MobileAddScreen(state, actions)
    }
}

private fun String.asHtmlAttribute(): String = replace("&", "&amp;").replace("\"", "&quot;")

/** Fields for another note type, keeping what was typed position by position. */
private fun List<String>.withValuesFrom(fields: List<AddFieldState>): List<AddFieldState> = mapIndexed { index, name ->
    val existing = fields.getOrNull(index)
    AddFieldState(name, existing?.value ?: TextFieldValue(), existing?.sticky ?: false)
}
