package tech.kelma.app

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.captureToImage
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
        onNodeWithText("Searched notes: “deck:German” — 1 note").assertExists()
        onNodeWithText("Prepared: Edit 1 note").assertExists()
        save("desktop-proposal")
        onNodeWithText("Apply").performClick()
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

    private fun SemanticsNodeInteractionsProvider.save(name: String) {
        val directory = System.getenv("KELMA_ASSISTANT_SCREENSHOTS") ?: return
        val image = onRoot().captureToImage().toAwtImage()
        ImageIO.write(image, "png", File(directory, "$name.png").apply { parentFile.mkdirs() })
    }
}
