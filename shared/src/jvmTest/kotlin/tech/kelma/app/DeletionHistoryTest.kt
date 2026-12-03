package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import tech.kelma.db.KelmaDatabase

/** Deleting a deck or a note keeps its review history, as in Anki: the cards go, their reviews stay and sync. */
class DeletionHistoryTest {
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
        store.replaceCollection(SyncedCollection(), nowMillis = 4_500L) // a sync pull runs before the upload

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
        // A pull in which the server no longer has the note keeps the review that has not uploaded yet.
        store.replaceCollection(SyncedCollection(reviews = mapOf(synced.reviewId to synced)), nowMillis = 3_500L)
        assertEquals(listOf(2_000L), store.prepareSyncUpload().reviews.map(ReviewPushBody::reviewId))
        driver.close()
    }

    @Test
    fun deletingALocalNoteKeepsItsReviewsWithoutMakingThemUndoable() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = PersistentCollectionStore(KelmaDatabase(driver))
        val kept = store.addLocalNote(AddNoteDraft("French", "merci", "thanks"), 1_000L, noteGuid = "kept")
            .content.cards.values.single()
        val deleted = store.addLocalNote(AddNoteDraft("French", "bonjour", "hello"), 1_000L, noteGuid = "deleted")
            .content.cards.values.single { it.noteGuid == "deleted" }
        store.recordReview(kept, Rating.Good, reviewedAtMillis = 2_000L)
        store.recordReview(deleted, Rating.Again, reviewedAtMillis = 3_000L)

        store.deleteLocalNote("deleted", nowMillis = 4_000L)
        store.replaceCollection(SyncedCollection(), nowMillis = 4_500L) // a sync pull runs before the upload

        // Its note will never sync, so its review uploads now; the kept note's review waits for its note.
        assertEquals(listOf("deleted"), store.prepareSyncUpload().reviews.map(ReviewPushBody::noteGuid))
        assertEquals(2, store.loadLocalReviews(5_000L).reviewedToday)
        assertEquals(kept.cardId, store.undoLastReview("French", nowMillis = 5_000L)?.cardId)
        assertNull(store.undoLastReview("French", nowMillis = 5_000L))
        assertEquals(listOf("deleted"), store.prepareSyncUpload().reviews.map(ReviewPushBody::noteGuid))
        driver.close()
    }

    @Test
    fun deletingADownloadedNoteKeepsItsReviewsWithoutMakingThemUndoable() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = PersistentCollectionStore(KelmaDatabase(driver))
        val kept = SyncCard(41, "kept", "Downloaded")
        val deleted = SyncCard(42, "deleted", "Downloaded")
        val synced = SyncReview(1_000L, 42, "deleted", 0, "Downloaded", ease = 3)
        store.saveSignedInState(
            StoredSyncAuth("token", "client", DefaultKelmaSyncEndpoint, "user"),
            SyncedCollection(
                notes = mapOf(
                    "kept" to SyncNote("kept", fields = listOf("front", "back")),
                    "deleted" to SyncNote("deleted", fields = listOf("front", "back")),
                ),
                cards = mapOf(41L to kept, 42L to deleted),
                reviews = mapOf(synced.reviewId to synced),
                deckNames = setOf("Downloaded"),
            ),
        )
        store.recordReview(kept, Rating.Good, reviewedAtMillis = 2_000L)
        store.recordReview(deleted, Rating.Good, reviewedAtMillis = 3_000L)

        store.deleteNotes(listOf("deleted"), nowMillis = 4_000L)

        val upload = store.prepareSyncUpload()
        assertEquals("delete", upload.notes.single { it.guid == "deleted" }.operation)
        assertEquals(listOf(2_000L, 3_000L), upload.reviews.map(ReviewPushBody::reviewId))
        assertEquals(setOf(1_000L), store.load().collection.reviews.keys)
        assertEquals(kept.cardId, store.undoLastReview("Downloaded", nowMillis = 5_000L)?.cardId)
        assertEquals(listOf(3_000L), store.prepareSyncUpload().reviews.map(ReviewPushBody::reviewId))
        // A pull in which the server no longer has the note keeps the review that has not uploaded yet.
        store.replaceCollection(
            SyncedCollection(
                notes = mapOf("kept" to SyncNote("kept", fields = listOf("front", "back"))),
                cards = mapOf(41L to kept),
                reviews = mapOf(synced.reviewId to synced),
                deckNames = setOf("Downloaded"),
            ),
            nowMillis = 5_500L,
        )
        assertEquals(listOf(3_000L), store.prepareSyncUpload().reviews.map(ReviewPushBody::reviewId))
        driver.close()
    }
}
