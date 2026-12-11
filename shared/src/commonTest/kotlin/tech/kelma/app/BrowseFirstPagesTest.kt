package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BrowseFirstPagesTest {
    private fun page(total: Int) = BrowsePage(rows = emptyList(), totalCount = total)

    @Test
    fun remembersEachSearchAndSortingSeparately() {
        val pages = BrowseFirstPages()
        pages.put("deck:French", BrowseSorting(), page(3))
        pages.put("deck:French", BrowseSorting(BrowseSort.Due), page(4))

        assertEquals(3, pages.get("deck:French", BrowseSorting())?.totalCount)
        assertEquals(4, pages.get("deck:French", BrowseSorting(BrowseSort.Due))?.totalCount)
        assertNull(pages.get("deck:Spanish", BrowseSorting()))
    }

    @Test
    fun keepsOnlyTheMostRecentlyShownSearches() {
        val pages = BrowseFirstPages(capacity = 2)
        pages.put("a", BrowseSorting(), page(1))
        pages.put("b", BrowseSorting(), page(2))
        pages.put("a", BrowseSorting(), page(10))
        pages.put("c", BrowseSorting(), page(3))

        assertNull(pages.get("b", BrowseSorting()))
        assertEquals(10, pages.get("a", BrowseSorting())?.totalCount)
        assertEquals(3, pages.get("c", BrowseSorting())?.totalCount)
    }
}
