package tech.kelma.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SyncConflictDialogUiTest {
    @Test
    fun noteConflictRequiresAnExplicitLocalOrServerChoice() = runComposeUiTest {
        var keptLocal = false
        var usedServer = false
        setContent {
            KelmaTheme {
                SyncConflictDialog(
                    conflict = SyncUploadConflict("note", "note-guid", "{}"),
                    onKeepLocal = { keptLocal = true },
                    onUseServer = { usedServer = true },
                )
            }
        }

        onNodeWithText("Sync conflict").assertIsDisplayed()
        onNodeWithText("This device and your account both changed note note-guid. Which version do you want to keep?")
            .assertIsDisplayed()
        onNodeWithText("Keep this device's version").performClick()
        assertTrue(keptLocal)
        assertTrue(!usedServer)
    }

    @Test
    fun immutableReviewConflictOnlyOffersTheServerCopy() = runComposeUiTest {
        var usedServer = false
        setContent {
            KelmaTheme {
                SyncConflictDialog(
                    conflict = SyncUploadConflict("review", "123", "{}"),
                    onKeepLocal = null,
                    onUseServer = { usedServer = true },
                )
            }
        }

        onNodeWithText("Keep this device's version").assertDoesNotExist()
        onNodeWithText("Use the account's version").performClick()
        assertTrue(usedServer)
    }
}
