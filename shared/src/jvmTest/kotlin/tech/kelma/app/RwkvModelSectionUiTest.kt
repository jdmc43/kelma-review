package tech.kelma.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class RwkvModelSectionUiTest {
    private val ready = RwkvModelStatus(
        weights = RwkvWeightsInfo(format = "f32", modelLabel = "sm92-e26-dec1ep32k", sizeBytes = 1_351_553),
        state = "ready",
        activeAlgorithm = "fsrs-6",
    )

    @Test
    fun uploadNeedsTheLicenseAcknowledgementAndSwitchingNeedsAReadyModel() = runComposeUiTest {
        val uploads = AtomicInteger()
        val switchedTo = AtomicReference<Boolean?>(null)
        val status = AtomicReference(ready)
        setContent {
            KelmaTheme {
                MobileRwkvModelSection(
                    RwkvModelActions(
                        loadStatus = { status.get() },
                        pickAndUpload = { ack ->
                            check(ack)
                            uploads.incrementAndGet()
                            status.get().copy(state = "replaying", replayDone = 10, replayTotal = 40)
                        },
                        delete = { RwkvModelStatus() },
                        setRwkvScheduling = { use ->
                            switchedTo.set(use)
                            status.set(status.get().copy(activeAlgorithm = "rwkv", fallbackAlgorithm = "fsrs-6"))
                        },
                    ),
                )
            }
        }
        waitUntil { runCatching { onNodeWithText("Ready").assertIsDisplayed() }.isSuccess }
        onNodeWithText(RwkvLicenseNotice).assertIsDisplayed()
        onNodeWithText("sm92-e26-dec1ep32k · f32 · 1.2 MB").assertIsDisplayed()
        onNodeWithTag("rwkv-upload").assertIsNotEnabled()
        onNodeWithTag("rwkv-use-rwkv").assertIsEnabled().performClick()
        waitUntil { switchedTo.get() == true }
        waitUntil {
            runCatching { onNodeWithText("Scheduler: RWKV (FSRS-6 between syncs)").assertIsDisplayed() }.isSuccess
        }
        onNodeWithTag("rwkv-use-fsrs").assertIsDisplayed()

        onNodeWithTag("rwkv-license-ack").performClick()
        onNodeWithTag("rwkv-upload").assertIsEnabled().performClick()
        waitUntil { uploads.get() == 1 }
        waitUntil { runCatching { onNodeWithTag("rwkv-replay-progress").assertIsDisplayed() }.isSuccess }
        onNodeWithText("Replaying your history (10 of 40 reviews)").assertIsDisplayed()
        assertEquals(1, uploads.get())
    }

    @Test
    fun removingTheModelAsksFirst() = runComposeUiTest {
        val deletes = AtomicInteger()
        setContent {
            KelmaTheme {
                DesktopRwkvModelSection(
                    RwkvModelActions(
                        loadStatus = { ready },
                        pickAndUpload = { null },
                        delete = { deletes.incrementAndGet(); RwkvModelStatus() },
                        setRwkvScheduling = {},
                    ),
                )
            }
        }
        waitUntil { runCatching { onNodeWithTag("rwkv-delete").assertIsDisplayed() }.isSuccess }
        onNodeWithTag("rwkv-delete").performClick()
        onNodeWithText("Remove the RWKV model?").assertIsDisplayed()
        assertEquals(0, deletes.get())
        onNodeWithTag("rwkv-delete-confirm").performClick()
        waitUntil { deletes.get() == 1 }
    }

    @Test
    fun aPausedBigModelSaysWhyAndLinksToPlans() = runComposeUiTest {
        val paused = RwkvModelStatus(
            state = "plan_required",
            suspendedWeights = RwkvWeightsInfo(
                format = "f32", modelLabel = "sm91s2-big-showtime", sizeBytes = 11_082_637,
                sizeClass = "big", parameterCount = 2_762_884, stateBytesPerCard = 25_616,
            ),
            notice = "The Big RWKV model needs a plan on this server, so it is paused.",
            big = RwkvBigInfo(access = "plan", plansUrl = "https://plans.example/"),
        )
        setContent {
            KelmaTheme {
                MobileRwkvModelSection(
                    RwkvModelActions(loadStatus = { paused }, pickAndUpload = { null }, delete = { RwkvModelStatus() }, setRwkvScheduling = {}),
                )
            }
        }
        waitUntil {
            runCatching { onNodeWithText("Big model paused: it needs a plan on this server").assertIsDisplayed() }.isSuccess
        }
        onNodeWithTag("rwkv-notice").assertIsDisplayed()
        onNodeWithTag("rwkv-plans").assertIsDisplayed()
        onNodeWithTag("rwkv-suspended").assertIsDisplayed()
        onNodeWithTag("rwkv-use-rwkv").assertIsNotEnabled()
        onNodeWithTag("rwkv-delete").assertIsDisplayed()
    }

    @Test
    fun phonesSayBigNeedsAPlanWithoutLinkingToIt() = runComposeUiTest {
        val paused = RwkvModelStatus(state = "plan_required", big = RwkvBigInfo(access = "plan", plansUrl = "https://plans.example/"))
        setContent {
            KelmaTheme {
                MobileRwkvModelSection(
                    RwkvModelActions(loadStatus = { paused }, pickAndUpload = { null }, delete = { RwkvModelStatus() }, setRwkvScheduling = {}),
                    plansLinks = false,
                )
            }
        }
        waitUntil { runCatching { onNodeWithTag("rwkv-big-note").assertIsDisplayed() }.isSuccess }
        onNodeWithTag("rwkv-plans").assertDoesNotExist()
    }
}
