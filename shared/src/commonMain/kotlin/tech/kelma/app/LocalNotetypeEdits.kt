package tech.kelma.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import tech.kelma.db.KelmaDatabase
import tech.kelma.db.KelmaQueries

/**
 * A note type edited (or created) on this device, awaiting KelmaSync. [fieldMap] is set when the edit moved
 * fields: that type's notes were rewritten with it and wait for the note type on upload.
 */
data class LocalNotetypeEdit(
    val notetype: SyncNotetype,
    val baseChecksum: String,
    val clientModifiedAtMillis: Long,
    val uploadState: String,
    val forceOverride: Boolean,
    val conflictJson: String?,
    val fieldMap: NotetypeFieldMap? = null,
)

data class PendingNotetypeEditUpload(
    val notetypeId: Long,
    val clientModifiedAtMillis: Long,
    val body: NotetypePushBody,
    val forceOverride: Boolean,
)

internal const val NotetypeConflictKind = "notetype"

/**
 * Stores edited note-type definitions as overlays. Uploads use the downloaded checksum as the optimistic
 * base, so a template changed elsewhere in the meantime becomes an explicit conflict.
 */
internal class LocalNotetypeEditPersistence(
    private val database: KelmaDatabase,
    private val json: Json,
) {
    private val edits = database.kelmaQueries

    /**
     * Saves [notetype] as this device's version. [fieldMap] is how this save moved fields; it is combined with
     * an earlier unsynced edit's, so the stored map always reaches back to the synced version.
     */
    fun save(notetype: SyncNotetype, raw: SyncedCollection, nowMillis: Long, fieldMap: NotetypeFieldMap? = null) {
        val base = raw.notetypes[notetype.notetypeId]?.checksum.orEmpty()
        val earlier = load().firstOrNull { it.notetype.notetypeId == notetype.notetypeId }?.fieldMap
        val combined = when {
            earlier == null -> fieldMap
            fieldMap == null -> earlier
            else -> earlier.then(fieldMap)
        }?.takeUnless(NotetypeFieldMap::isIdentity)
        database.transaction {
            edits.upsertLocalNotetypeEdit(
                notetypeId = notetype.notetypeId,
                name = notetype.name,
                definitionJson = json.encodeToString(JsonObject.serializer(), notetype.definition),
                baseChecksum = base,
                clientModifiedAt = nowMillis,
                fieldMapJson = combined?.let { json.encodeToString(NotetypeFieldMap.serializer(), it) },
            )
            database.kelmaQueries.markBrowseIndexDirty()
        }
    }

    fun load(): List<LocalNotetypeEdit> = loadLocalNotetypeEdits(edits, json)

    /** Note types whose notes must wait: their edit moved fields and KelmaSync hasn't accepted it yet. */
    fun notetypesHoldingNotes(): Set<Long> =
        load().filter { it.fieldMap != null && it.uploadState != "uploaded" }.mapTo(mutableSetOf()) { it.notetype.notetypeId }

    fun pendingUploads(): List<PendingNotetypeEditUpload> = load().filter { it.uploadState == "pending" }.map { edit ->
        PendingNotetypeEditUpload(
            notetypeId = edit.notetype.notetypeId,
            clientModifiedAtMillis = edit.clientModifiedAtMillis,
            body = NotetypePushBody(
                name = edit.notetype.name,
                definition = edit.notetype.definition,
                clientModifiedAt = epochMillisToRfc3339(edit.clientModifiedAtMillis),
                baseChecksum = edit.baseChecksum,
            ),
            forceOverride = edit.forceOverride,
        )
    }

    fun markUploaded(uploads: Collection<PendingNotetypeEditUpload>) {
        database.transaction {
            uploads.forEach { edits.markLocalNotetypeEditUploaded(it.notetypeId, it.clientModifiedAtMillis) }
        }
    }

    fun markConflict(notetypeId: Long, serverJson: String) {
        edits.markLocalNotetypeEditConflict(conflictJson = serverJson, notetypeId = notetypeId)
    }

    fun conflicts(): List<SyncUploadConflict> = load().filter { it.uploadState == "conflict" }.map {
        SyncUploadConflict(NotetypeConflictKind, it.notetype.notetypeId.toString(), it.conflictJson.orEmpty())
    }

    fun resolve(notetypeId: Long, keepLocal: Boolean) {
        if (keepLocal) edits.retryLocalNotetypeEditWithForce(notetypeId) else edits.deleteLocalNotetypeEdit(notetypeId)
        database.kelmaQueries.markBrowseIndexDirty()
    }

    /** After a confirming pull an uploaded edit is confirmed once the server checksum moved past its base. */
    fun reconcile(downloaded: SyncedCollection) {
        load().filter { it.uploadState == "uploaded" }.forEach { edit ->
            val remote = downloaded.notetypes[edit.notetype.notetypeId]
            if (remote != null && remote.checksum != edit.baseChecksum) {
                edits.deleteLocalNotetypeEdit(edit.notetype.notetypeId)
                database.kelmaQueries.markBrowseIndexDirty()
            } else {
                edits.retryLocalNotetypeEdit(edit.notetype.notetypeId)
            }
        }
    }
}

internal fun loadLocalNotetypeEdits(queries: KelmaQueries, json: Json): List<LocalNotetypeEdit> =
    queries.selectLocalNotetypeEdits { id, name, definition, base, modified, state, force, conflict, fieldMap ->
        LocalNotetypeEdit(
            notetype = SyncNotetype(
                notetypeId = id,
                name = name,
                definition = json.parseToJsonElement(definition) as? JsonObject ?: JsonObject(emptyMap()),
            ),
            baseChecksum = base,
            clientModifiedAtMillis = modified,
            uploadState = state,
            forceOverride = force == 1L,
            conflictJson = conflict,
            fieldMap = fieldMap?.let { json.decodeFromString(NotetypeFieldMap.serializer(), it) },
        )
    }.executeAsList()
