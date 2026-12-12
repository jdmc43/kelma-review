package tech.kelma.app

import androidx.compose.ui.unit.dp
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals

class BrowseTextTest {
    private val utc = TimeZone.UTC
    private val now = 1_796_212_800_000L // Wed, Dec 2, 2026, 12:00 UTC
    private val day = 86_400_000L

    @Test
    fun dueTimesReadAsWhenTheCardComesBack() {
        assertEquals("In 10 min", browseDueLabel(now + 10 * 60_000, now, utc))
        assertEquals("Today", browseDueLabel(now + 3 * 3_600_000, now, utc))
        assertEquals("Tomorrow", browseDueLabel(now + day, now, utc))
        assertEquals("In 5 days", browseDueLabel(now + 5 * day, now, utc))
        assertEquals("Jan 5", browseDueLabel(now + 34 * day, now, utc).substringBefore(','))
        assertEquals("Jan 5, 2027", browseDueLabel(now + 34 * day, now, utc))
        assertEquals("Dec 30", browseDueLabel(now + 28 * day, now, utc))
        assertEquals("Due now", browseDueLabel(now, now, utc))
        assertEquals("Due now", browseDueLabel(now - 3_600_000, now, utc))
        assertEquals("1 day overdue", browseDueLabel(now - day, now, utc))
        assertEquals("3 days overdue", browseDueLabel(now - 3 * day, now, utc))
    }

    @Test
    fun daysAndDatesAreLocal() {
        assertEquals("Today", browseDayLabel(now - 3_600_000, now, utc))
        assertEquals("Yesterday", browseDayLabel(now - day, now, utc))
        assertEquals("Nov 28", browseDayLabel(now - 4 * day, now, utc))
        assertEquals("Oct 3, 2025", browseDayLabel(1_759_492_800_000L, now, utc))
        assertEquals("Wed, Dec 2, 2026", browseFullDate(now, utc))
        // Just before midnight in Tokyo is already the next day there.
        assertEquals("Thu, Dec 3, 2026", browseFullDate(now + 11 * 3_600_000, TimeZone.of("Asia/Tokyo")))
        assertEquals("Dec 11", browseFilterDayLabel("2026-12-11", now, utc))
        assertEquals("Dec 11, 2025", browseFilterDayLabel("2025-12-11", now, utc))
        assertEquals("not-a-date", browseFilterDayLabel("not-a-date", now, utc))
    }

    @Test
    fun aRowWithoutAStateColumnSaysItsStatus() {
        val row = BrowseCardRow(1, "n", "q", "a", "Deck", "Basic", emptyList(), BrowseCardState.New, null, false)
        assertEquals("Unreviewed", browseWhenLabel(row, now))
        assertEquals("Suspended", browseWhenLabel(row.copy(state = BrowseCardState.Suspended, dueMillis = now), now))
        assertEquals("Due now", browseWhenLabel(row.copy(state = BrowseCardState.Stable, dueMillis = now), now))
    }

    @Test
    fun countsDecksAndColumnsReadNaturally() {
        assertEquals("1 card", browseCardCount(1))
        assertEquals("96 cards", browseCardCount(96))
        assertEquals("World Capitals", deckLeafName("Geography::World Capitals"))
        assertEquals("Geography › World Capitals", deckTrail("Geography::World Capitals"))
        assertEquals(1, deckDepth("Geography::World Capitals"))
        assertEquals(0, deckDepth("Deutsch"))
    }

    @Test
    fun narrowTablesDropColumnsInsteadOfSqueezingThem() {
        val all = BrowseColumn.entries.toList()
        assertEquals(all, browseColumns(1_400.dp, withTags = true))
        assertEquals(all - BrowseColumn.Tags, browseColumns(1_400.dp, withTags = false))
        assertEquals(
            listOf(BrowseColumn.Question, BrowseColumn.Answer, BrowseColumn.Deck, BrowseColumn.State, BrowseColumn.Due),
            browseColumns(720.dp, withTags = true),
        )
        assertEquals(
            listOf(BrowseColumn.Question, BrowseColumn.Answer, BrowseColumn.Due),
            browseColumns(478.dp, withTags = true),
        )
        assertEquals(listOf(BrowseColumn.Question, BrowseColumn.Due), browseColumns(320.dp, withTags = true))
    }
}
