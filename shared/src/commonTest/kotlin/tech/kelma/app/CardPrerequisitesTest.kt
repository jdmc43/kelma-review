package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What prerequisite views show: needs, unlocks, why a card waits, the picker and the neighbourhood graph. */
class CardPrerequisitesTest {
    private val amine = SyncCard(1, "amine", "Chemistry")
    private val acid = SyncCard(2, "acid", "Chemistry")
    private val amino = SyncCard(3, "amino", "Chemistry")
    private val lysine = SyncCard(4, "lysine", "Chemistry")
    private val collection = SyncedCollection(
        notes = listOf(amine, acid, amino, lysine).associate {
            it.noteGuid to SyncNote(it.noteGuid, fields = listOf("Draw <b>${it.noteGuid}</b>", "back"))
        },
        cards = listOf(amine, acid, amino, lysine).associateBy(SyncCard::cardId),
    )
    private val links = setOf(
        CardLink(amine.cardKey, amino.cardKey),
        CardLink(acid.cardKey, amino.cardKey),
        CardLink(amino.cardKey, lysine.cardKey),
    )

    private fun model(vararg ratings: Pair<SyncCard, Rating>) = CardPrerequisites(
        collection,
        links,
        ratings.associate { (card, rating) ->
            card.cardId to LocalCardSchedule(
                card.cardId, ReviewPhase.Review, 0, 1.0, 5.0, 1, 1, 0, 0, lastRating = rating,
            )
        },
        emptyMap(),
    )

    @Test
    fun aCardShowsWhatItNeedsWhatItUnlocksAndWhyItWaits() {
        val prerequisites = model(amine to Rating.Good, acid to Rating.Again)
        val view = checkNotNull(prerequisites.view(amino.cardId))
        assertEquals(PrerequisiteCardState.Waiting, view.card.state)
        assertEquals(listOf("Draw acid", "Draw amine"), view.needs.map(PrerequisiteCard::front))
        assertEquals(
            listOf(PrerequisiteCardState.Failed, PrerequisiteCardState.Passed),
            view.needs.map(PrerequisiteCard::state),
        )
        assertEquals(listOf("Draw lysine"), view.unlocks.map(PrerequisiteCard::front))
        assertEquals("Draw acid (last answer Forgot)", prerequisites.waitingLabel(amino.cardId))
        assertEquals("Draw amino (waiting itself)", prerequisites.waitingLabel(lysine.cardId))
        assertNull(prerequisites.waitingLabel(amine.cardId))
        assertEquals(setOf(amino.cardId, lysine.cardId), prerequisites.waitingCardIds)
    }

    @Test
    fun thePickerFindsCardsByEveryWordOfTheirFront() {
        val found = model().search("draw ACID", excluding = amino.cardKey)
        assertEquals(listOf(acid.cardKey), found.map(PrerequisiteCard::key))
        assertTrue(model().search("draw", excluding = amino.cardKey).none { it.key == amino.cardKey })
        assertTrue(model().search("   ", excluding = amino.cardKey).isEmpty())
    }

    @Test
    fun theGraphPutsPrerequisitesBelowTheCardsTheyUnlock() {
        val graph = checkNotNull(model(amine to Rating.Good).graph(amino.cardId))
        val layer = graph.nodes.associate { it.card.key to it.layer }
        assertEquals(0, layer[amine.cardKey])
        assertEquals(0, layer[acid.cardKey])
        assertEquals(1, layer[amino.cardKey])
        assertEquals(2, layer[lysine.cardKey])
        assertEquals(3, graph.layerCount)
        assertEquals(3, graph.edges.size)
        assertTrue(graph.nodes.single { it.focus }.card.key == amino.cardKey)
        // One level out from the amine card: the amino-acid card only.
        val near = model().graph(amine.cardId, depth = 1)?.nodes?.map { it.card.key }?.toSet()
        assertEquals(setOf(amine.cardKey, amino.cardKey), near)
    }

    @Test
    fun aLinkToADeletedCardShowsAsMissing() {
        val gone = CardKey("gone", 0)
        val prerequisites = CardPrerequisites(collection, links + CardLink(gone, amine.cardKey), emptyMap(), emptyMap())
        val view = checkNotNull(prerequisites.view(amine.cardId))
        assertEquals(PrerequisiteCardState.Missing, view.needs.single().state)
        assertTrue(view.waitingFor.isEmpty(), "a deleted prerequisite is ignored")
    }
}
