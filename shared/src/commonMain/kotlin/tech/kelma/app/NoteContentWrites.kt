package tech.kelma.app

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import tech.kelma.db.KelmaQueries

private val StringList = ListSerializer(String.serializer())

/**
 * Writes a note's fields and tags into the note outbox (call inside a transaction): a note made on this device
 * changes in place; a downloaded note gets an override with the downloaded checksum as the upload base.
 */
internal fun KelmaQueries.writeNoteContent(json: Json, guid: String, fields: List<String>, tags: List<String>, nowMillis: Long) {
    val fieldsJson = json.encodeToString(StringList, fields)
    val tagsJson = json.encodeToString(StringList, tags)
    when {
        countLocalNote(guid).executeAsOne() > 0 -> {
            updateLocalNote(fieldsJson = fieldsJson, tagsJson = tagsJson, guid = guid)
            upsertLocalNoteSync(guid, "upsert", "", nowMillis)
        }
        countSyncNote(guid).executeAsOne() > 0 -> {
            upsertLocalNoteOverride(guid, fieldsJson, tagsJson, nowMillis)
            upsertLocalNoteSync(guid, "upsert", selectSyncNoteChecksum(guid).executeAsOne(), nowMillis)
        }
        else -> error("This note no longer exists")
    }
}

/**
 * Rewrites the fields of every note of [notetypeId] in [displayed] (call inside a transaction). Notes whose
 * fields come out the same are left alone.
 */
internal fun KelmaQueries.rewriteNotesOfType(
    json: Json,
    notetypeId: Long,
    displayed: SyncedCollection,
    nowMillis: Long,
    fields: (SyncNote) -> List<String>,
) {
    displayed.notes.values.filter { it.notetypeId == notetypeId }.forEach { note ->
        val rewritten = fields(note)
        if (rewritten != note.fields) writeNoteContent(json, note.guid, rewritten, note.tags, nowMillis)
    }
    markBrowseIndexDirty()
}
