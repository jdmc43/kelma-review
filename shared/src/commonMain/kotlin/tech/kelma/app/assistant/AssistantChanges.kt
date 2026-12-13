package tech.kelma.app.assistant

import tech.kelma.app.NoteContent
import tech.kelma.app.CollectionAccess
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import tech.kelma.app.CardKey
import tech.kelma.app.CardLink
import tech.kelma.app.CardStudyState
import tech.kelma.app.DeckOptions
import tech.kelma.app.NewNoteDraft
import tech.kelma.app.SyncCard
import tech.kelma.app.SyncNotetype

/**
 * One reviewable change. Applying a change returns its inverse, so Undo is applying the inverse:
 * one step, through the same transactional, outboxed writes, and it syncs like any other edit.
 */
internal sealed interface AssistantChange {
    /** New notes, and prerequisite links that name them ([DraftLink]) or existing cards. */
    data class CreateNotes(
        val notetype: SyncNotetype,
        val drafts: List<NewNoteDraft>,
        val links: List<DraftLink> = emptyList(),
    ) : AssistantChange

    /** Only produced as the inverse of [CreateNotes]: unlinks what it linked, then deletes the notes. */
    data class DeleteNotes(val noteGuids: List<String>, val links: List<CardLink> = emptyList()) : AssistantChange

    /** Links (or unlinks) cards as prerequisites; its inverse undoes exactly the links that changed. */
    data class SetCardLinks(val links: List<CardLink>, val linked: Boolean) : AssistantChange

    data class UpdateNotes(val before: List<NoteContent>, val after: List<NoteContent>) : AssistantChange

    data class UpdateNotetype(val before: SyncNotetype, val after: SyncNotetype) : AssistantChange

    data class MoveCards(val moves: List<CardMove>) : AssistantChange

    data class RenameDeck(val from: String, val to: String) : AssistantChange

    data class UpdateDeckOptions(val deckName: String, val before: DeckOptions, val after: DeckOptions) : AssistantChange

    data class SetStudyStates(val changes: List<StudyStateChange>) : AssistantChange

    data class Bury(val cardIds: List<Long>, val bury: Boolean) : AssistantChange

    data class SetFlags(val before: Map<Long, Int>, val after: Map<Long, Int>) : AssistantChange

    /**
     * Generated media for one note field. The bytes stay in memory until applied; applying saves the file
     * (the collection may rename it on a checksum clash), points the field at the saved name and edits the
     * note. Undo restores the field and withdraws the file it added ([RemoveMedia]).
     */
    class AddMedia(val media: StagedMedia, val before: NoteContent, val after: NoteContent) : AssistantChange

    /**
     * Only produced as the inverse of [AddMedia]: restores the note and withdraws [addedFile] (the file that
     * proposal added, if it did) before it uploads, unless something else references it.
     */
    data class RemoveMedia(val restore: NoteContent, val addedFile: String?) : AssistantChange
}

internal data class CardMove(val card: SyncCard, val fromDeck: String, val toDeck: String)

/** A card in a proposal: an existing card, or every card of the proposal's new note [index] (0-based). */
internal sealed interface DraftCardRef {
    data class Existing(val key: CardKey) : DraftCardRef

    data class NewNote(val index: Int) : DraftCardRef
}

internal data class DraftLink(val prerequisite: DraftCardRef, val dependent: DraftCardRef)

internal data class StudyStateChange(val card: SyncCard, val before: CardStudyState, val after: CardStudyState)

