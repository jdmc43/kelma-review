package tech.kelma.app

import tech.kelma.db.KelmaQueries

/**
 * The cards a note type's templates make, kept in step when a template is added or removed. An added template gives
 * each note a card when it shows something for the note; a removed template's ordinal is kept in the note type
 * ([RemovedTemplatesKey]), so its cards are hidden at once (see [withLocalContent]) and deleted on KelmaSync with the
 * next sync, or deleted here when they never left this device.
 */
internal object NotetypeTemplateCards {
    /**
     * After [saved] replaced [previous] (call inside the save's transaction): cards for the added templates, and the
     * removed templates' cards that never left this device deleted. [displayed] is the collection after the save,
     * [local] this device's content before it.
     */
    fun follow(
        queries: KelmaQueries,
        previous: SyncNotetype?,
        saved: SyncNotetype,
        displayed: SyncedCollection,
        local: LocalContentSnapshot,
        nowMillis: Long,
    ) {
        if (previous == null || saved.definition.isClozeDefinition()) return
        val old = previous.definition.templateOrdinals().toSet()
        val now = saved.definition.templateOrdinals().toSet()
        val added = now - old
        val removed = old - now
        if (added.isEmpty() && removed.isEmpty()) return
        local.cards.values.filter { it.ord in removed && displayed.notes[it.noteGuid]?.notetypeId == saved.notetypeId }
            .forEach { card ->
                queries.deleteLocalCard(card.cardId)
                queries.deleteLocalSchedule(card.cardId)
            }
        if (added.isNotEmpty()) {
            val cardsByNote = displayed.cards.values.groupBy(SyncCard::noteGuid)
            displayed.notes.values.filter { it.notetypeId == saved.notetypeId }.forEach { note ->
                val cards = cardsByNote[note.guid].orEmpty()
                val deck = cards.minByOrNull(SyncCard::ord)?.deckName ?: return@forEach
                val missing = generatedCardOrds(saved, note.fields, deck)
                    .filter { it in added && cards.none { card -> card.ord == it } }
                if (missing.isEmpty()) return@forEach
                missing.forEach { ord ->
                    queries.insertLocalCard(localCardId(note.guid, ord), note.guid, deck, ord.toLong(), nowMillis)
                }
                // The note uploads with its new cards (unchanged itself, so against KelmaSync's version).
                val synced = queries.countSyncNote(note.guid).executeAsOne() > 0
                val base = if (synced) queries.selectSyncNoteChecksum(note.guid).executeAsOne() else ""
                queries.upsertLocalNoteSync(note.guid, "upsert", base, nowMillis)
            }
        }
        queries.markBrowseIndexDirty()
    }
}
