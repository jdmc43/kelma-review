package tech.kelma.app

/** How a card in a prerequisite view stands (the legend of the prerequisite graph). */
internal enum class PrerequisiteCardState(val label: String) {
    New("New"),
    Passed("Passed"),
    Failed("Failed"),
    Waiting("Waiting"),
    Suspended("Suspended"),
    Missing("Not in this collection"),
}

/** One card as prerequisite views show it. */
internal data class PrerequisiteCard(
    val key: CardKey,
    val cardId: Long?,
    val front: String,
    val deckName: String,
    val state: PrerequisiteCardState,
)

/** A card's prerequisites ("needs"), the cards it unlocks, and why it waits (if it does). */
internal data class CardPrerequisitesView(
    val card: PrerequisiteCard,
    val needs: List<PrerequisiteCard>,
    val unlocks: List<PrerequisiteCard>,
    val waitingFor: List<Pair<PrerequisiteCard, BlockReason>>,
)

/** A neighbourhood of linked cards laid out in layers: prerequisites below, the cards they unlock above. */
internal data class PrerequisiteGraph(
    val nodes: List<PrerequisiteGraphNode>,
    val edges: List<CardLink>,
    val layerCount: Int,
)

internal data class PrerequisiteGraphNode(
    val card: PrerequisiteCard,
    val layer: Int,
    val position: Int,
    val focus: Boolean,
)

/**
 * Card prerequisites of one collection state, for the UI: views of a card's links, the neighbourhood graph,
 * the card picker's search and why a card waits. Computed from the same frontier the queue uses.
 */
