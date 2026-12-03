package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import tech.kelma.db.KelmaDatabase

/** Deleting a deck keeps its review history, as in Anki: the cards go, their reviews stay and sync. */
class DeckDeletionHistoryTest {
    @Test
    fun deletingALocalDeckKeepsItsReviewsWithoutMakingThemUndoable() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = PersistentCollectionStore(KelmaDatabase(driver))
        store.createLocalDeck("Study", nowMillis = 1_000L)
        val card = store.addLocalNote(AddNoteDraft("Study", "laufen", "to run"), 2_000L, noteGuid = "deleted-deck")
            .content.cards.values.single()
        store.recordReview(card, Rating.Good, reviewedAtMillis = 3_000L)

        store.deleteLocalDeck("Study", nowMillis = 4_000L)

        assertEquals(listOf("deleted-deck"), store.prepareSyncUpload().reviews.map(ReviewPushBody::noteGuid))
        assertNull(store.loadLocalReviews(5_000L).lastReviewDeck)
        assertNull(store.undoLastReview("Study", nowMillis = 5_000L))

        // A new deck with the same name undoes only its own reviews.
        store.createLocalDeck("Study", nowMillis = 6_000L)
        val newCard = store.addLocalNote(AddNoteDraft("Study", "gehen", "to walk"), 6_000L, noteGuid = "new-deck")
            .content.cards.values.single()
        store.recordReview(newCard, Rating.Good, reviewedAtMillis = 7_000L)
        assertEquals(newCard.cardId, store.undoLastReview("Study", nowMillis = 8_000L)?.cardId)
        assertNull(store.undoLastReview("Study", nowMillis = 8_000L))
        assertEquals(listOf("deleted-deck"), store.prepareSyncUpload().reviews.map(ReviewPushBody::noteGuid))
        driver.close()
    }

    @Test
    fun deletingADownloadedDeckKeepsItsSyncedAndPendingReviews() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = PersistentCollectionStore(KelmaDatabase(driver))
        val card = SyncCard(42, "note", "Downloaded")
        val synced = SyncReview(1_000L, 42, "note", 0, "Downloaded", ease = 3)
        store.saveSignedInState(
            StoredSyncAuth("token", "client", DefaultKelmaSyncEndpoint, "user"),
            SyncedCollection(
                notes = mapOf("note" to SyncNote("note", fields = listOf("front", "back"))),
                cards = mapOf(42L to card),
                reviews = mapOf(synced.reviewId to synced),
                deckNames = setOf("Downloaded"),
            ),
        )
        store.recordReview(card, Rating.Good, reviewedAtMillis = 2_000L)

        store.deleteLocalDeck("Downloaded", nowMillis = 3_000L)

        val upload = store.prepareSyncUpload()
        assertEquals(listOf(42L), upload.decks.single().deleteRequest?.cards)
        assertEquals(listOf(2_000L), upload.reviews.map(ReviewPushBody::reviewId))
        assertEquals(setOf(1_000L), store.load().collection.reviews.keys)
        driver.close()
    }
}
