package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import tech.kelma.db.KelmaDatabase

/** FSRS-7 is Kelma's scheduler: a new collection starts on it; one with history keeps the scheduler it has. */
class NewCollectionSchedulerTest {
    private fun newStore(): PersistentCollectionStore {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        return PersistentCollectionStore(KelmaDatabase(driver))
    }

    @Test
    fun aNewCollectionStartsOnFsrs7OnceAndForAll() {
        val store = newStore()
        val started = store.load(nowMillis = 1_000L).schedulerProfile.local
        assertEquals(SchedulerAlgorithm.Fsrs7, started.settings.algorithm)
        assertEquals(DefaultFsrs7Parameters, started.settings.fsrs7?.parameters)
        assertEquals(1_000L, started.settings.fsrs7SwitchedAtMillis, "its FSRS-7 run starts with the collection")

        // Its first reviews don't send it back to the FSRS-6 default, and opening it again adds nothing.
        store.createLocalDeck("Study", nowMillis = 2_000L)
        val card = store.addLocalNote(AddNoteDraft("Study", "laufen", "to run"), 2_000L, noteGuid = "n")
            .content.cards.values.single()
        store.recordReview(card, Rating.Good, reviewedAtMillis = 3_000L)
        val reopened = store.load(nowMillis = 4_000L).schedulerProfile.local
        assertEquals(started.version, reopened.version)
        assertEquals(SchedulerAlgorithm.Fsrs7, reopened.settings.algorithm)
    }

    @Test
    fun aCollectionWithHistoryKeepsTheFsrs6Default() {
        val store = newStore()
        store.createLocalDeck("Study", nowMillis = 1_000L)
        val card = store.addLocalNote(AddNoteDraft("Study", "laufen", "to run"), 1_000L, noteGuid = "n")
            .content.cards.values.single()
        store.recordReview(card, Rating.Good, reviewedAtMillis = 2_000L)

        val local = store.load(nowMillis = 3_000L).schedulerProfile.local
        assertEquals(0, local.version, "no profile is written for a collection that already has reviews")
        assertEquals(SchedulerAlgorithm.Fsrs6, local.settings.algorithm)
    }
}
