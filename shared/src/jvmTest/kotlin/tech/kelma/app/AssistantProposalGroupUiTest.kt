package tech.kelma.app

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import tech.kelma.app.assistant.AssistantController
import tech.kelma.app.assistant.AssistantDeviceSettings
import tech.kelma.app.assistant.AssistantFixture
import tech.kelma.app.assistant.AssistantProposal
import tech.kelma.app.assistant.AssistantProvider
import tech.kelma.app.assistant.AssistantToolNames
import tech.kelma.app.assistant.InMemoryAssistantSettingsStorage
import tech.kelma.app.assistant.ScriptedModel
import tech.kelma.app.assistant.args
import tech.kelma.app.assistant.assistantHttpClient
import tech.kelma.app.assistant.textTurn
import tech.kelma.app.assistant.toolTurn


/** Changes prepared together go in one card with Approve N; the modal shows each, to reject one and accept another. */
@OptIn(ExperimentalTestApi::class)
class AssistantProposalGroupUiTest {
    private fun edit(field: String, value: String) = toolTurn(
        AssistantToolNames.EditNotes to args {
            putJsonArray("edits") {
                addJsonObject { put("note_id", "note-hund"); putJsonObject("fields") { put(field, value) } }
            }
        },
    )

    private fun controller(fixture: AssistantFixture) = AssistantController(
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
        modelOverride = ScriptedModel(
            listOf(
                edit("Meaning", "dog (m.)"),
                edit("Article", "der (masculine)"),
                textTurn("I prepared two changes: the gender in **Meaning**, and the article spelled out."),
            ),
        ),
    )

    private val navigation = AssistantNavigation({}, {}, {}, {}, {}, syncing = false)

    private fun fields(fixture: AssistantFixture) = fixture.snapshot().collection.notes.getValue("note-hund").fields

    @Test
    fun approveNAppliesEveryChangeWaiting() = runDesktopComposeUiTest(1440, 900) {
        val fixture = AssistantFixture()
        val controller = controller(fixture)
        setContent {
            KelmaTheme { AssistantScreen(rememberAssistantScreenModel(controller, null) { null }, navigation) }
        }
        onNodeWithTag("assistant-input").performTextInput("Mark the gender of Hund")
        onNodeWithTag("assistant-send").performClick()
        waitUntil(timeoutMillis = 5_000) { controller.session.state.value.let { it.proposals.size == 2 && !it.busy } }
        waitForIdle()
        onNodeWithText("2 proposed changes").assertExists()
        save("assistant-group")
        onNodeWithText("Approve 2").performClick()
        waitUntil(timeoutMillis = 5_000) { fields(fixture) == listOf("Hund", "dog (m.)", "der (masculine)") }
        waitForIdle()
        onNodeWithTag("assistant-approve-all").assertDoesNotExist()
        save("assistant-group-applied")
    }

    @Test
    fun theModalRejectsOneChangeAndAcceptsAnother() = runDesktopComposeUiTest(1440, 900) {
        val fixture = AssistantFixture()
        val controller = controller(fixture)
        setContent {
            KelmaTheme { AssistantScreen(rememberAssistantScreenModel(controller, null) { null }, navigation) }
        }
        onNodeWithTag("assistant-input").performTextInput("Mark the gender of Hund")
        onNodeWithTag("assistant-send").performClick()
        waitUntil(timeoutMillis = 5_000) { controller.session.state.value.let { it.proposals.size == 2 && !it.busy } }
        waitForIdle()
        onNodeWithTag("assistant-review-changes").performClick()
        waitForIdle()
        onNodeWithText("Change 1 of 2").assertExists()
        save("assistant-modal")
        onNodeWithTag("assistant-change-reject").performClick()
        waitForIdle()
        onNodeWithText("Change 2 of 2").assertExists() // a decision moves on to the next change waiting
        onNodeWithTag("assistant-change-accept").performClick()
        waitUntil(timeoutMillis = 5_000) { fields(fixture) == listOf("Hund", "dog", "der (masculine)") }
        val statuses = controller.session.state.value.proposals.values.map(AssistantProposal::status)
        assertEquals(listOf(AssistantProposal.Status.Discarded, AssistantProposal.Status.Applied), statuses)
        onNodeWithTag("assistant-changes-close").performClick()
        waitForIdle()
        onNodeWithTag("assistant-changes-dialog").assertDoesNotExist()
        onNodeWithTag("assistant-approve-all").assertDoesNotExist()
    }

    /** The window as shown, the modal (its own root) drawn over the chat. */
    private fun SemanticsNodeInteractionsProvider.save(name: String) {
        val directory = System.getenv("KELMA_ASSISTANT_SCREENSHOTS") ?: return
        val roots = onAllNodes(isRoot())
        val layers = roots.fetchSemanticsNodes().indices.map { roots[it].captureToImage().toAwtImage() }
        val image = BufferedImage(layers.first().width, layers.first().height, BufferedImage.TYPE_INT_ARGB)
        val graphics = image.createGraphics()
        layers.forEach { graphics.drawImage(it, 0, 0, null) }
        graphics.dispose()
        ImageIO.write(image, "png", File(directory, "$name.png").apply { parentFile.mkdirs() })
    }
}
