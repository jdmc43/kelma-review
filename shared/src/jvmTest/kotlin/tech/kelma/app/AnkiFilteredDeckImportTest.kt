package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Anki's importer puts the cards of a filtered deck in a deck named after it, a recreated filtered
 * deck with scheduling or a normal deck without, and creates no other deck: neither the cards' home
 * decks nor empty decks. Kelma has no filtered decks and rebuilds scheduling from the review history,
 * so it does what Anki does without scheduling and keeps the history. Fixtures: resources/anki.
 */
class AnkiFilteredDeckImportTest {
    @Test
    fun filteredDeckCardsLandWhereAnkiPutsThem() {
        for ((name, reviews) in listOf("current.apkg" to 8, "legacy.apkg" to 8, "current-without-scheduling.apkg" to 0)) {
            val bytes = requireNotNull(javaClass.getResourceAsStream("/anki/$name")).use { it.readBytes() }
            val plan = CollectionInterchangeService(JvmTemporarySqliteFiles())
                .previewImport(InterchangeDocument(name, bytes))

            assertEquals(
                mapOf("Kelma Fixture Filtered" to 4, "Kelma Fixture::Places" to 4),
                plan.cards.groupingBy(ImportedCard::deckName).eachCount(),
                name,
            )
            assertEquals(setOf("Kelma Fixture", "Kelma Fixture Filtered", "Kelma Fixture::Places"), plan.decks, name)
            assertEquals(reviews, plan.reviews.size, name)
        }
    }
}
