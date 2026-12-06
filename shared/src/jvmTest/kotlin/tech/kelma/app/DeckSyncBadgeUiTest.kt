package tech.kelma.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DeckSyncBadgeUiTest {
    private val pending = PendingDeckChanges(
        addedCardIds = setOf(1),
        changedCardIds = setOf(2, 3),
    )

    @Test
    fun pendingBadgeHasReadableCenteredBounds() = runComposeUiTest {
        setContent { KelmaTheme { DeckSyncBadge(pending, Modifier.testTag("deck-sync-badge")) } }

        onNodeWithTag("deck-sync-badge", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertWidthIsEqualTo(40.dp)
            .assertHeightIsEqualTo(20.dp)
    }

    @Test
    fun theBadgeSaysWhatItsMarksMean() = runComposeUiTest {
        assertEquals("1 new and 2 changed cards waiting to sync", deckSyncBadgeDescription(pending))
        assertEquals("1 new card waiting to sync", deckSyncBadgeDescription(PendingDeckChanges(setOf(1))))
        assertEquals("No changes waiting to sync", deckSyncBadgeDescription(PendingDeckChanges()))
        setContent { KelmaTheme { DeckSyncBadge(pending, Modifier.testTag("deck-sync-badge")) } }

        onNodeWithContentDescription("1 new and 2 changed cards waiting to sync").assertIsDisplayed()
    }

    @Test
    fun mobileDeckRowDisplaysSyncBadge() = runComposeUiTest {
        val deck = DeckSummary("Arabic", "Arabic", emptyList(), 0, 0, 0, pending)
        setContent {
            KelmaTheme {
                Box(Modifier.width(360.dp)) {
                    MobileDeckRow(deck, onClick = {})
                }
            }
        }

        onNodeWithText("+1 ~2").assertIsDisplayed()
    }

    @Test
    fun mobileDeckNamesLineUpByDepthWithASmallDisclosure() = runComposeUiTest {
        setContent {
            KelmaTheme {
                Column(Modifier.width(360.dp)) {
                    MobileDeckRow(
                        deck = DeckSummary("Parent", "Parent", emptyList(), 0, 0, 0),
                        hasChildren = true,
                        onClick = {},
                    )
                    MobileDeckRow(
                        deck = DeckSummary("Parent::Child", "Parent::Child", emptyList(), 0, 0, 0),
                        depth = 1,
                        onClick = {},
                    )
                    MobileDeckRow(
                        deck = DeckSummary("Standalone", "Standalone", emptyList(), 0, 0, 0),
                        onClick = {},
                    )
                }
            }
        }

        onNodeWithText("Standalone").assertHeightIsEqualTo(48.dp)
        fun left(text: String) = onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
        assertEquals(left("Parent"), left("Standalone"))
        assertTrue(left("Child") > left("Parent"))
        onNodeWithContentDescription("Collapse deck Parent").assertWidthIsEqualTo(MobileDeckDisclosureWidth)
        onNodeWithContentDescription("Collapse deck Parent", useUnmergedTree = true).assertWidthIsEqualTo(18.dp)
    }

    @Test
    fun mobileParentDeckHasIndependentCollapseControl() = runComposeUiTest {
        val collapsed = AtomicBoolean(false)
        val opened = AtomicBoolean(false)
        val deck = DeckSummary("Parent", "Parent", emptyList(), 0, 0, 0)
        setContent {
            KelmaTheme {
                Box(Modifier.width(360.dp)) {
                    MobileDeckRow(
                        deck = deck,
                        hasChildren = true,
                        onToggleCollapsed = { collapsed.set(true) },
                        onClick = { opened.set(true) },
                    )
                }
            }
        }

        onNodeWithContentDescription("Collapse deck Parent").performClick()

        assertTrue(collapsed.get())
        assertFalse(opened.get())
    }
}
