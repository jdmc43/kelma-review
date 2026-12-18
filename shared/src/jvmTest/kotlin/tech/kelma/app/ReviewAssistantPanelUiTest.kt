package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.put
import tech.kelma.app.assistant.AssistantController
import tech.kelma.app.assistant.AssistantDeviceSettings
import tech.kelma.app.assistant.AssistantFixture
import tech.kelma.app.assistant.AssistantProvider
import tech.kelma.app.assistant.AssistantToolNames
import tech.kelma.app.assistant.FakeMedia
import tech.kelma.app.assistant.InMemoryAssistantSettingsStorage
import tech.kelma.app.assistant.ScriptedModel
import tech.kelma.app.assistant.args
import tech.kelma.app.assistant.assistantHttpClient
import tech.kelma.app.assistant.textTurn
import tech.kelma.app.assistant.toolSteps
import tech.kelma.app.assistant.toolTurn
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Collections
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The assistant inside the reviewer: it opens beside the card on desktop and over the card's area on
 * phones, follows the queue, fixes the card in place, and never counts as answer time.
 */
@OptIn(ExperimentalTestApi::class)
class ReviewAssistantPanelUiTest {
    /** The reviewer over the shared test collection, re-deriving its deck after every applied change like the app. */
    private class World(turns: List<tech.kelma.app.assistant.AssistantApiMessage> = emptyList(), thinking: String? = null) {
        val version = mutableIntStateOf(0)
        val fixture = AssistantFixture(onChanged = { version.intValue++ })
        val model = ScriptedModel(turns, thinking)
        val media = FakeMedia(imageBytes = tinyPng())
        var now = 1_000_000L
        val durations: MutableList<Long> = Collections.synchronizedList(mutableListOf())
        val controller = AssistantController(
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
            today = { "2026-12-02" },
            modelOverride = model,
            mediaOverride = media,
        )

        fun collection(): SyncedCollection = fixture.snapshot().collection

        fun deck(): DeckSummary {
            val collection = collection()
            val cards = listOf(11L, 12L).map { id ->
                val card = collection.cards.getValue(id)
                val note = collection.notes.getValue(card.noteGuid)
                CardTemplateRenderer.render(card, note, collection.notetypes[note.notetypeId], collection.media)
            }
            return DeckSummary("German", "German", cards, cards.size, 0, 0)
        }

        fun loadMedia(name: String): ByteArray? = fixture.store.loadLocalContent().media[name]?.bytes
    }

    @Composable
    private fun Reviewer(world: World, desktopLayout: Boolean) {
        val version by world.version
        val deck = remember(version) { world.deck() }
        val model = rememberAssistantScreenModel(world.controller, null, loadMedia = world::loadMedia)
        val assistant = remember(model) { ReviewAssistant(model) { card -> card.assistantContext(world.collection()) } }
        // KELMA_ASSISTANT_SCHEME=kelma-light or kelma-dark shows the screenshots in the Kelma scheme.
        val scheme = System.getenv("KELMA_ASSISTANT_SCHEME")
        if (scheme != null) KelmaColorSchemeState.current = KelmaColorScheme.Kelma
        val system = if (scheme == "kelma-light") androidx.compose.ui.SystemTheme.Light else androidx.compose.ui.SystemTheme.Dark
        @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
        CompositionLocalProvider(androidx.compose.ui.LocalSystemTheme provides system) { KelmaTheme {
            CompositionLocalProvider(LocalReviewAssistant provides assistant) {
                ReviewScreen(
                    deck = deck,
                    syncing = false,
                    canUndo = false,
                    options = DeckOptions(autoplayAudio = false),
                    loadMedia = world::loadMedia,
                    onSync = {},
                    onCardReviewed = { cardId, _, duration ->
                        world.durations += duration
                        reviewed(cardId, world.now)
                    },
                    onUndo = { null },
                    onBack = {},
                    clock = { world.now },
                    desktopLayout = desktopLayout,
                )
            }
        } }
    }

    @kotlin.test.AfterTest
    fun resetScheme() {
        KelmaColorSchemeState.current = KelmaColorScheme.Default
    }

