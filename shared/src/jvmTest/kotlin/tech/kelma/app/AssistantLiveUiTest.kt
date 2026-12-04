package tech.kelma.app

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import tech.kelma.app.assistant.AssistantController
import tech.kelma.app.assistant.AssistantDeviceSettings
import tech.kelma.app.assistant.AssistantEntry
import tech.kelma.app.assistant.AssistantFixture
import tech.kelma.app.assistant.AssistantStep
import tech.kelma.app.assistant.InMemoryAssistantSettingsStorage
import tech.kelma.app.assistant.assistantHttpClient
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Assistant v2 against a real Kelma server, in the real screens (desktop and phone): the account's model menu,
 * a chosen model with a thinking effort, the answer's thinking streaming in and folding, usage in the ⓘ panel
 * with the server's cost, and the chat saved and reopened. Uses the shared test collection in a temporary
 * database, so nothing real changes. Opt-in: KELMA_REVIEW_LIVE_ENDPOINT, KELMA_REVIEW_LIVE_EMAIL,
 * KELMA_REVIEW_LIVE_PASSWORD (a test account; read from the environment, never logged) and KELMA_REVIEW_LIVE_OUT.
 */
@OptIn(ExperimentalTestApi::class)
class AssistantLiveUiTest {
    private val endpoint = System.getenv("KELMA_REVIEW_LIVE_ENDPOINT")
    private val email = System.getenv("KELMA_REVIEW_LIVE_EMAIL")
    private val password = System.getenv("KELMA_REVIEW_LIVE_PASSWORD")
    private val out = System.getenv("KELMA_REVIEW_LIVE_OUT")
    private val navigation = AssistantNavigation({}, {}, {}, {}, {}, syncing = false)
    private val report = mutableMapOf<String, JsonPrimitive>()
    private val chosen = "included::google/gemini-3.1-flash-lite"

    private fun controller(fixture: AssistantFixture) = AssistantController(
        InMemoryAssistantSettingsStorage(AssistantDeviceSettings()),
        InMemoryCredentialVault(),
        fixture.collection,
        assistantHttpClient(),
        Dispatchers.Default,
        today = { formatDueDate(currentEpochMillis()) },
        chats = fixture.store.assistantChats,
    ).also { controller ->
        runBlocking {
            check(controller.signIn(endpoint.orEmpty(), email.orEmpty(), password.orEmpty()) == null) { "sign-in failed" }
            check(controller.connection.value.consentAccepted == true) { "the test account's AI consent must already be accepted" }
        }
    }

    @Test
    fun desktopAndPhoneWithTheKelmaProvider() {
        if (endpoint == null || email == null || password == null || out == null) return
        listOf(true to (1440 to 900), false to (390 to 844)).forEach { (desktop, size) ->
            runDesktopComposeUiTest(size.first, size.second) { flow(desktop) }
        }
        File(out).mkdirs()
        File(out, "live-ui-report.json").writeText(JsonObject(report).toString())
    }

