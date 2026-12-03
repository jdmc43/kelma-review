package tech.kelma.app

import androidx.compose.runtime.compositionLocalOf

/**
 * The note types of the open collection for every screen (the Note types screen's host): the displayed
 * collection with this device's pending edits, its media, and saving through the note-type outbox.
 */
internal val LocalNotetypes = compositionLocalOf<NotetypeEditorHost?> { null }

internal fun NotetypeEditorHost.notetype(id: Long): SyncNotetype? = collection.notetypes[id]

/** Field [index]'s typing setting in note type [notetypeId], if any. */
internal fun NotetypeEditorHost.typing(notetypeId: Long, index: Int): FieldTypingSetting? =
    notetype(notetypeId)?.definition?.fieldTypingSettings()?.getOrNull(index)

/** Saves field [index]'s typing setting (null turns it off); returns an error message or null. */
internal suspend fun NotetypeEditorHost.saveTyping(notetypeId: Long, index: Int, setting: FieldTypingSetting?): String? {
    val notetype = notetype(notetypeId) ?: return "This note type is no longer in the collection"
    return save(notetype.copy(definition = notetype.definition.withFieldTyping(index, setting)), null)
}