    @Test
    fun desktopPanelSitsBesideTheCardAndAnAppliedPictureShowsOnTheCardAtOnce() = runDesktopComposeUiTest(1280, 860) {
        val world = World(
            listOf(
                toolTurn(
                    AssistantToolNames.GenerateImage to args {
                        put("note_id", "note-hund")
                        put("field", "Meaning")
                        put("prompt", "A friendly dog")
                    },
                ),
                textTurn("I prepared a picture of a dog for the answer side. Review it and apply."),
            ),
        )
        setContent { Reviewer(world, desktopLayout = true) }
        waitForIdle()
        press(Key.Spacebar)
        onNodeWithTag("review-assistant-button").performClick()
        waitForIdle()

        onNodeWithTag("review-assistant-panel").assertExists()
        onNodeWithText("dog").assertExists() // the card stays visible beside the panel
        onNodeWithText("This card · Hund").assertExists()
        onNodeWithTag("assistant-input").performTextInput("Add a picture")
        onNodeWithTag("assistant-send").performClick()
        waitUntil(timeoutMillis = 5_000) { world.controller.session.state.value.proposals.isNotEmpty() && !world.controller.session.state.value.busy }
        waitForIdle()
        val sent = world.model.requests.first().last().content.orEmpty()
        assertTrue("note_id note-hund" in sent && "- Meaning: dog" in sent, sent)
        assertTrue("Prepared: Add a picture to Meaning of “Hund”" in world.controller.session.state.value.toolSteps)
        val file = world.media.lastStagedName()
        save("desktop-panel-proposal")
        // The change's details, with its card preview, are in the changes modal.
        onNodeWithTag("assistant-review-changes").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithContentDescription(file).fetchSemanticsNodes().size == 1 } // the preview only

