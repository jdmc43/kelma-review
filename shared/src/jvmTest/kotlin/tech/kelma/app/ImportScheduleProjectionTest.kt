package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import tech.kelma.db.KelmaDatabase

/**
 * The import recomputes only the schedules it can change. Whatever it leaves behind must be exactly what
 * replaying the whole collection's history would produce.
 */
class ImportScheduleProjectionTest {
    private val day = 86_400_000L
    private val start = 1_735_689_600_000L

    private fun review(reviewId: Long, card: SyncCard, rating: Rating = Rating.Good) = SyncReview(
        reviewId = reviewId,
        sourceCardId = card.cardId,
        noteGuid = card.noteGuid,
        cardOrd = card.ord,
        deckName = card.deckName,
        ease = rating.ordinal + 1,
    )

    private fun schedules(database: KelmaDatabase): Map<Long, List<Any?>> =
        database.kelmaQueries.selectLocalSchedules {
                cardId, phase, due, stability, difficulty, scheduledDays, repetitions, lapses, lastReview, step,
                stabilityFast, _, againsInRun ->
            cardId to listOf(
                phase, due, stability, difficulty, scheduledDays, repetitions, lapses, lastReview, step, stabilityFast,
                againsInRun,
            )
        }.executeAsList().toMap()

    @Test
    fun importLeavesTheSameSchedulesAsAFullReplayWhileTouchingOnlyAffectedCards() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val database = KelmaDatabase(driver)
        val scheduler = CallCountingScheduler()
        val store = PersistentCollectionStore(database, scheduler = scheduler)
        val shared = SyncCard(10L, "shared-1", "Shared")
        val other = SyncCard(20L, "other-1", "Other")
        val untouched = SyncCard(30L, "keep-1", "Keep")
        val cards = listOf(shared, other, untouched)
        val history = cards.flatMapIndexed { index, card ->
            listOf(review(start + index, card), review(start + 3 * day + index, card), review(start + 9 * day + index, card))
        }
        store.replaceCollection(
            SyncedCollection(
                notes = cards.associate {
                    it.noteGuid to SyncNote(it.noteGuid, NotetypeCatalog.BasicId, listOf("q ${it.noteGuid}", "a"))
                },
                cards = cards.associateBy(SyncCard::cardId),
                reviews = history.associateBy(SyncReview::reviewId),
                deckNames = setOf("Shared", "Other", "Keep"),
            ),
        )
        val before = schedules(database)
        scheduler.cardIds.clear()

        val report = store.importCollection(
            CollectionImportPlan(
                sourceName = "mixed.apkg",
                decks = setOf("Shared", "Fresh", "Other"),
                notetypes = emptyList(),
                notes = listOf(
                    ImportedNote(1, "shared-1", NotetypeCatalog.BasicId, listOf("q shared-1", "a"), emptyList()),
                    ImportedNote(2, "fresh-1", NotetypeCatalog.BasicId, listOf("new question", "new answer"), emptyList()),
                ),
                cards = listOf(ImportedCard(100, 1, "Shared", 0), ImportedCard(200, 2, "Fresh", 0)),
                reviews = listOf(
                    ImportedReview(start + 20 * day, 100, Rating.Again, 1_000),
                    ImportedReview(start + 21 * day, 200, Rating.Good, 1_000),
                    ImportedReview(start + 23 * day, 200, Rating.Easy, 1_000),
                ),
                media = emptyList(),
                deckOptions = mapOf(
                    "Other" to ImportedDeckOptions(77, "Strict", DeckOptions(desiredRetention = 0.97)),
                ),
            ),
            start + 30 * day,
        )
        val afterImport = schedules(database)
        val replayedDuringImport = scheduler.cardIds.toSet()

        LocalScheduleProjection(database.kelmaQueries, Json { ignoreUnknownKeys = true }, scheduler).rebuild()
        val afterFullReplay = schedules(database)

        assertEquals(1, report.addedNotes)
        assertEquals(3, report.addedReviews)
        assertEquals(afterFullReplay, afterImport)
        assertNotEquals(before.getValue(other.cardId), afterImport.getValue(other.cardId), "new deck options apply")
        assertNotEquals(before.getValue(shared.cardId), afterImport.getValue(shared.cardId), "imported review applies")
        assertEquals(before.getValue(untouched.cardId), afterImport.getValue(untouched.cardId))
        val importedCardIds = afterImport.keys - before.keys
        assertEquals(setOf(shared.cardId, other.cardId) + importedCardIds, replayedDuringImport)
        assertTrue(untouched.cardId !in replayedDuringImport, "a card the import cannot affect was replayed")
        driver.close()
    }

    @Test
    fun changedDeckOptionsListsAddedRemovedAndEditedDecks() {
        val before = mapOf("Same" to DeckOptions(), "Edited" to DeckOptions(), "Removed" to DeckOptions())
        val after = mapOf("Same" to DeckOptions(), "Edited" to DeckOptions(desiredRetention = 0.95), "Added" to DeckOptions())
        assertEquals(setOf("Edited", "Removed", "Added"), changedDeckOptions(before, after))
    }

    @Test
    fun filteredReviewLoadKeepsOnlyTheRequestedCards() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val database = KelmaDatabase(driver)
        val wanted = SyncCard(1L, "wanted", "Deck")
        val renamed = SyncCard(2L, "renamed", "Deck")
        val ignored = SyncCard(3L, "ignored", "Deck")
        val reviews = listOf(review(10, wanted), review(11, ignored), review(12, renamed).copy(noteGuid = "old-guid"))
        PersistentCollectionStore(database).replaceCollection(
            SyncedCollection(
                cards = listOf(wanted, renamed, ignored).associateBy(SyncCard::cardId),
                reviews = reviews.associateBy(SyncReview::reviewId),
            ),
        )
        val changes = ScheduleProjectionChanges.of(listOf(wanted, renamed))

        val loaded = loadDownloadedReviews(database.kelmaQueries, changes::mayInclude)

        assertEquals(setOf(10L, 12L), loaded.keys)
        assertEquals(reviews.first(), loaded.getValue(10L))
        assertEquals(3, loadDownloadedReviews(database.kelmaQueries).size)
        driver.close()
    }
}

private class CallCountingScheduler(private val delegate: SchedulingEngine = FsrsScheduler) : SchedulingEngine by delegate {
    val cardIds = mutableListOf<Long>()

    override fun review(
        card: SyncCard,
        previous: LocalCardSchedule?,
        rating: Rating,
        reviewedAtMillis: Long,
        serverLastReviewAtMillis: Long?,
        options: DeckOptions,
    ): LocalCardSchedule {
        cardIds += card.cardId
        return delegate.review(card, previous, rating, reviewedAtMillis, serverLastReviewAtMillis, options)
    }
}
