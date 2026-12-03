package tech.kelma.app

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import java.util.Collections
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A content change while a deck is open (a note edit, an applied assistant proposal) must not empty the
 * open deck for a frame: the reviewer would fall back to the queue-loading screen and restart the review.
 */
@OptIn(ExperimentalTestApi::class)
class DeckProjectionContinuityUiTest {
    @Test
    fun theOpenDeckKeepsItsQueueWhileAContentChangeIsReprojected() = runComposeUiTest {
        val store = newStore().apply { replaceCollection(downloaded(), nowMillis = 1_000L) }
        val localContent = mutableStateOf(store.loadLocalContent())
        val seen = Collections.synchronizedList(mutableListOf<DeckSummary?>())
        setContent {
            val local by localContent
            val collection = remember(local) { store.load(nowMillis = 2_000L).collection.withLocalContent(local) }
            val projection = rememberBaseDeckProjection(
                collection = collection,
                localContent = local,
                localReviews = LocalReviewSnapshot(),
                nowMillis = 2_000L,
                pendingSyncByDeck = emptyMap(),
                selectedDeckId = "German",
                foreground = false,
            )
            val open = projection.decks.firstOrNull { it.id == "German" }
            SideEffect { seen += open }
        }
        waitUntil(timeoutMillis = 5_000) { seen.lastOrNull()?.queueLoaded == true }
        val loadedAt = seen.size

        localContent.value = store.updateNoteFields("note-hund", listOf("Hund", "dog (m.)", "der"), emptyList())
        waitUntil(timeoutMillis = 5_000) {
            seen.lastOrNull()?.cards.orEmpty().any { "dog (m.)" in it.back }
        }

        val afterChange = seen.drop(loadedAt)
        assertTrue(afterChange.all { it?.queueLoaded == true }, "the open deck never fell back to an unloaded summary")
    }
}
