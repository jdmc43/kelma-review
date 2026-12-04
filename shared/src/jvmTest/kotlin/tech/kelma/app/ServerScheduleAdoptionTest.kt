package tech.kelma.app

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import tech.kelma.db.KelmaDatabase

/**
 * RWKV dates exist only on KelmaSync. The app replays its fallback FSRS and takes the server's date for every card
 * the server projected through the history the device knows.
 */
class ServerScheduleAdoptionTest {
    @Test
    fun anRwkvAccountTakesTheServersDateForCardsItProjected() = withStore("kelma-rwkv-adopt") { store ->
        store.saveSignedInState(Auth, collection(rwkvScheduling()), Now)
        store.observeCloudSchedulerProfile(rwkvView(), Now)

        val schedule = store.load(Now).localReviews.schedules.getValue(1)
        assertEquals(ReviewPhase.Review, schedule.phase)
        assertEquals(ServerDays, schedule.scheduledDays)
        assertEquals(expectedServerDue(store), schedule.dueAtMillis)
    }

    @Test
    fun switchingTheAccountToRwkvAdoptsWithoutANewDownload() = withStore("kelma-rwkv-switch") { store ->
        store.saveSignedInState(Auth, collection(rwkvScheduling()), Now)
        val fallback = store.load(Now).localReviews.schedules.getValue(1)
        assertNotEquals(ServerDays, fallback.scheduledDays)

        store.observeCloudSchedulerProfile(rwkvView(), Now)
        assertEquals(expectedServerDue(store), store.load(Now).localReviews.schedules.getValue(1).dueAtMillis)

        store.observeCloudSchedulerProfile(SchedulerProfileResponse(CloudSchedulerProfile(version = 3)), Now)
        assertEquals(fallback, store.load(Now).localReviews.schedules.getValue(1))
    }

    @Test
    fun anAnswerSinceTheLastSyncKeepsTheInterimFsrsDate() = withStore("kelma-rwkv-interim") { store ->
        store.saveSignedInState(Auth, collection(rwkvScheduling()), Now)
        store.observeCloudSchedulerProfile(rwkvView(), Now)

        store.recordReview(collection(rwkvScheduling()).cards.getValue(1), Rating.Good, Now)

        val schedule = store.load(Now).localReviews.schedules.getValue(1)
        assertEquals(Now, schedule.lastReviewAtMillis)
        assertNotEquals(LastReviewAt + ServerDays * MillisPerDay, schedule.dueAtMillis)
    }

    @Test
    fun aModelThatIsNotReadyAndOtherAlgorithmsKeepTheLocalReplay() = withStore("kelma-rwkv-pending") { store ->
        store.saveSignedInState(Auth, collection(rwkvScheduling(status = "replaying")), Now)
        store.observeCloudSchedulerProfile(rwkvView(), Now)
        assertNotEquals(ServerDays, store.load(Now).localReviews.schedules.getValue(1).scheduledDays)

        store.saveSignedInState(Auth, collection(rwkvScheduling(algorithm = "fsrs-6")), Now)
        assertNotEquals(ServerDays, store.load(Now).localReviews.schedules.getValue(1).scheduledDays)
    }

    private fun expectedServerDue(store: PersistentCollectionStore): Long =
        store.load(Now).localReviews.schedules.getValue(1)
            .copy(dueAtMillis = LastReviewAt + ServerDays * MillisPerDay)
            .alignedToStudyDay(store.loadStudyDayPolicy()).dueAtMillis
}

private const val Now = 1_800_000_000_000L
private const val ServerDays = 2
private val Reviews = listOf(
    SyncReview(Now - 30 * MillisPerDay, 1, "rwkv-note", 0, "Deck", ease = 3),
    SyncReview(Now - 25 * MillisPerDay, 1, "rwkv-note", 0, "Deck", ease = 3),
    SyncReview(Now - 3 * MillisPerDay, 1, "rwkv-note", 0, "Deck", ease = 3),
)
private val LastReviewAt = Reviews.last().reviewId

private fun rwkvScheduling(status: String = "ready", algorithm: String = "rwkv"): JsonObject = buildJsonObject {
    put("type", 2)
    put("queue", 2)
    put("ivl", ServerDays)
    put(
        "_kelma_fsrs",
        buildJsonObject {
            put("algorithm", algorithm)
            put("rwkv_status", status)
            put("through_review_id", LastReviewAt)
            put("due_at_millis", LastReviewAt + ServerDays * MillisPerDay)
        },
    )
}

private fun collection(scheduling: JsonObject): SyncedCollection = SyncedCollection(
    cards = mapOf(1L to SyncCard(1, "rwkv-note", "Deck", scheduling = scheduling)),
    reviews = Reviews.associateBy(SyncReview::reviewId),
    deckNames = setOf("Deck"),
)

/** What KelmaSync shows an FSRS-only client of an RWKV account: the fallback, plus the real algorithm. */
private fun rwkvView(): SchedulerProfileResponse = SchedulerProfileResponse(
    CloudSchedulerProfile(version = 2, algorithm = "fsrs-6", accountAlgorithm = "rwkv", configHash = "rwkv-2"),
)

private val Auth = StoredSyncAuth(
    token = "rwkv-token",
    clientId = "rwkv-client",
    endpoint = "https://acceptance.kelma.invalid",
    username = "rwkv@example.com",
)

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
