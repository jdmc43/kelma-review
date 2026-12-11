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
import kotlin.test.assertEquals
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
            streak = ReviewStreak(current = 5, best = 5),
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

        onNodeWithText("Your progress").assertIsDisplayed()
        onNodeWithText("5-day streak").assertIsDisplayed()
        onNodeWithText("You've remembered 90% of 120 reviews.").assertIsDisplayed()
        onNodeWithText("Today: 12 reviews in 10m · 7 still due").assertIsDisplayed()
        onNodeWithText("90%").assertIsDisplayed()
        // Below the heatmap: scroll to them.
        onNodeWithText("Due now").performScrollTo().assertIsDisplayed()
        onNodeWithTag("stats-daily-chart").performScrollTo().assertIsDisplayed()

        onNodeWithTag("stats-deck-picker").performScrollTo().performClick()
        onNodeWithTag("stats-deck-Languages").assertIsDisplayed()
        onNodeWithTag("stats-deck-Languages::French").performClick()
        waitUntil(timeoutMillis = 5_000) { requestedDeck.get() == "Languages::French" }
        onNodeWithTag("stats-deck-picker").assertTextContains("Languages::French")
        onNodeWithText("Today: 3 reviews in 0m · all caught up").assertIsDisplayed() // the deck's own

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

        onNodeWithText("Your year").assertIsDisplayed()
        onNodeWithText("Choose a day to see its reviews").assertIsDisplayed()
        val heatmap = onNodeWithTag("stats-heatmap")
        val days = graphs.heatmap.takeLast(53 * 7)
        val lead = heatmapLead(days.first().epochDay)
        val weeks = (lead + days.size + 6) / 7
        val position = lead + days.size - 1 // today
        heatmap.performTouchInput {
            val cell = width.toFloat() / weeks
            click(Offset((position / 7 + 0.5f) * cell, (position % 7 + 0.5f) * cell))
        }
        onNodeWithText("Nov 29, 2026 · 1 review · 0m").assertIsDisplayed()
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
        onNodeWithTag("stats-hero").assertDoesNotExist()
        onNodeWithTag("stats-heatmap").assertDoesNotExist()
    }

    @Test
    fun theProgressCardIsSavedAsAPicture() = runComposeUiTest {
        val saved = AtomicReference<Pair<String, ByteArray>?>(null)
        setContent {
            KelmaTheme {
                StatsScreen(
                    stats = StudyStats(
                        totalReviews = 5_595,
                        recalledReviews = 90,
                        forgottenReviews = 10,
                        streak = ReviewStreak(current = 22, best = 22),
                        daily = List(30) { DailyStudyStats(20_786L - 29 + it, it % 5, 60_000) },
                    ),
                    syncing = false,
                    onDecks = {},
                    onAdd = {},
                    onBrowse = {},
                    onOptions = {},
                    onSync = {},
                    onSaveImage = { name, png -> saved.set(name to png); null },
                )
            }
        }
        onNodeWithText("22-day streak").assertIsDisplayed()
        onNodeWithTag("stats-share").performClick()
        waitUntil(timeoutMillis = 5_000) { saved.get() != null }
        val (name, png) = checkNotNull(saved.get())
        assertEquals("Kelma progress Nov 29 2026.png", name)
        // A real PNG of the card: the signature, then an image as wide as the card on screen.
        assertEquals(listOf(0x89, 0x50, 0x4E, 0x47), png.take(4).map { it.toInt() and 0xFF })
        val width = png.copyOfRange(16, 20).fold(0) { acc, byte -> acc shl 8 or (byte.toInt() and 0xFF) }
        assertTrue(width > 300, "width $width")
        onNodeWithText("Saved “Kelma progress Nov 29 2026.png”. Share it anywhere.").assertIsDisplayed()
    }
}
