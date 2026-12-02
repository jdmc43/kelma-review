package tech.kelma.app

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ComposeUiTest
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
 * runs with an OpenRouter key against a local mock OpenRouter (bin/mock_openrouter.py), creates notes,
 * applies and undoes them, and the key is removed again. Uses the real desktop credential vault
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
                onNodeWithTag("assistant-advanced").performClick()
                waitUntilShown("assistant-openrouter-base-url")
                onNodeWithTag("assistant-openrouter-base-url").performTextReplacement(mockBase)
                onNodeWithText("Use this URL").performClick()
                waitForIdle()
                onNodeWithTag("assistant-advanced").performClick()
                onNodeWithTag("assistant-openrouter-key").performTextInput(key)
                onNodeWithTag("assistant-openrouter-save-key").performClick()
                waitUntilShown("assistant-openrouter-remove-key")
                assertEquals(key, vault.read(openRouterVaultKey(mockBase)), "the key is in the OS vault")
                onNodeWithTag("assistant-openrouter-choose-model").performClick()
                waitUntilShown("assistant-openrouter-model-anthropic/claude-haiku-4.5")
                shot("04-model-picker")
                onNodeWithTag("assistant-openrouter-model-search").performTextInput("haiku")
                waitForIdle()
                onNodeWithTag("assistant-openrouter-model-anthropic/claude-haiku-4.5").performClick()
                waitForIdle()
                shot("05-key-saved-model-chosen")
                onNodeWithText("Done").performClick()
                waitForIdle()

                onNodeWithTag("assistant-input").performTextInput("Turn this list into cards: Baum - tree, Haus - house")
                onNodeWithTag("assistant-send").performClick()
                waitUntil(timeoutMillis = 30_000) { onAllNodesWithText("Apply").fetchSemanticsNodes().isNotEmpty() }
                waitForIdle()
                onNodeWithText("Sends your messages and only the cards it looks up to OpenRouter at 127.0.0.1", substring = true).assertExists()
                onNodeWithTag("assistant-usage").assertExists()
                shot("06-proposal")
                onNodeWithText("Apply").performClick()
                waitUntil(timeoutMillis = 30_000) { onAllNodesWithText("Undo").fetchSemanticsNodes().isNotEmpty() }
                waitForIdle()
                shot("07-applied")
                onNodeWithText("Undo").performClick()
                waitUntil(timeoutMillis = 30_000) { onAllNodesWithText("Undo").fetchSemanticsNodes().isEmpty() }
                waitForIdle()
                shot("08-undone")

                onNodeWithTag("assistant-settings").performClick()
                waitUntilShown("assistant-openrouter-remove-key")
                onNodeWithTag("assistant-openrouter-remove-key").performClick()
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

    private fun ComposeUiTest.waitUntilShown(tag: String) =
        waitUntil(timeoutMillis = 30_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    private fun ComposeUiTest.shot(name: String) {
        // A dialog (settings) is a second root: capture the topmost.
        val image = onAllNodes(isRoot()).onLast().captureToImage().toAwtImage()
        ImageIO.write(image, "png", File(out, "$name.png").apply { parentFile.mkdirs() })
    }
}
