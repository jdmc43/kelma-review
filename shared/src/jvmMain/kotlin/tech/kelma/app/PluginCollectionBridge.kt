package tech.kelma.app

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import tech.kelma.plugin.KelmaAddedNote
import tech.kelma.plugin.KelmaCardInfo
import tech.kelma.plugin.KelmaCollection
import tech.kelma.plugin.KelmaDeck
import tech.kelma.plugin.KelmaNewNote
import tech.kelma.plugin.KelmaNewNoteType
import tech.kelma.plugin.KelmaNextReview
import tech.kelma.plugin.KelmaNote
import tech.kelma.plugin.KelmaNoteType
import tech.kelma.plugin.KelmaPluginException
import tech.kelma.plugin.KelmaPluginException.Kind
import tech.kelma.plugin.KelmaRenderedCard
import tech.kelma.plugin.KelmaReview
import tech.kelma.plugin.KelmaTemplate
import java.awt.EventQueue
import kotlin.random.Random
import kotlin.time.Instant

/**
 * A plugin's call into Kelma: it needs the capability, and runs on the plugin's own thread (blocking it until done),
 * never Kelma's UI thread, which a plugin must not freeze. The app's refusals become [KelmaPluginException]s.
 */
internal fun <T> pluginCall(capabilities: Set<PluginCapability>, needs: PluginCapability, block: suspend () -> T): T {
    if (needs !in capabilities) {
        throw KelmaPluginException(Kind.NotAllowed, notDeclared(needs))
    }
    if (EventQueue.isDispatchThread()) {
        throw KelmaPluginException(Kind.Unavailable, "Call Kelma from your own thread, not Kelma's UI thread")
    }
    return try {
        runBlocking { block() }
    } catch (failure: KelmaPluginException) {
        throw failure
    } catch (failure: IllegalArgumentException) {
        throw KelmaPluginException(Kind.Invalid, failure.message ?: "Kelma refused this")
    } catch (failure: IllegalStateException) {
        throw KelmaPluginException(Kind.Invalid, failure.message ?: "Kelma refused this")
    }
}

/** Why a call was refused: the capability its manifest lacks. */
internal fun notDeclared(capability: PluginCapability): String =
    "Declare the ${capability.name} capability in kelma-plugin.json to do this"

