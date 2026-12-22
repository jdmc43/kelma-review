package tech.kelma.app

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import tech.kelma.db.KelmaDatabase

/** A new note of any note type, with its fields in note-type order. */
data class NewNoteDraft(
    val notetypeId: Long,
    val deckName: String,
    val fields: List<String>,
    val tags: List<String> = emptyList(),
)

/** Replacement fields and tags for an existing note. */
data class NoteFieldsUpdate(val noteGuid: String, val fields: List<String>, val tags: List<String>)

/** One created note and the card ordinals its fields generated. */
data class CreatedNote(val noteGuid: String, val cardIds: List<Long>, val cardOrds: List<Int> = emptyList())

/**
 * Content writes beyond the Add screen's two-field editor: notes of any note type (in batches), single-card
 * deck moves, and note-type template/styling edits. Every write is one transaction and enters an outbox.
 */
internal class CollectionContentEditor(
    private val database: KelmaDatabase,
    private val json: Json,
    private val loadCollection: () -> SyncedCollection,
    private val loadLocalContent: () -> LocalContentSnapshot,
) {
    private val queries = database.kelmaQueries
    private val stringList = ListSerializer(String.serializer())
    private val cardMoves = LocalCardMovePersistence(database)
    private val notetypeEdits = LocalNotetypeEditPersistence(database, json)
    private val notetypeDeletions = LocalNotetypeDeletionPersistence(database.kelmaQueries)

    /**
     * Adds every note or none, each made a millisecond after the one before it: new cards are learned in that order.
     * [newGuid] is injectable so tests stay deterministic.
     */
    fun addNotes(
        drafts: List<NewNoteDraft>,
        nowMillis: Long = currentEpochMillis(),
        newGuid: () -> String = { "local-${randomUuidString()}" },
    ): List<CreatedNote> {
        require(drafts.isNotEmpty()) { "No notes to add" }
        val displayed = loadCollection().withLocalContent(loadLocalContent())
        val planned = drafts.map { draft -> plan(draft, displayed, newGuid()) }
        database.transaction {
            planned.forEachIndexed { index, (guid, draft, ords) ->
                val deckName = normalizeDeckName(draft.deckName)
                deckHierarchyNames(deckName).forEach { queries.insertLocalDeck(it, nowMillis) }
                queries.insertLocalNote(
                    guid,
                    draft.notetypeId,
                    json.encodeToString(stringList, draft.fields),
                    json.encodeToString(stringList, draft.tags.normalizedTags()),
                    nowMillis,
                )
                ords.forEach { ord ->
                    queries.insertLocalCard(localCardId(guid, ord), guid, deckName, ord.toLong(), nowMillis + index)
                }
                queries.upsertLocalNoteSync(guid, "upsert", "", nowMillis)
            }
            queries.markBrowseIndexDirty()
        }
        return planned.map { (guid, _, ords) -> CreatedNote(guid, ords.map { localCardId(guid, it) }, ords) }
    }

    /**
     * Rewrites notes' fields and tags in one transaction. Local notes change in place; downloaded notes get
     * an override row with the downloaded checksum as the optimistic upload base.
     */
    fun updateNotes(updates: List<NoteFieldsUpdate>, nowMillis: Long = currentEpochMillis()) {
        updates.forEach { update ->
            require(update.fields.firstOrNull()?.isNotBlank() == true) { "The first field cannot be empty" }
        }
        database.transaction {
            updates.forEach { update ->
                queries.writeNoteContent(json, update.noteGuid, update.fields, update.tags.normalizedTags(), nowMillis)
            }
            queries.markBrowseIndexDirty()
        }
    }

    fun moveCards(cards: List<SyncCard>, deckName: String, nowMillis: Long = currentEpochMillis()) {
        require(cards.isNotEmpty()) { "No cards to move" }
        cardMoves.move(cards, deckName, loadCollection(), nowMillis)
    }

    /**
     * Saves a note type's new version; its formatting rules are compiled into the templates and CSS on the way.
     * When [fieldMap] moves fields, every note of the type is rewritten in the same transaction, and those notes
     * wait for the note type on upload. Templates added or removed add or remove their cards
     * ([NotetypeTemplateCards]).
     */
    fun saveNotetype(notetype: SyncNotetype, nowMillis: Long = currentEpochMillis(), fieldMap: NotetypeFieldMap? = null) {
        require(notetype.name.isNotBlank()) { "A note type needs a name" }
        val raw = loadCollection()
        val local = loadLocalContent()
        val before = raw.withLocalContent(local)
        val previous = before.notetypes[notetype.notetypeId]
        val compiled = notetype.copy(definition = NotetypeFormatting.compile(notetype.definition))
        val moved = fieldMap?.takeUnless(NotetypeFieldMap::isIdentity)
        database.transaction {
            notetypeEdits.save(compiled, raw, nowMillis, moved)
            if (moved != null) {
                val displayed = raw.withLocalContent(loadLocalContent())
                queries.rewriteNotesOfType(json, notetype.notetypeId, displayed, nowMillis) { moved.apply(it.fields) }
            }
            val after = raw.withLocalContent(loadLocalContent())
            NotetypeTemplateCards.follow(queries, previous, compiled, after, local, nowMillis)
        }
    }

    /**
     * Deletes a note type no note uses: it disappears at once, and the next sync deletes it on KelmaSync (so on
     * every device). Kelma's built-in note types stay. An edit of it waiting to upload goes with it.
     */
    fun deleteNotetype(notetypeId: Long, nowMillis: Long = currentEpochMillis()) {
        require(notetypeId !in NotetypeCatalog.definitions) { "Kelma's built-in note types can't be deleted" }
        val displayed = loadCollection().withLocalContent(loadLocalContent())
        val notetype = requireNotNull(displayed.notetypes[notetypeId]) {
            "This note type is no longer in the collection"
        }
        val notes = displayed.notes.values.count { it.notetypeId == notetypeId }
        require(notes == 0) {
            "${notetype.name} can't be deleted while ${if (notes == 1) "a note uses" else "$notes notes use"} it"
        }
        database.transaction {
            queries.deleteLocalNotetypeEdit(notetypeId)
            queries.deleteLocalNotetype(notetypeId)
            queries.insertLocalNotetypeDeletion(notetypeId, nowMillis)
            queries.deletePluginRendererAssignment(PluginRendererScope.NoteType.storageName, notetypeId.toString())
            queries.markBrowseIndexDirty()
        }
    }

    private fun plan(draft: NewNoteDraft, displayed: SyncedCollection, guid: String): Triple<String, NewNoteDraft, List<Int>> {
        val notetype = displayed.notetypes[draft.notetypeId] ?: error("Note type ${draft.notetypeId} does not exist")
        val fieldCount = notetype.definition.fieldNames(draft.fields.size).size
        require(draft.fields.size == fieldCount) { "${notetype.name} needs $fieldCount fields" }
        require(draft.fields.first().isNotBlank()) { "The first field cannot be empty" }
        val ords = generatedCardOrds(notetype, draft.fields, draft.deckName)
        require(ords.isNotEmpty()) {
            if (notetype.definition.isClozeDefinition()) {
                "A cloze note needs at least one {{c1::…}} deletion"
            } else {
                "These fields leave every card front of ${notetype.name} empty"
            }
        }
        return Triple(guid, draft, ords)
    }

    private fun List<String>.normalizedTags(): List<String> = map(String::trim).filter(String::isNotEmpty).distinct()
}

/**
 * Which cards a note generates: one per cloze number for cloze types, otherwise one per template whose
 * question renders differently from the same template with every field empty.
 */
internal fun generatedCardOrds(notetype: SyncNotetype, fields: List<String>, deckName: String = ""): List<Int> {
    val definition = notetype.definition
    if (definition.isClozeDefinition()) return clozeNumbers(fields).sorted().map { it - 1 }
    val ordinals = definition.templateOrdinals().ifEmpty { listOf(0) }
    val note = SyncNote("generation", notetype.notetypeId, fields)
    val blank = note.copy(fields = fields.map { "" })
    return ordinals.filter { ord ->
        val card = SyncCard(0L, note.guid, deckName, ord)
        val filled = CardTemplateRenderer.render(card, note, notetype, emptyMap()).frontHtml
        val empty = CardTemplateRenderer.render(card, blank, notetype, emptyMap()).frontHtml
        filled?.asPlainCardText()?.isNotBlank() == true && filled != empty
    }
}
