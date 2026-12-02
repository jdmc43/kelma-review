package tech.kelma.app

import tech.kelma.db.KelmaQueries

/** Converges per-intent card flags with KelmaSync after a confirming pull. */
internal fun reconcileCardFlags(
    queries: KelmaQueries,
    downloaded: SyncedCollection,
    localContent: LocalContentSnapshot,
) {
    val downloadedByKey = downloaded.cards.values.associateBy { cardStudyKey(it.noteGuid, it.ord) }
    val localCardKeys = localContent.cards.values.mapTo(mutableSetOf()) { cardStudyKey(it.noteGuid, it.ord) }
    queries.selectLocalCardFlagIntents { noteGuid, cardOrd, cardId, flag, intentId, modifiedAt, state ->
        LocalCardFlagIntent(noteGuid, cardOrd.toInt(), cardId, flag.toInt(), intentId, modifiedAt, state)
    }.executeAsList().forEach { local ->
        val key = cardStudyKey(local.noteGuid, local.cardOrd)
        val remoteCard = downloadedByKey[key]
        val remote = remoteCard?.flag
        val remoteMillis = remote?.clientModifiedAt?.let(::rfc3339ToEpochMillis)
        val sameIntent = remote?.intentId == local.intentId
        val confirmed = remote != null && sameIntent && remote.flag == local.flag &&
            remoteMillis == local.clientModifiedAtMillis
        if (sameIntent && !confirmed) error("KelmaSync changed a stable card flag intent")
        val remoteWins = remoteMillis != null && !sameIntent &&
            (remoteMillis > local.clientModifiedAtMillis ||
                (remoteMillis == local.clientModifiedAtMillis && remote.intentId > local.intentId))
        when {
            remoteCard == null && key !in localCardKeys -> {
                queries.deleteLocalCardFlagIntent(local.noteGuid, local.cardOrd.toLong())
                queries.deleteLocalCardFlag(local.cardId)
            }
            confirmed || remoteWins -> {
                queries.deleteLocalCardFlagIntent(local.noteGuid, local.cardOrd.toLong())
                queries.deleteLocalCardFlag(local.cardId)
                remoteCard.cardId.let(queries::deleteLocalCardFlag)
            }
            local.uploadState == "uploaded" -> queries.retryLocalCardFlag(local.intentId)
        }
    }
}

/** Converges per-intent note marks with KelmaSync after a confirming pull. */
internal fun reconcileNoteMarks(queries: KelmaQueries, downloaded: SyncedCollection) {
    queries.selectLocalNoteMarks { guid, marked, intentId, modifiedAt, state ->
        LocalNoteMarkIntent(guid, marked == 1L, intentId, modifiedAt, state)
    }.executeAsList().forEach { local ->
        val remoteNote = downloaded.notes[local.noteGuid]
        val remote = remoteNote?.mark
        val remoteMillis = remote?.clientModifiedAt?.let(::rfc3339ToEpochMillis)
        val sameIntent = remote?.intentId == local.intentId
        val confirmed = remote != null && sameIntent && remote.marked == local.marked &&
            remoteMillis == local.clientModifiedAtMillis
        if (sameIntent && !confirmed) error("KelmaSync changed a stable note mark intent")
        val remoteWins = remoteMillis != null && !sameIntent &&
            (remoteMillis > local.clientModifiedAtMillis ||
                (remoteMillis == local.clientModifiedAtMillis && remote.intentId > local.intentId))
        when {
            remoteNote == null && queries.countLocalNote(local.noteGuid).executeAsOne() == 0L ->
                queries.deleteLocalNoteMark(local.noteGuid)
            confirmed || remoteWins -> queries.deleteLocalNoteMark(local.noteGuid)
            local.uploadState == "uploaded" -> queries.retryLocalNoteMark(local.intentId)
        }
    }
}