        onNodeWithTag("assistant-change-accept").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithContentDescription(file).fetchSemanticsNodes().size == 2 }
        save("desktop-panel-applied")
        onNodeWithTag("assistant-changes-close").performClick()
        // The card.
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithContentDescription(file).fetchSemanticsNodes().size == 1 }
        onNodeWithText("This card · Hund").assertExists()
        // The change's Undo; the reviewer's own Undo stays in its place, greyed, with no review to undo.
        onNode(hasText("Undo") and isEnabled()).performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithContentDescription(file).fetchSemanticsNodes().size == 0 }
        assertEquals("dog", world.collection().notes.getValue("note-hund").fields[1])
    }

    @Test
    fun thePanelHasTheModelMenuAndFoldsTheAnswersThinkingOnDesktopAndPhones() {
        listOf(true to (1280 to 860), false to (390 to 844)).forEach { (desktop, size) ->
            runDesktopComposeUiTest(size.first, size.second) {
                val world = World(listOf(textTurn("Canberra is the capital, so the answer should say Canberra.")), thinking = "The card says Sydney. ")
                setContent { Reviewer(world, desktopLayout = desktop) }
                waitForIdle()
                onNodeWithTag("review-assistant-button").performClick()
                waitForIdle()
                onNodeWithTag("assistant-model-chip").assertExists()
                onNodeWithTag("assistant-info").assertExists()
                onNodeWithTag("assistant-history").assertExists()
                onNodeWithTag("assistant-input").performTextInput("Is the answer right?")
                onNodeWithTag("assistant-send").performClick()
                waitUntil(timeoutMillis = 5_000) { !world.controller.session.state.value.busy && world.controller.session.state.value.entries.size >= 3 }
                waitForIdle()
                onNodeWithText("Thought for", substring = true).assertExists()
                onAllNodesWithTag("assistant-thought").assertCountIs(0)
                onNodeWithTag("assistant-work-toggle").performClick()
                waitForIdle()
                onNodeWithText("The card says Sydney.").assertExists()
                save(if (desktop) "desktop-panel-thinking" else "phone-panel-thinking")
                onNodeWithTag("assistant-info").performClick()
                waitForIdle()
                onNodeWithTag("assistant-info-usage").assertExists()
                save(if (desktop) "desktop-panel-info" else "phone-panel-info")
            }
        }
    }

    @Test
    fun theCardChipFollowsTheQueueWhileTheLearnerKeepsReviewing() = runDesktopComposeUiTest(1280, 860) {
        val world = World()
        setContent { Reviewer(world, desktopLayout = true) }
        waitForIdle()
        press(Key.J, meta = true)
        onNodeWithTag("review-assistant-panel").assertExists()
        onNodeWithText("This card · Hund").assertExists()
        onNodeWithTag("assistant-card-chip-remove").performClick()
        waitForIdle()
        onAllNodesWithTag("assistant-card-chip").assertCountIs(0)

        // Reviewing goes on with the panel open; the next card attaches itself again.
        onNodeWithText("Show Answer").performClick()
        waitForIdle()
        press(Key.Three)
        waitUntil(timeoutMillis = 5_000) { world.durations.size == 1 }
        waitForIdle()
        onNodeWithText("This card · Hund: der, die or das?").assertExists()
        onNodeWithTag("review-assistant-panel").assertExists()

        onNodeWithTag("assistant-input").performClick()
        press(Key.Escape)
        onAllNodesWithTag("review-assistant-panel").assertCountIs(0)
    }

    @Test
    fun timeWithTheAssistantDoesNotCountAsAnswerTime() = runDesktopComposeUiTest(1280, 860) {
        val world = World()
        setContent { Reviewer(world, desktopLayout = true) }
        waitForIdle()
        world.now += 5_000
        onNodeWithTag("review-assistant-button").performClick()
        waitForIdle()
        world.now += 40_000
        onNodeWithTag("review-assistant-close").performClick()
        waitForIdle()
        world.now += 3_000
        press(Key.Spacebar)
        world.now += 2_000
        press(Key.Three)
        waitUntil(timeoutMillis = 5_000) { world.durations.size == 1 }
        assertEquals(listOf(10_000L), world.durations.toList())
    }

    @Test
    fun onPhonesThePanelTakesTheCardAreaAndClosingReturnsToTheSameSide() = runDesktopComposeUiTest(390, 800) {
        val world = World()
        setContent { Reviewer(world, desktopLayout = false) }
        waitForIdle()
        onNodeWithTag("mobile-review-card").performClick()
        waitForIdle()
        world.now += 4_000
        onNodeWithTag("review-assistant-button").performClick()
        waitForIdle()
        onAllNodesWithTag("mobile-review-card").assertCountIs(0)
        onAllNodesWithText("This card · Hund").assertCountIs(2) // the strip names the card, and the chip attaches it
        onNodeWithTag("assistant-card-chip").assertExists()
        save("phone-panel")
        world.now += 60_000
        onNodeWithTag("review-assistant-close").performClick()
        waitForIdle()
        onNodeWithTag("mobile-review-card").assertExists()
        onNodeWithText("Forgot").assertExists() // still on the answer side
        world.now += 1_000
        onNodeWithText("Normal").performClick()
        waitUntil(timeoutMillis = 5_000) { world.durations.size == 1 }
        assertEquals(listOf(5_000L), world.durations.toList())
    }

    private fun ComposeUiTest.press(key: Key, meta: Boolean = false) {
        onRoot().performKeyInput {
            if (meta) keyDown(Key.MetaLeft)
            keyDown(key)
            keyUp(key)
            if (meta) keyUp(Key.MetaLeft)
        }
        waitForIdle()
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteractionCollection.assertCountIs(count: Int) =
        assertEquals(count, fetchSemanticsNodes().size)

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

private fun reviewed(cardId: Long, nowMillis: Long) = LocalCardSchedule(
    cardId = cardId,
    phase = ReviewPhase.Review,
    dueAtMillis = nowMillis + MillisPerDay,
    stability = 1.0,
    difficulty = 5.0,
    scheduledDays = 1,
    repetitions = 1,
    lapses = 0,
    lastReviewAtMillis = nowMillis,
)

/** A real (decodable) 24×16 PNG, so the review card renders the picture. */
private fun tinyPng(): ByteArray {
    val image = BufferedImage(24, 16, BufferedImage.TYPE_INT_RGB)
    for (x in 0 until 24) for (y in 0 until 16) image.setRGB(x, y, if (x < 12) 0xC9AC6B else 0x2D3024)
    return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
}
