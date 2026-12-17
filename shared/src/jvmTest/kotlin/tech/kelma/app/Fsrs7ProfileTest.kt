package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.nio.file.Files
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import tech.kelma.db.KelmaDatabase
import tech.kelma.fsrs.Card
import tech.kelma.fsrs.Fsrs7Config
import tech.kelma.fsrs.Rating as FsrsRating
import tech.kelma.fsrs.ReviewEvent
import tech.kelma.fsrs.Scheduler7
import tech.kelma.fsrs.replay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Fsrs7ProfileTest {
    @Test
    fun cloudFsrs7ProfileIsFollowedAndSchedulesMatchTheSharedScheduler() {
        withStore("kelma-fsrs7-follow") { store ->
            store.saveSignedInState(Fsrs7Auth, fsrs7Collection(), Fsrs7Now)
            assertNull(store.load(Fsrs7Now).localReviews.schedules.getValue(1).stabilityFast)

            store.observeCloudSchedulerProfile(fsrs7Response(version = 2), Fsrs7Now)
            val profile = store.loadSchedulerProfile()
            assertEquals(SchedulerAlgorithm.Fsrs7, profile.local.settings.algorithm)
            assertEquals("fsrs-7", profile.cloud?.algorithm)

            val schedule = store.load(Fsrs7Now).localReviews.schedules.getValue(1)
            val expected = expectedFsrs7Card(Fsrs7Reviews.map { it.reviewId to it.ease })
            assertEquals(expected.stability, schedule.stability)
            assertEquals(expected.difficulty, schedule.difficulty)
            assertEquals(expected.stabilityFast, schedule.stabilityFast)
            assertEquals(ReviewPhase.Review, schedule.phase)
        }
    }

    @Test
    fun answeringUnderFsrs7PersistsTheFastTraceAndContinuesFromIt() {
        withStore("kelma-fsrs7-answer") { store ->
            store.saveSignedInState(Fsrs7Auth, fsrs7Collection(), Fsrs7Now)
            store.observeCloudSchedulerProfile(fsrs7Response(version = 2), Fsrs7Now)
            val card = fsrs7Collection().cards.getValue(1)
            val answeredAt = Fsrs7Now + 3 * MillisPerDay
            store.recordReview(card, Rating.Again, answeredAt)
            store.recordReview(card, Rating.Good, answeredAt + 15 * 60_000L)

            val schedule = store.load(answeredAt).localReviews.schedules.getValue(1)
            val expected = expectedFsrs7Card(
                Fsrs7Reviews.map { it.reviewId to it.ease } + listOf(answeredAt to 1, answeredAt + 15 * 60_000L to 3),
            )
            assertEquals(expected.stabilityFast, schedule.stabilityFast)
            assertEquals(expected.stability, schedule.stability)
            assertEquals(expected.state.name, schedule.phase.name)
        }
    }

    @Test
    fun candidatesAlwaysNameTheirAlgorithmAndCarryFsrs7AndSpread() {
        val json = Json { explicitNulls = false }
        val fsrs6 = SchedulerProfileSettings().toCandidate(baseVersion = 3, idempotencyKey = "k6")
        val encoded6 = json.parseToJsonElement(json.encodeToString(fsrs6)).jsonObject
        assertEquals("fsrs-6", encoded6.getValue("algorithm").jsonPrimitive.content)
        assertNull(encoded6["fsrs7"])
        assertNull(encoded6["spread_days"])

        val fsrs7 = SchedulerProfileSettings(algorithm = SchedulerAlgorithm.Fsrs7, fsrs7 = Fsrs7ProfileSettings())
            .toCandidate(baseVersion = 3, idempotencyKey = "k7", spreadDays = 5)
        val encoded7 = json.parseToJsonElement(json.encodeToString(fsrs7)).jsonObject
        assertEquals("fsrs-7", encoded7.getValue("algorithm").jsonPrimitive.content)
        assertEquals(34, (encoded7.getValue("fsrs7").jsonObject.getValue("parameters") as kotlinx.serialization.json.JsonArray).size)
        assertEquals("5", encoded7.getValue("spread_days").jsonPrimitive.content)
        assertEquals(21, fsrs7.parameters.size, "FSRS-6 parameters are kept for switching back")
    }

    @Test
    fun serverOptimizedFsrs7ProvenanceSurvivesOptionsRoundTrip() {
        val optimized = Fsrs7ProfileSettings(
            parameters = DefaultFsrs7Parameters.mapIndexed { index, value -> if (index == 30) 0.6 else value },
            parameterSource = SchedulerProfileSource.ServerOptimized,
            optimizer = "fsrs-rs",
            optimizerVersion = "7.0.0",
            optimizationHistoryHash = "a".repeat(64),
            optimizationThroughReviewId = 42,
        )
        val options = SchedulerProfileSettings(algorithm = SchedulerAlgorithm.Fsrs7, fsrs7 = optimized).asDeckOptions()
        val kept = SchedulerProfileSettings.fromDeckOptions(options, fsrs7 = optimized)
        assertEquals(optimized, kept.fsrs7)
        val edited = SchedulerProfileSettings.fromDeckOptions(
            options.copy(fsrs7Parameters = DefaultFsrs7Parameters),
            fsrs7 = optimized,
        )
        assertEquals(SchedulerProfileSource.Default, edited.fsrs7?.parameterSource)
        val backToFsrs6 = SchedulerProfileSettings.fromDeckOptions(
            options.copy(schedulerAlgorithm = SchedulerAlgorithm.Fsrs6),
            fsrs7 = optimized,
        )
        assertEquals(SchedulerAlgorithm.Fsrs6, backToFsrs6.algorithm)
        assertEquals(optimized, backToFsrs6.fsrs7, "the FSRS-7 set is kept while FSRS-6 is active")
    }

    @Test
    fun localSwitchPreviewCountsEveryStudiedCard() {
        withStore("kelma-fsrs7-preview") { store ->
            store.saveSignedInState(Fsrs7Auth, fsrs7Collection(), Fsrs7Now)
            val candidate = SchedulerProfileSettings(algorithm = SchedulerAlgorithm.Fsrs7, fsrs7 = Fsrs7ProfileSettings())
                .asDeckOptions()
            val preview = store.previewSchedulerSwitch(candidate, Fsrs7Now)
            assertEquals(1, preview.cardCount)
            assertEquals(1, preview.earlier + preview.later + preview.unchanged)
            assertTrue(preview.headline.isNotBlank())
        }
    }

    @Test
    fun aSwitchPreviewKeepsOldAnswersOutOfLearning() {
        withStore("kelma-fsrs7-preview-learning") { store ->
            store.saveSignedInState(Fsrs7Auth, youngCardCollection(), Fsrs7Now)
            val candidate = SchedulerProfileSettings(algorithm = SchedulerAlgorithm.Fsrs7, fsrs7 = Fsrs7ProfileSettings())
                .asDeckOptions()
            val preview = store.previewSchedulerSwitch(candidate, Fsrs7Now)
            assertEquals(2, preview.cardCount)
            // FSRS-6 left the young card at a learning step three weeks ago. The switch would start now (policy
            // v2): answers from three weeks ago can't leave it in learning under FSRS-7.
            assertEquals(1 to 0, preview.learningBefore to preview.learningAfter)
        }
    }

    @Test
    fun answersBeforeTheAccountsSwitchToFsrs7NeverLeaveCardsInLearning() {
        withStore("kelma-fsrs7-policy-v2") { store ->
            store.saveSignedInState(Fsrs7Auth, youngCardCollection(), Fsrs7Now)
            // A KelmaSync without the switch time: the young card stays at its learning step.
            store.observeCloudSchedulerProfile(fsrs7Response(version = 2), Fsrs7Now)
            assertEquals(ReviewPhase.Learning, store.load(Fsrs7Now).localReviews.schedules.getValue(2).phase)

            // The account switched a day ago: the same algorithm, a switch time, so old answers are re-dated.
            val switchedAt = Fsrs7Now - MillisPerDay
            store.observeCloudSchedulerProfile(fsrs7Response(version = 3, switchedAt = switchedAt), Fsrs7Now)
            assertEquals(switchedAt, store.loadSchedulerProfile().fsrs7SwitchedAtMillis)
            val young = store.load(Fsrs7Now).localReviews.schedules.getValue(2)
            assertEquals(ReviewPhase.Review, young.phase)
            assertEquals(1, young.scheduledDays, "a Review due the study day after the last answer")

            // An answer after the switch follows FSRS-7.
            val card = youngCardCollection().cards.getValue(2)
            store.recordReview(card, Rating.Again, Fsrs7Now)
            assertEquals(ReviewPhase.Relearning, store.load(Fsrs7Now).localReviews.schedules.getValue(2).phase)
        }
    }

    @Test
    fun aLocalSwitchToFsrs7StartsWhenItIsAppliedAndLastsThroughEdits() {
        withStore("kelma-fsrs7-local-switch") { store ->
            store.saveSignedInState(Fsrs7Auth, youngCardCollection(), Fsrs7Now)
            val fsrs7 = SchedulerProfileSettings(algorithm = SchedulerAlgorithm.Fsrs7, fsrs7 = Fsrs7ProfileSettings())
            store.applyAccountSchedulerProfile(fsrs7, publishToCloud = false, nowMillis = Fsrs7Now)
            assertEquals(Fsrs7Now, store.loadSchedulerProfile().fsrs7SwitchedAtMillis)
            assertEquals(ReviewPhase.Review, store.load(Fsrs7Now).localReviews.schedules.getValue(2).phase)
            store.applyAccountSchedulerProfile(fsrs7.copy(desiredRetention = 0.85), false, Fsrs7Now + 60_000L)
            assertEquals(Fsrs7Now, store.loadSchedulerProfile().fsrs7SwitchedAtMillis)
            store.applyAccountSchedulerProfile(SchedulerProfileSettings(), false, Fsrs7Now + 120_000L)
            assertNull(store.loadSchedulerProfile().fsrs7SwitchedAtMillis)
        }
    }

    @Test
    fun migrationFortyAddsTheFastTraceColumn() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        driver.execute(
            null,
            """CREATE TABLE local_card_schedules (
                card_id INTEGER NOT NULL PRIMARY KEY, phase TEXT NOT NULL, due_at_ms INTEGER NOT NULL,
                stability REAL NOT NULL, difficulty REAL NOT NULL, scheduled_days INTEGER NOT NULL,
                repetitions INTEGER NOT NULL, lapses INTEGER NOT NULL, last_review_at_ms INTEGER NOT NULL,
                step INTEGER
            )""".trimIndent(),
            0,
        )
        driver.execute(
            null,
            "INSERT INTO local_card_schedules VALUES (7,'Review',1000,3.5,5.0,4,2,0,900,NULL)",
            0,
        )
        KelmaDatabase.Schema.migrate(driver, 40, 42)
        KelmaDatabase.Schema.migrate(driver, 49, 50) // the schedules' count of Agains (policy v5)
        val schedule = assertNotNull(loadLocalSchedule(KelmaDatabase(driver).kelmaQueries, 7))
        assertEquals(3.5, schedule.stability)
        assertNull(schedule.stabilityFast)
        driver.close()
    }
}

