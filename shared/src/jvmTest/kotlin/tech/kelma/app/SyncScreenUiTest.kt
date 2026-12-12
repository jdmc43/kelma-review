package tech.kelma.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class SyncScreenUiTest {
    @Test
    fun detailedPersistentEntriesAndIndependentSyncActionAreVisible() = runComposeUiTest {
        val synced = AtomicBoolean(false)
        val redownloaded = AtomicBoolean(false)
        setContent {
            KelmaTheme {
                SyncScreen(
                    entries = listOf(
                        SyncLogEntry(2, 3_723_000, SyncLogLevel.Warning, "DECK",
                            "delete: german34 · 0 cards · delete 2 cards/2 notes"),
                        SyncLogEntry(1, 3_720_000, SyncLogLevel.Info, "PREFLIGHT",
                            "Applied 3 changes and 0 removals"),
                    ),
                    signedIn = true,
                    syncing = false,
                    onDecks = {},
                    onAdd = {},
                    onBrowse = {},
                    onOptions = {},
                    onSync = { synced.set(true) },
                    onClear = {},
                    onRedownloadCollection = { redownloaded.set(true) },
                )
            }
        }

        // The status says it in words: the newest COMPLETE or FAILED entry; here neither, so it's ready.
        onNodeWithText("Ready to sync").assertIsDisplayed()
        onNodeWithText("Activity").assertIsDisplayed()
        onNodeWithText("Sync").assertIsSelected()
        onNodeWithText("delete: german34 · 0 cards · delete 2 cards/2 notes").assertIsDisplayed()
        onNodeWithText("Sync now").performClick()
        assertTrue(synced.get())
        onNodeWithText("Redownload collection").performClick()
        onNodeWithText("Redownload collection?").assertIsDisplayed()
        onNodeWithText("Confirm redownload").performClick()
        assertTrue(redownloaded.get())
    }

    @Test
    fun activeProgressCannotBeClearedOutFromUnderItsLiveRow() = runComposeUiTest {
        setContent {
            KelmaTheme {
                SyncScreen(
                    entries = listOf(
                        SyncLogEntry(1, 1_000, SyncLogLevel.Info, "CARDS", "Uploading cards · 500 / 1,200"),
                    ),
                    signedIn = true,
                    syncing = true,
                    onDecks = {},
                    onAdd = {},
                    onBrowse = {},
                    onOptions = {},
                    onSync = {},
                    onClear = {},
                )
            }
        }

        // The status card shows the step in progress; the activity lists it too.
        onNode(hasText("Uploading cards · 500 / 1,200") and hasAnyAncestor(hasTestTag("sync-status"))).assertIsDisplayed()
        onNodeWithTag("sync-now").assertIsNotEnabled()
        onNodeWithText("Clear").assertIsNotEnabled()
    }

    @Test
    fun signedOutTheCardSaysWhySyncIsWorthTurningOn() = runComposeUiTest {
        val signIn = AtomicBoolean(false)
        setContent {
            KelmaTheme {
                SyncScreen(
                    entries = emptyList(),
                    signedIn = false,
                    syncing = false,
                    onDecks = {},
                    onAdd = {},
                    onBrowse = {},
                    onOptions = {},
                    onSync = { signIn.set(true) },
                    onClear = {},
                )
            }
        }
        onNodeWithText("Sync isn't on").assertIsDisplayed()
        onNodeWithText("A safe copy of your collection, ready if a device is lost").assertIsDisplayed()
        onNodeWithText("Nothing yet. Each sync lists what it sent and received here.").assertIsDisplayed()
        onNodeWithText("Redownload collection").assertDoesNotExist()
        onNodeWithText("Sign in to sync").performClick()
        assertTrue(signIn.get())
    }
}
