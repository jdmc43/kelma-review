package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import tech.kelma.db.KelmaDatabase

/** Review history that arrives with an imported package reaches the server in the same sync as its notes. */
class ImportedHistorySyncTest {
    private val day = 86_400_000L
    private val start = 1_735_689_600_000L

    private fun importPackageWithHistory(store: PersistentCollectionStore) {
        store.importCollection(
            CollectionImportPlan(
                sourceName = "history.apkg",
                decks = setOf("Deck"),
                notetypes = emptyList(),
                notes = listOf(
                    ImportedNote(1, "imported-a", NotetypeCatalog.BasicId, listOf("q1", "a1"), emptyList()),
                    ImportedNote(2, "imported-b", NotetypeCatalog.BasicId, listOf("q2", "a2"), emptyList()),
                ),
                cards = listOf(ImportedCard(10, 1, "Deck", 0), ImportedCard(20, 2, "Deck", 0)),
                reviews = listOf(
                    ImportedReview(start, 10, Rating.Good, 4_000),
                    ImportedReview(start + 3 * day, 10, Rating.Good, 3_000),
                    ImportedReview(start + day, 20, Rating.Again, 6_000),
                ),
                media = emptyList(),
            ),
            start + 20 * day,
        )
    }

    @Test
    fun oneSyncUploadsTheImportedNotesAndThenTheirReviews() = runBlocking {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = PersistentCollectionStore(KelmaDatabase(driver))
        importPackageWithHistory(store)
        val server = NoteFirstServer()
        val messages = mutableListOf<String>()

        val cycle = runSyncCycle(server, store, "token", store.load().collection, onProgress = { messages += it.message })

        assertEquals(setOf("imported-a", "imported-b"), server.collection.notes.keys)
        assertEquals(3, server.collection.reviews.size, "all imported reviews are on the server after one sync")
        assertEquals(3, cycle.pushed.uploadedReviewIds.size)
        assertEquals(2, cycle.pushed.uploadedNoteGuids.size)
        assertTrue(store.prepareSyncUpload().isEmpty, "nothing is left to upload")
        assertTrue(messages.any { it.startsWith("Uploading 3 reviews of the notes just uploaded") }, messages.toString())
        assertEquals(2, server.pushes, "a second pass only for the reviews that waited for their notes")
        driver.close()
    }

    @Test
    fun aSyncWithoutNewNotesStaysASinglePass() = runBlocking {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = PersistentCollectionStore(KelmaDatabase(driver))
        importPackageWithHistory(store)
        val server = NoteFirstServer()
        runSyncCycle(server, store, "token", store.load().collection)
        val pushesAfterFirstSync = server.pushes

        runSyncCycle(server, store, "token", store.load().collection)

        assertEquals(pushesAfterFirstSync, server.pushes, "an up-to-date sync uploads nothing")
        driver.close()
    }
}

/** Accepts a review only when its note is already stored, like the real server. */
private class NoteFirstServer : KelmaSyncService {
    var collection = SyncedCollection(serverTime = "t0")
    var pushes = 0
    private var version = 0

    override suspend fun login(username: String, password: String) = LoginResponse("token", "client")

    override suspend fun pull(token: String, current: SyncedCollection): PullReport {
        val changed = collection.notes.keys.count { it !in current.notes } +
            collection.cards.keys.count { it !in current.cards } +
            collection.reviews.keys.count { it !in current.reviews }
        return PullReport(collection, downloaded = changed, removed = 0)
    }

    override suspend fun push(token: String, plan: SyncUploadPlan): SyncPushResult {
        pushes++
        version++
        val notes = collection.notes.toMutableMap()
        val cards = collection.cards.toMutableMap()
        plan.notes.forEach { upload ->
            val body = upload.body ?: return@forEach
            notes[upload.guid] = SyncNote(upload.guid, body.notetypeId, body.fields, body.tags)
            upload.cards.forEachIndexed { index, (_, card) ->
                val id = 1_000L * notes.size + index
                cards[id] = SyncCard(id, card.noteGuid, card.deckName, card.ord)
            }
        }
        val accepted = plan.reviews.filter { it.noteGuid in notes }
        val reviews = collection.reviews + accepted.associate {
            it.reviewId to SyncReview(it.reviewId, it.sourceCardId, it.noteGuid, it.cardOrd, it.deckName, it.ease)
        }
        collection = collection.copy(
            notes = notes,
            cards = cards,
            reviews = reviews,
            deckNames = collection.deckNames + cards.values.map(SyncCard::deckName),
            serverTime = "t$version",
        )
        return SyncPushResult(
            uploadedNoteGuids = plan.notes.mapTo(mutableSetOf()) { it.guid },
            uploadedReviewIds = accepted.mapTo(mutableSetOf()) { it.reviewId },
        )
    }
}
