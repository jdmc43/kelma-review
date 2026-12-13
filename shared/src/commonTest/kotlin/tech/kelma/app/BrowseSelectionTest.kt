package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BrowseSelectionTest {
    private val rows = listOf(10L, 20L, 30L, 40L, 50L)

    @Test
    fun aClickSelectsOneAndCommandClickAddsOrRemoves() {
        val one = BrowseSelection(20L)
        assertEquals(listOf(20L), one.cards(rows))
        val two = one.toggled(40L)
        assertEquals(listOf(40L, 20L), two.cards(rows), "the card clicked shows")
        assertEquals(2, two.count)
        val back = two.toggled(40L)
        assertEquals(listOf(20L), back.cards(rows), "clicking a selected card takes it out")
        assertFalse(40L in back)
        assertEquals(BrowseSelection(null, anchor = 20L), back.toggled(20L), "the last one out leaves none")
    }

    @Test
    fun shiftClickSelectsTheRowsFromTheAnchor() {
        val range = BrowseSelection(20L).ranged(40L, rows)
        assertEquals(listOf(40L, 20L, 30L), range.cards(rows))
        assertEquals(20L, range.anchor)
        val upward = range.ranged(10L, rows)
        assertEquals(listOf(10L, 20L), upward.cards(rows), "a new range from the same anchor replaces it")
        assertTrue(BrowseSelection(20L).toggled(50L).ranged(30L, rows).cards(rows) == listOf(30L, 40L, 50L))
    }

    @Test
    fun aPluginsCardsShowTheFirst() {
        val chosen = BrowseSelection.of(listOf(30L, 10L, 30L))
        assertEquals(listOf(30L, 10L), chosen.cards(rows))
        assertEquals(BrowseSelection(), BrowseSelection.of(emptyList()))
    }
}
