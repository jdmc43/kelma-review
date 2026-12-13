package tech.kelma.app

/**
 * Browse's selected cards: the one it shows ([focused]) and any others chosen with ⌘/Ctrl- or Shift-click. A
 * plain click (or ↑/↓) selects one card; ⌘/Ctrl-click adds or removes one; Shift-click selects the rows from
 * [anchor] (the last card clicked without Shift) to the one clicked.
 */
internal data class BrowseSelection(
    val focused: Long? = null,
    val others: Set<Long> = emptySet(),
    val anchor: Long? = focused,
) {
    private val all: Set<Long> get() = others + listOfNotNull(focused)

    val count: Int get() = all.size

    operator fun contains(cardId: Long): Boolean = cardId in all

    /** Every selected card, the shown one first, the others in [order] (Browse's rows). */
    fun cards(order: List<Long>): List<Long> = listOfNotNull(focused) + order.filter { it in others }

    /** [cardId] added (and shown), or taken out when it was selected. */
    fun toggled(cardId: Long): BrowseSelection {
        if (cardId !in all) return BrowseSelection(cardId, all, anchor = cardId)
        val rest = all - cardId
        val shown = if (focused == cardId) rest.firstOrNull() else focused
        return BrowseSelection(shown, rest - setOfNotNull(shown), anchor = cardId)
    }

    /** The rows of [order] from [anchor] to [cardId], showing [cardId]. */
    fun ranged(cardId: Long, order: List<Long>): BrowseSelection {
        val from = order.indexOf(anchor ?: cardId)
        val to = order.indexOf(cardId)
        if (from < 0 || to < 0) return BrowseSelection(cardId)
        val range = order.subList(minOf(from, to), maxOf(from, to) + 1).toSet()
        return BrowseSelection(cardId, range - cardId, anchor = anchor)
    }

    companion object {
        /** [cards] selected as a plugin asks: the first shown, the rest with it. */
        fun of(cards: List<Long>): BrowseSelection {
            val shown = cards.firstOrNull()
            return BrowseSelection(shown, cards.toSet() - setOfNotNull(shown))
        }
    }
}