private fun withStore(name: String, block: (PersistentCollectionStore) -> Unit) {
    val directory = Files.createTempDirectory(name).toFile()
    val driver = openDesktopDatabase(directory.resolve("kelma.db"))
    try {
        block(PersistentCollectionStore(KelmaDatabase(driver)))
    } finally {
        driver.close()
        directory.deleteRecursively()
    }
}

private fun expectedFsrs7Card(reviews: List<Pair<Long, Int>>): Card {
    val scheduler = Scheduler7(Fsrs7Config.default())
    val events = reviews.map { (at, ease) -> ReviewEvent(at, 1, FsrsRating.fromValue(ease), at) }
    return scheduler.replay(Card.new(1, reviews.first().first), events).last().card
}

private fun fsrs7Response(version: Long, switchedAt: Long? = null): SchedulerProfileResponse = SchedulerProfileResponse(
    profile = CloudSchedulerProfile(
        version = version,
        algorithm = "fsrs-7",
        schedulerVersion = if (switchedAt == null) "7.0.0-kelma.1" else "7.0.0-kelma.2",
        fsrs7 = Fsrs7ProfileSettings(),
        configHash = "fsrs7-$version",
        fsrs7SwitchedAtMillis = switchedAt,
    ),
)

/** Plus a card answered Again, then Good at its 1-minute step three weeks ago and never again: it is still at its
 * 10-minute learning step under FSRS-6 and FSRS-7 alike. */
