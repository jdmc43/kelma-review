package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.put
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
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals

/** "How do I…?": the help list (offline, no provider needed), asking from it, and places opened from the chat. */
@OptIn(ExperimentalTestApi::class)
class AssistantHelpUiTest {
    private val navigation = AssistantNavigation({}, {}, {}, {}, {}, syncing = false)

    private fun controller(fixture: AssistantFixture, model: ScriptedModel? = null, ready: Boolean = model != null) = AssistantController(
        storage = InMemoryAssistantSettingsStorage(
            if (ready) {
                AssistantDeviceSettings(
                    AssistantProvider.Custom,
                    customBaseUrl = "https://fake.invalid/v1",
                    customModel = "fake-model",
                    providerConsents = setOf("custom:https://fake.invalid/v1"),
                )
            } else {
                AssistantDeviceSettings(AssistantProvider.Kelma)
            },
        ),
        vault = InMemoryCredentialVault(),
        collection = fixture.collection,
        httpClient = assistantHttpClient(),
        io = Dispatchers.Unconfined,
        today = { "2026-12-05" },
        modelOverride = model,
    )

    @Test
    fun desktopHelpListAnswersWithoutAProviderAndOpensPlaces() = runDesktopComposeUiTest(1440, 900) {
        val opened = mutableListOf<AppPlace>()
        lateinit var model: AssistantScreenModel
        val controller = controller(AssistantFixture())
        setContent {
            KelmaTheme {
                model = rememberAssistantScreenModel(controller, null, openPlace = { opened += it }) { null }
                AssistantScreen(model, navigation)
            }
        }
        waitForIdle()
        onNodeWithText("How do I make my daily reviews lighter?").assertExists()
        save("desktop-empty-how-do-i")
        onNodeWithTag("assistant-help-all").performClick()
        waitForIdle()
        onNodeWithTag("assistant-pane-help").assertExists()
        onNodeWithTag("assistant-help-search").performTextInput("import anki")
        waitForIdle()
        onNodeWithTag("assistant-help-topic-import-anki").performClick()
        waitForIdle()
        onNodeWithText("Import File under the deck list.", substring = true).assertExists()
        onAllNodesWithText("Desktop:", substring = true).assertCountEquals(0)
        onAllNodesWithText("⋮", substring = true).assertCountEquals(0)
        save("desktop-help-import")
        onNodeWithText("Import a file").performClick()
        waitForIdle()
        assertEquals(listOf<AppPlace>(AppPlace.Import), opened)
        onAllNodesWithTag("assistant-pane-help").assertCountEquals(0)

        // Asking without a provider: the question waits in the composer while the settings open.
        model.pane = AssistantPane.Help
        waitForIdle()
        onNodeWithTag("assistant-help-search").performTextInput("lighter")
        waitForIdle()
        onNodeWithTag("assistant-help-topic-lighter-reviews").performClick()
        waitForIdle()
        onNodeWithTag("assistant-help-ask").performClick()
        waitForIdle()
        assertEquals("How do I make my daily reviews lighter?", model.input)
        assertEquals(AssistantPane.Settings, model.pane)
    }

    @Test
    fun desktopAnswerFromTheHelpOffersAPlaceThatOpensFromTheChat() = runDesktopComposeUiTest(1440, 900) {
        val opened = mutableListOf<AppPlace>()
        val script = ScriptedModel(
            listOf(
                toolTurn(AssistantToolNames.HelpTopic to args { put("question", "daily limits") }),
                toolTurn(AssistantToolNames.OpenInApp to args { put("place", "options"); put("section", "daily-limits"); put("deck", "German") }),
                textTurn("Open **Options**, pick German and change **New cards per day** under Daily limits. The button takes you there."),
            ),
        )
        val controller = controller(AssistantFixture(), script)
        setContent { KelmaTheme { AssistantScreen(rememberAssistantScreenModel(controller, null, openPlace = { opened += it }) { null }, navigation) } }
        waitForIdle()
        onNodeWithTag("assistant-input").performTextInput("How do I change how many cards I get each day?")
        onNodeWithTag("assistant-send").performClick()
        waitUntil(timeoutMillis = 5_000) { controller.session.state.value.proposals.isNotEmpty() && !controller.session.state.value.busy }
        waitForIdle()
        onNodeWithText("Open Options › Daily limits for “German”").assertExists()
        onNodeWithTag("assistant-work-toggle").performClick()
        waitForIdle()
        onNodeWithText("Read help: How do I change how many cards I study each day?", substring = true).assertExists()
        save("desktop-place-proposal")
        onNodeWithTag("assistant-place-p1").performClick()
        waitForIdle()
        assertEquals(listOf<AppPlace>(AppPlace.Options("daily-limits", "German")), opened)
        assertEquals(AssistantProposal.Status.Applied, controller.session.state.value.proposals.getValue("p1").status)
        onNodeWithText("Opened").assertExists()
        onNodeWithTag("assistant-place-p1").performClick()
        waitForIdle()
        assertEquals(2, opened.size, "the button keeps working")
    }

