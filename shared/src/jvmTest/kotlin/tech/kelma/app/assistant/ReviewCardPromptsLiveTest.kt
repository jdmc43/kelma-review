package tech.kelma.app.assistant

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import tech.kelma.app.CardTemplateRenderer
import tech.kelma.app.SyncCard
import tech.kelma.app.SyncDeck
import tech.kelma.app.SyncNote
import tech.kelma.app.SyncNotetype
import tech.kelma.app.SyncedCollection
import tech.kelma.app.assistantContext
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Live check of the in-review prompts against a real Kelma endpoint (the model, the server's prompt and
 * tools, and the media route): each prompt, sent with the card chip, must reach the right proposal in one
 * learner turn. Uses a small synthetic collection in memory, so nothing real changes. Opt-in:
 * KELMA_REVIEW_LIVE_ENDPOINT, KELMA_REVIEW_LIVE_EMAIL, KELMA_REVIEW_LIVE_PASSWORD (a test account; read
 * from the environment, never logged) and KELMA_REVIEW_LIVE_OUT (report and generated media).
 */
class ReviewCardPromptsLiveTest {
    private val endpoint = System.getenv("KELMA_REVIEW_LIVE_ENDPOINT")
    private val email = System.getenv("KELMA_REVIEW_LIVE_EMAIL")
    private val password = System.getenv("KELMA_REVIEW_LIVE_PASSWORD")
    private val out = System.getenv("KELMA_REVIEW_LIVE_OUT")
    private val only = System.getenv("KELMA_REVIEW_LIVE_ONLY")?.split(',')?.toSet()

    private data class Scenario(
        val name: String,
        val cardId: Long,
        val prompt: String,
        val expect: (AssistantChange) -> Boolean,
    )

    private val scenarios = listOf(
        Scenario("fix-wrong-answer", 1L, "the answer is wrong, fix it") { change ->
            change is AssistantChange.UpdateNotes && change.after.single().fields[1].contains("Canberra")
        },
        Scenario("add-picture", 2L, "add a picture") { change ->
            change is AssistantChange.AddMedia && change.media.contentType.startsWith("image/")
        },
        Scenario("add-audio", 2L, "add audio") { change ->
            change is AssistantChange.AddMedia && change.media.contentType.startsWith("audio/") &&
                change.after.fields[0].contains("[sound:")
        },
        Scenario("split", 3L, "split into two cards") { change ->
            change is AssistantChange.CreateNotes && change.drafts.size == 2
        },
    )

    @Test
    fun reviewPromptsReachAProposalInOneTurn() = runBlocking {
        if (endpoint == null || email == null || password == null || out == null) return@runBlocking
        val http = assistantHttpClient()
        val account = KelmaAssistantAccount(endpoint, http)
        val token = account.signIn(email, password)
        if (!account.consentAccepted(token)) account.acceptConsent(token)
        val results = scenarios.filter { only == null || it.name in only }.map { scenario -> run(scenario, token, http) }
        File(out).mkdirs()
        File(out, "review-prompts-report.json").writeText(
            Json { prettyPrint = true }.encodeToString(JsonArray.serializer(), JsonArray(results.map { it.second })),
        )
        val failed = results.filterNot { it.first }.map { it.second["name"] }
        assertTrue(failed.isEmpty(), "no matching proposal in one turn: $failed (see review-prompts-report.json)")
    }

    private suspend fun run(scenario: Scenario, token: String, http: io.ktor.client.HttpClient): Pair<Boolean, JsonObject> {
        val fixture = AssistantFixture(downloaded = liveCollection())
        val session = AssistantSession(
            client = { KelmaAssistantClient(endpoint.orEmpty(), { token }, http) },
            collection = fixture.collection,
            media = { KelmaMediaClient(endpoint.orEmpty(), { token }, http) },
        )
        val collection = fixture.snapshot().collection
        val card = collection.cards.getValue(scenario.cardId)
        val note = collection.notes.getValue(card.noteGuid)
        val rendered = CardTemplateRenderer.render(card, note, collection.notetypes[note.notetypeId], collection.media)
        session.send(scenario.prompt, rendered.assistantContext(collection))
        val state = session.state.value
        val matched = state.proposals.values.any { scenario.expect(it.change) }
        state.proposals.values.forEach { proposal ->
            (proposal.change as? AssistantChange.AddMedia)?.media?.let { File(out, "${scenario.name}-${it.filename}").writeBytes(it.bytes) }
        }
        return matched to buildJsonObject {
            put("name", scenario.name)
            put("prompt", scenario.prompt)
            put("matched", matched)
            put("error", state.error?.message.orEmpty())
            putJsonArray("activity") { state.entries.filterIsInstance<AssistantEntry.Activity>().forEach { add(it.text) } }
            putJsonArray("proposals") {
                state.proposals.values.forEach { proposal ->
                    addJsonObject {
                        put("title", proposal.preview.title)
                        put("change", proposal.change::class.simpleName)
                        putJsonArray("details") { proposal.preview.details.forEach { add(it) } }
                        putJsonArray("diffs") {
                            proposal.preview.diffs.flatMap { it.rows }.forEach { row -> add("${row.label}: ${row.before} -> ${row.after}") }
                        }
                    }
                }
            }
            putJsonArray("replies") { state.entries.filterIsInstance<AssistantEntry.Reply>().forEach { add(it.text) } }
            putJsonObject("usage") {
                put("prompt_tokens", state.promptTokens)
                put("completion_tokens", state.completionTokens)
                state.costUsd?.let { put("cost_usd", it) }
            }
        }
    }
}

/** Three cards a learner might ask about while reviewing: a wrong answer, a vocabulary card, and an overloaded card. */
private fun liveCollection(): SyncedCollection {
    val basic = SyncNotetype(1L, "Basic", definition(listOf("Front", "Back"), "{{Front}}", "{{FrontSide}}<hr id=answer>{{Back}}"))
    val vocab = SyncNotetype(
        2L,
        "German vocabulary",
        definition(listOf("Word", "Meaning"), "{{Word}}", "{{FrontSide}}<hr id=answer>{{Meaning}}"),
    )
    val notes = listOf(
        SyncNote("live-capital", 1L, listOf("What is the capital of Australia?", "Sydney")),
        SyncNote("live-hund", 2L, listOf("der Hund", "the dog")),
        SyncNote("live-two-facts", 1L, listOf("What are the capitals of France and Italy?", "Paris (France) and Rome (Italy)")),
    )
    return SyncedCollection(
        notes = notes.associateBy(SyncNote::guid),
        cards = mapOf(
            1L to SyncCard(1L, "live-capital", "Geography", 0),
            2L to SyncCard(2L, "live-hund", "German", 0),
            3L to SyncCard(3L, "live-two-facts", "Geography", 0),
        ),
        notetypes = mapOf(1L to basic, 2L to vocab),
        deckRecords = mapOf("Geography" to SyncDeck("Geography"), "German" to SyncDeck("German")),
        deckNames = setOf("Geography", "German"),
        serverTime = "t1",
    )
}

private fun definition(fields: List<String>, front: String, back: String): JsonObject = buildJsonObject {
    putJsonArray("flds") { fields.forEach { addJsonObject { put("name", it) } } }
    putJsonArray("tmpls") {
        addJsonObject {
            put("name", "Card 1")
            put("ord", 0)
            put("qfmt", front)
            put("afmt", back)
        }
    }
    put("css", ".card { font-size: 20px; }")
}
