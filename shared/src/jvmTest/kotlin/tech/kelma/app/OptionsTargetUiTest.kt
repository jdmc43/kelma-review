package tech.kelma.app

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runDesktopComposeUiTest
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

/** Opening Options for one part (from the assistant or a help topic) scrolls that section into view and outlines it. */
@OptIn(ExperimentalTestApi::class)
class OptionsTargetUiTest {
    @Test
    fun desktopShowsTheRequestedSectionFirst() = runDesktopComposeUiTest(1440, 900) {
        setContent {
            KelmaTheme {
                DesktopOptionsScreen(
                    deckNames = listOf("German", "Spanish"),
                    optionsByDeck = mapOf("German" to DeckOptions()),
                    syncing = false,
                    initialDeckName = "Spanish",
                    initialSection = OptionsSectionId.Presets,
                    onDecks = {},
                    onAdd = {},
                    onBrowse = {},
                    onSync = {},
                    onSave = { _, _ -> null },
                )
            }
        }
        waitForIdle()
        onNodeWithTag("options-target-presets").assertIsDisplayed()
        save("desktop-options-presets")
    }

    @Test
    fun phonesShowTheRequestedSectionFirstAndNothingIsOutlinedOtherwise() = runDesktopComposeUiTest(390, 844) {
        val target = OptionsSectionId.Prerequisites
        setContent {
            KelmaTheme {
                MobileOptionsScreen(
                    deckNames = listOf("German"),
                    optionsByDeck = mapOf("German" to DeckOptions()),
                    syncing = false,
                    initialDeckName = null,
                    initialSection = target,
                    onDecks = {},
                    onBrowse = {},
                    onAdd = {},
                    onSyncLog = {},
                    onSyncNow = {},
                    onSave = { _, _ -> null },
                )
            }
        }
        waitForIdle()
        onNodeWithTag("options-target-prerequisites").assertIsDisplayed()
        save("phone-options-prerequisites")
        onAllNodesWithTag("options-target-presets").assertCountEquals(0)
    }

    @Test
    fun basicOptionsShowTheirPartsAndOtherPartsOpenTheAdvancedOnesForOneVisit() = runDesktopComposeUiTest(1440, 900) {
        setContent {
            KelmaTheme {
                DesktopOptionsScreen(
                    deckNames = listOf("German"),
                    optionsByDeck = mapOf("German" to DeckOptions()),
                    syncing = false,
                    initialSection = OptionsSectionId.Retention,
                    showAdvanced = false,
                    onShowAdvancedChange = {},
                    onDecks = {},
                    onAdd = {},
                    onBrowse = {},
                    onSync = {},
                    onSave = { _, _ -> null },
                )
            }
        }
        waitForIdle()
        onNodeWithTag("options-target-retention").assertIsDisplayed()
        save("desktop-basic-options-retention")
        assertEquals(false, showsAdvancedOptions(chosen = false, target = OptionsSectionId.DailyLimits))
        assertEquals(true, showsAdvancedOptions(chosen = false, target = OptionsSectionId.Presets))
        assertEquals(true, showsAdvancedOptions(chosen = true, target = null))
        assertEquals(false, showsAdvancedOptions(chosen = false, target = null))
    }

    private fun SemanticsNodeInteractionsProvider.save(name: String) {
        val directory = System.getenv("KELMA_ASSISTANT_SCREENSHOTS") ?: return
        val image = onAllNodes(isRoot())[0].captureToImage().toAwtImage()
        ImageIO.write(image, "png", File(directory, "$name.png").apply { parentFile.mkdirs() })
    }
}
