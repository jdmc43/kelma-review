package tech.kelma.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlinx.serialization.json.Json
import tech.kelma.db.KelmaDatabase
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What plugins show: their question in Kelma's dialog, and a note filled in on the Add screen. */
@OptIn(ExperimentalTestApi::class)
class PluginUiHostTest {
    @Test
    fun aPluginsQuestionShowsWhoAsksAndReturnsTheLearnersChoice() = runComposeUiTest {
        val ui = PluginUi()
        setContent { KelmaTheme { PluginUiHost(ui, "decks", open = {}) {} } }
        val settings = PluginSettingsStore(pluginPersistence(), "x", Json)
        val services = PluginRuntimeServices("KelmaConnect", null, ui, settings)
        val answer = CompletableFuture<String?>()
        thread {
            val choices = listOf("Deny", "Allow")
            answer.complete(
                askLearner(
                    services, setOf(PluginCapability.Screens), "Allow asbplayer?", "It wants to add cards.", choices,
                ),
            )
        }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("plugin-question").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Allow asbplayer?").assertExists()
        onNodeWithText("It wants to add cards.").assertExists()
        onNodeWithText("Asked by the plugin KelmaConnect.").assertExists()
        onNodeWithTag("plugin-question-choice-1").performClick()
        assertEquals("Allow", answer.get(5, TimeUnit.SECONDS))
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("plugin-question").fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun aPluginFillsInTheAddScreenAndTheLearnerAddsIt() = runComposeUiTest {
        val saved = AtomicReference<NewNoteDraft?>(null)
        val prefilled = AtomicBoolean(false)
        setContent {
            KelmaTheme {
                AddScreen(
                    deckNames = listOf("French", "Travel"),
                    prefill = AddPrefill(
                        "Travel",
                        NotetypeCatalog.BasicId,
                        mapOf("Front" to "bonjour", "Back" to "hello"),
                        listOf("asbplayer"),
                    ),
                    onPrefilled = { prefilled.set(true) },
                    onBack = {},
                    onSave = { draft ->
                        saved.set(draft)
                        Result.success(1)
                    },
                )
            }
        }
        waitUntil(timeoutMillis = 5_000) { prefilled.get() }
        onNodeWithTag("add-save").performClick()
        waitUntil(timeoutMillis = 5_000) { saved.get() != null }
        assertEquals(
            NewNoteDraft(NotetypeCatalog.BasicId, "Travel", listOf("bonjour", "hello"), listOf("asbplayer")),
            saved.get(),
        )
        assertTrue(prefilled.get())
    }

    private fun pluginPersistence(): PluginPersistence {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        return PluginPersistence(KelmaDatabase(driver), Json)
    }
}
