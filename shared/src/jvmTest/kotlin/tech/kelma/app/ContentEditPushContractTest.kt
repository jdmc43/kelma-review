package tech.kelma.app

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ContentEditPushContractTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    @Test
    fun notetypeEditsUploadFirstAndConflictsAreReportedNotThrown() = runBlocking {
        val requests = mutableListOf<Pair<BatchPushRequest, Boolean>>()
        val engine = MockEngine { request ->
            val body = json.decodeFromString<BatchPushRequest>((request.body as TextContent).text)
            requests += body to (request.headers["Force-Override"] == "true")
            val conflicted = body.notetypes.filter { it.notetypeId == 2L }.map { SyncPushConflictEntry(notetypeId = 2L) }
            val response = BatchPushResponse(
                accepted = mapOf("notetypes" to body.notetypes.size - conflicted.size),
                conflicts = mapOf("notetypes" to conflicted),
            )
            respond(json.encodeToString(response), headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val plan = SyncUploadPlan(
            notetypeEdits = listOf(edit(1L, force = false), edit(2L, force = false), edit(3L, force = true)),
        )

        val result = pusher(engine).push("token", plan) {}

        assertEquals(listOf(false, true), requests.map { it.second })
        assertEquals(listOf(1L, 2L), requests.first().first.notetypes.map { it.notetypeId })
        assertEquals("base-1", requests.first().first.notetypes.first().baseChecksum)
        assertEquals(setOf(1L, 3L), result.uploadedNotetypeEdits.map { it.notetypeId }.toSet())
        assertEquals(listOf(SyncUploadConflict(NotetypeConflictKind, "2", "{}")), result.conflicts)
    }

    @Test
    fun cardMovesCreateMissingDecksThenUploadTheCardWithItsSourceScheduling() = runBlocking {
        val requests = mutableListOf<BatchPushRequest>()
        val engine = MockEngine { request ->
            val body = json.decodeFromString<BatchPushRequest>((request.body as TextContent).text)
            requests += body
            val response = BatchPushResponse(
                accepted = mapOf("decks" to body.decks.size, "cards" to body.cards.size),
            )
            respond(json.encodeToString(response), headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val scheduling = buildJsonObject { put("ivl", 12) }
        val move = PendingCardMoveUpload(
            key = cardStudyKey("note", 0),
            cardId = 77L,
            clientModifiedAtMillis = 5_000L,
            body = CardPushBody("note", "Archive", 0, scheduling, "2026-12-01T00:00:05Z"),
            deck = "Archive" to DeckPushBody(JsonObject(emptyMap()), "2026-12-01T00:00:05Z", ""),
        )
        val study = PendingCardStudyUpload(
            key = cardStudyKey("note", 0),
            cardId = 77L,
            body = CardPushBody("note", "Archive", 0, scheduling, "old", studyState = CardStudyState.Suspended),
        )

        val result = pusher(engine).push("token", SyncUploadPlan(cardMoves = listOf(move), cardStudyStates = listOf(study))) {}

        assertEquals(listOf("Archive"), requests.first().decks.map { it.name })
        val card = requests.last().cards.single()
        assertEquals("Archive", card.deckName)
        assertEquals(scheduling, card.scheduling)
        assertEquals("2026-12-01T00:00:05Z", card.clientModifiedAt)
        assertEquals(CardStudyState.Suspended, card.studyState)
        assertEquals(listOf(move), result.uploadedCardMoves)
        assertTrue(result.conflicts.isEmpty())
    }

    private fun edit(id: Long, force: Boolean) = PendingNotetypeEditUpload(
        notetypeId = id,
        clientModifiedAtMillis = id,
        body = NotetypePushBody("Type $id", JsonObject(emptyMap()), "2026-12-01T00:00:00Z", "base-$id"),
        forceOverride = force,
    )

    private fun pusher(engine: MockEngine) = KelmaSyncPusher(
        "https://contract.kelma.invalid",
        HttpClient(engine) { install(ContentNegotiation) { json(json) } },
    )
}
