package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import tech.kelma.db.KelmaDatabase
import kotlin.test.Test
import kotlin.test.assertEquals

class DeckStreakPersistenceTest {
    private val now = 20_000L * MillisPerDay + 12 * 3_600_000L

    private fun review(card: Long, k: Int, interval: Int, deck: String, first: Boolean = false) = SyncReview(
        reviewId = now - k * MillisPerDay + card,
        sourceCardId = card,
        noteGuid = "note-$card",
        deckName = deck,
        ease = 3,
        interval = interval,
        takenMillis = 1_000,
        reviewKind = if (first) 0 else 1,
    )

    @Test
    fun eachDecksStreakComesFromItsHistoryAndTodaysAnswersCountAtOnce() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val database = KelmaDatabase(driver)
        val store = PersistentCollectionStore(database)
        val newToday = SyncCard(2, "note-2", "French", createdAt = epochMillisToRfc3339(now - 60_000))
        val reviews = listOf(
            review(1, 3, 1, "French", first = true), review(1, 2, 1, "French"), review(1, 1, 1, "French"),
            review(3, 1, 30, "Spanish", first = true),
        )
        store.saveSignedInState(
            StoredSyncAuth("token", "client", DefaultKelmaSyncEndpoint, "user"),
            SyncedCollection(
                notes = (1..3).associate { "note-$it" to SyncNote("note-$it") },
                cards = mapOf(
                    1L to SyncCard(1, "note-1", "French"),
                    2L to newToday,
                    3L to SyncCard(3, "note-3", "Spanish"),
                ),
                reviews = reviews.associateBy(SyncReview::reviewId),
                deckNames = setOf("French", "Spanish"),
            ),
            now,
        )

        val before = store.loadStudyStats(now)
        // French: three days finished; today's new card is still to do.
        val french = ReviewStreak(3, 3, freezes = 1, nextFreezeIn = 4, today = StreakDay.Missed, todayCards = 1)
        assertEquals(french, before.deckStreaks["French"])
        // Spanish: yesterday; its card is in its learning steps, so today has it again.
        assertEquals(1, before.deckStreaks.getValue("Spanish").current)
        assertEquals(StreakDay.Missed, before.deckStreaks.getValue("Spanish").today)
        // All decks: the three days, each finished.
        assertEquals(3, before.streak.current)

        // Today's new card started: in its learning steps, today isn't done yet (the reviewer still has it).
        store.recordReview(newToday, Rating.Good, now, 3_000)
        val started = store.loadStudyStats(now).deckStreaks.getValue("French")
        assertEquals(false, started.todayDone)
        assertEquals(0, started.todayCardsDone)
        assertEquals(3, started.current)
        // Out of today's steps: today counts.
        store.recordReview(newToday, Rating.Easy, now + 60_000, 3_000)
        val after = store.loadStudyStats(now + 60_000)
        // The app passes the collection it holds open, which spares reading and replaying it again.
        val state = store.load(now + 60_000)
        val displayed = state.collection.withLocalContent(state.localContent)
        val open = OpenCollection(displayed, state.localContent, state.localReviews)
        assertEquals(after, store.loadStudyStats(now + 60_000, open = open))
        assertEquals(4, after.deckStreaks.getValue("French").current)
        assertEquals(true, after.deckStreaks.getValue("French").todayDone)
        assertEquals(after.deckStreaks["French"], store.loadStudyStats(now + 60_000, "French").streak)

        // Today's limits are noted once, for the days to come.
        val noted = database.reviewDaysQueries.selectDeckLimitDays().executeAsList()
        assertEquals(setOf("French", "Spanish"), noted.map { it.deck_name }.toSet())
        assertEquals(setOf(studyDayAt(now, AccountStudyDayPolicy.systemDefault())), noted.map { it.day }.toSet())
        driver.close()
    }

    @Test
    fun switchingToFsrs7ReDatesCardsWithoutMakingTheDaysBetweenShort() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = PersistentCollectionStore(KelmaDatabase(driver))
        val card = SyncCard(1, "note-1", "German")
        // Answered under Kelma's default scheduler: its last answer (16 days ago, 10 days) has it due 6 days ago.
        val reviews = listOf(review(1, 20, 1, "German", first = true), review(1, 19, 3, "German"), review(1, 16, 10, "German"))
        store.saveSignedInState(
            StoredSyncAuth("token", "client", DefaultKelmaSyncEndpoint, "user"),
            SyncedCollection(
                notes = mapOf("note-1" to SyncNote("note-1")),
                cards = mapOf(1L to card),
                reviews = reviews.associateBy(SyncReview::reviewId),
                deckNames = setOf("German"),
            ),
            now,
        )
        // 8 days ago the account switched to FSRS-7 (this device's first scheduler settings), which re-dated the card;
        // it came back and was answered 2 days ago.
        store.applyAccountSchedulerProfile(
            SchedulerProfileSettings(algorithm = SchedulerAlgorithm.Fsrs7, fsrs7 = Fsrs7ProfileSettings()),
            publishToCloud = false,
            nowMillis = now - 8 * MillisPerDay,
        )
        store.recordReview(card, Rating.Good, now - 2 * MillisPerDay, 3_000)
        val streak = store.loadStudyStats(now).deckStreaks.getValue("German")
        // The days it was due by the old schedule weren't short: it counts the day it was next answered (KelmaSync's
        // rule for a profile activated), so the four days the learner studied keep their streak.
        assertEquals(4, streak.current)
        assertEquals(4, streak.best)
        driver.close()
    }

    @Test
    fun migration45AddsTheDeckLimitDays() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        driver.execute(null, "DROP TABLE deck_limit_days", 0)
        KelmaDatabase.Schema.migrate(driver, 45, 46)
        val queries = KelmaDatabase(driver).reviewDaysQueries
        queries.upsertDeckLimitDay("French", 20_000, 10, 100)
        queries.upsertDeckLimitDay("French", 20_000, 15, 100)
        assertEquals(listOf(15L), queries.selectDeckLimitDays().executeAsList().map { it.new_limit })
        driver.close()
    }
}