/** Applies [change] and returns the change that undoes it (null when it cannot be undone). */
internal suspend fun CollectionAccess.apply(change: AssistantChange): AssistantChange? = when (change) {
    is AssistantChange.CreateNotes -> {
        val created = addNotes(change.drafts)
        val linked = if (change.links.isEmpty()) emptySet() else setCardLinks(change.links.expand(created), true)
        AssistantChange.DeleteNotes(created.map { it.noteGuid }, linked.toList())
    }
    is AssistantChange.DeleteNotes -> {
        if (change.links.isNotEmpty()) setCardLinks(change.links, false)
        deleteNotes(change.noteGuids)
        null
    }
    is AssistantChange.SetCardLinks -> {
        val changed = setCardLinks(change.links, change.linked)
        AssistantChange.SetCardLinks(changed.toList(), !change.linked).takeIf { changed.isNotEmpty() }
    }
    is AssistantChange.UpdateNotes -> {
        // Only what the change changes is written, onto each note as it is now: changes prepared together (each
        // from the note as it was) can then be applied one after another without one undoing another.
        val notes = snapshot().collection.notes
        val current = change.before.map { before ->
            notes[before.noteGuid]?.let { NoteContent(it.guid, it.fields, it.tags) } ?: before
        }
        val merged = current.zip(change.after).map { (now, after) ->
            val before = change.before.first { it.noteGuid == now.noteGuid }
            now.withChanges(before, after)
        }
        updateNotes(merged)
        AssistantChange.UpdateNotes(before = merged, after = current)
    }
    is AssistantChange.UpdateNotetype -> {
        saveNotetype(change.after)
        AssistantChange.UpdateNotetype(before = change.after, after = change.before)
    }
    is AssistantChange.MoveCards -> {
        change.moves.groupBy(CardMove::toDeck).forEach { (deck, moves) -> moveCards(moves.map { it.card }, deck) }
        AssistantChange.MoveCards(change.moves.map { CardMove(it.card, fromDeck = it.toDeck, toDeck = it.fromDeck) })
    }
    is AssistantChange.RenameDeck -> {
        renameDeck(change.from, change.to)
        AssistantChange.RenameDeck(from = change.to, to = change.from)
    }
    is AssistantChange.UpdateDeckOptions -> {
        saveDeckOptions(change.deckName, change.after)
        AssistantChange.UpdateDeckOptions(change.deckName, before = change.after, after = change.before)
    }
    is AssistantChange.SetStudyStates -> {
        change.changes.groupBy(StudyStateChange::after).forEach { (state, group) ->
            setStudyState(group.map { it.card }, state)
        }
        AssistantChange.SetStudyStates(change.changes.map { StudyStateChange(it.card, it.after, it.before) })
    }
    is AssistantChange.Bury -> {
        if (change.bury) buryCards(change.cardIds) else unburyCards(change.cardIds)
        AssistantChange.Bury(change.cardIds, !change.bury)
    }
    is AssistantChange.SetFlags -> {
        setFlags(change.after)
        AssistantChange.SetFlags(before = change.after, after = change.before)
    }
    is AssistantChange.AddMedia -> {
        val saved = saveMedia(change.media.filename, change.media.contentType, change.media.bytes)
        val addedFile = saved.filename.takeIf { saved.added }
        val placeholder = change.media.marker()
        val after = change.after.copy(fields = change.after.fields.map { it.replace(placeholder, change.media.marker(saved.filename)) })
        try {
            updateNotes(listOf(after))
        } catch (failure: Exception) {
            // A failed Apply leaves nothing behind: the file it just added must not upload on its own.
            addedFile?.let { withContext(NonCancellable) { withdrawMedia(it) } }
            throw failure
        }
        AssistantChange.RemoveMedia(restore = change.before, addedFile = addedFile)
    }
    is AssistantChange.RemoveMedia -> {
        updateNotes(listOf(change.restore))
        change.addedFile?.let { withdrawMedia(it) }
        null
    }
}

/** How many cards or notes a change touches, for summaries. */
internal val AssistantChange.size: Int
    get() = when (this) {
        is AssistantChange.CreateNotes -> drafts.size
        is AssistantChange.DeleteNotes -> noteGuids.size
        is AssistantChange.UpdateNotes -> after.size
        is AssistantChange.UpdateNotetype -> 1
        is AssistantChange.MoveCards -> moves.size
        is AssistantChange.RenameDeck -> 1
        is AssistantChange.UpdateDeckOptions -> 1
        is AssistantChange.SetStudyStates -> changes.size
        is AssistantChange.Bury -> cardIds.size
        is AssistantChange.SetFlags -> after.size
        is AssistantChange.SetCardLinks -> links.size
        is AssistantChange.AddMedia -> 1
        is AssistantChange.RemoveMedia -> 1
    }

/** The proposal's links with each new note's reference turned into its created cards. */
private fun List<DraftLink>.expand(created: List<tech.kelma.app.CreatedNote>): List<CardLink> {
    fun keys(ref: DraftCardRef): List<CardKey> = when (ref) {
        is DraftCardRef.Existing -> listOf(ref.key)
        is DraftCardRef.NewNote -> created[ref.index].let { note -> note.cardOrds.map { CardKey(note.noteGuid, it) } }
    }
    return flatMap { link -> keys(link.prerequisite).flatMap { p -> keys(link.dependent).map { d -> CardLink(p, d) } } }
}

/** This note with the fields and tags that differ between [before] and [after] changed as they do. */
internal fun NoteContent.withChanges(before: NoteContent, after: NoteContent): NoteContent {
    val changedFields = fields.mapIndexed { index, field ->
        val was = before.fields.getOrNull(index)
        val becomes = after.fields.getOrNull(index)
        if (becomes != null && was != becomes) becomes else field
    }
    val added = after.tags.filterNot { it in before.tags }
    val removed = before.tags.filterNot { it in after.tags }.toSet()
    return copy(fields = changedFields, tags = (tags.filterNot { it in removed } + added).distinct())
}

