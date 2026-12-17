package tech.kelma.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/** The switch preview says how many cards would be in learning and due now before anyone switches. */
@OptIn(ExperimentalTestApi::class)
class SchedulerSwitchControlsUiTest {
    @Test
    fun previewShowsLearningAndDueNowChanges() = runComposeUiTest {
        // The owner's switch: FSRS-6 → FSRS-7 left 469 overdue cards in learning.
        val preview = SchedulerSwitchPreview(
            cardCount = 7_554, earlier = 906, later = 5_696, unchanged = 952,
            medianEarlierDays = 11.0, medianLaterDays = 63.0,
            dueNowBefore = 5_579, dueNowAfter = 4_955, dueBefore = 5_249, dueAfter = 5_102,
            learningBefore = 0, learningAfter = 469,
        )
        setContent {
            KelmaTheme {
                Box(Modifier.width(460.dp).background(KelmaColors.Background).padding(16.dp)) {
                    var selected by remember { mutableStateOf(SchedulerAlgorithm.Fsrs6) }
                    SchedulerSwitchControls(
                        accountAlgorithm = "fsrs-6",
                        selected = selected,
                        signedIn = true,
                        enabled = true,
                        compact = true,
                        onSelect = { selected = it },
                        onOptimizeFsrs7 = { null },
                        onPreview = { preview },
                        onApply = { _, _ -> null },
                    )
                }
            }
        }
        onNodeWithTag("scheduler-algorithm-fsrs7").performClick()
        onNodeWithTag("scheduler-switch-preview").performClick()
        onNodeWithText("Due now: 5,249 → 5,102 (−147).").assertIsDisplayed()
        onNodeWithText(
            "In learning or relearning: 0 → 469 cards (+469). Learning cards aren't held back by daily limits.",
        ).assertIsDisplayed()
        onNodeWithText("Due in the next 24 hours: 5,579 → 4,955 (−624).").assertIsDisplayed()
        System.getenv("KELMA_OPTIONS_SCREENSHOTS")?.let { directory ->
            val image = onAllNodes(isRoot())[0].captureToImage().toAwtImage()
            ImageIO.write(image, "png", File(directory, "desktop-switch-preview.png").apply { parentFile.mkdirs() })
        }
    }

    @Test
    fun anFsrs7AccountIsOfferedNoOtherSchedulerAndAnFsrs6AccountOnlyTheSwitch() = runComposeUiTest {
        var account by mutableStateOf("fsrs-7")
        var selected by mutableStateOf(SchedulerAlgorithm.Fsrs7)
        var spreadingSet: Boolean? = null
        var spacedRetriesSet: Boolean? = null
        setContent {
            KelmaTheme {
                Box(Modifier.width(460.dp).background(KelmaColors.Background).padding(16.dp)) {
                    SchedulerSwitchControls(
                        accountAlgorithm = account,
                        selected = selected,
                        signedIn = true,
                        enabled = true,
                        compact = true,
                        onSelect = { selected = it },
                        onOptimizeFsrs7 = { null },
                        onPreview = { SchedulerSwitchPreview() },
                        onApply = { _, _ -> null },
                        spreading = false,
                        onSetSpreading = { on -> spreadingSet = on; null },
                        spacedRetries = true,
                        onSetSpacedRetries = { on -> spacedRetriesSet = on; null },
                    )
                }
            }
        }
        onNodeWithText("Account: FSRS-7").assertIsDisplayed()
        onNodeWithTag("scheduler-optimize-fsrs7").assertIsDisplayed()
        onNodeWithTag("scheduler-algorithm-fsrs7").assertDoesNotExist()
        onNodeWithTag("scheduler-switch-preview").assertDoesNotExist()
        onNodeWithText("FSRS-6", substring = true).assertDoesNotExist()

        // A deck still set to FSRS-6 under an FSRS-7 account isn't offered a switch back.
        selected = SchedulerAlgorithm.Fsrs6
        waitForIdle()
        onNodeWithTag("scheduler-switch-preview").assertDoesNotExist()

        // "Spread out due dates" is the FSRS-7 account's switch; it reports the change.
        onNodeWithTag("scheduler-spread-due-dates").assertIsDisplayed()
        onNodeWithTag("scheduler-spread-due-dates").performClick()
        waitUntil(timeoutMillis = 5_000) { spreadingSet == true }
        // So is "Wait longer after repeated Agains" (on here: a click turns it off).
        onNodeWithTag("scheduler-spaced-retries").assertIsDisplayed()
        onNodeWithTag("scheduler-spaced-retries").performClick()
        waitUntil(timeoutMillis = 5_000) { spacedRetriesSet == false }

        account = "fsrs-6"
        waitForIdle()
        onNodeWithTag("scheduler-spread-due-dates").assertDoesNotExist()
        onNodeWithTag("scheduler-spaced-retries").assertDoesNotExist()
        onNodeWithText("Account: FSRS-6 (older)").assertIsDisplayed()
        onNodeWithTag("scheduler-algorithm-fsrs7").performClick()
        onNodeWithTag("scheduler-switch-preview").assertIsDisplayed()
    }
}
