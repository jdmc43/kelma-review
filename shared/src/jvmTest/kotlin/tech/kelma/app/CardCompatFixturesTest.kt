package tech.kelma.app

import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The fixtures Kelma Review shares byte for byte with the web review and Kelma Immersion
 * (`tests/fixtures` there): every surface must give the same answer for the same input.
 */
class CardCompatFixturesTest {
    @Test
    fun typedAnswersCompareTheSameEverywhere() {
        val fixture = fixture("type-answer.v1.json", "9e1211cbfeef310407a6fbb69230bdb86d66a1cdd8c66f367790a16302ef2551")
        fixture.cases("comparisons").forEach { case ->
            assertEquals(
                case.string("html"),
                TypeAnswerComparison.html(case.string("expected"), case.string("typed"), case.flag("ignoreDiacritics")),
                case.string("name"),
            )
        }
        fixture.cases("expectedText").forEach { case ->
            assertEquals(case.string("text"), typeAnswerText(case.string("field")), case.string("name"))
        }
        fixture.cases("prompts").forEach { case ->
            val fields = case.getValue("fields").jsonObject.mapValues { it.value.jsonPrimitive.content }
            val ordinal = case.getValue("ordinal").jsonPrimitive.int
            val prompt = TypeAnswerTemplate.prompt(case.string("qfmt"), fields, ordinal)
            val expected = case.getValue("prompt").takeUnless { it is JsonNull }?.jsonObject?.let {
                TypeAnswerPrompt(it.string("field"), it.string("expected"), it.flag("ignoreDiacritics"))
            }
            assertEquals(expected, prompt, case.string("name"))
        }
    }

    @Test
    fun mathsAndClozeInMathsRenderTheSameEverywhere() {
        val fixture = fixture("card-math.v1.json", "9d9c5798ecfd7561582f420392c5e1efdee67dee7183cd0238d429ba05aa209c")
        fixture.cases("regions").forEach { case ->
            val html = case.string("html")
            assertEquals(
                case.getValue("maths").jsonArray.map { it.jsonPrimitive.content },
                CardMath.regions(html).map(html::substring),
                case.string("name"),
            )
        }
        fixture.cases("cloze").forEach { case ->
            val card = clozeCard(case.string("text"), case.getValue("ordinal").jsonPrimitive.int)
            assertEquals(case.string("question"), card.frontHtml, case.string("name"))
            assertEquals(case.string("answer"), card.fullAnswerHtml, case.string("name"))
        }
    }

    private fun fixture(name: String, sha256: String): JsonObject {
        val stream = requireNotNull(javaClass.classLoader.getResourceAsStream("compat/$name")) { name }
        val bytes = stream.use { it.readBytes() }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals(sha256, digest, "$name must stay byte-identical with the web review's and Immersion's copies")
        return Json.parseToJsonElement(bytes.decodeToString()).jsonObject
    }

    private fun JsonObject.cases(name: String): List<JsonObject> = getValue(name).jsonArray.map(JsonElement::jsonObject)

    private fun JsonObject.string(name: String): String = getValue(name).jsonPrimitive.content

    private fun JsonObject.flag(name: String): Boolean = getValue(name).jsonPrimitive.boolean

    private fun clozeCard(text: String, ordinal: Int): ReviewCard = CardTemplateRenderer.render(
        SyncCard(cardId = 1, noteGuid = "n", deckName = "Maths", ord = ordinal),
        SyncNote(guid = "n", notetypeId = 1, fields = listOf(text, "")),
        SyncNotetype(1, "Cloze", ClozeDefinition),
        emptyMap(),
    )

    private companion object {
        val ClozeDefinition = buildJsonObject {
            put("type", 1)
            put("flds", JsonArray(listOf("Text", "Extra").map { field -> buildJsonObject { put("name", field) } }))
            put(
                "tmpls",
                buildJsonArray {
                    add(
                        buildJsonObject {
                            put("name", "Cloze")
                            put("ord", 0)
                            put("qfmt", "{{cloze:Text}}")
                            put("afmt", "{{cloze:Text}}")
                        },
                    )
                },
            )
        }
    }
}
