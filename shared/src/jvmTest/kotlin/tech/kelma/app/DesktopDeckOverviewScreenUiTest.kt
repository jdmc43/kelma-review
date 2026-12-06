package tech.kelma.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DesktopDeckOverviewScreenUiTest {
    @Test
    fun theOverviewOffersOnlyButtonsThatWork() = runComposeUiTest {
        val options = AtomicBoolean(false)
        setContent {
            KelmaTheme {
                DesktopDeckOverviewScreen(
                    deck = DeckSummary("Spanish", "Spanish", emptyList(), newCount = 3, learningCount = 0, dueCount = 4),
                    syncing = false,
                    onDecks = {},
                    onSync = {},
                    onAdd = {},
                    onOptions = { options.set(true) },
                    onStudy = {},
                )
            }
        }

        onNodeWithText("Study Now").assertIsDisplayed()
        onNodeWithTag("deck-overview-options").assertIsDisplayed().performClick()
        assertTrue(options.get())
        onNodeWithText("Custom Study").assertDoesNotExist()
        onNodeWithText("Description").assertDoesNotExist()
    }
}