/** [KelmaCollection] over the app's [CollectionAccess], the one the assistant uses: same reads, same writes. */
internal class PluginCollectionBridge(
    private val access: CollectionAccess?,
    private val capabilities: Set<PluginCapability>,
) : KelmaCollection {
    private fun <T> read(block: suspend (CollectionAccess) -> T): T =
        pluginCall(capabilities, PluginCapability.NotesRead) { block(open()) }

    private fun <T> write(block: suspend (CollectionAccess) -> T): T =
        pluginCall(capabilities, PluginCapability.NotesWrite) { block(open()) }

    private fun open(): CollectionAccess =
        access ?: throw KelmaPluginException(Kind.Unavailable, "No collection is open")

    override fun searchNotes(query: String): List<String> =
        read { it.allRows(query).map(BrowseCardRow::noteGuid).distinct() }

    override fun searchCards(query: String): List<Long> = read { it.allRows(query).map(BrowseCardRow::cardId) }

    override fun notes(guids: List<String>): List<KelmaNote> = read { access ->
        val snapshot = access.snapshot()
        val collection = snapshot.collection
        val cardsByNote = collection.cards.values.groupBy(SyncCard::noteGuid)
        guids.mapNotNull { guid ->
            collection.notes[guid]?.toKelma(collection, cardsByNote[guid].orEmpty(), snapshot.noteChangedAtMillis[guid])
        }
    }

    override fun cards(ids: List<Long>): List<KelmaCardInfo> = read { access ->
        val snapshot = access.snapshot()
        ids.mapNotNull { id -> snapshot.collection.cards[id]?.toKelma(snapshot) }
    }

    override fun decks(): List<KelmaDeck> = read { access ->
        val collection = access.snapshot().collection
        (collection.deckNames + collection.cards.values.map(SyncCard::deckName))
            .distinctBy(String::lowercase)
            .sortedWith(String.CASE_INSENSITIVE_ORDER)
            .map(::KelmaDeck)
    }

    override fun noteTypes(): List<KelmaNoteType> = read { access ->
        access.snapshot().collection.listedNotetypes().map(SyncNotetype::toKelma).sortedBy { it.name.lowercase() }
    }

    override fun mediaNames(): List<String> = read { it.snapshot().collection.media.keys.sorted() }

    override fun readMedia(name: String): ByteArray? = read { it.readMedia(name) }

    override fun render(cardId: Long): KelmaRenderedCard? = read { access ->
        val collection = access.snapshot().collection
        val card = collection.cards[cardId] ?: return@read null
        val note = collection.notes[card.noteGuid] ?: return@read null
        val notetype = collection.notetypes[note.notetypeId]
        val sides = CardTemplateRenderer.render(card, note, notetype, media = emptyMap())
        val css = (notetype?.definition?.get("css") as? JsonPrimitive)?.contentOrNull.orEmpty()
        KelmaRenderedCard(sides.front, sides.back, css)
    }

    override fun nextReviews(cardId: Long): List<KelmaNextReview> = read { access ->
        val snapshot = access.snapshot()
        val card = snapshot.collection.cards[cardId]
            ?: throw KelmaPluginException(Kind.NotFound, "There's no card $cardId")
        // As the answer buttons preview it (ReviewScreen's previewSchedule).
        Rating.entries.map { rating ->
            val next = FsrsScheduler.review(
                card = card.copy(scheduling = JsonObject(emptyMap())),
                previous = snapshot.schedules[cardId],
                rating = rating,
                reviewedAtMillis = snapshot.nowMillis,
                serverLastReviewAtMillis = null,
                options = snapshot.optionsFor(card.deckName),
            ).alignedToStudyDay(snapshot.studyDayPolicy)
            val interval = if (next.phase == ReviewPhase.Review) next.scheduledDays else 0
            KelmaNextReview(rating.ordinal + 1, next.dueAtMillis, interval)
        }
    }

    override fun reviews(cardIds: List<Long>): List<KelmaReview> = read { access ->
        val wanted = cardIds.toSet()
        access.kelmaReviews { cardId, _ -> cardId in wanted }
    }

    override fun reviewsSince(afterMillis: Long): List<KelmaReview> =
        read { access -> access.kelmaReviews { _, review -> review.reviewedAtMillis > afterMillis } }

    override fun addNotes(notes: List<KelmaNewNote>): List<KelmaAddedNote> = write { access ->
        if (notes.isEmpty()) return@write emptyList()
        val collection = access.snapshot().collection
        val drafts = notes.map { note ->
            val notetype = collection.notetypes[note.noteTypeId]
                ?: throw KelmaPluginException(Kind.NotFound, "There's no note type with id ${note.noteTypeId}")
            val names = NotetypeDraft.of(notetype).fields.map(DraftField::name)
            note.fields.keys.firstOrNull { it !in names }?.let {
                throw KelmaPluginException(Kind.Invalid, "${notetype.name} has no field called $it")
            }
            if (note.deck.isBlank()) throw KelmaPluginException(Kind.Invalid, "Give the note a deck")
            NewNoteDraft(note.noteTypeId, note.deck, names.map { note.fields[it].orEmpty() }, note.tags)
        }
        access.addNotes(drafts).map { KelmaAddedNote(it.noteGuid, it.cardIds) }
    }

    override fun updateNote(guid: String, fields: Map<String, String>, tags: List<String>?) = write { access ->
        val collection = access.snapshot().collection
        val note = collection.notes[guid] ?: throw KelmaPluginException(Kind.NotFound, "There's no note $guid")
        val names = collection.fieldNames(note)
        fields.keys.firstOrNull { it !in names }?.let {
            throw KelmaPluginException(Kind.Invalid, "The note has no field called $it")
        }
        val values = names.mapIndexed { index, name -> fields[name] ?: note.fields.getOrElse(index) { "" } }
        access.updateNotes(listOf(NoteContent(guid, values, tags ?: note.tags)))
    }

    override fun deleteNotes(guids: List<String>) = write { access ->
        val existing = guids.filter { it in access.snapshot().collection.notes }
        if (existing.isNotEmpty()) access.deleteNotes(existing)
    }

    override fun addTags(guids: List<String>, tags: List<String>) = retag(guids) { current ->
        current + tags.filter { tag -> current.none { it.equals(tag, ignoreCase = true) } }
    }

    override fun removeTags(guids: List<String>, tags: List<String>) = retag(guids) { current ->
        current.filter { tag -> tags.none { it.equals(tag, ignoreCase = true) } }
    }

    private fun retag(guids: List<String>, change: (List<String>) -> List<String>) = write { access ->
        val notes = access.snapshot().collection.notes
        val updates = guids.mapNotNull { guid ->
            notes[guid]?.let { note ->
                NoteContent(guid, note.fields, change(note.tags)).takeIf { it.tags != note.tags }
            }
        }
        if (updates.isNotEmpty()) access.updateNotes(updates)
    }

    override fun moveCards(ids: List<Long>, deck: String) = write { access ->
        val cards = access.snapshot().collection.cards
        val moving = ids.mapNotNull(cards::get)
        if (moving.isNotEmpty()) access.moveCards(moving, deck)
    }

    override fun setSuspended(ids: List<Long>, suspended: Boolean) = write { access ->
        val cards = access.snapshot().collection.cards
        val changing = ids.mapNotNull(cards::get)
        if (changing.isNotEmpty()) {
            access.setStudyState(changing, if (suspended) CardStudyState.Suspended else CardStudyState.Active)
        }
    }

    override fun answer(cardId: Long, answer: Int, takenMillis: Long) = write { access ->
        val card = access.snapshot().collection.cards[cardId]
            ?: throw KelmaPluginException(Kind.NotFound, "There's no card $cardId")
        val rating = Rating.entries.getOrNull(answer - 1)
            ?: throw KelmaPluginException(Kind.Invalid, "An answer is 1 (Forgot), 2 (Slow), 3 (Normal) or 4 (Quick)")
        access.answer(card, rating, takenMillis.coerceAtLeast(0L))
    }

    override fun reset(ids: List<Long>) = write { access ->
        access.existing(ids).let { if (it.isNotEmpty()) access.resetCards(it) }
    }

    override fun setDueDate(ids: List<Long>, daysFromToday: Int) = write { access ->
        if (daysFromToday !in 0..MaxDueDays) {
            throw KelmaPluginException(Kind.Invalid, "A due date is 0 to $MaxDueDays days from today")
        }
        val snapshot = access.snapshot()
        val day = studyDayAt(snapshot.nowMillis, snapshot.studyDayPolicy) + daysFromToday
        access.existing(ids).let { if (it.isNotEmpty()) access.setDueDate(it, day * MillisPerDay) }
    }

    override fun setFlag(ids: List<Long>, flag: Int) = write { access ->
        if (flag !in 0..7) throw KelmaPluginException(Kind.Invalid, "A flag is 0 (none) to 7")
        access.existing(ids).let { if (it.isNotEmpty()) access.setFlags(it.associateWith { flag }) }
    }

    override fun setBuried(ids: List<Long>, buried: Boolean) = write { access ->
        access.existing(ids).let { if (it.isNotEmpty()) if (buried) access.buryCards(it) else access.unburyCards(it) }
    }

    override fun createDeck(name: String) = write { it.createDeck(name) }

    override fun deleteDeck(name: String) = write { it.deleteDeck(name) }

    override fun createNoteType(noteType: KelmaNewNoteType): KelmaNoteType = write { access ->
        val collection = access.snapshot().collection
        if (collection.notetypes.values.any { it.name.trim().equals(noteType.name.trim(), ignoreCase = true) }) {
            throw KelmaPluginException(Kind.Invalid, "There's already a note type called ${noteType.name.trim()}")
        }
        if (noteType.fields.isEmpty() || noteType.templates.isEmpty()) {
            throw KelmaPluginException(Kind.Invalid, "A note type needs at least one field and one card template")
        }
        // As the Note types screen makes one: from Anki's standard note type, then its fields, cards and styling.
        val preset = if (noteType.cloze) NotetypePreset.Cloze else NotetypePreset.Basic
        val base = NotetypeDraft.of(preset.create(noteType.name, collection.notetypes.keys, currentEpochMillis()))
        val draft = base.copy(
            fields = noteType.fields.map { DraftField(it.trim(), baseIndex = null) },
            templates = noteType.templates.map { DraftTemplate(it.name.trim(), it.front, it.back) },
            css = noteType.css.ifBlank { base.css },
        )
        draft.problems().firstOrNull()?.let { throw KelmaPluginException(Kind.Invalid, it) }
        val notetype = draft.toNotetype { Random.nextLong(1, Long.MAX_VALUE) }
        access.saveNotetype(notetype)
        notetype.toKelma()
    }

    override fun storeMedia(name: String, bytes: ByteArray): String = write { access ->
        access.saveMedia(name, mimeTypeForFilename(name), bytes).filename
    }
}

