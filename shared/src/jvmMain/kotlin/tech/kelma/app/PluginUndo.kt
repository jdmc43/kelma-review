package tech.kelma.app

import tech.kelma.app.assistant.AssistantChange
import tech.kelma.app.assistant.apply

/**
 * A plugin's Undo. Its changes that can be undone are kept newest last, each with the change that undoes it (the
 * inverses the assistant's Undo applies, AssistantChanges.kt); one that can't be undone (a deletion, an import)
 * clears them, as the earlier ones may no longer fit. Answers come from the collection's own history: an answer
 * given since [startedAtMillis], by the plugin or in the reviewer, is undone as the reviewer's Undo does.
 */
internal class PluginUndo(private val startedAtMillis: Long) {
    private data class Step(val label: String, val inverse: AssistantChange, val atMillis: Long)

    private val steps = ArrayDeque<Step>()

    /** After a change that [inverse] undoes. */
    @Synchronized
    fun record(label: String, inverse: AssistantChange, atMillis: Long) {
        steps.addLast(Step(label, inverse, atMillis))
        while (steps.size > MaxSteps) steps.removeAt(0)
    }

    /** After a change that can't be undone: what came before it can't be either. */
    @Synchronized
    fun clear() = steps.clear()

    /** Undoes the newest change or answer; what it was, or null when there's nothing to undo. */
    suspend fun undo(access: CollectionAccess): String? {
        val step = synchronized(this) { steps.lastOrNull() }
        val answer = newestAnswer(access)
        if (answer != null && (step == null || answer.second > step.atMillis)) {
            return "Answer".takeIf { access.undoLastAnswer(answer.first) }
        }
        step ?: return null
        access.apply(step.inverse)
        synchronized(this) { steps.remove(step) }
        return step.label
    }

    /** The deck and time of the newest answer since this plugin started, if any. */
    private suspend fun newestAnswer(access: CollectionAccess): Pair<String, Long>? {
        val review = access.reviews().filter { it.reviewedAtMillis >= startedAtMillis }
            .maxByOrNull(CollectionReview::reviewedAtMillis) ?: return null
        val card = access.snapshot().collection.cards.values
            .firstOrNull { it.noteGuid == review.noteGuid && it.ord == review.cardOrd } ?: return null
        return card.deckName to review.reviewedAtMillis
    }

    private companion object {
        const val MaxSteps = 50
    }
}
