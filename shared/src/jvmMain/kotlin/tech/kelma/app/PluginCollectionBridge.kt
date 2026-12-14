package tech.kelma.app

import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import tech.kelma.plugin.KelmaAddedNote
import tech.kelma.plugin.KelmaCardInfo
import tech.kelma.plugin.KelmaCollection
import tech.kelma.plugin.KelmaDeck
import tech.kelma.plugin.KelmaDeckCounts
import tech.kelma.plugin.KelmaDeckOptions
import tech.kelma.plugin.KelmaImported
import tech.kelma.plugin.KelmaNewNote
import tech.kelma.plugin.KelmaNewNoteType
import tech.kelma.plugin.KelmaNextReview
import tech.kelma.plugin.KelmaNote
import tech.kelma.plugin.KelmaNoteType
import tech.kelma.plugin.KelmaNoteTypeEdit
import tech.kelma.plugin.KelmaPluginException
import tech.kelma.plugin.KelmaPluginException.Kind
import tech.kelma.plugin.KelmaPreset
import tech.kelma.plugin.KelmaRenderedCard
import tech.kelma.plugin.KelmaReview
import tech.kelma.plugin.KelmaStudyDay
import tech.kelma.plugin.KelmaWordOperation
import tech.kelma.plugin.KelmaWordResult
import tech.kelma.plugin.KelmaWords
import tech.kelma.app.assistant.AssistantChange
import tech.kelma.app.assistant.CardMove
import tech.kelma.app.assistant.StudyStateChange
import tech.kelma.app.assistant.apply
import java.awt.EventQueue
import kotlin.random.Random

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
    /** When the plugin started: Undo reaches answers given since. */
    startedAtMillis: Long = currentEpochMillis(),
) : KelmaCollection {
    private fun <T> read(block: suspend (CollectionAccess) -> T): T =
        pluginCall(capabilities, PluginCapability.NotesRead) { block(open()) }

    private fun <T> write(block: suspend (CollectionAccess) -> T): T =
        pluginCall(capabilities, PluginCapability.NotesWrite) { block(open()) }

    private val undo = PluginUndo(startedAtMillis)

    /** A change Undo can take back: [change] makes it and returns what undoes it (null: nothing changed). */
    private fun changing(label: String, change: suspend (CollectionAccess) -> AssistantChange?) = write { access ->
        change(access)?.let { inverse -> undo.record(label, inverse, access.snapshot().nowMillis) }
        Unit
    }

    /** A change Undo can't take back, which also ends what Undo can reach before it. */
    private fun <T> final(block: suspend (CollectionAccess) -> T): T = write { access ->
        block(access).also { undo.clear() }
    }

    override fun undo(): String? = write { access -> undo.undo(access) }

    override fun wordLanguages(): List<String> = read { it.wordLanguages() }

    override fun words(language: String): KelmaWords = read { it.words(language).toKelma(language) }

    override fun wordOperations(operations: List<KelmaWordOperation>): List<KelmaWordResult> =
        write { access -> access.wordOperations(operations.map { it.toWordOperation() }).map { it.toKelma() } }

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
        val snapshot = access.snapshot()
        snapshot.deckNames().map { KelmaDeck(it, snapshot.deckPresets.presetForDeck(it)?.id) }
    }

    override fun deckCounts(decks: List<String>): List<KelmaDeckCounts> = read { access ->
        val snapshot = access.snapshot()
        val known = snapshot.deckNames().associateBy(String::lowercase)
        val names = decks.mapNotNull { known[it.lowercase()] }
        val cards = snapshot.collection.cards.values.groupingBy { it.deckName.lowercase() }.eachCount()
        snapshot.deckSummaries(names).map { deck ->
            val own = cards[deck.name.lowercase()] ?: 0
            KelmaDeckCounts(deck.name, deck.newCount, deck.learningCount, deck.dueCount, own)
        }
    }

    override fun queue(deck: String): List<Long> = read { access ->
        val snapshot = access.snapshot()
        val name = snapshot.deckNames().firstOrNull { it.equals(deck, ignoreCase = true) }
            ?: throw KelmaPluginException(Kind.NotFound, "There's no deck called $deck")
        snapshot.deckSummaries(listOf(name), loadQueue = true).single().cards.map(ReviewCard::id)
    }

    override fun deckOptions(deck: String): KelmaDeckOptions = read { it.snapshot().optionsFor(deck).toKelma() }

    override fun presets(): List<KelmaPreset> = read { access ->
        val presets = access.snapshot().deckPresets
        presets.presets.sortedBy { it.name.lowercase() }.map { it.toKelma(presets) }
    }

    override fun studyDay(): KelmaStudyDay = read { access ->
        val snapshot = access.snapshot()
        val window = studyDayWindow(snapshot.nowMillis, snapshot.studyDayPolicy)
        val day = LocalDate.fromEpochDays(studyDayAt(snapshot.nowMillis, snapshot.studyDayPolicy).toInt())
        KelmaStudyDay(day.toString(), window.startMillis, window.endMillisExclusive)
    }

    override fun reviewedToday(): Int = read { access ->
        val snapshot = access.snapshot()
        access.answersByDay()[studyDayAt(snapshot.nowMillis, snapshot.studyDayPolicy)] ?: 0
    }

    override fun reviewedByDay(): Map<String, Int> = read { access ->
        access.answersByDay().toSortedMap(reverseOrder()).mapKeys { LocalDate.fromEpochDays(it.key).toString() }
    }

    override fun noteTypes(): List<KelmaNoteType> = read { access ->
        access.snapshot().collection.listedNotetypes().map(SyncNotetype::toKelma).sortedBy { it.name.lowercase() }
    }

    override fun mediaNames(): List<String> = read { it.snapshot().collection.media.keys.sorted() }

    override fun readMedia(name: String): ByteArray? = read { it.readMedia(name) }

    override fun exportPackage(deck: String?, withScheduling: Boolean, withMedia: Boolean): ByteArray = read { access ->
        val name = deck?.let { wanted ->
            access.snapshot().deckNames().firstOrNull { it.equals(wanted, ignoreCase = true) }
                ?: throw KelmaPluginException(Kind.NotFound, "There's no deck called $wanted")
        }
        val options = CollectionExportOptions(
            CollectionExportFormat.AnkiDeckPackage,
            name,
            includeScheduling = withScheduling,
            includeMedia = withMedia,
        )
        access.export(options).bytes
    }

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
        val created = access.addNotes(drafts)
        undo.record("Add notes", AssistantChange.DeleteNotes(created.map { it.noteGuid }), access.snapshot().nowMillis)
        created.map { KelmaAddedNote(it.noteGuid, it.cardIds) }
    }

    override fun updateNote(guid: String, fields: Map<String, String>, tags: List<String>?) =
        changing("Edit note") { access -> editNote(access, guid, fields, tags) }

    private suspend fun editNote(
        access: CollectionAccess,
        guid: String,
        fields: Map<String, String>,
        tags: List<String>?,
    ): AssistantChange? {
        val collection = access.snapshot().collection
        val note = collection.notes[guid] ?: throw KelmaPluginException(Kind.NotFound, "There's no note $guid")
        val names = collection.fieldNames(note)
        fields.keys.firstOrNull { it !in names }?.let {
            throw KelmaPluginException(Kind.Invalid, "The note has no field called $it")
        }
        val values = names.mapIndexed { index, name -> fields[name] ?: note.fields.getOrElse(index) { "" } }
        val before = NoteContent(guid, note.fields, note.tags)
        val after = NoteContent(guid, values, tags ?: note.tags)
        return access.apply(AssistantChange.UpdateNotes(listOf(before), listOf(after)))
    }

    override fun deleteNotes(guids: List<String>) = final { access ->
        val existing = guids.filter { it in access.snapshot().collection.notes }
        if (existing.isNotEmpty()) access.deleteNotes(existing)
    }

    override fun addTags(guids: List<String>, tags: List<String>) = retag("Add tags", guids) { current ->
        current + tags.filter { tag -> current.none { it.equals(tag, ignoreCase = true) } }
    }

    override fun removeTags(guids: List<String>, tags: List<String>) = retag("Remove tags", guids) { current ->
        current.filter { tag -> tags.none { it.equals(tag, ignoreCase = true) } }
    }

    private fun retag(label: String, guids: List<String>, change: (List<String>) -> List<String>) =
        changing(label) { access ->
            val notes = access.snapshot().collection.notes
            val befores = guids.distinct().mapNotNull { notes[it] }.map { NoteContent(it.guid, it.fields, it.tags) }
            val changed = befores.map { it to it.copy(tags = change(it.tags)) }.filter { (was, now) -> was != now }
            if (changed.isEmpty()) null
            else access.apply(AssistantChange.UpdateNotes(changed.map { it.first }, changed.map { it.second }))
        }

    override fun moveCards(ids: List<Long>, deck: String) = changing("Move cards") { access ->
        val cards = access.snapshot().collection.cards
        val moving = ids.distinct().mapNotNull(cards::get).filter { it.deckName != deck }
        if (moving.isEmpty()) null
        else access.apply(AssistantChange.MoveCards(moving.map { CardMove(it, it.deckName, deck) }))
    }

    override fun setSuspended(ids: List<Long>, suspended: Boolean) =
        changing(if (suspended) "Suspend cards" else "Unsuspend cards") { access ->
            val target = if (suspended) CardStudyState.Suspended else CardStudyState.Active
            val cards = access.snapshot().collection.cards
            val changes = ids.distinct().mapNotNull(cards::get).filter { it.studyState != target }
                .map { StudyStateChange(it, it.studyState, target) }
            if (changes.isEmpty()) null else access.apply(AssistantChange.SetStudyStates(changes))
        }

    override fun answer(cardId: Long, answer: Int, takenMillis: Long) = write { access ->
        val card = access.snapshot().collection.cards[cardId]
            ?: throw KelmaPluginException(Kind.NotFound, "There's no card $cardId")
        val rating = Rating.entries.getOrNull(answer - 1)
            ?: throw KelmaPluginException(Kind.Invalid, "An answer is 1 (Forgot), 2 (Slow), 3 (Normal) or 4 (Quick)")
        access.answer(card, rating, takenMillis.coerceAtLeast(0L))
    }

    override fun reset(ids: List<Long>) = final { access ->
        access.existing(ids).let { if (it.isNotEmpty()) access.resetCards(it) }
    }

    override fun setDueDate(ids: List<Long>, daysFromToday: Int) = final { access ->
        if (daysFromToday !in 0..MaxDueDays) {
            throw KelmaPluginException(Kind.Invalid, "A due date is 0 to $MaxDueDays days from today")
        }
        val snapshot = access.snapshot()
        val day = studyDayAt(snapshot.nowMillis, snapshot.studyDayPolicy) + daysFromToday
        access.existing(ids).let { if (it.isNotEmpty()) access.setDueDate(it, day * MillisPerDay) }
    }

    override fun setFlag(ids: List<Long>, flag: Int) = changing("Flag cards") { access ->
        if (flag !in 0..7) throw KelmaPluginException(Kind.Invalid, "A flag is 0 (none) to 7")
        val snapshot = access.snapshot()
        val before = ids.distinct().mapNotNull(snapshot.collection.cards::get)
            .associate { it.cardId to it.flagIn(snapshot) }.filterValues { it != flag }
        if (before.isEmpty()) null else access.apply(AssistantChange.SetFlags(before, before.mapValues { flag }))
    }

    override fun setBuried(ids: List<Long>, buried: Boolean) =
        changing(if (buried) "Bury cards" else "Unbury cards") { access ->
            val snapshot = access.snapshot()
            val changing = access.existing(ids).distinct().filter { (it in snapshot.buriedCardIds) != buried }
            if (changing.isEmpty()) null else access.apply(AssistantChange.Bury(changing, buried))
        }

    override fun createDeck(name: String) = write { it.createDeck(name) }

    override fun deleteDeck(name: String) = final { it.deleteDeck(name) }

    override fun renameDeck(from: String, to: String) = changing("Rename deck") { access ->
        access.apply(AssistantChange.RenameDeck(from, to))
    }

    override fun saveDeckOptions(deck: String, options: KelmaDeckOptions) = changing("Change deck options") { access ->
        val before = access.snapshot().optionsFor(deck)
        access.apply(AssistantChange.UpdateDeckOptions(deck, before, before.with(options)))
    }

    override fun createPreset(name: String, options: KelmaDeckOptions?): KelmaPreset = write { access ->
        val defaults = access.snapshot().defaultDeckOptions
        val id = access.createPreset(name, options?.let(defaults::with) ?: defaults)
        access.snapshot().kelmaPreset(id)
    }

    override fun clonePreset(id: String, name: String): KelmaPreset = write { access ->
        access.snapshot().preset(id)
        val clone = access.clonePreset(id, name)
        access.snapshot().kelmaPreset(clone)
    }

    override fun updatePreset(id: String, options: KelmaDeckOptions) = final { access ->
        access.updatePreset(id, access.snapshot().preset(id).options.with(options))
    }

    override fun renamePreset(id: String, name: String) = final { access -> access.renamePreset(id, name) }

    override fun deletePreset(id: String) = final { access -> access.deletePreset(id) }

    override fun assignPreset(deck: String, id: String?) = final { access -> access.assignPreset(deck, id) }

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

    override fun editNoteType(id: Long, edits: List<KelmaNoteTypeEdit>): KelmaNoteType = write { access ->
        val notetypes = access.snapshot().collection.notetypes
        val notetype = notetypes[id] ?: throw KelmaPluginException(Kind.NotFound, "There's no note type with id $id")
        val others = notetypes.values.filter { it.notetypeId != id }.map(SyncNotetype::name)
        val draft = edits.fold(NotetypeDraft.of(notetype)) { draft, edit -> draft.edited(edit, others) }
        draft.problems().firstOrNull()?.let { throw KelmaPluginException(Kind.Invalid, it) }
        val saved = draft.toNotetype { Random.nextLong(1, Long.MAX_VALUE) }
        if (draft.fieldsMoved) {
            // Notes' contents move with the fields, which the note type alone can't move back.
            access.saveNotetype(saved, NotetypeFieldMap(draft.baseFieldCount, draft.fieldMap))
            undo.clear()
        } else {
            access.apply(AssistantChange.UpdateNotetype(notetype, saved))
                ?.let { undo.record("Change note type", it, access.snapshot().nowMillis) }
        }
        saved.toKelma()
    }

    override fun deleteNoteType(id: Long) = final { access ->
        if (id !in access.snapshot().collection.notetypes) {
            throw KelmaPluginException(Kind.NotFound, "There's no note type with id $id")
        }
        access.deleteNotetype(id)
    }

    override fun storeMedia(name: String, bytes: ByteArray): String = write { access ->
        access.saveMedia(name, mimeTypeForFilename(name), bytes).filename
    }

    override fun deleteMedia(name: String) = final { access ->
        val collection = access.snapshot().collection
        if (name !in collection.media || access.withdrawMedia(name)) return@final
        val used = collection.notes.values.any { note -> note.fields.any { name in it } }
        throw KelmaPluginException(
            Kind.Invalid,
            if (used) "A note still uses $name" else "$name has synced, and KelmaSync keeps media once it has",
        )
    }

    override fun importFile(filename: String, bytes: ByteArray): KelmaImported = final { access ->
        val report = access.import(InterchangeDocument(filename, bytes))
        KelmaImported(report.addedNotes, report.addedCards, report.addedReviews, report.addedMedia, report.warnings)
    }
}

private const val MaxDueDays = 36_500

/** Every deck, in name order. */
internal fun CollectionSnapshot.deckNames(): List<String> =
    (collection.deckNames + collection.cards.values.map(SyncCard::deckName))
        .distinctBy(String::lowercase)
        .sortedWith(String.CASE_INSENSITIVE_ORDER)

private fun CollectionSnapshot.preset(id: String): DeckOptionsPreset =
    deckPresets.presets.firstOrNull { it.id == id }
        ?: throw KelmaPluginException(Kind.NotFound, "There's no preset $id")

private fun CollectionSnapshot.kelmaPreset(id: String): KelmaPreset = preset(id).toKelma(deckPresets)

/** How many answers (not Reset Card's or Set Due Date's entries) each study day has. */
private suspend fun CollectionAccess.answersByDay(): Map<Long, Int> {
    val policy = snapshot().studyDayPolicy
    return reviews().filter { it.kind != ManualReviewKind }
        .groupingBy { studyDayAt(it.reviewedAtMillis, policy) }
        .eachCount()
}

private const val ManualReviewKind = 4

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