private const val MaxDueDays = 36_500

/** Those of [ids] whose cards exist, in order. */
private suspend fun CollectionAccess.existing(ids: List<Long>): List<Long> {
    val cards = snapshot().collection.cards
    return ids.filter { it in cards }
}

/** The answers [keep] accepts (with the card each was for), oldest first. */
private suspend fun CollectionAccess.kelmaReviews(keep: (Long, CollectionReview) -> Boolean): List<KelmaReview> {
    val cards = snapshot().collection.cards.values.associateBy { cardStudyKey(it.noteGuid, it.ord) }
    return reviews().mapNotNull { review ->
        val cardId = cards[cardStudyKey(review.noteGuid, review.cardOrd)]?.cardId ?: return@mapNotNull null
        if (!keep(cardId, review)) return@mapNotNull null
        KelmaReview(
            id = review.reviewedAtMillis,
            cardId = cardId,
            answer = review.rating.ordinal + 1,
            takenMillis = review.takenMillis,
            intervalDays = review.intervalDays,
            previousIntervalDays = review.previousIntervalDays,
            kind = review.kind?.let(ReviewKinds::getOrNull),
        )
    }.sortedBy(KelmaReview::id)
}

/** Anki's review kinds, by number. */
private val ReviewKinds = listOf("learning", "review", "relearning", "early", "manual")

