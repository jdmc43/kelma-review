package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import tech.kelma.db.KelmaDatabase
import tech.kelma.fsrs.fuzzedDays
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "Spread out due dates" (kelma-fsrs7-policy v4) in Kelma Review: the account's setting, and FSRS-7's schedules. */
class SpreadDueDatesTest {
    private fun newStore(): PersistentCollectionStore {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        return PersistentCollectionStore(KelmaDatabase(driver))
    }

    @Test
    fun answersGivenSinceItWasTurnedOnAreSpreadAndEarlierOnesKeepTheirDates() {
        val card = SyncCard(1, "spread", "Deck")
        val start = 1_800_000_000_000L
        val options = SchedulerProfileSettings.NewCollection.asDeckOptions()
        val graduated = Fsrs7SchedulingEngine.review(card, null, Rating.Easy, start, options)
        assertEquals(ReviewPhase.Review, graduated.phase)
        val answeredAt = start + 20 * MillisPerDay
        val plain = Fsrs7SchedulingEngine.review(card, graduated, Rating.Good, answeredAt, options)
        val spread = Fsrs7SchedulingEngine.review(
            card, graduated, Rating.Good, answeredAt, options.copy(fuzzSinceMillis = start),
        )
        val plainDays = ((plain.dueAtMillis - answeredAt) / MillisPerDay).toInt()
        assertEquals(
            fuzzedDays(plainDays, options.maximumIntervalDays, graduated.lastReviewAtMillis).toLong() * MillisPerDay,
            spread.dueAtMillis - answeredAt,
            "the spread is kelma-fsrs-v6's, seeded with the previous answer",
        )
        val notYet = Fsrs7SchedulingEngine.review(
            card, graduated, Rating.Good, answeredAt, options.copy(fuzzSinceMillis = answeredAt + 1),
        )
        assertEquals(plain.dueAtMillis, notYet.dueAtMillis, "an answer given before it was turned on keeps its date")
    }

    @Test
    fun aNewCollectionSpreadsAndTheAccountSettingFollowsKelmaSync() {
        val store = newStore()
        val started = store.load(nowMillis = 1_000L).schedulerProfile
        assertTrue(started.local.settings.enableFuzzing)
        assertEquals(1_000L, started.fuzzingSinceMillis, "a new collection spreads from the start")

        // Turned off here: no time; on again: a new run.
        val off = store.applyAccountSchedulerProfile(
            started.local.settings.copy(enableFuzzing = false), publishToCloud = false, nowMillis = 2_000L,
        )
        assertNull(off.fuzzingSinceMillis)
        val on = store.applyAccountSchedulerProfile(
            off.local.settings.copy(enableFuzzing = true), publishToCloud = false, nowMillis = 3_000L,
        )
        assertEquals(3_000L, on.fuzzingSinceMillis)
        val retention = store.applyAccountSchedulerProfile(
            on.local.settings.copy(desiredRetention = 0.85), publishToCloud = false, nowMillis = 4_000L,
        )
        assertEquals(3_000L, retention.fuzzingSinceMillis, "a later change keeps the run's start")

        // The account's setting decides once KelmaSync has the profile: its time while it spreads FSRS-7 dates.
        val cloud = CloudSchedulerProfile(
            version = 4, algorithm = "fsrs-7", schedulerVersion = "7.0.0-kelma.4", fsrs7 = Fsrs7ProfileSettings(),
            enableFuzzing = true, fuzzingSinceMillis = 3_500L, configHash = "spread",
        )
        val followed = store.observeCloudSchedulerProfile(SchedulerProfileResponse(profile = cloud), nowMillis = 5_000L)
        assertEquals(3_500L, followed.fuzzingSinceMillis)
        val turnedOffElsewhere = store.observeCloudSchedulerProfile(
            SchedulerProfileResponse(profile = cloud.copy(version = 5, enableFuzzing = false, fuzzingSinceMillis = null)),
            nowMillis = 6_000L,
        )
        assertEquals(false, turnedOffElsewhere.local.settings.enableFuzzing, "this device follows the account")
        assertNull(turnedOffElsewhere.fuzzingSinceMillis)
    }

    @Test
    fun onlyFsrs7SpreadsAndTheCandidateCarriesTheSetting() {
        assertFailsWith<IllegalArgumentException> {
            SchedulerProfileSettings(enableFuzzing = true).validated()
        }
        val candidate = SchedulerProfileSettings.NewCollection.toCandidate(baseVersion = 2, idempotencyKey = "k")
        assertTrue(candidate.enableFuzzing)
        assertEquals("fsrs-7", candidate.algorithm)
        assertNotEquals(-1, SupportedSchedulerAlgorithms.split(',').indexOf("fsrs-7-fuzz"))
    }
}
