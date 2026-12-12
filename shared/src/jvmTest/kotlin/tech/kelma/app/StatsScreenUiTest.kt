package tech.kelma.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class StatsScreenUiTest {
    @Test
    fun desktopStatsShowsHistoryAndToolbarNavigationIsFunctional() = runComposeUiTest {
        val opened = AtomicBoolean(false)
        val requestedDeck = AtomicReference<String?>(null)
        val stats = StudyStats(
            totalReviews = 120,
            reviewsToday = 12,
            studiedMillisToday = 600_000,
            recalledReviews = 90,
            forgottenReviews = 10,
            currentStreakDays = 5,
            cards = 50,
            dueCards = 7,
            daily = List(30) { DailyStudyStats(it.toLong(), it % 4, 1_000) },
        )
        setContent {
            CompositionLocalProvider(LocalOpenStats provides { opened.set(true) }) {
                KelmaTheme {
                    StatsScreen(
                        stats = stats,
                        syncing = false,
                        onDecks = {},
                        onAdd = {},
                        onBrowse = {},
                        onOptions = {},
                        onSync = {},
                        deckNames = listOf("Languages::French", "Solo"),
                        loadDeckStats = { deckName ->
                            requestedDeck.set(deckName)
                            StudyStats(totalReviews = 4, reviewsToday = 3, cards = 2)
                        },
                    )
                }
            }
        }

        onNodeWithText("Study history").assertIsDisplayed()
        onNodeWithText("12").assertIsDisplayed()
        onNodeWithText("90%").assertIsDisplayed()
        // Below the heatmap: scroll to them.
        onNodeWithText("Due now").performScrollTo().assertIsDisplayed()
        onNodeWithTag("stats-daily-chart").performScrollTo().assertIsDisplayed()

        onNodeWithTag("stats-deck-picker").performScrollTo().performClick()
        onNodeWithTag("stats-deck-Languages").assertIsDisplayed()
        onNodeWithTag("stats-deck-Languages::French").performClick()
        waitUntil(timeoutMillis = 5_000) { requestedDeck.get() == "Languages::French" }
        onNodeWithTag("stats-deck-picker").assertTextContains("Languages::French")
        onNodeWithText("4 reviews").assertIsDisplayed()

        onNodeWithText("Stats").performClick()
        assertTrue(opened.get())
    }

    @Test
    fun theHeatmapShowsATappedDayAndEveryGraphSectionIsPresent() = runComposeUiTest {
        val today = 20_786L // Sunday, Nov 29 2026
        val reviews = (0L..20L).flatMap { offset ->
            (1..(offset.toInt() % 4 + 1)).map { n ->
                StudyStatsReview(
                    reviewId = (today - offset) * MillisPerDay + n,
                    rating = if (n == 1) 1 else 3,
                    durationMillis = 30_000,
                    epochDay = today - offset,
                    deckName = "Deck",
                    lastIntervalDays = 5,
                    hourOfDay = 9,
                )
            }
        }
        val graphs = calculateStudyGraphs(reviews, emptyList(), emptyMap(), emptyMap(), today, AccountStudyDayPolicy(dayStartHour = 0))
        setContent {
            KelmaTheme {
                StatsScreen(
                    stats = StudyStats(totalReviews = reviews.size, graphs = graphs),
                    syncing = false,
                    onDecks = {},
                    onAdd = {},
                    onBrowse = {},
                    onOptions = {},
                    onSync = {},
                )
            }
        }

        onNodeWithText("Review heatmap").assertIsDisplayed()
        onNodeWithText("Tap a day to see its reviews").assertIsDisplayed()
        val heatmap = onNodeWithTag("stats-heatmap")
        val days = graphs.heatmap.takeLast(53 * 7)
        val lead = heatmapLead(days.first().epochDay)
        val weeks = (lead + days.size + 6) / 7
        val position = lead + days.size - 1 // today
        heatmap.performTouchInput {
            val cell = width.toFloat() / weeks
            click(Offset((position / 7 + 0.5f) * cell, (position % 7 + 0.5f) * cell))
        }
        onNodeWithText("Nov 29, 2026 · 1 reviews · 0m").assertIsDisplayed()
        listOf("Future due", "True retention", "Answer buttons", "Reviews by hour", "Card intervals").forEach {
            onNodeWithText(it).assertExists()
        }
    }

    @Test
    fun statsRenderBeforeTheirDataArrives() = runComposeUiTest {
        setContent {
            KelmaTheme {
                StatsScreen(stats = StudyStats(), syncing = false, onDecks = {}, onAdd = {}, onBrowse = {}, onOptions = {}, onSync = {})
            }
        }
        onNodeWithTag("stats-heatmap").assertExists()
    }

    @Test
    fun statsStillLoadingShowProgressInsteadOfZeros() = runComposeUiTest {
        setContent {
            KelmaTheme {
                StatsScreen(stats = null, syncing = false, onDecks = {}, onAdd = {}, onBrowse = {}, onOptions = {}, onSync = {})
            }
        }
        onNodeWithTag("stats-loading").assertExists()
        onNodeWithText("Today").assertDoesNotExist()
        onNodeWithTag("stats-heatmap").assertDoesNotExist()
    }
}