/** Every card a Browse search finds, page by page, in Browse's order. */
private suspend fun CollectionAccess.allRows(query: String): List<BrowseCardRow> {
    val rows = mutableListOf<BrowseCardRow>()
    while (true) {
        val page = search(query, rows.size, SearchPageSize)
        rows += page.rows
        if (page.rows.isEmpty() || rows.size >= page.totalCards) return rows
    }
}

private const val SearchPageSize = 500 // the most Browse serves at once

private fun SyncedCollection.fieldNames(note: SyncNote): List<String> =
    notetypes[note.notetypeId]?.definition?.fieldNames(note.fields.size) ?: List(note.fields.size) { "Field ${it + 1}" }

/** A note as plugins see it; it last changed when KelmaSync says, or later on this device ([changedHere]). */
private fun SyncNote.toKelma(collection: SyncedCollection, cards: List<SyncCard>, changedHere: Long?): KelmaNote {
    val names = collection.fieldNames(this)
    val byName = LinkedHashMap<String, String>()
    names.forEachIndexed { index, name -> byName[name] = fields.getOrElse(index) { "" } }
    return KelmaNote(
        guid = guid,
        noteTypeId = notetypeId,
        fields = byName,
        tags = tags,
        modifiedAtMillis = maxOf(timestampMillis(clientModifiedAt.ifBlank { modifiedAt }), changedHere ?: 0L),
        cardIds = cards.sortedBy(SyncCard::ord).map(SyncCard::cardId),
    )
}

private fun SyncCard.toKelma(snapshot: CollectionSnapshot): KelmaCardInfo {
    val schedule = snapshot.schedules[cardId]
    return KelmaCardInfo(
        id = cardId,
        noteGuid = noteGuid,
        deck = deckName,
        template = ord,
        phase = schedule?.phase?.name?.lowercase() ?: "new",
        suspended = studyState == CardStudyState.Suspended,
        buried = cardId in snapshot.buriedCardIds,
        flag = snapshot.cardFlags[cardId] ?: flag?.flag ?: 0,
        dueAtMillis = snapshot.dueDateOverrides[cardId] ?: schedule?.dueAtMillis,
        intervalDays = if (schedule?.phase == ReviewPhase.Review) schedule.scheduledDays else 0,
        stability = schedule?.stability,
        difficulty = schedule?.difficulty,
        reviews = schedule?.repetitions ?: 0,
        lapses = schedule?.lapses ?: 0,
        // A card changes when it is edited, made on this device, or answered.
        modifiedAtMillis = maxOf(
            timestampMillis(clientModifiedAt.ifBlank { modifiedAt }.ifBlank { createdAt.orEmpty() }),
            schedule?.lastReviewAtMillis ?: 0L,
        ),
    )
}

private fun SyncNotetype.toKelma(): KelmaNoteType {
    val draft = NotetypeDraft.of(this)
    return KelmaNoteType(
        id = notetypeId,
        name = name,
        cloze = draft.cloze,
        fields = draft.fields.map(DraftField::name),
        templates = draft.templates.map { KelmaTemplate(it.name, it.front, it.back) },
        css = draft.css,
    )
}

/** A stored time as ms since 1970: KelmaSync's ISO 8601, or a number this device wrote; 0 when unknown. */
internal fun timestampMillis(value: String): Long =
    value.toLongOrNull() ?: runCatching { Instant.parse(value).toEpochMilliseconds() }.getOrDefault(0L)
