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
}