    /** On phones the list replaces the chat (the phone wording itself is checked in HelpLibraryTest: tests run as desktop). */
    @Test
    fun phoneHelpOpensInPlaceOfTheChat() = runDesktopComposeUiTest(390, 844) {
        val controller = controller(AssistantFixture())
        setContent { PhoneAssistant(controller) }
        waitForIdle()
        onNodeWithTag("assistant-help").performClick()
        waitForIdle()
        onNodeWithText("How do I…?").assertExists()
        onNodeWithTag("assistant-help-search").performTextInput("anki")
        waitForIdle()
        onNodeWithTag("assistant-help-topic-import-anki").performClick()
        waitForIdle()
        onNodeWithText("Your past reviews come along", substring = true).assertExists()
        onAllNodesWithTag("assistant-input").assertCountEquals(0)
        save("phone-help-import")
    }

    /** Help's "How do I…?" (and any entry point outside the assistant) opens the assistant on the list. */
    @Test
    fun otherScreensOpenTheAssistantOnHowDoI() = runDesktopComposeUiTest(800, 600) {
        var opened = 0
        lateinit var model: AssistantScreenModel
        val controller = controller(AssistantFixture())
        setContent {
            model = rememberAssistantScreenModel(controller, null) { null }
            CompositionLocalProvider(
                LocalReviewAssistant provides ReviewAssistant(model) { error("no card") },
                LocalOpenAssistant provides { opened += 1 },
            ) {
                KelmaTheme { HelpDialog(HelpActions({}, {}, {}, onAskAssistant = rememberOpenAssistantHelp()), onDismiss = {}) }
            }
        }
        onNodeWithText("How do I…?").assertExists()
        onNodeWithTag("help-assistant").performClick()
        waitForIdle()
        assertEquals(1, opened)
        assertEquals(AssistantPane.Help, model.pane)
    }

    /** The phone presentation (tests run on desktop, where AssistantScreen picks the desktop one). */
    @Composable
    private fun PhoneAssistant(controller: AssistantController) {
        KelmaTheme {
            val model = rememberAssistantScreenModel(controller, null) { null }
            val state by controller.session.state.collectAsState()
            val settings by controller.settings.collectAsState()
            val connection by controller.connection.collectAsState()
            AssistantEffects(model, state)
            MobileAssistantScreen(model, state, settings, connection, navigation)
        }
    }

    /** Saves the window, with any open dialog drawn over it, when KELMA_ASSISTANT_SCREENSHOTS is set. */
    private fun SemanticsNodeInteractionsProvider.save(name: String) {
        val directory = System.getenv("KELMA_ASSISTANT_SCREENSHOTS") ?: return
        val roots = onAllNodes(androidx.compose.ui.test.isRoot())
        val layers = roots.fetchSemanticsNodes().indices.map { roots[it].captureToImage().toAwtImage() }
        val image = java.awt.image.BufferedImage(layers.maxOf { it.width }, layers.maxOf { it.height }, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().apply { layers.forEach { drawImage(it, 0, 0, null) } }.dispose()
        ImageIO.write(image, "png", File(directory, "$name.png").apply { parentFile.mkdirs() })
    }
}
