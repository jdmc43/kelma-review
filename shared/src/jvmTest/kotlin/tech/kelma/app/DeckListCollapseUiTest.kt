package tech.kelma.app

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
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
class DeckListCollapseUiTest {
    @Test
    fun desktopParentDeckCanCollapseAndExpandItsChildren() = runComposeUiTest {
        val opened = AtomicBoolean(false)
        setContent {
            KelmaTheme {
                TestDesktopDeckList(
                    decks = listOf(
                        deckSummary("Parent"),
                        deckSummary("Parent::Child"),
                        deckSummary("Other"),
                    ),
                    onOpenDeck = { opened.set(true) },
                )
            }
        }

        onNodeWithTag("deck-row-Parent::Child").assertIsDisplayed()
        onNodeWithContentDescription("Collapse deck Parent").performClick()
        onNodeWithTag("deck-row-Parent::Child").assertDoesNotExist()
        assertFalse(opened.get())
        onNodeWithContentDescription("Expand deck Parent").performClick()
        onNodeWithTag("deck-row-Parent::Child").assertIsDisplayed()
    }

    @Test
    fun syncMarksFormOneColumnBeforeTheSubdeckArrowOnDesktopAndPhones() = runComposeUiTest {
        val parent = deckSummary("Parent").copy(pendingChanges = PendingDeckChanges(addedCardIds = setOf(1)))
        val child = deckSummary("Parent::Child").copy(pendingChanges = PendingDeckChanges(changedCardIds = setOf(2)))
        var desktop by mutableStateOf(true)
        setContent {
            KelmaTheme {
                if (desktop) {
                    TestDesktopDeckList(decks = listOf(parent, child), onOpenDeck = {})
                } else {
                    Column {
                        MobileDeckRow(parent, depth = 0, hasChildren = true, onClick = {})
                        MobileDeckRow(child, depth = 1, onClick = {})
                    }
                }
            }
        }
        repeat(2) {
            val parentMark = onNodeWithText("+1", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val childMark = onNodeWithText("~1", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val arrow = onNodeWithContentDescription("Collapse deck Parent").getUnclippedBoundsInRoot()
            val parentName = onNodeWithText("Parent", useUnmergedTree = true).getUnclippedBoundsInRoot()
            val childName = onNodeWithText("Child", useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertTrue(parentMark.right <= arrow.left, "desktop=$desktop: sync mark comes before the arrow")
            assertTrue(arrow.right <= parentName.left, "desktop=$desktop: the arrow sits next to the name")
            assertEquals(parentMark.left, childMark.left, "desktop=$desktop: sync marks share a column")
            assertTrue(childName.left > parentName.left, "desktop=$desktop: subdecks stay indented")
            desktop = false
            waitForIdle()
        }
    }

    @Test
    fun desktopDeckRowsAreCompactLikeAnkis() = runComposeUiTest {
        setContent {
            KelmaTheme {
                TestDesktopDeckList(decks = listOf(deckSummary("Other")), onOpenDeck = {})
            }
        }
        onNodeWithTag("deck-row-Other").assertHeightIsEqualTo(32.dp)
    }
}

@Composable
private fun TestDesktopDeckList(
    decks: List<DeckSummary>,
    onOpenDeck: (DeckSummary) -> Unit,
) {
    var collapsedDeckIds by remember { mutableStateOf(emptySet<String>()) }
    DesktopDeckListScreen(
        decks = decks,
        signedIn = false,
        syncing = false,
        syncMessage = null,
        syncMessageIsError = false,
        studiedToday = 0,
        syncedCardCount = 0,
        localCardCount = 0,
        syncedMediaBytes = 0,
        canUndo = false,
        collapsedDeckIds = collapsedDeckIds,
        onDeckCollapsedChange = { deckId, collapsed ->
            collapsedDeckIds = if (collapsed) collapsedDeckIds + deckId else collapsedDeckIds - deckId
        },
        onUndo = {},
        onAdd = {},
        onCreateDeck = { null },
        deckManagement = DeckManagementActions(
            onAddCards = {},
            onBrowseCards = {},
            onOptions = {},
            onExport = {},
            onRename = { _, _ -> null },
            onDelete = { null },
        ),
        onOpenDeck = onOpenDeck,
        onSignIn = {},
        onSync = {},
    )
}

private fun deckSummary(name: String) = DeckSummary(
    id = name,
    name = name,
    cards = emptyList(),
    newCount = 0,
    learningCount = 0,
    dueCount = 0,
)
