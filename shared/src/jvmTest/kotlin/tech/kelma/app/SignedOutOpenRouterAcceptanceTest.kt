package tech.kelma.app

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.runDesktopComposeUiTest
import tech.kelma.app.assistant.openRouterVaultKey
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The whole app, signed out of KelmaSync and kelma.tech, on a brand-new desktop profile: the assistant
 * runs with an OpenRouter key against a local mock OpenRouter (mock_openrouter.py, streaming), asks for consent
 * once, picks the model in the chat header, streams its thinking, creates notes, applies and undoes them, then
 * studies them: the panel opens beside the card, generates a picture, the applied picture shows on the card and
 * Undo removes it; the chats are saved. Consent is revoked and the key removed. Uses the real desktop credential vault
 * (Keychain / PasswordVault / Secret Service), so it is opt-in:
 * KELMA_SIGNED_OUT_HOME (must not exist yet), KELMA_OPENROUTER_MOCK_BASE (http://127.0.0.1:port/api/v1),
 * KELMA_OPENROUTER_MOCK_KEY (a fake key the mock accepts) and KELMA_SIGNED_OUT_OUT (screenshots).
 */
@OptIn(ExperimentalTestApi::class)
class SignedOutOpenRouterAcceptanceTest {
    private val home = System.getenv("KELMA_SIGNED_OUT_HOME")
    private val mockBase = System.getenv("KELMA_OPENROUTER_MOCK_BASE")
    private val key = System.getenv("KELMA_OPENROUTER_MOCK_KEY")
    private val out = System.getenv("KELMA_SIGNED_OUT_OUT")

    @Test
    fun assistantWorksFullySignedOutWithOpenRouter() {
        if (home == null || mockBase == null || key == null || out == null) return
        val profile = File(home)
        require(!profile.exists()) { "KELMA_SIGNED_OUT_HOME must be a fresh directory" }
        profile.mkdirs()
        val previousHome = System.getProperty("user.home")
        System.setProperty("user.home", profile.absolutePath)
        val vault = DesktopCredentialVault()
        try {
            runDesktopComposeUiTest(1280, 900) {
                setContent { App(externalPluginsEnabled = false) }
                waitForIdle()
                shot("01-fresh-profile-signed-out")
                onAllNodesWithText("Assistant").onFirst().performClick()
                waitUntilShown("assistant-settings")
                shot("02-assistant-not-set-up")

                onNodeWithTag("assistant-settings").performClick()
                waitUntilShown("assistant-provider-openrouter")
                onNodeWithTag("assistant-provider-openrouter").performClick()
                waitUntilShown("assistant-openrouter-key")
                assertTrue(onAllNodesWithTag("assistant-openrouter-base-url").fetchSemanticsNodes().isEmpty(), "URL hidden unless Advanced")
                shot("03-openrouter-settings")
                // The settings dialog scrolls: bring each control into view first (a click outside dismisses it).
                onNodeWithTag("assistant-advanced").performScrollTo().performClick()
                waitUntilShown("assistant-openrouter-base-url")
                onNodeWithTag("assistant-openrouter-base-url").performScrollTo().performTextReplacement(mockBase)
                onNodeWithText("Use this URL").performScrollTo().performClick()
                waitForIdle()
                onNodeWithTag("assistant-advanced").performScrollTo().performClick()
                onNodeWithTag("assistant-openrouter-key").performScrollTo().performTextInput(key)
                onNodeWithTag("assistant-openrouter-save-key").performScrollTo().performClick()
                waitUntilShown("assistant-openrouter-remove-key")
                assertEquals(key, vault.read(openRouterVaultKey(mockBase)), "the key is in the OS vault")
                onNodeWithTag("assistant-openrouter-image-choose-model").performScrollTo().performClick()
                waitUntilShown("assistant-openrouter-image-model-google/gemini-2.5-flash-image")
                shot("05a-image-model-picker")
                onNodeWithTag("assistant-openrouter-image-choose-model").performScrollTo().performClick()
                waitForIdle()
                shot("05-key-saved")
                onNodeWithTag("assistant-pane-done").performClick()
                waitForIdle()
                // The chat model is chosen in the chat header's model menu.
                onNodeWithTag("assistant-model-chip").performClick()
                waitUntilShown("assistant-model-anthropic/claude-haiku-4.5")
                shot("04-model-menu")
                onNodeWithTag("assistant-model-anthropic/claude-haiku-4.5").performClick()
                waitForIdle()

                onNodeWithTag("assistant-input").performTextInput("Turn this list into cards: Baum - tree, Haus - house")
                onNodeWithTag("assistant-send").performClick()
                // First use of OpenRouter: the consent question names the service and the models.
                waitUntilShown("assistant-consent-allow")
                onNodeWithText("Send your requests to OpenRouter at 127.0.0.1", substring = true).assertExists()
                onNodeWithText("provider of anthropic/claude-haiku-4.5. When you ask for pictures or audio", substring = true).assertExists()
                shot("06a-consent")
                onNodeWithTag("assistant-consent-allow").performClick()
                // The model's thinking streams in while it works, then folds above the reply.
                waitUntil(timeoutMillis = 30_000) { onAllNodesWithTag("assistant-thought").fetchSemanticsNodes().isNotEmpty() }
                shot("06b-thinking-live")
                waitUntil(timeoutMillis = 30_000) { onAllNodesWithText("Approve").fetchSemanticsNodes().isNotEmpty() }
                waitUntil(timeoutMillis = 30_000) { onAllNodesWithText("Thought for", substring = true).fetchSemanticsNodes().isNotEmpty() }
                waitForIdle()
                onNodeWithText("Sends your messages and only the cards it looks up to OpenRouter at 127.0.0.1", substring = true).assertExists()
                assertTrue(onAllNodesWithTag("assistant-usage").fetchSemanticsNodes().isEmpty(), "no usage line in the transcript")
                shot("06-proposal")
                onNodeWithTag("assistant-info").performClick()
                waitUntilShown("assistant-info-usage")
                onNodeWithText("tokens in", substring = true).assertExists()
                shot("06c-info")
                onNodeWithTag("assistant-pane-done").performClick()
                waitForIdle()
                onNodeWithText("Approve").performScrollTo().performClick()
                waitUntil(timeoutMillis = 30_000) { onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty() }
                waitForIdle()
                shot("07-applied")
                onNodeWithText("Undo").performScrollTo().performClick()
                waitUntil(timeoutMillis = 30_000) { onAllNodesWithText("Undo").fetchSemanticsNodes().isEmpty() }
                waitForIdle()
                shot("08-undone")

                reviewAddAPictureApplyAndUndo()

                // Both chats are saved on this device and can be reopened.
                onNodeWithTag("assistant-history").performClick()
                waitUntil(timeoutMillis = 30_000) { onAllNodesWithTag("assistant-history-delete").fetchSemanticsNodes().isNotEmpty() }
                shot("14b-chats")
                onNodeWithTag("assistant-pane-done").performClick()
                waitForIdle()

                onNodeWithTag("assistant-settings").performClick()
                waitUntilShown("assistant-revoke-consent")
                onNodeWithTag("assistant-revoke-consent").performScrollTo()
                shot("15-settings-consent-given")
                onNodeWithTag("assistant-revoke-consent").performClick()
                waitUntil(timeoutMillis = 30_000) { onAllNodesWithTag("assistant-revoke-consent").fetchSemanticsNodes().isEmpty() }
                waitUntilShown("assistant-openrouter-remove-key")
                onNodeWithTag("assistant-openrouter-remove-key").performScrollTo().performClick()
                waitUntilShown("assistant-openrouter-key")
                shot("09-key-removed")
                assertNull(vault.read(openRouterVaultKey(mockBase)), "Remove key deletes it from the OS vault")
            }
            val leaked = profile.walkTopDown().filter { it.isFile }.filter { file -> key in file.readBytes().decodeToString() }.toList()
            assertFalse(leaked.isNotEmpty(), "the key must not be stored in the profile: $leaked")
        } finally {
            vault.delete(openRouterVaultKey(mockBase))
            System.setProperty("user.home", previousHome)
        }
    }

    /** Cards again, then study them: the panel opens beside the card, adds a picture, the card shows it, Undo. */
    private fun ComposeUiTest.reviewAddAPictureApplyAndUndo() {
        onNodeWithTag("assistant-input").performTextInput("Turn this list into cards: Baum - tree, Haus - house")
        onNodeWithTag("assistant-send").performClick()
        waitUntil(timeoutMillis = 30_000) { onAllNodesWithText("Approve").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Approve").performScrollTo().performClick()
        waitUntil(timeoutMillis = 30_000) { onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty() }

        onAllNodesWithText("Decks").onFirst().performClick()
        waitUntil(timeoutMillis = 30_000) { onAllNodesWithText("Assistant test").fetchSemanticsNodes().isNotEmpty() }
        onAllNodesWithText("Assistant test").onFirst().performClick()
        waitUntil(timeoutMillis = 30_000) { onAllNodesWithText("Study Now").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Study Now").performClick()
        waitUntil(timeoutMillis = 30_000) { onAllNodesWithText("Show Answer").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Show Answer").performClick()
        waitForIdle()
        shot("10-review")

        onNodeWithTag("review-assistant-button").performClick()
        waitUntilShown("review-assistant-panel")
        onNodeWithTag("assistant-card-chip").assertExists()
        shot("11-review-panel")
        onNodeWithTag("assistant-input").performTextInput("Add a picture")
        onNodeWithTag("assistant-send").performClick()
        waitUntil(timeoutMillis = 30_000) { onAllNodesWithText("Approve").fetchSemanticsNodes().isNotEmpty() }
        waitUntil(timeoutMillis = 30_000) { onAllNodes(showsGeneratedPicture).fetchSemanticsNodes().size == 1 }
        shot("12-picture-proposal")
        onNodeWithText("Approve").performScrollTo().performClick()
        // The current card re-renders with the picture next to the preview, without leaving the review.
        waitUntil(timeoutMillis = 30_000) { onAllNodes(showsGeneratedPicture).fetchSemanticsNodes().size == 2 }
        shot("13-card-shows-picture")
        onNodeWithText("Undo").performScrollTo().performClick()
        waitUntil(timeoutMillis = 30_000) { onAllNodes(showsGeneratedPicture).fetchSemanticsNodes().size == 1 }
        shot("14-picture-undone")
    }

    private val showsGeneratedPicture = SemanticsMatcher("shows a generated picture") { node ->
        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith("kelma-picture-") }
    }

    private fun ComposeUiTest.waitUntilShown(tag: String) =
        waitUntil(timeoutMillis = 30_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.shot(name: String) {
        // A dialog (settings) is a second root: capture the topmost.
        val image = onAllNodes(isRoot()).onLast().captureToImage().toAwtImage()
        ImageIO.write(image, "png", File(out, "$name.png").apply { parentFile.mkdirs() })
    }
}
