package tech.kelma.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

/** Options › Account settings says in plain words what the account uses and what each choice does. */
@OptIn(ExperimentalTestApi::class)
class AccountSchedulerProfileControlsUiTest {
    @Test
    fun desktopSaysWhatTheAccountUsesAndKeepsTheThreeChoicesSeparate() = runComposeUiTest {
        val localApply = AtomicInteger()
        val published = AtomicInteger()
        val cloudApply = AtomicInteger()
        setContent {
            Framed(width = 460) {
                DesktopAccountSchedulerProfileControls(
                    state = DifferentDevice,
                    signedIn = true,
                    enabled = true,
                    onApplyCurrent = { publish ->
                        if (publish) published.incrementAndGet() else localApply.incrementAndGet()
                        null
                    },
                    onApplyCloud = { cloudApply.incrementAndGet(); null },
                )
            }
        }

        onNodeWithText("Account settings").assertIsDisplayed()
        onNodeWithText(
            "Your account schedules with FSRS-7 (parameters optimized for your reviews, desired retention 90%). " +
                "All your Kelma apps follow these settings.",
        ).assertIsDisplayed()
        onNodeWithText("This device uses different settings: FSRS-6 (default parameters, desired retention 85%).")
            .assertIsDisplayed()
        onNodeWithText("Your change goes to your account at the next sync.").assertIsDisplayed()
        onNodeWithText("The server is still updating due dates for 120 cards.").assertIsDisplayed()
        onNodeWithText(AccountSettingsGuide.text).assertIsDisplayed()
        listOf("projection", "manual", "v1", "v4", "KelmaSync").forEach {
            onAllNodesWithText(it, substring = true, ignoreCase = true).assertCountEquals(0)
        }
        save("desktop-account-settings-differs")

        onNodeWithText("Try on this device only").performClick()
        waitUntil { localApply.get() == 1 }
        onNodeWithText("This device now uses these settings.").assertIsDisplayed()
        onNodeWithText("Use for my account (all apps)").performClick()
        waitUntil { published.get() == 1 }
        onNodeWithText("Use my account's settings here").performClick()
        waitUntil { cloudApply.get() == 1 }
        onNodeWithText("This device now uses your account's settings.").assertIsDisplayed()
        assertEquals(listOf(1, 1, 1), listOf(localApply.get(), published.get(), cloudApply.get()))
    }

    @Test
    fun theDesktopOptionsScreenShowsTheSectionWithTheAccountsState() = runDesktopComposeUiTest(1280, 1000) {
        setContent {
            KelmaTheme {
                DesktopOptionsScreen(
                    deckNames = listOf("French"),
                    optionsByDeck = mapOf("French" to DeckOptions()),
                    syncing = false,
                    onDecks = {},
                    onAdd = {},
                    onBrowse = {},
                    onSync = {},
                    onSave = { _, _ -> null },
                    schedulerProfile = DifferentDevice,
                    signedIn = true,
                )
            }
        }
        onNodeWithTag("account-settings-device").performScrollTo().assertIsDisplayed()
        onNodeWithTag("profile-use-cloud").performScrollTo().assertIsDisplayed()
        save("desktop-options-account-settings")
    }

    @Test
    fun aDeviceThatMatchesTheAccountShowsNoStatusAndNoUseAccountChoice() = runComposeUiTest {
        setContent {
            Framed(width = 460) {
                DesktopAccountSchedulerProfileControls(
                    state = SameAsAccount,
                    signedIn = true,
                    enabled = true,
                    onApplyCurrent = { null },
                    onApplyCloud = { null },
                )
            }
        }
        onNodeWithText("This device uses your account's settings.").assertIsDisplayed()
        onAllNodesWithTag("profile-use-cloud").assertCountEquals(0)
        onAllNodesWithText("still updating", substring = true).assertCountEquals(0)
        onAllNodesWithText("Your change", substring = true).assertCountEquals(0)
        save("desktop-account-settings-same")
    }

    @Test
    fun phonesUseTheSameWordsAndSignedOutExplainsSigningIn() = runComposeUiTest {
        setContent {
            Framed(width = 380) {
                MobileAccountSchedulerProfileControls(
                    state = SchedulerProfileState(),
                    signedIn = false,
                    enabled = true,
                    onApplyCurrent = { null },
                    onApplyCloud = { null },
                )
            }
        }
        onNodeWithText("These settings stay on this device. Sign in to use them in all your Kelma apps.")
            .assertIsDisplayed()
        onNodeWithText("This device uses FSRS-6 (default parameters, desired retention 90%).").assertIsDisplayed()
        onNodeWithTag("mobile-profile-apply-local").assertIsDisplayed()
        onNodeWithTag("mobile-profile-apply-publish").assertIsNotEnabled()
        onAllNodesWithTag("mobile-profile-use-cloud").assertCountEquals(0)
        save("phone-account-settings-signed-out")
    }

    @Test
    fun phonesOfferTheAccountsSettingsWhenTheDeviceDiffers() = runComposeUiTest {
        setContent {
            Framed(width = 380) {
                MobileAccountSchedulerProfileControls(
                    state = DifferentDevice,
                    signedIn = true,
                    enabled = true,
                    onApplyCurrent = { null },
                    onApplyCloud = { null },
                )
            }
        }
        onNodeWithTag("mobile-profile-use-cloud").assertIsDisplayed()
        onNodeWithText("Use for my account (all apps)").assertIsDisplayed()
        save("phone-account-settings-differs")
    }
}

private val OptimizedFsrs7 = Fsrs7ProfileSettings(
    parameters = DefaultFsrs7Parameters.mapIndexed { index, value -> if (index == 30) 0.6 else value },
    parameterSource = SchedulerProfileSource.ServerOptimized,
    optimizer = "fsrs-rs",
    optimizerVersion = "7.0.0",
    optimizationHistoryHash = "a".repeat(64),
    optimizationThroughReviewId = 42,
)

private val AccountProfile = CloudSchedulerProfile(version = 4, algorithm = "fsrs-7", fsrs7 = OptimizedFsrs7)

/** The owner's report: a manual local profile, the account on optimized FSRS-7, a change on its way. */
private val DifferentDevice = SchedulerProfileState(
    local = LocalSchedulerProfile(
        1,
        SchedulerProfileSettings(
            parameterSource = SchedulerProfileSource.Manual,
            desiredRetention = 0.85,
            retentionSource = SchedulerProfileSource.Manual,
        ),
        1_000,
    ),
    cloud = AccountProfile,
    projections = SchedulerProjectionSummary(pending = 100, running = 20),
    syncStatus = SchedulerProfileSyncStatus.Pending,
)

private val SameAsAccount = SchedulerProfileState(
    local = LocalSchedulerProfile(1, AccountProfile.asSettings(), 1_000),
    cloud = AccountProfile,
)

@Composable
private fun Framed(width: Int, content: @Composable () -> Unit) {
    KelmaTheme {
        Box(Modifier.width(width.dp).background(KelmaColors.Background).padding(16.dp)) { content() }
    }
}

/** Saves the rendered section when KELMA_OPTIONS_SCREENSHOTS names a directory. */
@OptIn(ExperimentalTestApi::class)
private fun SemanticsNodeInteractionsProvider.save(name: String) {
    val directory = System.getenv("KELMA_OPTIONS_SCREENSHOTS") ?: return
    val image = onAllNodes(isRoot())[0].captureToImage().toAwtImage()
    ImageIO.write(image, "png", File(directory, "$name.png").apply { parentFile.mkdirs() })
}