internal class CardPrerequisites(
    private val collection: SyncedCollection,
    val links: Set<CardLink>,
    private val schedules: Map<Long, LocalCardSchedule>,
    deckOptions: Map<String, DeckOptions>,
) {
    val frontier: ReviewFrontier = collection.frontier(links, schedules, deckOptions)
    private val cardsByKey: Map<CardKey, SyncCard> by lazy {
        collection.cards.values.filter { it.noteGuid in collection.notes }.associateBy { it.cardKey }
    }
    private val cardsPerNote: Map<String, Int> by lazy {
        cardsByKey.keys.groupingBy(CardKey::noteGuid).eachCount()
    }
    private val prerequisitesOf by lazy { links.groupBy(CardLink::dependent, CardLink::prerequisite) }
    private val dependentsOf by lazy { links.groupBy(CardLink::prerequisite, CardLink::dependent) }

    val waitingCardIds: Set<Long> by lazy {
        frontier.waiting.keys.mapNotNullTo(mutableSetOf()) { cardsByKey[it]?.cardId }
    }

    fun view(cardId: Long): CardPrerequisitesView? {
        val key = collection.cards[cardId]?.cardKey ?: return null
        return CardPrerequisitesView(
            card = card(key),
            needs = prerequisitesOf[key].orEmpty().sorted().map(::card),
            unlocks = dependentsOf[key].orEmpty().sorted().map(::card),
            waitingFor = frontier.waiting[key].orEmpty().map { card(it.card) to it.reason },
        )
    }

    /** "Waiting for: …" for card info and Browse, or null when the card doesn't wait. */
    fun waitingLabel(cardId: Long): String? {
        val waitingFor = view(cardId)?.waitingFor?.takeIf(List<*>::isNotEmpty) ?: return null
        return waitingFor.joinToString(" · ") { (card, reason) -> "${card.front} (${reason.label})" }
    }

    /** Cards to link, by their front's text (all words must match), without [excluding]. */
    fun search(query: String, excluding: CardKey, limit: Int = 20): List<PrerequisiteCard> {
        val words = query.lowercase().split(Regex("\\s+")).filter(String::isNotBlank)
        if (words.isEmpty()) return emptyList()
        return cardsByKey.values.asSequence()
            .filter { it.cardKey != excluding }
            .map { it to front(it) }
            .filter { (_, text) -> text.lowercase().let { lower -> words.all(lower::contains) } }
            .take(limit)
            .map { (card, _) -> card(card.cardKey) }
            .toList()
    }

    /** The card's neighbourhood ([depth] links each way), in layers ordered to keep links short. */
    fun graph(cardId: Long, depth: Int = 2): PrerequisiteGraph? {
        val focus = collection.cards[cardId]?.cardKey ?: return null
        val reached = linkedSetOf(focus)
        listOf(prerequisitesOf, dependentsOf).forEach { neighbours ->
            var frontierKeys = setOf(focus)
            repeat(depth) {
                frontierKeys = frontierKeys.flatMap { neighbours[it].orEmpty() }
                    .filterTo(mutableSetOf()) { reached.add(it) }
            }
        }
        val edges = links.filter {
            it.prerequisite in reached && it.dependent in reached && it.prerequisite != it.dependent
        }
        val layers = graphLayers(reached, edges)
        val byLayer = reached.groupBy { layers.getValue(it) }.entries.sortedBy { it.key }
        val order = mutableMapOf<CardKey, Int>()
        val nodes = byLayer.flatMap { (layer, keys) ->
            // Barycentre of each card's prerequisites one layer down keeps links short.
            val sorted = keys.sortedWith(
                compareBy<CardKey> { key ->
                    edges.filter { it.dependent == key }.mapNotNull { order[it.prerequisite] }.average()
                        .takeUnless(Double::isNaN) ?: Double.MAX_VALUE
                }.thenBy { it },
            )
            sorted.mapIndexed { position, key ->
                order[key] = position
                PrerequisiteGraphNode(card(key), layer, position, key == focus)
            }
        }
        return PrerequisiteGraph(nodes, edges, byLayer.size)
    }

    private fun card(key: CardKey): PrerequisiteCard {
        val card = cardsByKey[key]
            ?: return PrerequisiteCard(key, null, "Deleted card", "", PrerequisiteCardState.Missing)
        val state = when {
            card.studyState == CardStudyState.Suspended -> PrerequisiteCardState.Suspended
            frontier.isWaiting(key) -> PrerequisiteCardState.Waiting
            else -> when (schedules[card.cardId]?.lastRating) {
                null -> PrerequisiteCardState.New
                Rating.Again -> PrerequisiteCardState.Failed
                else -> PrerequisiteCardState.Passed
            }
        }
        return PrerequisiteCard(key, card.cardId, front(card), card.deckName, state)
    }

    private fun front(card: SyncCard): String {
        val note = collection.notes[card.noteGuid]
        val text = note?.fields?.firstOrNull().orEmpty().plainCardText()
        val template = if ((cardsPerNote[card.noteGuid] ?: 1) > 1) " · card ${card.ord + 1}" else ""
        return text.ifBlank { "Card ${card.ord + 1}" }.take(80) + template
    }
}

internal val BlockReason.label: String
    get() = when (this) {
        BlockReason.New -> "not studied yet"
        BlockReason.Again -> "last answer ${Rating.Again.label}"
        BlockReason.Waiting -> "waiting itself"
    }

/** Longest-path layers over the links (ignoring any loop): a card sits above all its prerequisites. */
private fun graphLayers(keys: Set<CardKey>, edges: List<CardLink>): Map<CardKey, Int> {
    val layer = keys.associateWithTo(mutableMapOf()) { 0 }
    repeat(keys.size) {
        var changed = false
        edges.forEach { edge ->
            val wanted = layer.getValue(edge.prerequisite) + 1
            if (wanted > layer.getValue(edge.dependent) && wanted < keys.size) {
                layer[edge.dependent] = wanted
                changed = true
            }
        }
        if (!changed) return layer.compacted()
    }
    return layer.compacted()
}

private fun Map<CardKey, Int>.compacted(): Map<CardKey, Int> {
    val used = values.distinct().sorted()
    return mapValues { (_, value) -> used.indexOf(value) }
}

private fun String.plainCardText(): String =
    replace(Regex("<[^>]*>"), " ").replace("&nbsp;", " ").replace(Regex("\\s+"), " ").trim()
