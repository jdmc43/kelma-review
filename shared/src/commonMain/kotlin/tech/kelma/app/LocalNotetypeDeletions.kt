package tech.kelma.app

import tech.kelma.db.KelmaQueries

/**
 * Note types deleted on this device. They disappear at once; the next sync deletes them on KelmaSync, and the
 * row goes once a pull has confirmed it (KelmaSync's tombstone takes the note type out of the download).
 */
internal class LocalNotetypeDeletionPersistence(private val queries: KelmaQueries) {
    fun all(): Set<Long> = queries.selectLocalNotetypeDeletions { id, _ -> id }.executeAsList().toSet()

    fun pendingUploads(): List<Long> =
        queries.selectLocalNotetypeDeletions { id, state -> id to state }.executeAsList()
            .filter { (_, state) -> state == "pending" }.map { (id, _) -> id }

    fun markUploaded(notetypeIds: Collection<Long>) = notetypeIds.forEach(queries::markLocalNotetypeDeletionUploaded)

    /** After a confirming pull: KelmaSync has the deletion (another device may have made the type again since). */
    fun reconcile() = queries.deleteUploadedLocalNotetypeDeletions()
}
