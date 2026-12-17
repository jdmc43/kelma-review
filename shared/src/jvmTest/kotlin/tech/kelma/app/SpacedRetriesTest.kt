package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import tech.kelma.db.KelmaDatabase
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * "Wait longer after repeated Agains" (kelma-fsrs7-policy v6) in Kelma Review: FSRS-7's schedules, the stored count,
 * the account's setting, and the hard-card signal.
 */
class SpacedRetriesTest {
    private fun newStore(
        driver: JdbcSqliteDriver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY),
    ): PersistentCollectionStore {
        KelmaDatabase.Schema.create(driver)
        return PersistentCollectionStore(KelmaDatabase(driver))
    }

    @Test
    fun repeatedAgainsWaitLongerTheCardStaysAndTheThirdIsAHardCard() {
        val card = SyncCard(1, "hard", "Deck")
        val start = 1_800_000_000_000L
        val options = SchedulerProfileSettings.NewCollection.asDeckOptions().copy(spacedRetriesSinceMillis = start)
        var schedule: LocalCardSchedule? = null
        var at = start
        listOf(60_000L, 600_000L, 1_200_000L, 1_200_000L, 1_200_000L).forEachIndexed { index, wait ->
            schedule = Fsrs7SchedulingEngine.review(card, schedule, Rating.Again, at, options)
            val current = checkNotNull(schedule)
            assertEquals(wait, current.dueAtMillis - at, "Again ${index + 1}")
            assertEquals(ReviewPhase.Learning, current.phase, "the card stays in its run")
            assertEquals(index == 2, current.reachedHardAgain(Rating.Again), "the third Again opens the panel")
            assertEquals(index + 1, current.againsInRun)
            at = current.dueAtMillis
        }
        val plain = Fsrs7SchedulingEngine.review(
            card, null, Rating.Again, start, options.copy(spacedRetriesSinceMillis = null),
        )
        val second = Fsrs7SchedulingEngine.review(
            card, plain, Rating.Again, start + 60_000L, options.copy(spacedRetriesSinceMillis = null),
        )
        assertEquals(60_000L, second.dueAtMillis - (start + 60_000L), "off: every retry keeps the first step")
        assertFalse(Fsrs7SchedulingEngine.review(card, null, Rating.Good, start, options).reachedHardAgain(Rating.Good))
    }

    @Test
    fun aHardCardsTwentyMinutesAreWithinTheLearnAheadSoItClosesTheSession() {
        val start = 1_800_000_000_000L
        val options = SchedulerProfileSettings.NewCollection.asDeckOptions().copy(spacedRetriesSinceMillis = start)
        val syncCard = SyncCard(1, "hard", "Deck")
        var session = ReviewSession.start(listOf(ReviewCard(1, "front", "back")), emptyMap(), start)
        var schedule: LocalCardSchedule? = null
        var at = start
        repeat(3) {
            schedule = Fsrs7SchedulingEngine.review(syncCard, schedule, Rating.Again, at, options)
            session = session.revealAnswer().answer(Rating.Again, checkNotNull(schedule), at)
            at = checkNotNull(schedule).dueAtMillis
        }
        assertEquals(1_200_000L, checkNotNull(schedule).dueAtMillis - (at - 1_200_000L))
        // The only card left, 20 minutes away: shown now, at the end of the session, not waited for.
        assertEquals(1L, session.currentCard?.id)
        assertFalse(session.isWaiting)
    }

    @Test
    fun theCountIsStoredWithTheSchedule() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        newStore(driver)
        val queries = KelmaDatabase(driver).kelmaQueries
        val schedule = LocalCardSchedule(
            cardId = 7, phase = ReviewPhase.Learning, dueAtMillis = 1L, stability = 0.3, difficulty = 6.0,
            scheduledDays = 0, repetitions = 2, lapses = 0, lastReviewAtMillis = 0L, step = 0, stabilityFast = 0.2,
            againsInRun = 2,
        )
        upsertLocalSchedule(queries, schedule)
        assertEquals(schedule, loadLocalSchedule(queries, 7))
    }

    @Test
    fun aNewCollectionSpacesRetriesAndTheAccountSettingFollowsKelmaSync() {
        val store = newStore()
        val started = store.load(nowMillis = 1_000L).schedulerProfile
        assertTrue(started.local.settings.enableSpacedRetries)
        assertEquals(1_000L, started.spacedRetriesSinceMillis, "a new collection spaces retries from the start")
        val off = store.applyAccountSchedulerProfile(
            started.local.settings.copy(enableSpacedRetries = false), publishToCloud = false, nowMillis = 2_000L,
        )
        assertNull(off.spacedRetriesSinceMillis)
        val on = store.applyAccountSchedulerProfile(
            off.local.settings.copy(enableSpacedRetries = true), publishToCloud = false, nowMillis = 3_000L,
        )
        assertEquals(3_000L, on.spacedRetriesSinceMillis)

        val cloud = CloudSchedulerProfile(
            version = 4, algorithm = "fsrs-7", schedulerVersion = "7.0.0-kelma.5", fsrs7 = Fsrs7ProfileSettings(),
            enableFuzzing = true, fuzzingSinceMillis = 1_000L, enableSpacedRetries = true,
            spacedRetriesSinceMillis = 3_500L, configHash = "retries",
        )
        val followed = store.observeCloudSchedulerProfile(SchedulerProfileResponse(profile = cloud), nowMillis = 5_000L)
        assertEquals(3_500L, followed.spacedRetriesSinceMillis)
        val turnedOffElsewhere = store.observeCloudSchedulerProfile(
            SchedulerProfileResponse(
                profile = cloud.copy(version = 5, enableSpacedRetries = false, spacedRetriesSinceMillis = null),
            ),
            nowMillis = 6_000L,
        )
        assertFalse(turnedOffElsewhere.local.settings.enableSpacedRetries, "this device follows the account")
        assertNull(turnedOffElsewhere.spacedRetriesSinceMillis)
    }

    @Test
    fun onlyFsrs7SpacesRetriesAndTheCandidateCarriesTheSetting() {
        assertFailsWith<IllegalArgumentException> { SchedulerProfileSettings(enableSpacedRetries = true).validated() }
        val candidate = SchedulerProfileSettings.NewCollection.toCandidate(baseVersion = 2, idempotencyKey = "k")
        assertTrue(candidate.enableSpacedRetries)
        assertNotEquals(-1, SupportedSchedulerAlgorithms.split(',').indexOf("fsrs-7-retries"))
    }
}
