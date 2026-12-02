package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import tech.kelma.db.KelmaDatabase

/** The deck's maximum answer time caps each review, never the day's or the round's total. */
class ReviewTimeTotalsTest {
    @Test
    fun todaysStudyTimeAddsEveryReviewEachCappedOnItsOwn() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = PersistentCollectionStore(KelmaDatabase(driver))
        store.saveDeckOptions("Timed", DeckOptions(maximumAnswerSeconds = 60))
        val cards = (1..3).map { index ->
            store.addLocalNote(AddNoteDraft("Timed", "front $index", "back"), noteGuid = "timed-$index")
                .let { added -> added.content.cards.getValue(added.cardId) }
        }
        val start = 1_800_000_000_000L

        store.recordReview(cards[0], Rating.Good, reviewedAtMillis = start, durationMillis = 45_000L)
        store.recordReview(cards[1], Rating.Good, reviewedAtMillis = start + 120_000L, durationMillis = 90_000L)
        val snapshot = store.recordReview(
            cards[2],
            Rating.Good,
            reviewedAtMillis = start + 150_000L,
            durationMillis = 30_000L,
        ).snapshot

        assertEquals(3, snapshot.reviewedToday)
        assertEquals(45_000L + 60_000L + 30_000L, snapshot.studiedMillisToday)
        assertEquals(135_000L, store.loadLocalReviews(start + 150_000L).studiedMillisToday)
        driver.close()
    }
}
