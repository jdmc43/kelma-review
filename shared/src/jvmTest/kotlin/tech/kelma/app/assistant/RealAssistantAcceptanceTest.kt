package tech.kelma.app.assistant

import tech.kelma.app.collectionSnapshot
import tech.kelma.app.StoreCollectionAccess
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.runDesktopComposeUiTest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import tech.kelma.app.AssistantNavigation
import tech.kelma.app.AssistantScreen
import tech.kelma.app.rememberAssistantScreenModel
import tech.kelma.app.InMemoryCredentialVault
import tech.kelma.app.JvmMediaCache
import tech.kelma.app.KelmaTheme
import tech.kelma.app.PersistentCollectionStore
import tech.kelma.app.openDesktopDatabase
import tech.kelma.app.withLocalContent
import tech.kelma.db.KelmaDatabase
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.Test

/**
 * Live acceptance run of real conversations against a real Kelma endpoint and a COPY of a real collection.
 * Skipped unless KELMA_ASSISTANT_LIVE_DB (a copied database whose sync is disabled), KELMA_ASSISTANT_LIVE_TOKEN
 * (file with a throwaway kelma.tech JWT) and KELMA_ASSISTANT_LIVE_OUT are set. Writes transcripts, proposals,
 * token usage and desktop screenshots; applies a scenario's proposals to the copy only when it asks to.
 */
@OptIn(ExperimentalTestApi::class)
class RealAssistantAcceptanceTest {
    private val database = System.getenv("KELMA_ASSISTANT_LIVE_DB")
    private val tokenFile = System.getenv("KELMA_ASSISTANT_LIVE_TOKEN")
    private val out = System.getenv("KELMA_ASSISTANT_LIVE_OUT")
    private val endpoint = System.getenv("KELMA_ASSISTANT_LIVE_ENDPOINT") ?: "https://rolling.kelma.tech/async"
    private val only = System.getenv("KELMA_ASSISTANT_LIVE_ONLY")?.split(',')?.toSet()

    @Test
    fun liveScenarios() {
        if (database == null || tokenFile == null || out == null) return
        File(out).mkdirs()
        val dbFile = File(database)
        val store = PersistentCollectionStore(
            KelmaDatabase(openDesktopDatabase(dbFile)),
            mediaCache = System.getenv("KELMA_ASSISTANT_LIVE_MEDIA")?.let { JvmMediaCache(File(it)) } ?: tech.kelma.app.NoOpMediaCache,
        )
        val token = File(tokenFile).readText().trim()
        val report = buildJsonArray {
            LiveScenarios.filter { only == null || it.name in only }.forEach { scenario ->
                add(runScenario(store, token, scenario))
            }
        }
        File(out).mkdirs()
        File(out, "live-report.json").writeText(Json { prettyPrint = true }.encodeToString(JsonArray.serializer(), report))
    }

