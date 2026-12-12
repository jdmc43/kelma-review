package tech.kelma.app

import kotlinx.datetime.LocalDate
import tech.kelma.app.PluginCapability.NotesRead
import tech.kelma.app.PluginCapability.NotesWrite
import tech.kelma.app.assistant.AssistantFixture
import tech.kelma.plugin.KelmaDeckCounts
import tech.kelma.plugin.KelmaPluginException
import tech.kelma.plugin.KelmaPluginException.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** The plugin API's deck counts, daily totals, and deck options and presets (part B). */
class PluginDecksApiTest {
    private val fixture = AssistantFixture()
    private val collection = PluginCollectionBridge(fixture.collection, setOf(NotesRead, NotesWrite))

    private fun assertKind(kind: Kind, call: () -> Unit) =
        assertEquals(kind, assertFailsWith<KelmaPluginException> { call() }.kind)

    private fun presetOf(deck: String) = collection.decks().single { it.name == deck }.presetId

    @Test
    fun countsAndTheQueueAreTheDeckListsAndTheReviewers() {
        assertEquals(
            listOf(KelmaDeckCounts("German", newCount = 1, learningCount = 0, reviewCount = 0, cardCount = 2)),
            collection.deckCounts(listOf("german", "Nowhere")),
            "by the deck's own name; one new card a note a day; a deck that doesn't exist is left out",
        )
        assertEquals(listOf(11L), collection.queue("German"))
        assertKind(Kind.NotFound) { collection.queue("Nowhere") }

        collection.answer(11L, answer = 1, takenMillis = 4_000L)
        assertEquals(
            listOf(KelmaDeckCounts("German", newCount = 0, learningCount = 1, reviewCount = 0, cardCount = 2)),
            collection.deckCounts(listOf("German")),
            "Forgot keeps it in today's learning; its sibling waits for tomorrow",
        )
        assertEquals(listOf(11L), collection.queue("German"))
    }

    @Test
    fun answersAreCountedByTheLearnersStudyDay() {
        assertEquals(0, collection.reviewedToday())
        assertEquals(emptyMap(), collection.reviewedByDay())
        collection.answer(11L, answer = 3, takenMillis = 4_000L)
        collection.answer(12L, answer = 3, takenMillis = 4_000L)
        collection.reset(listOf(12L))
        val today = LocalDate.fromEpochDays(studyDayAt(AssistantFixture.Now, AccountStudyDayPolicy())).toString()
        assertEquals(2, collection.reviewedToday())
        assertEquals(mapOf(today to 2), collection.reviewedByDay(), "Reset Card isn't an answer")
    }

    @Test
    fun presetsAreMadeSharedChangedAndDeletedAsTheOptionsScreenDoes() {
        val own = collection.deckOptions("German")
        assertEquals(DeckOptions().toKelma(), own)
        val intense = collection.createPreset("Intense", own.copy(newCardsPerDay = 50))
        assertEquals(emptyList(), intense.decks, "a new preset isn't used yet")
        assertNull(presetOf("German"))

        collection.assignPreset("German", intense.id)
        assertEquals(intense.id, presetOf("German"))
        assertEquals(50, collection.deckOptions("German").newCardsPerDay)
        collection.saveDeckOptions("German", own.copy(newCardsPerDay = 30))
        assertEquals(30, collection.presets().single().options.newCardsPerDay, "saved into the deck's preset")
        assertEquals(listOf("German"), collection.presets().single().decks)

        collection.updatePreset(intense.id, own.copy(newCardsPerDay = 30, desiredRetention = 0.85))
        assertEquals(0.85, collection.deckOptions("German").desiredRetention)
        val gentle = collection.clonePreset(intense.id, "Gentle")
        assertEquals(0.85, gentle.options.desiredRetention)
        assertKind(Kind.Invalid) { collection.renamePreset(gentle.id, " intense ") }
        collection.renamePreset(gentle.id, "Calm")
        assertEquals(listOf("Calm", "Intense"), collection.presets().map { it.name })

        assertEquals(DeckOptions().toKelma(), collection.createPreset("Plain", null).options, "a new deck's options")
        collection.deletePreset(collection.presets().single { it.name == "Plain" }.id)
        collection.deletePreset(intense.id)
        assertNull(presetOf("German"))
        assertEquals(30, collection.deckOptions("German").newCardsPerDay, "the deck keeps its options as its own")
        collection.assignPreset("German", gentle.id)
        collection.assignPreset("German", null)
        assertNull(presetOf("German"))

        assertKind(Kind.NotFound) { collection.updatePreset("gone", own) }
        assertKind(Kind.NotFound) { collection.clonePreset("gone", "Copy") }
        assertKind(Kind.Invalid) { collection.saveDeckOptions("German", own.copy(newCardsPerDay = -1)) }
    }
}
