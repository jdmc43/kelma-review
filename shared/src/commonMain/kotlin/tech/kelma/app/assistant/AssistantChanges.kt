package tech.kelma.app.assistant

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
    data class CreateNotes(val notetype: SyncNotetype, val drafts: List<NewNoteDraft>) : AssistantChange

    /** Only produced as the inverse of [CreateNotes]. */
    data class DeleteNotes(val noteGuids: List<String>) : AssistantChange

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
     * note. Its inverse is a plain field edit, so Undo restores the field.
     */
    class AddMedia(val media: StagedMedia, val before: NoteContent, val after: NoteContent) : AssistantChange
}

internal data class CardMove(val card: SyncCard, val fromDeck: String, val toDeck: String)

internal data class StudyStateChange(val card: SyncCard, val before: CardStudyState, val after: CardStudyState)

/** Applies [change] and returns the change that undoes it (null when it cannot be undone). */
internal suspend fun AssistantCollection.apply(change: AssistantChange): AssistantChange? = when (change) {
    is AssistantChange.CreateNotes -> {
        val created = addNotes(change.drafts)
        AssistantChange.DeleteNotes(created.map { it.noteGuid })
    }
    is AssistantChange.DeleteNotes -> {
        deleteNotes(change.noteGuids)
        null
    }
    is AssistantChange.UpdateNotes -> {
        updateNotes(change.after)
        AssistantChange.UpdateNotes(before = change.after, after = change.before)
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
        val saved = saveMedia(change.media)
        val placeholder = change.media.marker()
        val after = change.after.copy(fields = change.after.fields.map { it.replace(placeholder, change.media.marker(saved)) })
        updateNotes(listOf(after))
        AssistantChange.UpdateNotes(before = listOf(after), after = listOf(change.before))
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
        is AssistantChange.AddMedia -> 1
    }
