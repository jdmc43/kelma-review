package tech.kelma.app

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import tech.kelma.app.assistant.AssistantController
import tech.kelma.app.assistant.AssistantDeviceSettings
import tech.kelma.app.assistant.AssistantError
import tech.kelma.app.assistant.AssistantModelException
import tech.kelma.app.assistant.AssistantUiState
import tech.kelma.app.assistant.AssistantFixture
import tech.kelma.app.assistant.AssistantProvider
import tech.kelma.app.assistant.AssistantToolNames
import tech.kelma.app.assistant.InMemoryAssistantSettingsStorage
import tech.kelma.app.assistant.ScriptedModel
import tech.kelma.app.assistant.args
import tech.kelma.app.assistant.assistantHttpClient
import tech.kelma.app.assistant.textTurn
import tech.kelma.app.assistant.toolTurn
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class AssistantScreenUiTest {
    private fun controller(fixture: AssistantFixture, model: ScriptedModel) = AssistantController(
        storage = InMemoryAssistantSettingsStorage(
            AssistantDeviceSettings(
                AssistantProvider.Custom,
                customBaseUrl = "https://fake.invalid/v1",
                customModel = "fake",
                providerConsents = setOf("custom:https://fake.invalid/v1"),
            ),
        ),
        vault = InMemoryCredentialVault(),
        collection = fixture.collection,
        httpClient = assistantHttpClient(),
        io = Dispatchers.Unconfined,
        today = { "2026-12-01" },
        modelOverride = model,
    )

    private fun script() = ScriptedModel(
        listOf(
            toolTurn(AssistantToolNames.SearchNotes to args { put("query", "deck:German") }),
            toolTurn(
                AssistantToolNames.EditNotes to args {
                    putJsonArray("edits") {
                        addJsonObject { put("note_id", "note-hund"); putJsonObject("fields") { put("Meaning", "dog (m.)") } }
                    }
                },
            ),
            textTurn("I prepared one edit: **Meaning** becomes “dog (m.)”. Review and apply it on the right."),
        ),
    )

    private val navigation = AssistantNavigation({}, {}, {}, {}, {}, syncing = false)

    @Test
    fun desktopShowsWhatWasReadAndAppliesAndUndoesTheProposal() = runDesktopComposeUiTest(1440, 900) {
        val fixture = AssistantFixture()
        val controller = controller(fixture, script())
        setContent {
            KelmaTheme { AssistantScreen(rememberAssistantScreenModel(controller, null) { null }, navigation) }
        }
        waitForIdle()
        save("desktop-empty")
        onNodeWithTag("assistant-input").performTextInput("Mark the gender in the meaning of Hund")
        onNodeWithTag("assistant-send").performClick()
        waitUntil(timeoutMillis = 5_000) { controller.session.state.value.proposals.isNotEmpty() && !controller.session.state.value.busy }
        waitForIdle()
        // The answer's steps fold away once it is done; opening them shows what was read and prepared.
        onNodeWithText("Searched notes: “deck:German” (1 note)").assertDoesNotExist()
        onNodeWithText("Worked for", substring = true).performClick()
        onNodeWithText("Searched notes: “deck:German” (1 note)").assertExists()
        onNodeWithText("Prepared: Edit 1 note").assertExists()
        save("desktop-proposal")
        onNodeWithText("Approve").performClick()
        waitUntil(timeoutMillis = 5_000) { fixture.snapshot().collection.notes.getValue("note-hund").fields[1] == "dog (m.)" }
        waitForIdle()
        onNodeWithText("Undo").performClick()
        waitUntil(timeoutMillis = 5_000) { fixture.snapshot().collection.notes.getValue("note-hund").fields[1] == "dog" }
        assertTrue(fixture.changes >= 2)
    }

    @Test
    fun mobileShowsProposalsInlineAndRequiresSetupBeforeSending() = runDesktopComposeUiTest(390, 844) {
        val fixture = AssistantFixture()
        val model = script()
        val controller = controller(fixture, model)
        setContent {
            KelmaTheme {
                MobileAssistantScreen(
                    AssistantScreenModel(controller, kotlinx.coroutines.MainScope(), null, { null }),
                    controller.session.state.value,
                    controller.settings.value,
                    controller.connection.value,
                    navigation,
                )
            }
        }
        waitForIdle()
        onNodeWithTag("assistant-input").performTextInput("Hi")
        onNodeWithTag("assistant-send").performClick()
        waitForIdle()
        onNodeWithText("Assistant settings").assertExists()
        assertEquals(0, model.requests.size, "nothing is sent before the endpoint is ready")
    }

    @Test
    fun errorBannersOfferTheRightFix() = runDesktopComposeUiTest(700, 300) {
        val fixture = AssistantFixture()
        val controller = controller(fixture, script())
        val opened = mutableListOf<String>()
        val error = androidx.compose.runtime.mutableStateOf<AssistantError?>(null)
        setContent {
            KelmaTheme {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalUriHandler provides object : androidx.compose.ui.platform.UriHandler {
                        override fun openUri(uri: String) {
                            opened += uri
                        }
                    },
                ) {
                    val model = androidx.compose.runtime.remember { AssistantScreenModel(controller, kotlinx.coroutines.MainScope(), null, { null }) }
                    AssistantErrorArea(model, AssistantUiState(error = error.value), assistantPalette(desktop = true))
                }
            }
        }
        error.value = AssistantError(AssistantModelException.Kind.PlanRequired, "The assistant's audio needs a Basic or Pro plan.")
        waitForIdle()
        onNodeWithText("Plans").performClick()
        assertEquals(listOf("https://kelmaimmersion.com/#pricing"), opened)

        // A billing outage is temporary: try again, not Plans.
        error.value = AssistantError(AssistantModelException.Kind.Unavailable, "AI credits are unavailable right now.")
        waitForIdle()
        onNodeWithTag("assistant-error-action").assertTextEquals("Retry").assertIsEnabled()

        // A rate limit waits out its Retry-After.
        error.value = AssistantError(AssistantModelException.Kind.Busy, "Try again in 2 min.", retryAtMillis = currentEpochMillis() + 120_000L)
        waitForIdle()
        onNodeWithTag("assistant-error-action").assertTextEquals("Retry in 2:00").assertIsNotEnabled()
    }

    @Test
    fun phonesStateAPlanLimitWithoutPlansOrPrices() = runDesktopComposeUiTest(700, 300) {
        val controller = controller(AssistantFixture(), script())
        lateinit var model: AssistantScreenModel
        val opened = mutableListOf<String>()
        setContent {
            KelmaTheme {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalUriHandler provides object : androidx.compose.ui.platform.UriHandler {
                        override fun openUri(uri: String) {
                            opened += uri
                        }
                    },
                ) {
                    model = androidx.compose.runtime.remember { AssistantScreenModel(controller, kotlinx.coroutines.MainScope(), null, { null }) }
                    val serverText = "Today's free AI allowance is used up. It comes back tomorrow, or upgrade to Basic ($5/month), or select a personal API key."
                    AssistantErrorArea(
                        model,
                        AssistantUiState(error = AssistantError(AssistantModelException.Kind.PlanRequired, serverText)),
                        assistantPalette(desktop = false),
                        plansLinks = false,
                    )
                }
            }
        }
        onNodeWithText(AssistantPlanLimitMessage).assertExists()
        onNodeWithText("upgrade", substring = true, ignoreCase = true).assertDoesNotExist()
        onNodeWithText("Plans").assertDoesNotExist()
        onNodeWithTag("assistant-error-action").assertTextEquals("Settings").performClick()
        waitForIdle()
        assertEquals(AssistantPane.Settings, model.pane)
        assertEquals(emptyList(), opened, "nothing opens outside the app")
    }

    private fun SemanticsNodeInteractionsProvider.save(name: String) {
        val directory = System.getenv("KELMA_ASSISTANT_SCREENSHOTS") ?: return
        val image = onRoot().captureToImage().toAwtImage()
        ImageIO.write(image, "png", File(directory, "$name.png").apply { parentFile.mkdirs() })
    }
}
