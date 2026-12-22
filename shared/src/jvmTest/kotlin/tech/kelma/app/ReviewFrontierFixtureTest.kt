package tech.kelma.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.measureTime

/**
 * The frontier must match KelmaSync, the web, Immersion and the Anki add-on: each checks an identical copy of
 * kelma-frontier-cases.v1.json (kelma_sync_2 internal/frontier/testdata, review-core tests, the add-on's tests).
 */
class ReviewFrontierFixtureTest {
    private val fixture: JsonObject = Json.parseToJsonElement(
        checkNotNull(javaClass.getResource("/kelma-frontier-cases.v1.json")) { "fixture missing" }.readText(),
    ).jsonObject

    private fun key(value: String): CardKey {
        val at = value.lastIndexOf(':')
        return CardKey(value.substring(0, at), value.substring(at + 1).toInt())
    }

    private fun name(key: CardKey) = "${key.noteGuid}:${key.ord}"

    @Test
    fun everyCaseMatchesTheSharedFixture() {
        assertEquals("kelma-frontier-cases", fixture.getValue("format").jsonPrimitive.content)
        fixture.getValue("cases").jsonArray.map(JsonElement::jsonObject).forEach { case ->
            val cards = case.getValue("cards").jsonArray.map(JsonElement::jsonObject).associate { card ->
                key(card.getValue("card").jsonPrimitive.content) to FrontierCard(
                    answer = when (card["answer"]?.jsonPrimitive?.content) {
                        "again" -> FrontierAnswer.Again
                        "pass" -> FrontierAnswer.Pass
                        else -> FrontierAnswer.None
                    },
                    suspended = card["suspended"]?.jsonPrimitive?.boolean ?: false,
                    deckOn = card["deck_on"]?.jsonPrimitive?.boolean ?: true,
                )
            }
            val links = case.getValue("links").jsonArray.map { link ->
                val (prerequisite, dependent) = link.jsonArray.take(2).map { key(it.jsonPrimitive.content) }
                CardLink(prerequisite, dependent, link.jsonArray.getOrNull(2)?.jsonPrimitive?.content == "until_learned")
            }
            val expected = case.getValue("waiting").jsonObject.mapValues { (_, blockers) ->
                blockers.jsonArray.map { blocker ->
                    val value = blocker.jsonObject
                    value.getValue("card").jsonPrimitive.content to value.getValue("reason").jsonPrimitive.content
                }
            }
            val actual = ReviewFrontier.compute(links, cards).waiting.entries.associate { (card, blockers) ->
                name(card) to blockers.map { name(it.card) to it.reason.name.lowercase() }
            }
            assertEquals(expected, actual, case.getValue("name").jsonPrimitive.content)
        }
    }

    @Test
    fun largeCollectionsAndLongChainsAreFast() {
        val random = Random(1)
        val cards = (0 until 50_000).associate {
            CardKey("$it", 0) to FrontierCard(FrontierAnswer.entries[random.nextInt(3)])
        } + (0 until 3_000).associate { CardKey("chain", it) to FrontierCard(FrontierAnswer.Pass) }
        val links = (1 until 3_000).map { CardLink(CardKey("chain", it - 1), CardKey("chain", it)) } +
            List(20_000) {
                val (a, b) = listOf(random.nextInt(50_000), random.nextInt(50_000)).sorted()
                CardLink(CardKey("$a", 0), CardKey("$b", 0))
            }
        lateinit var frontier: ReviewFrontier
        val elapsed = measureTime { frontier = ReviewFrontier.compute(links, cards) }
        assertTrue(elapsed.inWholeMilliseconds < 2_000, "took $elapsed")
        assertTrue(!frontier.isWaiting(CardKey("chain", 2_999)) && frontier.waiting.isNotEmpty())
    }
}