private fun youngCardCollection(): SyncedCollection {
    val learnedAt = Fsrs7Now - 21 * MillisPerDay
    val reviews = listOf(learnedAt to 1, learnedAt + 60_000L to 3)
        .map { (at, ease) -> SyncReview(at, 2, "fsrs7-young", 0, "Deck", ease = ease) }
    return fsrs7Collection().let {
        it.copy(
            cards = it.cards + (2L to SyncCard(2, "fsrs7-young", "Deck")),
            reviews = it.reviews + reviews.associateBy(SyncReview::reviewId),
        )
    }
}

private const val Fsrs7Now = 1_800_000_000_000L

private val Fsrs7Reviews = listOf(
    SyncReview(Fsrs7Now - 20 * MillisPerDay, 1, "fsrs7-note", 0, "Deck", ease = 3),
    SyncReview(Fsrs7Now - 20 * MillisPerDay + 600_000, 1, "fsrs7-note", 0, "Deck", ease = 3),
    SyncReview(Fsrs7Now - 2 * MillisPerDay, 1, "fsrs7-note", 0, "Deck", ease = 3),
)

private fun fsrs7Collection(): SyncedCollection = SyncedCollection(
    cards = mapOf(1L to SyncCard(1, "fsrs7-note", "Deck")),
    reviews = Fsrs7Reviews.associateBy(SyncReview::reviewId),
    deckNames = setOf("Deck"),
)

private val Fsrs7Auth = StoredSyncAuth(
    token = "fsrs7-token",
    clientId = "fsrs7-client",
    endpoint = "https://acceptance.kelma.invalid",
    username = "fsrs7@example.com",
)
