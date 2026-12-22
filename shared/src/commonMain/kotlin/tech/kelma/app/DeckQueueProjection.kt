package tech.kelma.app

// Deck summaries and queues from a collection: the canonical queue builder (ReviewQueueOrdering.kt) per deck,
// after suspended, buried and waiting cards (ReviewFrontier.kt) are left out.

fun SyncedCollection.asDecks(
    localSchedules: Map<Long, LocalCardSchedule> = emptyMap(),
    nowMillis: Long = currentEpochMillis(),
    deckOptions: Map<String, DeckOptions> = emptyMap(),
    studiedTodayByDeck: Map<String, DeckStudyCounts> = emptyMap(),
    studiedCardOrdsByNoteToday: Map<String, Set<Int>> = emptyMap(),
    buriedCardIds: Set<Long> = emptySet(),
    buriedNoteGuids: Set<String> = emptySet(),
    dueDateOverrides: Map<Long, Long> = emptyMap(),
    studyDayPolicy: AccountStudyDayPolicy = AccountStudyDayPolicy(dayStartHour = 0),
    waitingCardIds: Set<Long> = emptySet(),
): List<DeckSummary> = projectDecks(
    localSchedules,
    nowMillis,
    deckOptions,
    studiedTodayByDeck,
    studiedCardOrdsByNoteToday,
    buriedCardIds,
    buriedNoteGuids,
    dueDateOverrides,
    studyDayPolicy,
    waitingCardIds,
    loadQueues = true,
)

internal fun SyncedCollection.asDeckList(
    localSchedules: Map<Long, LocalCardSchedule> = emptyMap(),
    nowMillis: Long = currentEpochMillis(),
    deckOptions: Map<String, DeckOptions> = emptyMap(),
    studiedTodayByDeck: Map<String, DeckStudyCounts> = emptyMap(),
    studiedCardOrdsByNoteToday: Map<String, Set<Int>> = emptyMap(),
    buriedCardIds: Set<Long> = emptySet(),
    buriedNoteGuids: Set<String> = emptySet(),
    dueDateOverrides: Map<Long, Long> = emptyMap(),
    studyDayPolicy: AccountStudyDayPolicy = AccountStudyDayPolicy(dayStartHour = 0),
    waitingCardIds: Set<Long> = emptySet(),
): List<DeckSummary> = projectDecks(
    localSchedules,
    nowMillis,
    deckOptions,
    studiedTodayByDeck,
    studiedCardOrdsByNoteToday,
    buriedCardIds,
    buriedNoteGuids,
    dueDateOverrides,
    studyDayPolicy,
    waitingCardIds,
    loadQueues = false,
)

private fun SyncedCollection.projectDecks(
    localSchedules: Map<Long, LocalCardSchedule>,
    nowMillis: Long,
    deckOptions: Map<String, DeckOptions>,
    studiedTodayByDeck: Map<String, DeckStudyCounts>,
    studiedCardOrdsByNoteToday: Map<String, Set<Int>>,
    buriedCardIds: Set<Long>,
    buriedNoteGuids: Set<String>,
    dueDateOverrides: Map<Long, Long>,
    studyDayPolicy: AccountStudyDayPolicy,
    waitingCardIds: Set<Long>,
    loadQueues: Boolean,
): List<DeckSummary> {
    val allCards = cards.values.toList()
    val knownDecks = (deckNames + deckRecords.keys + allCards.map(SyncCard::deckName))
        .flatMap(::deckHierarchyNames)
        .toSet()
    return knownDecks.sortedWith(DeckNameOrder).map { name ->
        projectDeckCards(
            name = name,
            deckCards = allCards.filter { it.deckName.isDeckOrDescendantOf(name) },
            localSchedules = localSchedules,
            nowMillis = nowMillis,
            deckOptions = deckOptions,
            studiedTodayByDeck = studiedTodayByDeck,
            studiedCardOrdsByNoteToday = studiedCardOrdsByNoteToday,
            buriedCardIds = buriedCardIds,
            buriedNoteGuids = buriedNoteGuids,
            dueDateOverrides = dueDateOverrides,
            studyDayPolicy = studyDayPolicy,
            waitingCardIds = waitingCardIds,
            loadQueue = loadQueues,
        )
    }
}

