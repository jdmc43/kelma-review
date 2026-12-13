package tech.kelma.app

import tech.kelma.app.PluginCapability.NotesRead
import tech.kelma.app.PluginCapability.NotesWrite
import tech.kelma.app.assistant.AssistantFixture
import tech.kelma.plugin.KelmaDeck
import tech.kelma.plugin.KelmaPluginException
import tech.kelma.plugin.KelmaPluginException.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The plugin API's cards as the reviewer shows them, their history, and answering and rescheduling them (part B). */
class PluginSchedulingApiTest {
    private val fixture = AssistantFixture()
    private val collection = PluginCollectionBridge(fixture.collection, setOf(NotesRead, NotesWrite))

    private fun assertKind(kind: Kind, call: () -> Unit) =
        assertEquals(kind, assertFailsWith<KelmaPluginException> { call() }.kind)

    @Test
    fun aCardRendersAsTheReviewerShowsIt() {
        val card = collection.render(11L)!!
        assertEquals("Hund", card.question)
        assertEquals("dog", card.answer, "what the answer adds below the question")
        assertEquals(".card {}", card.css)
        assertNull(collection.render(404L))
    }

    @Test
    fun theNextReviewsAreWhatTheAnswerButtonsShow() {
        val next = collection.nextReviews(11L)
        assertEquals(listOf(1, 2, 3, 4), next.map { it.answer })
        val due = next.map { it.dueAtMillis }
        assertEquals(due.sorted(), due, "a better answer is never due sooner")
        assertTrue(next.last().intervalDays >= 1, "Quick on a new card lasts at least a day")
        assertKind(Kind.NotFound) { collection.nextReviews(404L) }
    }

    @Test
    fun anAnswerIsRecordedAsTheReviewersAndShowsInTheHistory() {
        assertEquals(emptyList(), collection.reviews(listOf(11L)))
        collection.answer(11L, answer = 3, takenMillis = 5_000L)
        val review = collection.reviews(listOf(11L, 12L)).single()
        assertEquals(11L, review.cardId)
        assertEquals(3, review.answer)
        assertEquals(5_000L, review.takenMillis)
        assertEquals(listOf(review), collection.reviewsSince(review.id - 1))
        assertEquals(emptyList(), collection.reviewsSince(review.id))
        assertFalse(collection.cards(listOf(11L)).single().phase == "new", "the card is under way")

        collection.reset(listOf(11L))
        assertEquals("new", collection.cards(listOf(11L)).single().phase, "Reset Card starts it again")
    }

    @Test
    fun cardsAreRescheduledFlaggedAndBuriedAsTheReviewersMenuDoes() {
        collection.setDueDate(listOf(12L), daysFromToday = 3)
        val today = studyDayAt(AssistantFixture.Now, AccountStudyDayPolicy())
        assertEquals((today + 3) * MillisPerDay, collection.cards(listOf(12L)).single().dueAtMillis)

        collection.setFlag(listOf(11L), 2)
        assertEquals(2, collection.cards(listOf(11L)).single().flag)
        collection.setFlag(listOf(11L), 0)
        assertEquals(0, collection.cards(listOf(11L)).single().flag)

        collection.setBuried(listOf(11L), true)
        assertTrue(collection.cards(listOf(11L)).single().buried)
        collection.setBuried(listOf(11L), false)
        assertFalse(collection.cards(listOf(11L)).single().buried)

        collection.createDeck("Scratch::Inside")
        collection.renameDeck("Scratch", "Draft")
        assertEquals(listOf("Draft", "Draft::Inside"), collection.decks().map(KelmaDeck::name).filter {
            it.startsWith("Draft") || it.startsWith("Scratch")
        })
        collection.deleteDeck("Draft")
        assertFalse(collection.decks().any { it.name.startsWith("Draft") })
    }

    @Test
    fun itRefusesWhatTheReviewerWouldNotDo() {
        assertKind(Kind.Invalid) { collection.answer(11L, answer = 5, takenMillis = 0L) }
        assertKind(Kind.NotFound) { collection.answer(404L, answer = 1, takenMillis = 0L) }
        assertKind(Kind.Invalid) { collection.setDueDate(listOf(11L), daysFromToday = -1) }
        assertKind(Kind.Invalid) { collection.setFlag(listOf(11L), 9) }
        assertKind(Kind.Invalid) { collection.renameDeck("Nowhere", "Somewhere") }
        val readOnly = PluginCollectionBridge(fixture.collection, setOf(NotesRead))
        assertEquals(4, readOnly.nextReviews(11L).size)
        assertKind(Kind.NotAllowed) { readOnly.answer(11L, 3, 0L) }
    }
}
