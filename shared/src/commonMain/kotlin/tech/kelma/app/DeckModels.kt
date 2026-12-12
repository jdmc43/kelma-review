package tech.kelma.app

data class DeckSummary(
    val id: String,
    val name: String,
    val cards: List<ReviewCard>,
    val newCount: Int,
    val learningCount: Int,
    val dueCount: Int,
    val pendingChanges: PendingDeckChanges = PendingDeckChanges(),
    val queueLoaded: Boolean = true,
    /** Cards that would be due or new now but wait for their prerequisites. */
    val waitingCount: Int = 0,
    /** With a loaded queue: the deck's cards that wait for their prerequisites (the reviewer follows them). */
    val waitingCardIds: Set<Long> = emptySet(),
    /** All the deck's cards (with its subdecks') by stage, due or not. */
    val stages: CardStageCounts = CardStageCounts(),
    /** Today's cards (the counts above) by stage: the new ones are unreviewed, the due ones memorizing or stable. */
    val today: CardStageCounts = CardStageCounts(),
) {
    /** The cards left to study today: new, in their review steps, and due. */
    val toStudy: Int get() = newCount + learningCount + dueCount
}

internal fun aggregatePendingDeckChanges(
    vararg sources: Map<String, PendingDeckChanges>,
): Map<String, PendingDeckChanges> = buildMap {
    sources.forEach { source ->
        source.forEach { (deckName, changes) ->
            deckHierarchyNames(deckName).forEach { parentName ->
                put(parentName, get(parentName)?.mergedWith(changes) ?: changes)
            }
        }
    }
}
