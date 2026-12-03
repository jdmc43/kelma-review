package tech.kelma.app.assistant

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import tech.kelma.app.CardKey
import tech.kelma.app.CardLink
import tech.kelma.app.CardPrerequisites
import tech.kelma.app.MaximumPrerequisitesPerCard
import tech.kelma.app.SyncCard
import tech.kelma.app.cardKey
import tech.kelma.app.label
import tech.kelma.app.leadsFrom

private const val MaxLinksPerProposal = 500

/** Card prerequisites of the snapshot, or of [links] instead (to show what a proposal would do). */
internal fun AssistantResolver.prerequisites(links: Set<CardLink> = snapshot.cardLinks) =
    CardPrerequisites(snapshot.collection, links, snapshot.schedules, snapshot.deckOptions)

/** link_cards: links (or unlinks) every prerequisite to every dependent, previewed with its effect. */
internal fun AssistantResolver.proposeLinkCards(arguments: JsonObject): AssistantProposalDraft {
    val linked = when (arguments.requireString("action")) {
        "link" -> true
        "unlink" -> false
        else -> toolError("`action` is link or unlink")
    }
    val prerequisites = linkCards(arguments, "prerequisites")
    val dependents = linkCards(arguments, "dependents")
    val pairs = prerequisites.flatMap { p -> dependents.map { d -> CardLink(p.cardKey, d.cardKey) } }
        .filter { it.prerequisite != it.dependent }
        .distinct()
    if (pairs.size > MaxLinksPerProposal) {
        toolError("That is ${pairs.size} links; at most $MaxLinksPerProposal at a time")
    }
    val current = snapshot.cardLinks
    val changing = pairs.filter { (it in current) != linked }
    if (changing.isEmpty()) {
        toolError("Nothing would change: those cards are ${if (linked) "already linked" else "not linked"}")
    }
    if (linked) checkNoLoops(current, changing.map { it.prerequisite to it.dependent })
    val after = prerequisites(if (linked) current + changing else current - changing.toSet())
    val names = prerequisites()
    fun front(key: CardKey) = snapshot.collection.cards.values.firstOrNull { it.cardKey == key }
        ?.let { names.view(it.cardId)?.card?.front } ?: "a card"
    val rows = changing.map { link ->
        val verb = if (linked) "needs" else "no longer needs"
        AssistantDiffRow(front(link.dependent), null, "$verb ${front(link.prerequisite)}")
    }
    val effects = dependents.mapNotNull { card ->
        val waiting = after.view(card.cardId)?.waitingFor.orEmpty()
        val front = after.view(card.cardId)?.card?.front ?: return@mapNotNull null
        if (waiting.isEmpty()) {
            "$front won't wait for prerequisites."
        } else {
            "$front will wait until these are answered correctly: " +
                waiting.joinToString(", ") { (blocker, reason) -> "${blocker.front} (${reason.label})" }
        }
    }
    val title = if (linked) "Link ${changing.size.plural("prerequisite")}" else "Remove ${changing.size.plural("link")}"
    return AssistantProposalDraft(
        AssistantChange.SetCardLinks(changing, linked),
        AssistantPreview(title, effects.take(10), listOf(AssistantDiff("Prerequisites", rows.take(60)))),
        buildJsonObject {
            put("links", changing.size)
            put("effect", effects.take(5).joinToString(" ").truncated(600))
        },
    )
}

/**
 * create_notes' optional `prerequisite_of` and `requires` for each note: card ids, or "new:N" for every card
 * of note N in the same call (counting from 1).
 */
internal fun AssistantResolver.draftLinks(notes: List<JsonObject>): List<DraftLink> {
    fun ref(value: String, self: Int): DraftCardRef {
        val trimmed = value.trim()
        if (trimmed.startsWith("new:")) {
            val number = trimmed.removePrefix("new:").toIntOrNull()
            if (number == null || number !in 1..notes.size) {
                toolError("\"$trimmed\": new:N counts notes 1 to ${notes.size}")
            }
            if (number - 1 == self) toolError("Note ${self + 1} can't be its own prerequisite")
            return DraftCardRef.NewNote(number - 1)
        }
        val card = trimmed.toLongOrNull()?.let(snapshot.collection.cards::get)
            ?: toolError("No card with id $trimmed (card ids come from tool results; new:N names a note of this call)")
        return DraftCardRef.Existing(card.cardKey)
    }
    val links = notes.flatMapIndexed { index, note ->
        note.stringList("prerequisite_of", 20).map { DraftLink(DraftCardRef.NewNote(index), ref(it, index)) } +
            note.stringList("requires", 20).map { DraftLink(ref(it, index), DraftCardRef.NewNote(index)) }
    }.distinct()
    fun node(ref: DraftCardRef) = when (ref) {
        is DraftCardRef.Existing -> ref.key
        is DraftCardRef.NewNote -> CardKey("new:${ref.index + 1}", -1)
    }
    checkNoLoops(snapshot.cardLinks, links.map { node(it.prerequisite) to node(it.dependent) })
    return links
}

/** Preview rows for a proposal's links ("New note 2 → needed before: Draw an amino acid"). */
internal fun AssistantResolver.draftLinkRows(links: List<DraftLink>): List<AssistantDiffRow> {
    val names = prerequisites()
    fun name(ref: DraftCardRef) = when (ref) {
        is DraftCardRef.NewNote -> "New note ${ref.index + 1}"
        is DraftCardRef.Existing -> snapshot.collection.cards.values.firstOrNull { it.cardKey == ref.key }
            ?.let { names.view(it.cardId)?.card?.front } ?: "a card"
    }
    return links.map { AssistantDiffRow(name(it.dependent), null, "needs ${name(it.prerequisite)}") }
}

private fun AssistantResolver.linkCards(arguments: JsonObject, name: String): List<SyncCard> {
    val ids = arguments.stringList(name, MaximumPrerequisitesPerCard)
    if (ids.isEmpty()) toolError("`$name` is empty")
    return ids.map { id ->
        id.trim().toLongOrNull()?.let(snapshot.collection.cards::get) ?: toolError("No card with id $id")
    }
}

/** Refuses links that would make a loop (cards that build on each other), as the app and KelmaSync do. */
private fun checkNoLoops(current: Set<CardLink>, added: List<Pair<CardKey, CardKey>>) {
    val graph = current.toMutableSet()
    added.forEach { (prerequisite, dependent) ->
        if (prerequisite == dependent || graph.leadsFrom(dependent, prerequisite)) {
            toolError("That would make a loop: those cards would build on each other")
        }
        graph += CardLink(prerequisite, dependent)
    }
}
