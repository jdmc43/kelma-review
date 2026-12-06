package tech.kelma.app

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runDesktopComposeUiTest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import tech.kelma.app.assistant.AssistantController
import tech.kelma.app.assistant.AssistantDeviceSettings
import tech.kelma.app.assistant.AssistantEntry
import tech.kelma.app.assistant.AssistantFixture
import tech.kelma.app.assistant.InMemoryAssistantSettingsStorage
import tech.kelma.app.assistant.assistantHttpClient
import tech.kelma.app.assistant.toolSteps
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * "How do I…?" against a real Kelma server in the desktop screen: the task's example questions, answered from the
 * bundled help, with the change or a button where a tool exists. Uses the shared test collection in a temporary
 * database (the Article card of Hund waits for its Recognise card), so nothing real changes. Opt-in:
 * KELMA_REVIEW_LIVE_ENDPOINT, KELMA_REVIEW_LIVE_EMAIL, KELMA_REVIEW_LIVE_PASSWORD (a test account, read from the
 * environment and never logged) and KELMA_REVIEW_LIVE_OUT (screenshots and help-live-report.json). The account's
 * Automatic model answers unless KELMA_REVIEW_LIVE_MODEL (a model menu id) and KELMA_REVIEW_LIVE_EFFORT are set.
 */
@OptIn(ExperimentalTestApi::class)
class AssistantHelpLiveTest {
    private val endpoint = System.getenv("KELMA_REVIEW_LIVE_ENDPOINT")
    private val email = System.getenv("KELMA_REVIEW_LIVE_EMAIL")
    private val password = System.getenv("KELMA_REVIEW_LIVE_PASSWORD")
    private val out = System.getenv("KELMA_REVIEW_LIVE_OUT")
    private val model = System.getenv("KELMA_REVIEW_LIVE_MODEL").orEmpty()
    private val effort = System.getenv("KELMA_REVIEW_LIVE_EFFORT").orEmpty()
    private val opened = mutableListOf<AppPlace>()

    @Test
    fun theTasksQuestionsWithTheKelmaProvider() {
        if (endpoint == null || email == null || password == null || out == null) return
        val results = mutableListOf<JsonObject>()
        runDesktopComposeUiTest(1440, 900) {
            val fixture = AssistantFixture()
            fixture.store.setCardLinks(listOf(CardLink(CardKey("note-hund", 0), CardKey("note-hund", 1))), linked = true)
            val controller = controller(fixture)
            lateinit var model: AssistantScreenModel
            setContent {
                KelmaTheme {
                    model = rememberAssistantScreenModel(controller, null, openPlace = { opened += it }) { null }
                    AssistantScreen(model, AssistantNavigation({}, {}, {}, {}, {}, false))
                }
            }
            waitUntil(timeoutMillis = 30_000) { controller.connection.value.ready }
            Questions.forEachIndexed { index, question -> results += ask(model, index + 1, question) }
        }
        File(out, "help-live-report.json").writeText(JsonArray(results).toString())
        assertTrue(results.all { (it["error"] as JsonPrimitive).content.isEmpty() }, "a live turn failed: $results")
        val read = results.count { (it["steps"] as JsonPrimitive).content.contains("Read help") }
        assertTrue(read >= 3, "how-do-I questions are answered from the help ($read of ${results.size})")
    }

    private fun ComposeUiTest.ask(model: AssistantScreenModel, number: Int, question: String): JsonObject {
        val controller = model.controller
        model.newChat()
        waitUntil(timeoutMillis = 10_000) { controller.session.state.value.entries.isEmpty() }
        val started = currentEpochMillis()
        onNodeWithTag("assistant-input").performTextInput(question)
        onNodeWithTag("assistant-send").performClick()
        waitUntil(timeoutMillis = 10_000) { controller.session.state.value.busy }
        waitUntil(timeoutMillis = 180_000) { !controller.session.state.value.busy }
        waitForIdle()
        val state = controller.session.state.value
        onNodeWithTag("assistant-work-toggle").performClick()
        waitForIdle()
        shot("$number-${question.take(40).replace(Regex("[^A-Za-z]+"), "-").trim('-').lowercase()}")
        val proposal = state.proposals.values.firstOrNull()
        if (proposal?.place != null) onNodeWithTag("assistant-place-${proposal.id}").performClick()
        return JsonObject(
            mapOf(
                "question" to JsonPrimitive(question),
                "ms" to JsonPrimitive(currentEpochMillis() - started),
                "steps" to JsonPrimitive(state.toolSteps.joinToString(" | ")),
                "proposals" to JsonPrimitive(state.proposals.values.joinToString { it.preview.title }),
                "reply" to JsonPrimitive(state.entries.filterIsInstance<AssistantEntry.Reply>().joinToString("\n") { it.text }),
                "model" to JsonPrimitive(state.entries.filterIsInstance<AssistantEntry.Work>().lastOrNull()?.model.orEmpty()),
                "cost_usd" to JsonPrimitive(state.usage?.cost ?: 0.0),
                "opened" to JsonPrimitive(opened.lastOrNull()?.takeIf { proposal?.place != null }?.title.orEmpty()),
                "error" to JsonPrimitive(state.error?.message.orEmpty()),
            ),
        )
    }

    private fun controller(fixture: AssistantFixture) = AssistantController(
        InMemoryAssistantSettingsStorage(AssistantDeviceSettings(kelmaModel = model, kelmaEffort = effort)),
        InMemoryCredentialVault(),
        fixture.collection,
        assistantHttpClient(),
        Dispatchers.Default,
        today = { formatDueDate(currentEpochMillis()) },
    ).also { controller ->
        runBlocking {
            check(controller.signIn(endpoint.orEmpty(), email.orEmpty(), password.orEmpty()) == null) { "sign-in failed" }
            check(controller.connection.value.consentAccepted == true) { "the test account's AI consent must already be accepted" }
        }
    }

    private fun ComposeUiTest.shot(name: String) {
        val roots = onAllNodes(isRoot())
        val layers = roots.fetchSemanticsNodes().indices.map { roots[it].captureToImage().toAwtImage() }
        val image = java.awt.image.BufferedImage(layers.maxOf { it.width }, layers.maxOf { it.height }, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        image.createGraphics().apply { layers.forEach { drawImage(it, 0, 0, null) } }.dispose()
        ImageIO.write(image, "png", File(out, "$name.png").apply { parentFile.mkdirs() })
    }

    private companion object {
        val Questions = listOf(
            "How do I import from Anki?",
            "Make my daily reviews lighter",
            "Why is the Article card of Hund waiting?",
            "Colour my German nouns by gender: der blue, die red, das green",
            "Where do I change when a new study day starts?",
        )
    }
}
