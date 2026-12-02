package tech.kelma.app

/** Posts one `/v2/batch/push` request, optionally with `Force-Override`. */
internal typealias BatchPoster = suspend (BatchPushRequest, Boolean) -> BatchPushResponse

/**
 * Uploads edited note types with their optimistic base checksum. Conflicting edits are reported and kept
 * for an explicit choice; accepted edits wait for the confirming pull.
 */
internal suspend fun uploadNotetypeEdits(
    edits: List<PendingNotetypeEditUpload>,
    post: BatchPoster,
    conflicts: MutableList<SyncUploadConflict>,
    progress: suspend (SyncPushProgress) -> Unit,
): List<PendingNotetypeEditUpload> {
    if (edits.isEmpty()) return emptyList()
    progress(SyncPushProgress(SyncPushResource.NoteTypes, 0, edits.size))
    val uploaded = mutableListOf<PendingNotetypeEditUpload>()
    var completed = 0
    var conflicted = 0
    edits.groupBy(PendingNotetypeEditUpload::forceOverride).forEach { (force, group) ->
        group.chunked(MaximumBatchPushRecords).forEach { chunk ->
            val response = post(BatchPushRequest(notetypes = chunk.map { it.body.toBatchItem(it.notetypeId) }), force)
            val collided = response.conflicts["notetypes"].orEmpty().associateBy(SyncPushConflictEntry::notetypeId)
            if ((response.accepted["notetypes"] ?: 0) + collided.size != chunk.size) {
                throw KelmaSyncException("KelmaSync did not acknowledge every uploaded note type")
            }
            chunk.forEach { edit ->
                val conflict = collided[edit.notetypeId]
                if (conflict == null) {
                    uploaded += edit
                } else {
                    conflicted += 1
                    conflicts += SyncUploadConflict(
                        NotetypeConflictKind,
                        edit.notetypeId.toString(),
                        conflict.server.toString(),
                    )
                }
            }
            completed += chunk.size
            progress(
                SyncPushProgress(SyncPushResource.NoteTypes, completed, edits.size, uploaded.size, conflicted),
            )
        }
    }
    return uploaded
}

/**
 * Creates deck records that moved cards need but KelmaSync does not have yet. A conflict means the deck
 * already exists on the server, which is all a moved card needs, so it is not an error.
 */
internal suspend fun uploadCardMoveDecks(moves: List<PendingCardMoveUpload>, post: BatchPoster) {
    val decks = moves.mapNotNull(PendingCardMoveUpload::deck).distinctBy { it.first.lowercase() }
    decks.chunked(MaximumBatchPushRecords).forEach { chunk ->
        val response = post(BatchPushRequest(decks = chunk.map { (name, body) -> body.toBatchItem(name) }), false)
        val collided = response.conflicts["decks"].orEmpty().size
        if ((response.accepted["decks"] ?: 0) + collided != chunk.size) {
            throw KelmaSyncException("KelmaSync did not acknowledge every deck for moved cards")
        }
    }
}
