package tech.kelma.app

import kotlinx.serialization.json.JsonPrimitive
import tech.kelma.db.KelmaDatabase
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The desktop database gives each thread its own connection. A transaction that reads and then writes (saving
 * an answer) while another thread writes (a tip seen, a guided-review step) must wait for it, not fail with
 * SQLITE_BUSY: transactions take the write lock when they begin, and a busy connection waits.
 */
class DesktopDatabaseConcurrencyTest {
    @Test
    fun aReadThenWriteTransactionWaitsForAnotherThreadsWrite() {
        val file = Files.createTempDirectory("kelma-db-concurrency").resolve("kelma.db").toFile()
        val driver = openDesktopDatabase(file)
        val database = KelmaDatabase(driver)
        val preferences = AccountPreferencesStore(database)
        val readerStarted = CountDownLatch(1)
        val writerDone = CountDownLatch(1)
        var failure: Throwable? = null
        try {
            // An answer being saved: read inside a transaction, then (after the other write has started) write.
            val answering = thread {
                try {
                    database.transaction {
                        preferences.load()
                        readerStarted.countDown()
                        writerDone.await(200, TimeUnit.MILLISECONDS)
                        database.accountPreferencesQueries.upsertAccountPreference("tour.rate", "true", 2, 1)
                    }
                } catch (thrown: Throwable) {
                    failure = thrown
                }
            }
            readerStarted.await(5, TimeUnit.SECONDS)
            // Meanwhile a guided-review step is recorded on another thread.
            val stepping = thread {
                try {
                    preferences.set(mapOf("tour.reveal" to JsonPrimitive(true)), nowMillis = 1)
                } catch (thrown: Throwable) {
                    failure = failure ?: thrown
                } finally {
                    writerDone.countDown()
                }
            }
            answering.join(30_000)
            stepping.join(30_000)
            assertNull(failure, "both writes succeed: ${failure?.message}")
            val saved = preferences.load()
            assertEquals(true, saved.boolean("tour.reveal"))
            assertEquals(true, saved.boolean("tour.rate"))
        } finally {
            driver.close()
            assertTrue(file.parentFile.deleteRecursively())
        }
    }

    /**
     * An import with 51,688 past reviews, all acknowledged by KelmaSync in one sync: saving the acknowledgements
     * marks each review by its review id. Without an index on it, each mark read the whole table and the save took
     * hours, holding the write lock while the app's other reads and writes failed with "database is locked".
     */
    @Test
    fun savingAcknowledgementsForAnImportsReviewsTakesSecondsAndOthersStillRead() {
        val file = Files.createTempDirectory("kelma-db-acks").resolve("kelma.db").toFile()
        val driver = openDesktopDatabase(file)
        val database = KelmaDatabase(driver)
        val store = PersistentCollectionStore(database)
        val reviews = 51_688
        val state = "{\"due\":\"2026-12-01\",\"stability\":12.5,\"difficulty\":5.1,\"history\":\"${"x".repeat(400)}\"}"
        try {
            database.transaction {
                for (id in 1..reviews) {
                    database.kelmaQueries.insertLocalReviewEvent(
                        id.toLong(), "note-$id", 0, "Imported", "Good", 1_700_000_000_000 + id, 19_000L + id / 100, 6_000,
                        state, state, 0, 0, 9_000_000_000L + id,
                    )
                }
            }
            assertEquals("wal", driver.executeQuery(null, "PRAGMA journal_mode", { cursor ->
                app.cash.sqldelight.db.QueryResult.Value(if (cursor.next().value) cursor.getString(0) else null)
            }, 0).value)
            var readFailure: Throwable? = null
            var reads = 0
            val reading = thread {
                // The app keeps reading (the deck list, Browse, the Words view) while the acknowledgements are saved.
                val until = System.currentTimeMillis() + 3_000
                while (System.currentTimeMillis() < until) {
                    try {
                        database.kelmaQueries.selectLocalReviewConflicts().executeAsList()
                        reads++
                    } catch (thrown: Throwable) {
                        readFailure = thrown
                        break
                    }
                }
            }
            val started = System.currentTimeMillis()
            store.applySyncPushResult(SyncPushResult(uploadedReviewIds = (1..reviews).map { 9_000_000_000L + it }.toSet()))
            val took = System.currentTimeMillis() - started
            reading.join(10_000)
            assertTrue(took < 10_000, "acknowledgements saved in ${took} ms")
            assertNull(readFailure, "reads go on during the save: ${readFailure?.message}")
            assertTrue(reads > 0)
            val uploaded = driver.executeQuery(null, "SELECT count(*) FROM local_review_events WHERE upload_state = 'uploaded'", { cursor ->
                app.cash.sqldelight.db.QueryResult.Value(if (cursor.next().value) cursor.getLong(0) else null)
            }, 0).value
            assertEquals(reviews.toLong(), uploaded)
        } finally {
            driver.close()
            assertTrue(file.parentFile.deleteRecursively())
        }
    }
}
