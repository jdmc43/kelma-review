package tech.kelma.app

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.text.input.TextFieldValue
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/**
 * Screenshots of the card browser with a realistic collection, for design review: set KELMA_BROWSE_SCREENS to a
 * directory to write them (desktop wide and with a card open, phone list and card). Without it, nothing is written.
 */
@OptIn(ExperimentalTestApi::class)
class BrowseGalleryTest {
    private val dir = System.getenv("KELMA_BROWSE_SCREENS")?.takeIf(String::isNotBlank)?.let(::File)

    @kotlin.test.AfterTest
    fun reset() {
        KelmaColorSchemeState.current = KelmaColorScheme.Default
    }

    @Test
    fun desktopList() = shoot("desktop-list", 1440, 900, desktop = true, selected = null)

    @Test
    fun desktopCardOpen() = shoot("desktop-card", 1080, 760, desktop = true, selected = 7L)

    @Test
    fun desktopEmptySearch() = shoot("desktop-empty", 1080, 760, desktop = true, selected = null, query = "zebra")

    @Test
    fun phoneList() = shoot("phone-list", 412, 892, desktop = false, selected = null)

    @Test
    fun phoneCard() = shoot("phone-card", 412, 892, desktop = false, selected = 7L)

    private fun shoot(name: String, width: Int, height: Int, desktop: Boolean, selected: Long?, query: String = "") {
        val target = dir ?: return
        target.mkdirs()
        // KELMA_BROWSE_SCHEME=kelma shows them in the Kelma scheme (light).
        if (System.getenv("KELMA_BROWSE_SCHEME") == "kelma") KelmaColorSchemeState.current = KelmaColorScheme.Kelma
        runDesktopComposeUiTest(width, height) {
            val rows = GalleryCollection.rows(query)
            val selectedRow = rows.firstOrNull { it.cardId == selected }
            val state = BrowseUiState(
                rows = rows,
                totalCount = rows.size,
                query = TextFieldValue(query),
                sorting = BrowseSorting(),
                selected = selectedRow,
                selectedCard = selectedRow?.let { GalleryCollection.collection.reviewCard(it.cardId) },
                selectedEdit = null,
                decks = GalleryCollection.decks,
                tags = GalleryCollection.tags,
                nowMillis = GalleryCollection.Now,
            )
            setContent {
                KelmaTheme {
                    if (desktop) DesktopBrowseScreen(state, GalleryCollection.actions, syncing = false)
                    else MobileBrowseScreen(state, GalleryCollection.actions)
                }
            }
            waitForIdle()
            val layers = onAllNodes(isRoot()).fetchSemanticsNodes().indices.map {
                onAllNodes(isRoot())[it].captureToImage().toAwtImage()
            }
            onRoot().fetchSemanticsNode()
            ImageIO.write(layers.first(), "png", File(target, "$name.png"))
        }
    }
}

private val Calculus = listOf("calculus")

private object GalleryCollection {
    const val Now = 1_796_212_800_000L // a Thursday, 12:00 UTC
    private const val Day = 86_400_000L

    private val notes = listOf(
        Triple("Deutsch", listOf("the bread", "das Brot"), listOf("food")),
        Triple("Deutsch", listOf("the apple", "der Apfel"), listOf("food")),
        Triple("Deutsch", listOf("the bridge", "die Brücke"), emptyList()),
        Triple("Deutsch", listOf("to remember", "sich erinnern"), listOf("verbs")),
        Triple("Español", listOf("la biblioteca", "the library"), emptyList()),
        Triple("Español::Lugares", listOf("el mercado", "the market"), listOf("places")),
        Triple("Geography::World Capitals", listOf("Capital of Australia", "Canberra"), emptyList()),
        Triple("Geography::World Capitals", listOf("Capital of Brazil", "Brasília"), emptyList()),
        Triple("Mathematics", listOf("\\(\\sqrt{144} =\\)", "12"), emptyList()),
        Triple("Mathematics", listOf("\\(\\dfrac{d}{dx}\\left(3x^2 + 2x\\right)\\)", "\\(6x + 2\\)"), Calculus),
        Triple("Mathematics", listOf("\\(\\displaystyle\\int_0^1 x^2\\,dx\\)", "\\(\\tfrac{1}{3}\\)"), Calculus),
        Triple("Mathematics", listOf("Area of a circle", "\\(A = \\pi r^2\\)"), emptyList()),
        Triple("Science::Chemistry", listOf("Avogadro’s number", "6.022 × 10²³"), emptyList()),
        Triple("Science::Chemistry", listOf("Bond formed by sharing electrons", "Covalent bond"), emptyList()),
        Triple("History::Ancient Rome", listOf("Year Rome was founded (traditionally)", "753 BC"), listOf("dates")),
        Triple("Darija", listOf("شكرا", "thank you (shukran)"), emptyList()),
    )

