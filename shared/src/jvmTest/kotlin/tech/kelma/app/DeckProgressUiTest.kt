package tech.kelma.app

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class DeckProgressUiTest {
    private val french = DeckSummary(
        id = "French",
        name = "French",
        cards = emptyList(),
        newCount = 10,
        learningCount = 3,
        dueCount = 14,
        stages = CardStageCounts(unreviewed = 51, inReview = 3, memorizing = 39, stable = 3),
        today = CardStageCounts(unreviewed = 10, inReview = 3, memorizing = 12, stable = 2),
    )
    private val spanish = french.copy(
        id = "Spanish",
        name = "Spanish",
        newCount = 0,
        learningCount = 0,
        dueCount = 0,
        stages = CardStageCounts(stable = 12),
        today = CardStageCounts(),
    )

    @Test
    fun desktopShowsAllCardsAndTodayWhilePhonesShowOnlyToday() = runComposeUiTest {
        var desktop by mutableStateOf(true)
        setContent {
            KelmaTheme {
                if (desktop) {
                    TestDesktopDeckList(decks = listOf(french, spanish), onOpenDeck = {})
                } else {
                    Column {
                        MobileDeckRow(french, onClick = {})
                        MobileDeckRow(spanish, onClick = {})
                    }
                }
            }
        }
        onNodeWithText("All Cards").assertExists()
        onNodeWithTag("deck-cards-French", useUnmergedTree = true)
            .assert(hasContentDescription("All cards: 51 unreviewed, 3 in review, 39 memorizing, 3 stable"))
        repeat(2) {
            onNodeWithTag("deck-today-French", useUnmergedTree = true)
                .assert(hasContentDescription("27 today: 10 unreviewed, 3 in review, 12 memorizing, 2 stable"))
            onNodeWithTag("deck-today-Spanish", useUnmergedTree = true).assert(hasContentDescription("Done for today"))
            onNodeWithText("0", useUnmergedTree = true).assertDoesNotExist()
            desktop = false
            waitForIdle()
        }
        onNodeWithTag("deck-cards-French", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun hoveringTodayShowsTodaysCardsByStageAndHoveringAllCardsTheDecks() = runComposeUiTest {
        setContent { KelmaTheme { TestDesktopDeckList(decks = listOf(french), onOpenDeck = {}) } }

        onNodeWithTag("deck-today-French", useUnmergedTree = true).performMouseInput { moveTo(center) }
        waitUntil(timeoutMillis = 3_000) { breakdownShows() }
        // Each stage and its count, adding up to today's 27, and nothing else: the total is already in the row.
        assertBreakdown(listOf("Unreviewed" to "10", "In Review" to "3", "Memorizing" to "12", "Stable" to "2"))

        onNodeWithTag("deck-today-French", useUnmergedTree = true).performMouseInput { moveTo(Offset(-400f, -400f)) }
        waitUntil(timeoutMillis = 3_000) { !breakdownShows() }
        onNodeWithTag("deck-cards-French", useUnmergedTree = true).performMouseInput { moveTo(center) }
        waitUntil(timeoutMillis = 3_000) { breakdownShows() }
        assertBreakdown(listOf("Unreviewed" to "51", "In Review" to "3", "Memorizing" to "39", "Stable" to "3"))
    }

    @Test
    fun onPhonesTouchingAndHoldingTodayShowsTodaysCardsAndATapStillOpensTheDeck() = runComposeUiTest {
        val opened = AtomicReference<String?>(null)
        setContent { KelmaTheme { MobileDeckRow(french, onClick = { opened.set("French") }) } }

        onNodeWithTag("deck-today-French", useUnmergedTree = true).performTouchInput { longClick() }

        waitUntil(timeoutMillis = 3_000) { breakdownShows() }
        assertBreakdown(listOf("Unreviewed" to "10", "In Review" to "3", "Memorizing" to "12", "Stable" to "2"))
        onNodeWithText("French").performClick()
        assertEquals("French", opened.get())
    }

    @Test
    fun thePhoneGearChoosesADeckThenActsOnIt() = runComposeUiTest {
        val optioned = AtomicReference<String?>(null)
        val management = DeckManagementActions(
            onAddCards = {},
            onBrowseCards = {},
            onOptions = { optioned.set(it) },
            onExport = {},
            onRename = { _, _ -> null },
            onDelete = { null },
        )
        setContent { KelmaTheme { DeckGear(listOf(french, spanish), management, desktop = false) } }

        onNodeWithTag("deck-gear").performClick()
        onNodeWithText("Choose a deck").assertExists()
        onNodeWithTag("deck-gear-choose-Spanish").performClick()
        onNodeWithTag("deck-gear-back").assert(hasText("Spanish"))
        onNodeWithTag("deck-menu-options").performClick()

        assertEquals("Spanish", optioned.get())
        waitUntil(timeoutMillis = 3_000) { onAllNodes(hasTestTag("deck-gear-back")).fetchSemanticsNodes().isEmpty() }
    }

    private fun SemanticsNodeInteractionsProvider.breakdownShows(): Boolean =
        onAllNodes(hasTestTag("stage-breakdown")).fetchSemanticsNodes().isNotEmpty()

    private fun SemanticsNodeInteractionsProvider.assertBreakdown(lines: List<Pair<String, String>>) {
        val texts = onNodeWithTag("stage-breakdown", useUnmergedTree = true).fetchSemanticsNode()
            .let { node -> collectTexts(node) }
        assertEquals(lines.flatMap { listOf(it.first, it.second) }, texts)
    }

    private fun collectTexts(node: SemanticsNode): List<String> {
        val own = if (SemanticsProperties.Text in node.config) node.config[SemanticsProperties.Text] else emptyList()
        return own.map { it.text } + node.children.flatMap(::collectTexts)
    }
}
