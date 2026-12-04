package tech.kelma.app

/**
 * The review frontier of the displayed collection: its card links, each card's latest rating (from its local
 * schedule), suspension, and each card's deck switch. Only link endpoints are looked at, so a collection without
 * links costs nothing.
 */
internal fun SyncedCollection.frontier(
    links: Set<CardLink>,
    schedules: Map<Long, LocalCardSchedule>,
    deckOptions: Map<String, DeckOptions>,
): ReviewFrontier {
    if (links.isEmpty()) return ReviewFrontier.Empty
    val endpoints = links.flatMapTo(mutableSetOf()) { listOf(it.prerequisite, it.dependent) }
    val switches = mutableMapOf<String, Boolean>()
    val states = cards.values.mapNotNull { card ->
        val key = card.cardKey
        if (key !in endpoints || card.noteGuid !in notes) return@mapNotNull null
        key to FrontierCard(
            answer = schedules[card.cardId]?.lastRating.frontierAnswer(),
            suspended = card.studyState == CardStudyState.Suspended,
            deckOn = switches.getOrPut(card.deckName) {
                effectiveDeckOptions(card.deckName, deckOptions).usePrerequisites
            },
        )
    }.toMap()
    return ReviewFrontier.compute(links, states)
}

/** The ids of the cards that wait, for the queue builder. */
internal fun SyncedCollection.waitingCardIds(frontier: ReviewFrontier): Set<Long> =
    if (frontier.waiting.isEmpty()) {
        emptySet()
    } else {
        cards.values.mapNotNullTo(mutableSetOf()) { card -> card.cardId.takeIf { frontier.isWaiting(card.cardKey) } }
    }

internal val SyncCard.cardKey: CardKey
    get() = CardKey(noteGuid, ord)

private fun Rating?.frontierAnswer(): FrontierAnswer = when (this) {
    null -> FrontierAnswer.None
    Rating.Again -> FrontierAnswer.Again
    else -> FrontierAnswer.Pass
}