    val collection = SyncedCollection(
        notes = notes.mapIndexed { index, (_, fields, tags) ->
            "n$index" to SyncNote("n$index", NotetypeCatalog.BasicId, fields, tags)
        }.toMap(),
        cards = notes.mapIndexed { index, (deck, _, _) ->
            val created = "2026-${if (index < 8) "12-0${1 + index % 8}" else "10-1${index % 10}"}T09:00:00.000Z"
            (index + 1L) to SyncCard(
                index + 1L,
                "n$index",
                deck,
                createdAt = created,
                studyState = if (index == 14) CardStudyState.Suspended else CardStudyState.Active,
            )
        }.toMap(),
        notetypes = NotetypeCatalog.definitions,
        deckNames = notes.map { it.first }.toSet() + setOf("Geography", "Science", "History"),
    )

    private val schedules: Map<Long, LocalCardSchedule> = mapOf(
        1L to schedule(1L, ReviewPhase.Review, Now + Day),
        2L to schedule(2L, ReviewPhase.Learning, Now + 10 * 60_000L),
        3L to schedule(3L, ReviewPhase.Review, Now + 5 * Day),
        4L to schedule(4L, ReviewPhase.Review, Now - 2 * Day),
        5L to schedule(5L, ReviewPhase.Review, Now + 34 * Day),
        7L to schedule(7L, ReviewPhase.Review, Now + 3 * Day),
        8L to schedule(8L, ReviewPhase.Review, Now + 180 * Day),
        13L to schedule(13L, ReviewPhase.Review, Now),
        16L to schedule(16L, ReviewPhase.Relearning, Now + 60 * 60_000L),
    )

    fun rows(query: String): List<BrowseCardRow> =
        collection.browseRows(schedules).filter { query.isBlank() || it.question.contains(query, ignoreCase = true) }
            .sortedBy { it.cardId }

    val decks: List<Pair<String, Int>> = deckPickerOptions(
        deckNames = collection.deckNames,
        directCardCounts = collection.cards.values.groupingBy(SyncCard::deckName).eachCount().toList(),
    ).map { it.name to it.cardCount }

    val tags: List<Pair<String, Int>> = collection.notes.values.flatMap(SyncNote::tags)
        .groupingBy { it }.eachCount().toList().sortedBy { it.first }

    val actions = BrowseActions(
        onQueryChange = {}, onApplyTerm = {}, onSelectDeck = {}, onSort = {}, onSelect = {}, onLoadMore = {},
        onBack = {}, onDecks = {}, onSync = {}, onOpenSync = {}, onAdd = {}, onOptions = {}, onStudyDeck = {},
        onAttach = { "" }, onSaveEdit = { null }, onDelete = {},
    )

    private fun schedule(cardId: Long, phase: ReviewPhase, due: Long) = LocalCardSchedule(
        cardId = cardId, phase = phase, dueAtMillis = due, stability = 10.0, difficulty = 5.0,
        scheduledDays = 3, repetitions = 3, lapses = 0, lastReviewAtMillis = Now - 3 * Day,
    )
}
