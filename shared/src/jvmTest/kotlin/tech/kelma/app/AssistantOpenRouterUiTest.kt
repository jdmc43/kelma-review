package tech.kelma.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import tech.kelma.app.assistant.AssistantController
import tech.kelma.app.assistant.AssistantDeviceSettings
import tech.kelma.app.assistant.AssistantFixture
import tech.kelma.app.assistant.AssistantJson
import tech.kelma.app.assistant.AssistantProvider
import tech.kelma.app.assistant.InMemoryAssistantSettingsStorage
import tech.kelma.app.assistant.OpenRouterBaseUrl
import tech.kelma.app.assistant.openRouterVaultKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
class AssistantOpenRouterUiTest {
    private val key = "sk-or-v1-ui-test"

    private fun fakeOpenRouter() = HttpClient(MockEngine { request ->
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        when (request.url.encodedPath) {
            "/api/v1/key" -> respond("""{"data":{}}""", HttpStatusCode.OK, json)
            "/api/v1/models" -> respond(
                """{"data":[
                  {"id":"google/gemini-3.1-flash-lite","name":"Google: Gemini 3.1 Flash Lite","pricing":{"prompt":"0.00000025","completion":"0.0000015"},"supported_parameters":["tools"]},
                  {"id":"anthropic/claude-haiku-4.5","name":"Anthropic: Claude Haiku 4.5","pricing":{"prompt":"0.000001","completion":"0.000005"},"supported_parameters":["tools"]}
                ]}""",
                HttpStatusCode.OK,
                json,
            )
            else -> error("unexpected ${request.url}")
        }
    }) { install(ContentNegotiation) { json(AssistantJson) } }

    @Test
    fun openRouterIsAFirstClassChoiceWithKeyModelPickerAndAdvancedUrl() = runDesktopComposeUiTest(900, 1400) {
        val vault = InMemoryCredentialVault()
        val controller = AssistantController(
            InMemoryAssistantSettingsStorage(AssistantDeviceSettings()),
            vault,
            AssistantFixture().collection,
            fakeOpenRouter(),
            Dispatchers.Unconfined,
            today = { "2026-12-02" },
        )
        val palette = assistantPalette(desktop = true)
        setContent {
            KelmaTheme {
                val settings by controller.settings.collectAsState()
                val connection by controller.connection.collectAsState()
                Column {
                    AssistantPrivacyNotice(connection, palette, expanded = true) {}
                    AssistantSettingsPanel(controller, settings, connection, null, palette, Modifier.width(460.dp))
                }
            }
        }
        waitForIdle()
        // The generic endpoint is only under Advanced.
        onAllNodesWithTag("assistant-provider-custom").assertCountEquals(0)
        onNodeWithTag("assistant-provider-openrouter").performClick()
        waitUntil(timeoutMillis = 5_000) { controller.settings.value.provider == AssistantProvider.OpenRouter }
        waitForIdle()
        onNodeWithText("Sends your messages and only the cards it looks up to OpenRouter and the provider of google/gemini-3.1-flash-lite (not to Kelma).", substring = true)
            .assertExists()
        onAllNodesWithTag("assistant-openrouter-base-url").assertCountEquals(0)

        onNodeWithTag("assistant-openrouter-key").performTextInput(key)
        onNodeWithTag("assistant-openrouter-save-key").performClick()
        waitUntil(timeoutMillis = 5_000) { controller.connection.value.openRouterKeySaved }
        waitForIdle()
        assertEquals(key, vault.read(openRouterVaultKey(OpenRouterBaseUrl)))
        onNodeWithText("OpenRouter key saved on this device.").assertExists()

        onNodeWithTag("assistant-openrouter-choose-model").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("assistant-openrouter-model-anthropic/claude-haiku-4.5").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("2 of 2 models that can use tools").assertExists()
        onNodeWithTag("assistant-openrouter-model-search").performTextInput("haiku")
        waitForIdle()
        onAllNodesWithTag("assistant-openrouter-model-google/gemini-3.1-flash-lite").assertCountEquals(0)
        onNodeWithTag("assistant-openrouter-model-anthropic/claude-haiku-4.5").performClick()
        waitUntil(timeoutMillis = 5_000) { controller.settings.value.openRouterModel == "anthropic/claude-haiku-4.5" }

        onNodeWithTag("assistant-advanced").performClick()
        waitForIdle()
        onNodeWithTag("assistant-openrouter-base-url").assertExists()
        onNodeWithTag("assistant-provider-custom").assertExists()

        onNodeWithTag("assistant-openrouter-remove-key").performClick()
        waitUntil(timeoutMillis = 5_000) { !controller.connection.value.openRouterKeySaved }
        assertNull(vault.read(openRouterVaultKey(OpenRouterBaseUrl)))
        runBlocking { controller.refresh() }
    }
}