internal fun SyncedCollection.projectDeckCards(
    name: String,
    deckCards: List<SyncCard>,
    localSchedules: Map<Long, LocalCardSchedule>,
    nowMillis: Long,
    deckOptions: Map<String, DeckOptions>,
    studiedTodayByDeck: Map<String, DeckStudyCounts>,
    studiedCardOrdsByNoteToday: Map<String, Set<Int>>,
    buriedCardIds: Set<Long>,
    buriedNoteGuids: Set<String>,
    dueDateOverrides: Map<Long, Long>,
    studyDayPolicy: AccountStudyDayPolicy,
    loadQueue: Boolean,
    waitingCardIds: Set<Long> = emptySet(),
): DeckSummary {
    val options = effectiveDeckOptions(name, deckOptions)
    val studiable = deckCards.filter {
        notes.containsKey(it.noteGuid) &&
            it.studyState == CardStudyState.Active &&
            it.cardId !in buriedCardIds &&
            it.noteGuid !in buriedNoteGuids
    }
    // Cards waiting for their prerequisites (ReviewFrontier.kt) are not admitted at all: they use no limits.
    val (waiting, eligibleCards) = studiable.partition { it.cardId in waitingCardIds }
    val dueCards = buildDeckQueue(
        cards = eligibleCards,
        localSchedules = localSchedules,
        options = options,
        remainingNew = options.newCardsPerDay,
        remainingReviews = options.maximumReviewsPerDay,
        nowMillis = nowMillis,
        dailyLimitPlan = dailyLimitPlan(name, eligibleCards, deckOptions, studiedTodayByDeck),
        studiedCardOrdsByNoteToday = studiedCardOrdsByNoteToday,
        dueDateOverrides = dueDateOverrides,
        studyDayPolicy = studyDayPolicy,
    )
    val newCount = dueCards.count { it.cardId !in localSchedules }
    val learningCount = dueCards.count { card ->
        localSchedules[card.cardId]?.phase in setOf(ReviewPhase.Learning, ReviewPhase.Relearning)
    }
    return DeckSummary(
        id = name,
        name = name,
        cards = if (loadQueue) dueCards.mapNotNull { reviewCard(it.cardId) } else emptyList(),
        newCount = newCount,
        learningCount = learningCount,
        dueCount = (dueCards.size - newCount - learningCount).coerceAtLeast(0),
        queueLoaded = loadQueue,
        waitingCount = waiting.count { card ->
            val dueAt = dueDateOverrides[card.cardId] ?: localSchedules[card.cardId]?.dueAtMillis
            dueAt == null || dueAt <= nowMillis
        },
        waitingCardIds = if (loadQueue) waiting.mapTo(mutableSetOf(), SyncCard::cardId) else emptySet(),
        stages = cardStageCounts(deckCards.filter { notes.containsKey(it.noteGuid) }, localSchedules),
        today = cardStageCounts(dueCards, localSchedules),
    )
}

internal fun SyncedCollection.asDeck(
    name: String,
    localSchedules: Map<Long, LocalCardSchedule> = emptyMap(),
    nowMillis: Long = currentEpochMillis(),
    deckOptions: Map<String, DeckOptions> = emptyMap(),
    studiedTodayByDeck: Map<String, DeckStudyCounts> = emptyMap(),
    studiedCardOrdsByNoteToday: Map<String, Set<Int>> = emptyMap(),
    buriedCardIds: Set<Long> = emptySet(),
    buriedNoteGuids: Set<String> = emptySet(),
    dueDateOverrides: Map<Long, Long> = emptyMap(),
    studyDayPolicy: AccountStudyDayPolicy = AccountStudyDayPolicy(dayStartHour = 0),
    waitingCardIds: Set<Long> = emptySet(),
): DeckSummary? {
    val scopedCards = cards.values.filter { it.deckName.isDeckOrDescendantOf(name) }
    val knownDeck = name in deckNames || name in deckRecords || scopedCards.isNotEmpty()
    if (!knownDeck) return null
    return projectDeckCards(
        name = name,
        deckCards = scopedCards,
        localSchedules = localSchedules,
        nowMillis = nowMillis,
        deckOptions = deckOptions,
        studiedTodayByDeck = studiedTodayByDeck,
        studiedCardOrdsByNoteToday = studiedCardOrdsByNoteToday,
        buriedCardIds = buriedCardIds,
        buriedNoteGuids = buriedNoteGuids,
        dueDateOverrides = dueDateOverrides,
        studyDayPolicy = studyDayPolicy,
        loadQueue = true,
        waitingCardIds = waitingCardIds,
    )
}

/** Deck by deck along their paths: German's subdecks come before German 101, whose name a ':' would sort after. */
internal val DeckNameOrder: Comparator<String> = Comparator { left, right ->
    val a = left.split("::")
    val b = right.split("::")
    a.zip(b).firstNotNullOfOrNull { (one, other) -> String.CASE_INSENSITIVE_ORDER.compare(one, other).takeIf { it != 0 } }
        ?: (a.size - b.size).takeIf { it != 0 } ?: left.compareTo(right)
}
