package tech.kelma.app.words

import tech.kelma.app.SyncedCollection

/** What linking a deck's cards to their words did. */
internal data class DeckLinkReport(val linked: Int, val alreadyLinked: Int, val notPlaced: Int)

/** How sure the lexicon must be that a card's field is the word (the Immersion API's import uses the same). */
internal const val DeckLinkSure = 0.85
private const val MaximumWordsInAField = 3

/**
 * Links a deck's notes to the words they teach, as an Anki deck brought in needs (`auto` links): a note's first field
 * that is a word or short phrase the lexicon knows well; notes already linked, and fields it can't place, are left.
 */
internal fun deckLinkOperations(
    collection: SyncedCollection,
    deck: String?,
    language: String,
    net: WordNet,
    data: WordData,
    nowMillis: Long,
    newId: () -> String,
): Pair<List<WordOperation>, DeckLinkReport> {
    val inDeck = collection.cards.values
        .filter { deck == null || it.deckName == deck || it.deckName.startsWith("$deck::") }
        .map { it.noteGuid }.toSet()
    val linked = data.links.map { it.note }.toSet()
    val ignored = data.marks.filter { it.state == WordStage.Ignored.id }.map { it.lemma }.toSet()
    val operations = mutableListOf<WordOperation>()
    var already = 0
    var unplaced = 0
    for (guid in inDeck.sorted()) {
        if (guid in linked) {
            already++
            continue
        }
        val note = collection.notes[guid] ?: continue
        val pick = note.fields.asSequence()
            .map { noteFieldText(it) }
            .filter { it.isNotEmpty() && it.split(' ').size <= MaximumWordsInAField }
            .mapNotNull { text -> net.lookup(text).let { hits -> hits.firstOrNull { it.self } ?: hits.firstOrNull() } }
            .firstOrNull { it.confidence >= DeckLinkSure }
        if (pick == null || pick.id in ignored) {
            unplaced++
            continue
        }
        operations += WordOperation(newId(), "link", language, pick.id, note = guid, how = "auto", at = nowMillis)
    }
    return operations to DeckLinkReport(operations.size, already, unplaced)
}
