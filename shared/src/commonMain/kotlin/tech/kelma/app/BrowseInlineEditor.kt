package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * The note source editor Browse and the reviewer share: every ordered field as raw text (including inline
 * HTML), with typing conversion per field, media attachment and tags.
 */
@Composable
internal fun BrowseInlineEditor(
    target: BrowseEditTarget,
    titleColor: Color,
    textSecondary: Color,
    accent: Color,
    surfaceColor: Color,
    borderColor: Color,
    shape: Shape,
    contentPadding: Dp,
    onAttach: suspend (PickedMediaFile) -> String,
    onSave: suspend (BrowseNoteEdit) -> String?,
    onSaved: () -> Unit,
    onCancel: () -> Unit,
    onInputFocusChanged: (Boolean) -> Unit = {},
) {
    var values by remember(target.row.noteGuid) {
        mutableStateOf(
            target.fieldNames.indices.map { index ->
                TextFieldValue(target.values.getOrElse(index) { "" })
            },
        )
    }
    var tags by remember(target.row.noteGuid) {
        mutableStateOf(target.row.tags.joinToString(", "))
    }
    var saving by remember(target.row.noteGuid) { mutableStateOf(false) }
    var focusedField by remember(target.row.noteGuid) { mutableStateOf(0) }
    var focusedInput by remember(target.row.noteGuid) { mutableStateOf<Int?>(null) }
    var error by remember(target.row.noteGuid) { mutableStateOf<String?>(null) }
    var typingOff by remember(target.row.noteGuid) { mutableStateOf(emptySet<Int>()) }
    val notetypes = LocalNotetypes.current
    val scope = rememberCoroutineScope()
    val mediaPicker = rememberMediaPicker()
    val focusManager = LocalFocusManager.current
    val doneKeyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
    val doneKeyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() })

    LaunchedEffect(focusedInput) {
        onInputFocusChanged(focusedInput != null)
    }

    fun updateInputFocus(input: Int, focused: Boolean) {
        if (focused) focusedInput = input else if (focusedInput == input) focusedInput = null
    }

    fun attach(kind: AttachmentKind) {
        if (saving) return
        scope.launch {
            try {
                val picked = mediaPicker.pick(kind) ?: return@launch
                val filename = normalizeMediaFilename(picked.filename)
                val savedFilename = onAttach(picked.copy(filename = filename))
                val value = values.getOrNull(focusedField) ?: return@launch
                val marker = if (kind == AttachmentKind.Image) {
                    "<img src=\"${savedFilename.replace("&", "&amp;").replace("\"", "&quot;")}\">"
                } else {
                    "[sound:$savedFilename]"
                }
                val start = value.selection.min
                val end = value.selection.max
                val text = value.text.replaceRange(start, end, marker)
                values = values.mapIndexed { index, previous ->
                    if (index == focusedField) TextFieldValue(text, TextRange(start + marker.length)) else previous
                }
                error = null
            } catch (exception: Exception) {
                error = exception.message ?: "Could not attach media"
            }
        }
    }

    fun save() {
        if (saving) return
        if (values.firstOrNull()?.text.isNullOrBlank()) {
            error = "The first field cannot be empty"
            return
        }
        saving = true
        error = null
        val edit = BrowseNoteEdit(
            noteGuid = target.row.noteGuid,
            fields = values.map { it.text },
            tags = tags.split(Regex("[,\\s]+"))
                .map(String::trim)
                .filter(String::isNotEmpty)
                .distinct(),
        )
        scope.launch {
            val saveError = onSave(edit)
            saving = false
            if (saveError == null) onSaved() else error = saveError
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "EDIT NOTE",
                modifier = Modifier.weight(1f),
                color = titleColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp,
            )
            TextButton(onClick = { attach(AttachmentKind.Image) }, enabled = !saving) { Text("Image") }
            TextButton(onClick = { attach(AttachmentKind.Audio) }, enabled = !saving) { Text("Audio") }
            TextButton(onClick = onCancel, enabled = !saving) {
                Text("Cancel", color = textSecondary)
            }
            TextButton(onClick = ::save, enabled = !saving, modifier = Modifier.testTag("browse-edit-save")) {
                Text(if (saving) "Saving…" else "Save", color = accent, fontWeight = FontWeight.Bold)
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            color = surfaceColor,
            shape = shape,
            border = BorderStroke(1.dp, borderColor),
        ) {
            Column(Modifier.padding(contentPadding)) {
                Text(
                    "Source text · ${target.row.notetype}",
                    color = textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
                target.fieldNames.forEachIndexed { index, name ->
                    val typing = FieldTypingUi(
                        target.notetypeId?.let { notetypes?.typing(it, index) },
                        on = index !in typingOff,
                    )
                    OutlinedTextField(
                        value = values.getOrElse(index) { TextFieldValue() },
                        onValueChange = { value ->
                            values = values.mapIndexed { i, previous ->
                                if (i == index) value.typedWith(typing.activeScheme, previous) else previous
                            }
                            error = null
                        },
                        trailingIcon = target.notetypeId?.takeIf { notetypes != null }?.let { notetypeId ->
                            {
                                FieldTypingButton(
                                    fieldName = name,
                                    typing = typing,
                                    onToggle = { typingOff = if (index in typingOff) typingOff - index else typingOff + index },
                                    onChoose = { setting ->
                                        scope.launch { notetypes?.saveTyping(notetypeId, index, setting)?.let { error = it } }
                                        typingOff = typingOff - index
                                    },
                                    modifier = Modifier.padding(end = 6.dp),
                                )
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp)
                            .heightIn(min = 96.dp)
                            .onFocusChanged {
                                if (it.isFocused) focusedField = index
                                updateInputFocus(index, it.isFocused)
                            }
                            .testTag("browse-edit-field-$index"),
                        label = { Text(name) },
                        minLines = 3,
                        keyboardOptions = typing.keyboardOptions(),
                    )
                }
                OutlinedTextField(
                    value = tags,
                    onValueChange = { tags = it; error = null },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .onFocusChanged { updateInputFocus(-1, it.isFocused) }
                        .testTag("browse-edit-tags"),
                    label = { Text("Tags") },
                    singleLine = true,
                    keyboardOptions = doneKeyboardOptions,
                    keyboardActions = doneKeyboardActions,
                )
                error?.let {
                    Text(it, modifier = Modifier.padding(top = 8.dp), color = KelmaColors.Bad, fontSize = 12.sp)
                }
            }
        }
    }
}
