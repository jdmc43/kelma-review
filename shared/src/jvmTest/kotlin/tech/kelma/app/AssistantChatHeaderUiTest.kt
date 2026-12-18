package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import tech.kelma.app.assistant.AssistantController
import tech.kelma.app.assistant.AssistantDeviceSettings
import tech.kelma.app.assistant.AssistantFixture
import tech.kelma.app.assistant.AssistantJson
import tech.kelma.app.assistant.AssistantProposal
import tech.kelma.app.assistant.AssistantProvider
import tech.kelma.app.assistant.AssistantToolNames
import tech.kelma.app.assistant.InMemoryAssistantSettingsStorage
import tech.kelma.app.assistant.KelmaAiConsentVersion
import tech.kelma.app.assistant.ScriptedModel
import tech.kelma.app.assistant.args
import tech.kelma.app.assistant.assistantHttpClient
import tech.kelma.app.assistant.kelmaAssistantVaultKey
import tech.kelma.app.assistant.openRouterVaultKey
import tech.kelma.app.assistant.textTurn
import tech.kelma.app.assistant.toolTurn
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The chat header: the model menu for every provider, the ⓘ panel (usage only there), each answer's
 * thinking folding when done, and saved chats (open, continue, rename, delete), on desktop and phones.
 */
@OptIn(ExperimentalTestApi::class)
class AssistantChatHeaderUiTest {
    private val navigation = AssistantNavigation({}, {}, {}, {}, {}, syncing = false)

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
            textTurn("I prepared one edit: **Meaning** becomes “dog (m.)”."),
        ),
        thinking = "The meaning lacks the gender. ",
    )

    private fun customController(fixture: AssistantFixture, model: ScriptedModel) = AssistantController(
        storage = InMemoryAssistantSettingsStorage(
            AssistantDeviceSettings(
                AssistantProvider.Custom,
                customBaseUrl = "https://fake.invalid/v1",
                customModel = "fake-model",
                providerConsents = setOf("custom:https://fake.invalid/v1"),
            ),
        ),
        vault = InMemoryCredentialVault(),
        collection = fixture.collection,
        httpClient = assistantHttpClient(),
        io = Dispatchers.Unconfined,
        today = { "2026-12-03" },
        chats = fixture.store.assistantChats,
        modelOverride = model,
    )

    @Test
    fun desktopThinkingFoldsUsageIsInTheInfoPanelAndChatsReopen() = runDesktopComposeUiTest(1440, 900) {
        val fixture = AssistantFixture()
        val controller = customController(fixture, script())
        setContent { KelmaTheme { AssistantScreen(rememberAssistantScreenModel(controller, null) { null }, navigation) } }
        waitForIdle()
        onNodeWithTag("assistant-model-chip").assertTextContains("fake-model", substring = true)

        onNodeWithTag("assistant-input").performTextInput("Mark the gender in the meaning of Hund")
        onNodeWithTag("assistant-send").performClick()
        waitUntil(timeoutMillis = 5_000) { controller.session.state.value.proposals.isNotEmpty() && !controller.session.state.value.busy }
        waitForIdle()
        // Done: folded to one line, opened on request.
        onNodeWithText("Thought for", substring = true).assertTextContains("2 steps", substring = true)
        onAllNodesWithTag("assistant-thought").assertCountEquals(0)
        onNodeWithTag("assistant-work-toggle").performClick()
        waitForIdle()
        onAllNodesWithTag("assistant-thought").assertCountEquals(3)
        onNodeWithText("Searched notes: “deck:German” (1 note)").assertExists()
        save("desktop-thinking-open")
        // No usage in the transcript; it is in the ⓘ panel.
        onAllNodesWithTag("assistant-usage").assertCountEquals(0)
        onNodeWithTag("assistant-info").performClick()
        waitForIdle()
        onNodeWithTag("assistant-info-usage").assertTextContains("300 tokens in · 30 out")
        onNodeWithTag("assistant-info-per-message").performClick()
        onNodeWithText("1. “Mark the gender in the meaning of Hund” · 300 tokens in · 30 out").assertExists()
        onNodeWithTag("assistant-info-consent").assertTextContains("allowed on this device", substring = true)
        onNodeWithText("Chats are kept on this device until you delete them.").assertExists()
        save("desktop-info")
        onNodeWithTag("assistant-pane-done").performClick()

        // A custom endpoint's model is edited in the same menu.
        onNodeWithTag("assistant-model-chip").performClick()
        onNodeWithTag("assistant-custom-model").performTextClearance()
        onNodeWithTag("assistant-custom-model").performTextInput("other-model")
        onNodeWithTag("assistant-custom-model-save").performClick()
        waitUntil(timeoutMillis = 5_000) { controller.settings.value.customModel == "other-model" }
        waitForIdle()
        onNodeWithTag("assistant-model-chip").assertTextContains("other-model", substring = true)

        // The chat is saved; a new chat is empty; reopening shows the proposal as it ended.
        onNodeWithText("Approve").performClick()
        waitUntil(timeoutMillis = 5_000) { controller.session.state.value.proposals.values.single().status == AssistantProposal.Status.Applied }
        val chatId = controller.session.state.value.chatId.orEmpty()
        onNodeWithText("New chat").performClick()
        waitUntil(timeoutMillis = 5_000) { controller.session.state.value.entries.isEmpty() }
        onNodeWithTag("assistant-history").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("assistant-history-chat-$chatId").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Mark the gender in the meaning of Hund").assertExists()
        save("desktop-history")
        onNodeWithTag("assistant-history-chat-$chatId").performClick()
        waitUntil(timeoutMillis = 5_000) { controller.session.state.value.chatId == chatId }
        waitForIdle()
        assertTrue(onAllNodesWithText("Applied").fetchSemanticsNodes().isNotEmpty())
        onAllNodesWithTag("assistant-history-list").assertCountEquals(0)
        assertEquals(null, controller.session.state.value.undoableProposalId, "a reopened chat offers no Undo")
    }

    @Test
    fun phoneKelmaMenuShowsPlanPriceAndThinkingAndHistoryIsManaged() = runDesktopComposeUiTest(390, 844) {
        val fixture = AssistantFixture()
        val endpoint = "https://kelma.invalid/async"
        val http = HttpClient(MockEngine { request ->
            val json = headersOf(HttpHeaders.ContentType, "application/json")
            when (request.url.encodedPath) {
                "/async/user/ai-consent" -> respond("""{"accepted":true,"version":"$KelmaAiConsentVersion"}""", HttpStatusCode.OK, json)
                "/async/user/assistant/review/models" -> respond(KelmaMenu, HttpStatusCode.OK, json)
                else -> error("unexpected ${request.url}")
            }
        }) { install(ContentNegotiation) { json(AssistantJson) } }
        val vault = InMemoryCredentialVault().apply { write(kelmaAssistantVaultKey(endpoint, "a@b.c"), "jwt") }
        val controller = AssistantController(
            InMemoryAssistantSettingsStorage(AssistantDeviceSettings(kelmaEndpoint = endpoint, kelmaEmail = "a@b.c")),
            vault, fixture.collection, http, Dispatchers.Unconfined, today = { "2026-12-03" },
            chats = fixture.store.assistantChats, modelOverride = ScriptedModel(List(4) { textTurn("Done.") }, thinking = "Short. "),
        )
        setContent { PhoneAssistant(controller) }
        waitUntil(timeoutMillis = 5_000) { controller.connection.value.ready }
        waitForIdle()
        onNodeWithTag("assistant-model-chip").assertTextContains("Automatic", substring = true)
        onNodeWithTag("assistant-model-chip").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("assistant-model-automatic").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Your kelma.tech choice: Gemini 3.1 Flash Lite").assertExists()
        onNodeWithText("Anthropic · \$\$\$ · thinks · needs a Basic or Pro plan").assertExists()
        onNodeWithText("OpenAI · \$ · your key: My OpenRouter").assertExists()
        onNodeWithTag("assistant-model-automatic").assertIsSelected()
        save("phone-models")
        onNodeWithTag("assistant-model-included::google/gemini-3.1-flash-lite").performClick()
        waitUntil(timeoutMillis = 5_000) { controller.settings.value.kelmaModel == "included::google/gemini-3.1-flash-lite" }
        onNodeWithTag("assistant-model-chip").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("assistant-effort-high").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Default (minimal)").assertExists()
        onNodeWithTag("assistant-effort-high").performClick()
        waitUntil(timeoutMillis = 5_000) { controller.settings.value.kelmaEffort == "high" }
        save("phone-models-effort")
        onNodeWithContentDescription("Back").performClick()
        waitForIdle()
        onNodeWithTag("assistant-model-chip").assertTextContains("gemini-3.1-flash-lite · high", substring = true)

        repeat(2) { index ->
            onNodeWithTag("assistant-input").performTextInput("Question ${index + 1}")
            onNodeWithTag("assistant-send").performClick()
            waitUntil(timeoutMillis = 5_000) { !controller.session.state.value.busy && controller.session.state.value.entries.size >= 3 }
            if (index == 0) {
                waitForIdle()
                save("phone-thinking-folded")
                onNodeWithContentDescription("New chat").performClick()
                waitUntil(timeoutMillis = 5_000) { controller.session.state.value.entries.isEmpty() }
            }
        }
        onNodeWithTag("assistant-info").performClick()
        waitForIdle()
        onNodeWithTag("assistant-info-model").assertTextContains("gemini-3.1-flash-lite · thinking high")
        onNodeWithTag("assistant-info-consent").assertTextContains("allowed for your Kelma account", substring = true)
        save("phone-info")
        onNodeWithText("Chats").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("assistant-history-delete").fetchSemanticsNodes().size == 2 }
        save("phone-history")
        onNodeWithTag("assistant-history-search").performTextInput("question 1")
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("assistant-history-delete").fetchSemanticsNodes().size == 1 }
        onNodeWithTag("assistant-history-rename").performClick()
        onNodeWithTag("assistant-history-rename-field").performTextClearance()
        onNodeWithTag("assistant-history-rename-field").performTextInput("First try")
        onNodeWithTag("assistant-history-rename-save").performClick()
        waitUntil(timeoutMillis = 5_000) { kotlinx.coroutines.runBlocking { controller.chats().getOrThrow().any { it.title == "First try" } } }
        onNodeWithTag("assistant-history-search").performTextClearance()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("assistant-history-delete").fetchSemanticsNodes().size == 2 }
        onNodeWithTag("assistant-history-delete-all").performClick()
        onNodeWithTag("assistant-history-delete-all-confirm").performClick()
        waitUntil(timeoutMillis = 5_000) { kotlinx.coroutines.runBlocking { controller.chats().getOrThrow().isEmpty() } }
        assertTrue(controller.session.state.value.entries.isEmpty(), "deleting every chat starts a new one")
    }

    @Test
    fun openRouterMenuSearchesToolModelsAndRemembersTheirReasoning() = runDesktopComposeUiTest(1000, 900) {
        val fixture = AssistantFixture()
        val http = HttpClient(MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/v1/models" -> respond(openRouterModels(), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                else -> error("unexpected ${request.url}")
            }
        }) { install(ContentNegotiation) { json(AssistantJson) } }
        val vault = InMemoryCredentialVault().apply { write(openRouterVaultKey("https://openrouter.ai/api/v1"), "sk-or-v1-x") }
        val controller = AssistantController(
            InMemoryAssistantSettingsStorage(AssistantDeviceSettings(AssistantProvider.OpenRouter)),
            vault, fixture.collection, http, Dispatchers.Unconfined, today = { "2026-12-03" },
        )
        setContent { KelmaTheme { AssistantScreen(rememberAssistantScreenModel(controller, null) { null }, navigation) } }
        waitUntil(timeoutMillis = 5_000) { controller.connection.value.ready }
        onNodeWithTag("assistant-model-chip").assertTextContains("gemini-3.1-flash-lite", substring = true)
        onNodeWithTag("assistant-model-chip").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("assistant-model-search").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("assistant-effort-default").assertIsSelected()
        onNodeWithTag("assistant-model-search").performTextInput("haiku")
        waitForIdle()
        onAllNodesWithTag("assistant-model-google/gemini-3.1-flash-lite").assertCountEquals(0)
        save("desktop-openrouter-search")
        onNodeWithTag("assistant-model-anthropic/claude-haiku-4.5").performClick()
        waitUntil(timeoutMillis = 5_000) { controller.settings.value.openRouterModel == "anthropic/claude-haiku-4.5" }
        assertEquals(listOf("high", "medium", "low", "none"), controller.settings.value.openRouterReasoning?.efforts)
        onNodeWithTag("assistant-model-chip").assertTextContains("claude-haiku-4.5", substring = true)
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

    private companion object {
        val KelmaMenu = """{"models":[
          {"id":"included::google/gemini-3.1-flash-lite","name":"Gemini 3.1 Flash Lite","provider":"Google","key_name":"Included Usage","own_key":false,"good_for":"Kelma's default: quick, tested with these tools","price_tier":"low","allowed":true,"default":true,"reasoning":{"efforts":["high","medium","low","minimal","none"],"default_effort":"minimal"}},
          {"id":"included::anthropic/claude-sonnet-4.6","name":"Claude Sonnet 4.6","provider":"Anthropic","key_name":"Included Usage","own_key":false,"good_for":"Hard requests: thinks carefully, costs more","price_tier":"high","allowed":false,"default":false,"reasoning":{"efforts":["high","medium","low","none"],"default_effort":""}},
          {"id":"k1::openai/gpt-5-mini","name":"GPT-5 Mini","provider":"OpenAI","key_name":"My OpenRouter","own_key":true,"good_for":"Quick everyday fixes","price_tier":"low","allowed":true,"default":false,"reasoning":null}
        ]}"""

        /** Ten tool models (so the menu offers search), one of them a reasoning model. */
        fun openRouterModels(): String {
            val filler = (1..8).joinToString(",") { """{"id":"vendor/model-$it","name":"Vendor: Model $it","pricing":{"prompt":"0.000001","completion":"0.000002"},"supported_parameters":["tools"]}""" }
            return """{"data":[
              {"id":"google/gemini-3.1-flash-lite","name":"Google: Gemini 3.1 Flash Lite","pricing":{"prompt":"0.00000025","completion":"0.0000015"},"supported_parameters":["tools","reasoning"],"reasoning":{"supported_efforts":["high","medium","low","minimal","none"],"default_effort":"minimal"}},
              {"id":"anthropic/claude-haiku-4.5","name":"Anthropic: Claude Haiku 4.5","pricing":{"prompt":"0.000001","completion":"0.000005"},"supported_parameters":["tools","reasoning"]},
              $filler
            ]}"""
        }
    }
}
