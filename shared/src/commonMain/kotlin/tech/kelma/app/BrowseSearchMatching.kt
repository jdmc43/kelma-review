package tech.kelma.app

/** What a search looks at in a card that changes only with its content: rebuilt with Browse's index. */
internal class BrowseSearchContent(
    val cardId: Long,
    val notetypeId: Long,
    val notetype: String,
    val template: Int,
    val templateName: String,
    val deck: String,
    val tags: List<String>,
    val fieldNames: List<String>,
    /** The fields as plain text, as plain words and field searches see them. */
    val fields: List<String>,
    val isLocal: Boolean,
    val createdAtMillis: Long?,
)

/** What a search looks at in a card that changes as it is studied. */
internal class BrowseSearchState(
    val state: BrowseCardState,
    val dueMillis: Long?,
    val flag: Int,
    val waiting: Boolean,
)

internal fun BrowseQuery.matches(card: BrowseSearchContent, now: BrowseSearchState, nowMillis: Long): Boolean =
    when (this) {
        is BrowseQuery.All -> parts.all { it.matches(card, now, nowMillis) }
        is BrowseQuery.AnyOf -> parts.any { it.matches(card, now, nowMillis) }
        is BrowseQuery.Not -> !part.matches(card, now, nowMillis)
        is BrowseQuery.Match -> term.matches(card, now, nowMillis)
    }

private fun BrowseSearchTerm.matches(card: BrowseSearchContent, now: BrowseSearchState, nowMillis: Long): Boolean =
    when (this) {
        is BrowseSearchTerm.Text -> (card.fields + card.deck + card.notetype + card.tags).any(pattern::foundIn)
        is BrowseSearchTerm.Field -> card.fieldNames.indexOfFirst { it.equals(name, ignoreCase = true) }
            .let { index -> index >= 0 && pattern.matchesWhole(card.fields.getOrElse(index) { "" }) }
        is BrowseSearchTerm.Deck -> card.deck.withAncestors().any(pattern::matchesWhole)
        is BrowseSearchTerm.Tag -> pattern?.let { tag -> card.tags.any { it.withAncestors().any(tag::matchesWhole) } }
            ?: card.tags.isEmpty()
        is BrowseSearchTerm.Notetype -> pattern.matchesWhole(card.notetype)
        is BrowseSearchTerm.TemplateNumber -> number == card.template + 1
        is BrowseSearchTerm.TemplateName -> pattern.matchesWhole(card.templateName)
        is BrowseSearchTerm.State -> when (value) {
            "new" -> now.state == BrowseCardState.New
            "learning" -> now.state == BrowseCardState.Learning
            "review" -> now.state == BrowseCardState.Memorizing || now.state == BrowseCardState.Stable
            "memorizing" -> now.state == BrowseCardState.Memorizing
            "stable" -> now.state == BrowseCardState.Stable
            "suspended" -> now.state == BrowseCardState.Suspended
            "due" -> now.state != BrowseCardState.Suspended && (now.dueMillis == null || now.dueMillis <= nowMillis)
            "local" -> card.isLocal
            "waiting" -> now.waiting
            else -> false
        }
        is BrowseSearchTerm.Flag -> now.flag == flag
        is BrowseSearchTerm.CardIds -> card.cardId in ids
        is BrowseSearchTerm.NotetypeIds -> card.notetypeId in ids
        is BrowseSearchTerm.Created -> when (filter) {
            BrowseCreatedFilter.Unknown -> card.createdAtMillis == null
            is BrowseCreatedFilter.Range ->
                card.createdAtMillis != null && card.createdAtMillis >= filter.startMillis &&
                    card.createdAtMillis < filter.endExclusiveMillis
            BrowseCreatedFilter.Invalid -> false
        }
        is BrowseSearchTerm.AddedWithin -> card.createdAtMillis != null &&
            card.createdAtMillis > nowMillis - days * MillisPerDay
        is BrowseSearchTerm.Unsupported -> false
    }

/**
 * The items [search] finds, in their order: Browse's one search, for its index and in memory alike. [content] is null
 * for an item whose card is gone.
 */
internal inline fun <T> List<T>.searchedBy(
    search: BrowseQuery,
    nowMillis: Long,
    content: (T) -> BrowseSearchContent?,
    state: (T) -> BrowseSearchState,
): List<T> = filter { item -> content(item)?.let { search.matches(it, state(item), nowMillis) } == true }

/** `a::b::c`, then `a::b` and `a`: a deck or tag search finds what lies under it too. */
private fun String.withAncestors(): List<String> {
    val parts = split("::")
    return parts.indices.reversed().map { parts.subList(0, it + 1).joinToString("::") }
}

/** What a search sees of every card in [this]: fields as plain text, its template's name; one note type at a time. */
internal fun SyncedCollection.searchContents(): Map<Long, BrowseSearchContent> {
    val layouts = HashMap<Long, Pair<List<String>, List<String>>>()
    return cards.values.mapNotNull { card ->
        val note = notes[card.noteGuid] ?: return@mapNotNull null
        val notetype = notetypes[note.notetypeId]
        val (fieldNames, templateNames) = layouts.getOrPut(note.notetypeId) {
            notetype?.let { NotetypeDraft.of(it) }?.let { draft ->
                draft.fields.map(DraftField::name) to draft.templates.map(DraftTemplate::name)
            } ?: (emptyList<String>() to emptyList())
        }
        card.cardId to BrowseSearchContent(
            cardId = card.cardId,
            notetypeId = note.notetypeId,
            notetype = notetype?.name ?: "Basic",
            template = notetype?.definition?.templatePosition(card.ord) ?: card.ord,
            templateName = templateNames.getOrElse(notetype?.definition?.templatePosition(card.ord) ?: card.ord) {
                templateNames.firstOrNull().orEmpty()
            },
            deck = card.deckName,
            tags = note.tags,
            fieldNames = fieldNames,
            fields = note.fields.map(String::asPlainCardText),
            isLocal = card.cardId < 0,
            createdAtMillis = card.createdAtMillis(),
        )
    }.toMap()
}