    private fun ComposeUiTest.flow(desktop: Boolean) {
        val prefix = if (desktop) "desktop" else "phone"
        val fixture = AssistantFixture()
        val controller = controller(fixture)
        setContent {
            KelmaTheme {
                val model = rememberAssistantScreenModel(controller, null) { null }
                if (desktop) {
                    AssistantScreen(model, navigation)
                } else {
                    val state by controller.session.state.collectAsState()
                    val settings by controller.settings.collectAsState()
                    val connection by controller.connection.collectAsState()
                    AssistantEffects(model, state)
                    MobileAssistantScreen(model, state, settings, connection, navigation)
                }
            }
        }
        waitUntil(timeoutMillis = 30_000) { controller.connection.value.ready }
        onNodeWithTag("assistant-model-chip").performClick()
        waitUntil(timeoutMillis = 60_000) { onAllNodesWithTag("assistant-model-$chosen").fetchSemanticsNodes().isNotEmpty() }
        report["$prefix-menu-models"] = JsonPrimitive(runBlocking { controller.modelMenu().getOrThrow().size })
        shot("$prefix-1-models")
        onNodeWithTag("assistant-model-$chosen").performScrollTo().performClick()
        waitUntil(timeoutMillis = 10_000) { controller.settings.value.kelmaModel == chosen }
        onNodeWithTag("assistant-model-chip").performClick()
        waitUntil(timeoutMillis = 60_000) { onAllNodesWithTag("assistant-effort-high").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("assistant-effort-high").performClick()
        waitUntil(timeoutMillis = 10_000) { controller.settings.value.kelmaEffort == "high" }
        shot("$prefix-2-effort")
        if (desktop) onNodeWithTag("assistant-pane-done").performClick() else onNodeWithContentDescription("Back").performClick()
        waitForIdle()

        val started = currentEpochMillis()
        onNodeWithTag("assistant-input").performTextInput("The meaning of Hund should say its gender (der, die or das). Fix it.")
        onNodeWithTag("assistant-send").performClick()
        waitUntil(timeoutMillis = 30_000) { work(controller) != null }
        waitUntil(timeoutMillis = 120_000) { work(controller)?.steps?.any { it is AssistantStep.Thought } == true || work(controller)?.live == false }
        report["$prefix-thinking-shown-live"] = JsonPrimitive(work(controller)?.live == true)
        report["$prefix-first-thought-ms"] = JsonPrimitive(currentEpochMillis() - started)
        shot("$prefix-3-thinking-live")
        waitUntil(timeoutMillis = 180_000) { !controller.session.state.value.busy }
        waitForIdle()
        val state = controller.session.state.value
        report["$prefix-turn-ms"] = JsonPrimitive(currentEpochMillis() - started)
        report["$prefix-error"] = JsonPrimitive(state.error?.message.orEmpty())
        report["$prefix-proposals"] = JsonPrimitive(state.proposals.values.joinToString { it.preview.title })
        report["$prefix-steps"] = JsonPrimitive(work(controller)?.steps?.joinToString(" | ") { step ->
            when (step) {
                is AssistantStep.Thought -> "thought(${step.text.length} chars)"
                is AssistantStep.Tool -> step.text
            }
        }.orEmpty())
        report["$prefix-work-summary"] = JsonPrimitive(work(controller)?.summary.orEmpty())
        report["$prefix-model"] = JsonPrimitive(work(controller)?.model.orEmpty())
        report["$prefix-usage"] = JsonPrimitive(state.usage?.let(::usageText).orEmpty())
        shot("$prefix-4-folded")
        onNodeWithTag("assistant-work-toggle").performScrollTo().performClick()
        waitForIdle()
        shot("$prefix-5-thinking-open")
        onNodeWithTag("assistant-info").performClick()
        waitForIdle()
        shot("$prefix-6-info")
        if (desktop) onNodeWithTag("assistant-pane-done").performClick() else onNodeWithContentDescription("Back").performClick()

        val chatId = state.chatId.orEmpty()
        if (desktop) onNodeWithTag("assistant-history").performClick() else onNodeWithContentDescription("Chats").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("assistant-history-chat-$chatId").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("assistant-history-new").performClick()
        waitUntil(timeoutMillis = 10_000) { controller.session.state.value.entries.isEmpty() }
        if (desktop) onNodeWithTag("assistant-history").performClick() else onNodeWithContentDescription("Chats").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("assistant-history-chat-$chatId").fetchSemanticsNodes().isNotEmpty() }
        shot("$prefix-7-chats")
        onNodeWithTag("assistant-history-chat-$chatId").performClick()
        waitUntil(timeoutMillis = 10_000) { controller.session.state.value.chatId == chatId }
        waitForIdle()
        shot("$prefix-8-reopened")
        report["$prefix-reopened-entries"] = JsonPrimitive(controller.session.state.value.entries.size)
        assertTrue(state.error == null, "the live turn failed: ${state.error?.message}")
        assertTrue(state.proposals.isNotEmpty(), "the live turn proposed no change")
    }

    private fun work(controller: AssistantController): AssistantEntry.Work? =
        controller.session.state.value.entries.filterIsInstance<AssistantEntry.Work>().lastOrNull()

    private fun ComposeUiTest.shot(name: String) {
        val roots = onAllNodes(isRoot())
        val layers = roots.fetchSemanticsNodes().indices.map { roots[it].captureToImage().toAwtImage() }
        val image = java.awt.image.BufferedImage(layers.maxOf { it.width }, layers.maxOf { it.height }, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().apply { layers.forEach { drawImage(it, 0, 0, null) } }.dispose()
        ImageIO.write(image, "png", File(out, "$name.png").apply { parentFile.mkdirs() })
    }
}
