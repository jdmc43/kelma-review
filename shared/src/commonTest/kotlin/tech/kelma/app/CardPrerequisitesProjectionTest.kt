package tech.kelma.app

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Card prerequisites in the deck projection and the open review session (ReviewFrontier.kt). */
class CardPrerequisitesProjectionTest {
    private val base = SyncCard(1, "base", "Chemistry::Basics")
    private val built = SyncCard(2, "built", "Chemistry::Molecules")
    private val other = SyncCard(3, "other", "Chemistry::Molecules")
    private val link = CardLink(base.cardKey, built.cardKey)

    @Test
    fun aWaitingCardIsLeftOutOfItsDeckAndCountedAsWaiting() = runTest {
        val collection = collectionOf(base, built, other)
        val content = LocalContentSnapshot(cardLinks = setOf(link))
        val reviews = LocalReviewSnapshot(studyDay = 0)
        val cache = DeckCountProjectionCache()
        val projected = cache.project(collection, content, reviews, 1_000, emptyMap(), null)
        val molecules = cache.project(collection, content, reviews, 1_000, emptyMap(), "Chemistry::Molecules")
            .deck("Chemistry::Molecules")
        assertEquals(1, molecules.newCount)
        assertEquals(listOf(3L), molecules.cards.map(ReviewCard::id))
        assertEquals(1, molecules.waitingCount)
        assertEquals(setOf(2L), molecules.waitingCardIds)
        assertEquals(1, projected.deck("Chemistry::Basics").newCount)
        assertEquals(2, projected.deck("Chemistry").newCount)
        assertEquals(1, projected.deck("Chemistry").waitingCount)
    }

    @Test
    fun answeringThePrerequisiteInAnotherDeckUnlocksTheDependentAndAnAgainHoldsItBack() = runTest {
        val collection = collectionOf(base, built)
        val content = LocalContentSnapshot(cardLinks = setOf(link))
        val cache = DeckCountProjectionCache()
        val reviews = LocalReviewSnapshot(studyDay = 0)
        val before = cache.project(collection, content, reviews, 1_000, emptyMap(), null)
        assertEquals(0, before.deck("Chemistry::Molecules").newCount)

        val passed = reviews.answered(base, Rating.Good, reviewedAt = 2_000)
        val unlocked = cache.project(collection, content, passed, 2_000, emptyMap(), null)
        assertEquals(1, unlocked.deck("Chemistry::Molecules").newCount)
        assertEquals(0, unlocked.deck("Chemistry::Molecules").waitingCount)

        val failed = passed.answered(base, Rating.Again, reviewedAt = 3_000)
        val heldBack = cache.project(collection, content, failed, 3_000, emptyMap(), null)
        assertEquals(0, heldBack.deck("Chemistry::Molecules").newCount)
        assertEquals(1, heldBack.deck("Chemistry::Molecules").waitingCount)
    }

    @Test
    fun theDependentsDeckSwitchDecides() = runTest {
        val collection = collectionOf(base, built).copy(
            deckRecords = mapOf(
                "Chemistry::Molecules" to SyncDeck(
                    "Chemistry::Molecules",
                    buildJsonObject { put("prerequisites", false) },
                ),
            ),
        )
        val projected = DeckCountProjectionCache().project(
            collection,
            LocalContentSnapshot(cardLinks = setOf(link)),
            LocalReviewSnapshot(studyDay = 0),
            1_000,
            emptyMap(),
            null,
        )
        assertEquals(1, projected.deck("Chemistry::Molecules").newCount)
        assertEquals(0, projected.deck("Chemistry::Molecules").waitingCount)

        // A local preset with the switch off counts the same.
        val local = LocalContentSnapshot(
            cardLinks = setOf(link),
            deckOptions = mapOf("Chemistry::Molecules" to DeckOptions(usePrerequisites = false)),
        )
        val withPreset = DeckCountProjectionCache().project(
            collectionOf(base, built), local, LocalReviewSnapshot(studyDay = 0), 1_000, emptyMap(), null,
        )
        assertEquals(1, withPreset.deck("Chemistry::Molecules").newCount)
    }

    @Test
    fun theOpenSessionFollowsTheFrontier() {
        val first = ReviewCard(id = 10, front = "a", back = "a")
        val composite = ReviewCard(id = 11, front = "b", back = "b")
        val later = ReviewCard(id = 12, front = "c", back = "c")
        var session = ReviewSession.start(listOf(first, later), emptyMap(), nowMillis = 0)
            .followFrontier(listOf(first, later), waiting = setOf(composite.id), nowMillis = 0)
        assertEquals(listOf(10L, 12L), session.cards.map(ReviewCard::id))

        // The composite unlocks (its parts were answered correctly): it joins the end of the session.
        session = session.followFrontier(listOf(first, later, composite), waiting = emptySet(), nowMillis = 0)
        assertEquals(listOf(10L, 12L, 11L), session.cards.map(ReviewCard::id))

        // A part fails again: the composite leaves the queue; the card on screen stays.
        session = session.followFrontier(listOf(first, later), waiting = setOf(composite.id), nowMillis = 0)
        assertEquals(listOf(10L, 12L), session.cards.map(ReviewCard::id))
        session = session.followFrontier(listOf(later), waiting = setOf(composite.id, first.id), nowMillis = 0)
        assertEquals(10L, session.currentCard?.id)
        assertTrue(session.regularQueue.none { it.id == first.id })
    }

    private fun LocalReviewSnapshot.answered(card: SyncCard, rating: Rating, reviewedAt: Long) = applying(
        RecordedReviewDelta(
            schedule = LocalCardSchedule(
                cardId = card.cardId,
                phase = ReviewPhase.Learning,
                dueAtMillis = reviewedAt + 600_000,
                stability = 1.0,
                difficulty = 5.0,
                scheduledDays = 0,
                repetitions = 1,
                lapses = 0,
                lastReviewAtMillis = reviewedAt,
                lastRating = rating,
            ),
            noteGuid = card.noteGuid,
            cardOrd = card.ord,
            deckName = card.deckName,
            reviewedAtMillis = reviewedAt,
            wasNew = schedules[card.cardId] == null,
            clearedDueDateOverride = false,
            pendingDownloadedCardId = null,
        ),
    )

    private fun List<DeckSummary>.deck(name: String): DeckSummary = single { it.name == name }

    private fun collectionOf(vararg cards: SyncCard): SyncedCollection = SyncedCollection(
        notes = cards.associate { it.noteGuid to SyncNote(it.noteGuid, fields = listOf(it.noteGuid, "back")) },
        cards = cards.associateBy(SyncCard::cardId),
        deckNames = cards.mapTo(mutableSetOf(), SyncCard::deckName),
    )
}
