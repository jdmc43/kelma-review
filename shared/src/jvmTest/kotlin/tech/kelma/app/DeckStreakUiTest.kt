package tech.kelma.app

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class DeckStreakUiTest {
    private val decks = listOf("French", "Spanish", "German").map { DeckSummary(it, it, emptyList(), 1, 0, 2) }
    private val streaks = mapOf(
        "French" to ReviewStreak(
            current = 12, best = 30, freezes = 2, today = StreakDay.Met, todayDone = true,
            todayCards = 8, todayCardsDone = 8,
        ),
        "Spanish" to ReviewStreak(
            current = 3, best = 3, freezes = 1, today = StreakDay.Short, todayCards = 8, todayCardsDone = 5,
        ),
        "German" to ReviewStreak(best = 9, today = StreakDay.Missed, todayCards = 4),
    )

    @Test
    fun eachDeckShowsHowMuchOfTodayIsDoneAndItsBlueFlameOnDesktopAndPhones() = runComposeUiTest {
        var desktop by mutableStateOf(true)
        setContent {
            KelmaTheme {
                if (desktop) {
                    DesktopDeckListScreen(
                        decks = decks,
                        signedIn = false,
                        syncing = false,
                        syncMessage = null,
                        syncMessageIsError = false,
                        summary = "",
                        localCardCount = 0,
                        canUndo = false,
                        onUndo = {},
                        onAdd = {},
                        onCreateDeck = { null },
                        deckManagement = DeckManagementActions({}, {}, {}, {}, { _, _ -> null }, { null }),
                        onOpenDeck = {},
                        onSignIn = {},
                        onSync = {},
                        deckStreaks = streaks,
                    )
                } else {
                    Column { decks.forEach { MobileDeckRow(it, streak = streaks[it.id], onClick = {}) } }
                }
            }
        }
        repeat(2) {
            if (desktop) listOf("Done", "Streak").forEach { onNodeWithText(it).assertExists() }
            onNodeWithTag("deck-streak-French", useUnmergedTree = true)
                .assert(hasContentDescription("12-day streak, done today"))
            onNodeWithTag("deck-streak-Spanish", useUnmergedTree = true)
                .assert(hasContentDescription("3-day streak, finish today's cards to keep it"))
            onNodeWithTag("deck-streak-German", useUnmergedTree = true).assertDoesNotExist()
            // Done: the share while the day is under way, a closed ring once it counts, nothing before it starts.
            onNodeWithTag("deck-done-Spanish", useUnmergedTree = true)
                .assert(hasContentDescription("62% of today done"))
            onNodeWithTag("deck-done-French", useUnmergedTree = true).assert(hasContentDescription("Today done"))
            onNodeWithTag("deck-done-German", useUnmergedTree = true).assertDoesNotExist()
            desktop = false
            waitForIdle()
        }
    }

    @Test
    fun hoveringOrHoldingTheFlameShowsTheBestTheFreezesAndToday() = runComposeUiTest {
        var desktop by mutableStateOf(true)
        setContent {
            KelmaTheme {
                Column { MobileDeckRow(decks.first(), streak = streaks["French"], onClick = {}) }
                if (desktop) DeckStreakMark(streaks["Spanish"], desktop = true, deckId = "Spanish")
            }
        }
        onNodeWithTag("deck-streak-Spanish", useUnmergedTree = true).performMouseInput { moveTo(center) }
        waitUntil(timeoutMillis = 3_000) { onAllNodes(hasTestTag("streak-card")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Best: 3 days").assertExists()
        onNodeWithText("Finish today's cards to keep it").assertExists()
        desktop = false
        waitForIdle()
        onNodeWithTag("deck-streak-French", useUnmergedTree = true).performTouchInput { longClick() }
        waitUntil(timeoutMillis = 3_000) { onAllNodes(hasTestTag("streak-card")).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Best: 30 days").assertExists()
        onNodeWithText("2 freezes").assertExists()
        onNodeWithText("Done today").assertExists()
    }
}
