package tech.kelma.app

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A card template added makes its cards; one removed takes its cards along, on this device and on KelmaSync. */
class NotetypeTemplateCardsTest {
    private val store = newStore().apply { replaceCollection(downloaded(), nowMillis = 1_000L) }

    private fun displayed(): SyncedCollection = store.load().let { it.collection.withLocalContent(it.localContent) }

    private fun vocab(): NotetypeDraft = NotetypeDraft.of(displayed().notetypes.getValue(VocabTypeId))

    private fun save(draft: NotetypeDraft) =
        store.contentEditor.saveNotetype(draft.toNotetype { 1L }, nowMillis = 2_000L)

    private fun ords(): List<Int> =
        displayed().cards.values.filter { it.noteGuid == "note-hund" }.map { it.ord }.sorted()

    @Test
    fun anAddedTemplateMakesACardForEachNoteItShowsSomethingFor() {
        val draft = vocab().addTemplate(0, "Reverse")
        save(draft.withTemplate(2, draft.templates[2].copy(front = "{{Meaning}}")))

        assertEquals(listOf(0, 1, 2), ords())
        val card = displayed().cards.values.single { it.noteGuid == "note-hund" && it.ord == 2 }
        assertEquals("German", card.deckName)
        val upload = store.prepareSyncUpload()
        assertEquals(listOf(card.cardId), upload.notes.single { it.guid == "note-hund" }.cards.map { it.first })
        assertEquals("n1", upload.notes.single().body?.baseChecksum, "the note itself is unchanged")
    }

    @Test
    fun aRemovedTemplatesCardsGoAndKelmaSyncDeletesThemOnceItHasTheNoteType() {
        save(vocab().removeTemplate(1))

        assertEquals(listOf(0), ords())
        val plan = store.prepareSyncUpload()
        assertEquals(mapOf(VocabTypeId to listOf(12L)), plan.orphanCards)

        store.applySyncPushResult(
            SyncPushResult(conflicts = listOf(SyncUploadConflict(NotetypeConflictKind, "$VocabTypeId", "{}"))),
        )
        assertTrue(store.prepareSyncUpload().orphanCards.isEmpty(), "not while the note type's edit conflicts")

        val added = vocab().addTemplate(0, "Again")
        save(added.withTemplate(1, added.templates[1].copy(front = "{{Meaning}}")))
        val reverse = displayed().notetypes.getValue(VocabTypeId).definition.templateOrdinals()
        assertEquals(listOf(0, 2), reverse, "a new template doesn't take over the removed one's cards")
    }

    @Test
    fun theRemovedCardsAreDeletedOnlyAfterKelmaSyncAcceptsTheNoteType() = runBlocking {
        val deleted = mutableListOf<List<Long>>()
        var accept = false
        val engine = MockEngine { request ->
            val body = (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
            val reply = when (request.url.encodedPath) {
                "/v2/batch/push" -> TestJson.encodeToString(
                    BatchPushResponse.serializer(),
                    if (accept) {
                        BatchPushResponse(accepted = mapOf("notetypes" to 1))
                    } else {
                        BatchPushResponse(
                            conflicts = mapOf("notetypes" to listOf(SyncPushConflictEntry(notetypeId = VocabTypeId))),
                        )
                    },
                )
                else -> {
                    deleted += TestJson.decodeFromString<BatchDeleteRequest>(body).cards
                    TestJson.encodeToString(
                        BatchDeleteResponse.serializer(),
                        BatchDeleteResponse(requested = mapOf("cards" to 1), deleted = mapOf("cards" to 1)),
                    )
                }
            }
            respond(reply, headers = headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val client = KelmaSyncClient(
            endpoint = "https://contract.kelma.invalid",
            httpClient = HttpClient(engine) { install(ContentNegotiation) { json(TestJson) } },
            mediaCache = NoOpMediaCache,
        )
        val body = NotetypePushBody("Vocab", JsonObject(emptyMap()), "t", "b")
        val edit = PendingNotetypeEditUpload(VocabTypeId, 2_000L, body, false)
        val plan = SyncUploadPlan(notetypeEdits = listOf(edit), orphanCards = mapOf(VocabTypeId to listOf(12L)))

        client.push("token", plan)
        assertEquals(emptyList(), deleted, "the edit conflicted")
        accept = true
        client.push("token", plan)
        assertEquals(listOf(listOf(12L)), deleted)
    }

    private companion object {
        val TestJson = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }
    }
}
