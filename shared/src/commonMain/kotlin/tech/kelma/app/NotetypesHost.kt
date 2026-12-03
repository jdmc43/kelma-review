package tech.kelma.app

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * Note types for every screen of the open collection: the displayed collection (with this device's pending
 * edits), its media for previews, and how to save a note type (through the note-type outbox, so it syncs and
 * a concurrent change elsewhere becomes the usual conflict). [save] returns an error message or null.
 */
internal class NotetypesHost(
    val collection: SyncedCollection,
    val loadMedia: (String) -> ByteArray?,
    val save: suspend (SyncNotetype) -> String?,
) {
    fun notetype(id: Long): SyncNotetype? = collection.notetypes[id]

    /** Field [index]'s typing setting in note type [notetypeId], if any. */
    fun typing(notetypeId: Long, index: Int): FieldTypingSetting? =
        notetype(notetypeId)?.definition?.fieldTypingSettings()?.getOrNull(index)

    /** Saves field [index]'s typing setting (null turns it off). */
    suspend fun saveTyping(notetypeId: Long, index: Int, setting: FieldTypingSetting?): String? {
        val notetype = notetype(notetypeId) ?: return "This note type is no longer in the collection"
        return save(notetype.copy(definition = notetype.definition.withFieldTyping(index, setting)))
    }
}

internal val LocalNotetypes = compositionLocalOf<NotetypesHost?> { null }

/** [this] edit of a text field after [previous], with one typed character converted by [scheme]. */
internal fun TextFieldValue.typedWith(scheme: TypingScheme?, previous: TextFieldValue): TextFieldValue {
    if (scheme == null) return this
    val current = TypedText(text, selection.start, selection.end)
    val result = scheme.afterEdit(TypedText(previous.text, previous.selection.start, previous.selection.end), current)
    return if (result == current) this else TextFieldValue(result.text, TextRange(result.selectionStart, result.selectionEnd))
}
