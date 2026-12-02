package tech.kelma.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The green KelmaSync line must match the Kelma add-on for Anki for the same synced state. The add-on
 * runs the same cases from an identical copy of kelma_sync_summary_cases.json (tests/test_sync_summary.py).
 */
class KelmaSyncSummaryFixtureTest {
    private val cases: JsonObject = Json.parseToJsonElement(
        checkNotNull(javaClass.getResource("/kelma_sync_summary_cases.json")) { "fixture missing" }.readText(),
    ).jsonObject

    @Test
    fun sizesAreBinaryWithSharedRounding() {
        cases.getValue("sizes").jsonArray.forEach { case ->
            val (bytes, expected) = case.jsonArray
            assertEquals(expected.jsonPrimitive.content, formatKelmaSyncSize(bytes.jsonPrimitive.long), "$bytes")
        }
    }

    @Test
    fun linesMatchTheAddOn() {
        cases.getValue("lines").jsonArray.map(JsonElement::jsonObject).forEach { case ->
            val state = when (case["state"]?.jsonPrimitive?.content) {
                "loading" -> KelmaSyncSummaryState.Loading
                "not_synced_yet" -> KelmaSyncSummaryState.NotSyncedYet
                else -> case.getValue("summary").jsonObject.let { summary ->
                    KelmaSyncSummaryState.Ready(
                        KelmaSyncSummary(
                            syncedCards = summary.getValue("synced_cards").jsonPrimitive.int,
                            waitingCards = summary.getValue("waiting_cards").jsonPrimitive.int,
                            syncedBytes = summary.getValue("synced_bytes").jsonPrimitive.long,
                        ),
                    )
                }
            }
            assertEquals(case.getValue("expected").jsonPrimitive.content, kelmaSyncSummaryLine(state))
        }
    }

    @Test
    fun collectionsMatchTheAddOn() {
        cases.getValue("collections").jsonArray.map(JsonElement::jsonObject).forEach { case ->
            val name = case.getValue("name").jsonPrimitive.content
            val local = case.getValue("local").jsonObject
            val state = kelmaSyncSummary(syncedCollection(case.getValue("server"), local), localCollection(local))
            val expected = case.getValue("expected").jsonObject
            assertEquals(expected.getValue("line").jsonPrimitive.content, kelmaSyncSummaryLine(state), name)
            if ("synced_cards" in expected) {
                val summary = KelmaSyncSummary(
                    syncedCards = expected.getValue("synced_cards").jsonPrimitive.int,
                    waitingCards = expected.getValue("waiting_cards").jsonPrimitive.int,
                    syncedBytes = expected.getValue("synced_bytes").jsonPrimitive.long,
                )
                assertEquals(KelmaSyncSummaryState.Ready(summary), state, name)
            }
        }
    }

    /** The server's state at the last sync; media limited to the files this device downloaded. */
    private fun syncedCollection(server: JsonElement, local: JsonObject): SyncedCollection {
        if (server is JsonNull) return SyncedCollection()
        val held = local.getValue("media").jsonArray.map { it.jsonPrimitive.content }.toSet()
        val record = server.jsonObject
        return SyncedCollection(
            notes = record.getValue("notes").jsonArray.map { it.jsonPrimitive.content }
                .associateWith { SyncNote(guid = it) },
            cards = cards(record.getValue("cards").jsonArray),
            media = record.getValue("media").jsonArray.map(JsonElement::jsonObject)
                .filter { it.getValue("filename").jsonPrimitive.content in held }
                .associate { media ->
                    val filename = media.getValue("filename").jsonPrimitive.content
                    filename to SyncMediaFile(filename, "", ByteArray(0), media.getValue("size").jsonPrimitive.long)
                },
            serverTime = "2026-12-01T00:00:00Z",
        )
    }

    private fun localCollection(local: JsonObject): SyncedCollection = SyncedCollection(
        notes = local.getValue("notes").jsonArray.map(JsonElement::jsonObject).associate { note ->
            val guid = note.getValue("guid").jsonPrimitive.content
            guid to SyncNote(
                guid = guid,
                fields = note.getValue("fields").strings(),
                tags = note.getValue("tags").strings(),
            )
        },
        cards = cards(local.getValue("cards").jsonArray),
    )

    private fun cards(array: JsonArray): Map<Long, SyncCard> = array.map(JsonElement::jsonObject).associate { card ->
        val id = card.getValue("id").jsonPrimitive.long
        id to SyncCard(
            cardId = id,
            noteGuid = card.getValue("guid").jsonPrimitive.content,
            deckName = "Default",
            ord = card.getValue("ord").jsonPrimitive.int,
        )
    }

    private fun JsonElement.strings(): List<String> = jsonArray.map { it.jsonPrimitive.content }
}