    private fun runScenario(store: PersistentCollectionStore, token: String, scenario: LiveScenario) = runBlocking {
        val state = tech.kelma.app.AppState()
        val loaded = store.load()
        state.collection.value = loaded.collection
        state.localContent.value = loaded.localContent
        state.localReviews.value = loaded.localReviews
        state.schedulerProfile.value = loaded.schedulerProfile
        val vault = InMemoryCredentialVault().apply { write(kelmaAssistantVaultKey(endpoint, LiveEmail), token) }
        val collection = StoreCollectionAccess(
            store = store,
            interchange = null,
            dispatcher = Dispatchers.Default,
            currentSnapshot = { tech.kelma.app.collectionSnapshot(state) },
            onChanged = { content, reviews ->
                state.localContent.value = content
                state.localReviews.value = reviews
            },
        )
        val controller = AssistantController(
            InMemoryAssistantSettingsStorage(AssistantDeviceSettings(kelmaEndpoint = endpoint, kelmaEmail = LiveEmail)),
            vault,
            collection,
            assistantHttpClient(),
            Dispatchers.Default,
            { "2026-12-02" },
        )
        controller.refresh()
        val card = scenario.cardQuery?.let { query ->
            val snapshot = collection.snapshot()
            val row = collection.search(query, 0, 1).rows.firstOrNull() ?: error("no card for $query")
            val synced = snapshot.collection.cards.getValue(row.cardId)
            val note = snapshot.collection.notes.getValue(synced.noteGuid)
            val rendered = tech.kelma.app.CardTemplateRenderer.render(synced, note, snapshot.collection.notetypes[note.notetypeId], emptyMap())
            rendered.assistantContextFor(synced.deckName)
        }
        val started = System.currentTimeMillis()
        scenario.messages.forEachIndexed { index, message -> controller.session.send(message, card.takeIf { index == 0 }) }
        val ui = controller.session.state.value
        if (scenario.apply) ui.proposals.keys.forEach { controller.session.apply(it) }
        screenshot(controller, scenario.name)
        val after = controller.session.state.value
        buildJsonObject {
            put("scenario", scenario.name)
            put("seconds", (System.currentTimeMillis() - started) / 1000)
            put("prompt_tokens", after.usage?.promptTokens ?: 0)
            put("completion_tokens", after.usage?.completionTokens ?: 0)
            put("error", after.error?.message ?: "")
            putJsonArray("transcript") {
                after.entries.forEach { entry ->
                    add(
                        when (entry) {
                            is AssistantEntry.User -> "USER: ${entry.text}"
                            is AssistantEntry.Reply -> "ASSISTANT (${entry.model}): ${entry.text}"
                            is AssistantEntry.Work -> entry.steps.joinToString("\n") { step ->
                                when (step) {
                                    is AssistantStep.Thought -> "THOUGHT: ${step.text}"
                                    is AssistantStep.Tool -> "TOOL: ${step.text}"
                                }
                            }
                            is AssistantEntry.Proposal -> "PROPOSAL ${entry.proposalId}"
                        },
                    )
                }
            }
            putJsonArray("proposals") {
                after.proposals.values.forEach { proposal ->
                    addJsonObject {
                        put("title", proposal.preview.title)
                        put("status", proposal.status.name)
                        put("diffs", proposal.preview.diffs.size + proposal.preview.hiddenDiffs)
                        put("first_diff", proposal.preview.diffs.firstOrNull()?.rows?.joinToString(" | ") { "${it.label}: ${it.before} → ${it.after}" }?.take(1_500) ?: "")
                        proposal.preview.cards.firstOrNull()?.let { put("preview_front", it.after.frontHtml.orEmpty().take(800)); put("preview_css", it.after.cardCss.take(800)) }
                        put("error", proposal.error ?: "")
                    }
                }
            }
            put("pending_uploads_after", store.prepareSyncUpload().let { it.notes.size + it.cardMoves.size + it.notetypeEdits.size + it.decks.size })
            put("displayed_notes", state.collection.value.withLocalContent(state.localContent.value).notes.size)
            put("transcript_chars", JsonPrimitive(after.entries.sumOf { (it as? AssistantEntry.Reply)?.text?.length ?: 0 }))
        }
    }

    private fun screenshot(controller: AssistantController, name: String) = runDesktopComposeUiTest(1440, 960) {
        setContent {
            KelmaTheme { AssistantScreen(rememberAssistantScreenModel(controller, null) { null }, AssistantNavigation({}, {}, {}, {}, {}, false)) }
        }
        waitForIdle()
        ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", File(out, "live-$name.png"))
    }
}

private const val LiveEmail = "live-test@kelma.invalid"

internal data class LiveScenario(
    val name: String,
    val messages: List<String>,
    val cardQuery: String? = null,
    val apply: Boolean = false,
)

private fun tech.kelma.app.ReviewCard.assistantContextFor(deck: String) = AssistantCardContext(id, noteGuid, deck, front, back)

internal val LiveScenarios = listOf(
    LiveScenario("gender-colours", listOf("In my German deck \"Meine Wörter 2026\", colour the nouns by gender: der blue, die red, das green.")),
    LiveScenario(
        "gender-colours-confirmed",
        listOf(
            "In my German deck \"Meine Wörter 2026\", colour the nouns by gender: der blue, die red, das green.",
            "Yes, all cards of that note type are fine.",
        ),
    ),
    LiveScenario(
        "list-to-cards",
        listOf(
            "Turn this list into cards in a new deck German::Kitchen, German on the front:\n" +
                "der Löffel – spoon\ndie Gabel – fork\ndas Messer – knife\nder Teller – plate\ndie Tasse – cup",
        ),
        apply = true,
    ),
    LiveScenario("mnemonic", listOf("Make a mnemonic for this card."), cardQuery = "deck:\"Meine Wörter 2026\" is:review"),
    LiveScenario("split-card", listOf("Split this card into prerequisite cards."), cardQuery = "deck:\"GRE Verbal — Oxford + Philology\" is:review"),
    LiveScenario("leeches", listOf("Why do I keep failing cards in my arabic deck?")),
    LiveScenario("daily-limits", listOf("Set my daily limits for the deck \"Mes Mots\" to 15 new cards and 150 reviews."), apply = true),
    LiveScenario("move-cards", listOf("Move the suspended cards in \"Meine Wörter 2026\" to a subdeck called Suspended.")),
    LiveScenario("rename-deck", listOf("Rename the deck \"Meine Wörter Stub\" to \"German::Stub\".")),
)
