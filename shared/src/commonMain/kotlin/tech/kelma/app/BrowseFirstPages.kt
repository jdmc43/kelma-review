package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The first page each recent search showed. Browse opens with it at once (and a search typed again shows its rows at
 * once) while the page is loaded again, instead of opening on "Loading cards…" and an empty list every time.
 */
internal class BrowseFirstPages(private val capacity: Int = 8) {
    private val pages = LinkedHashMap<Pair<String, BrowseSorting>, BrowsePage>()

    fun get(query: String, sorting: BrowseSorting): BrowsePage? = pages[query to sorting]

    fun put(query: String, sorting: BrowseSorting, page: BrowsePage) {
        val key = query to sorting
        pages.remove(key)
        pages[key] = page
        while (pages.size > capacity) pages.remove(pages.keys.first())
    }
}

/** The account's remembered first pages; null where Browse is shown on its own (tests, previews). */
internal val LocalBrowseFirstPages = staticCompositionLocalOf<BrowseFirstPages?> { null }

/**
 * The [account]'s remembered first pages. While [idle] (the decks screen) lasts a moment, the first page of Browse's
 * default view is loaded in the background, so even the first opening shows rows at once.
 */
@Composable
internal fun rememberBrowseFirstPages(
    account: Any,
    loader: BrowsePageLoader,
    idle: Boolean,
    nowMillis: Long,
): BrowseFirstPages {
    val pages = remember(account) { BrowseFirstPages() }
    LaunchedEffect(pages, loader, idle) {
        if (!idle) return@LaunchedEffect
        delay(BrowseWarmUpDelayMillis)
        val sorting = BrowseSorting()
        val request = BrowsePageRequest("", sorting, nowMillis, offset = 0, limit = BrowsePageSize, randomUuidString())
        val page = try {
            withContext(Dispatchers.Default) { loader.load(request) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // Only a head start: Browse loads the page itself when it opens, and reports a failure there.
            return@LaunchedEffect
        }
        pages.put("", sorting, page)
    }
    return pages
}

private const val BrowseWarmUpDelayMillis = 1_000L
