package tech.kelma.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A note type with formatting rules, compiled, and how Kelma Review renders its cards. The web review checks in
 * the same bytes (anki_ai_frontend `tests/fixtures/field-formatting.v1.json`) and must render the same HTML, so
 * the rules look the same there. Regenerate with KELMA_WRITE_FORMATTING_FIXTURE=1 and copy the file.
 */
class FieldFormattingFixtureTest {
    private val fixture = File("src/jvmTest/resources/compat/field-formatting.v1.json")
    private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }

    @Test
    fun renderedCardsMatchTheSharedFixture() {
        val text = pretty.encodeToString(JsonObject.serializer(), document()) + "\n"
        if (System.getenv("KELMA_WRITE_FORMATTING_FIXTURE") == "1") fixture.writeText(text)
        assertEquals(fixture.readText(), text, "Regenerate the fixture and update the web copy")
    }

    private fun document(): JsonObject {
        val rules = listOf(
            FormattingRule(
                "Gender",
                listOf("Word", "Gender"),
                styles = listOf(
                    FormattingValueStyle(listOf("der", "m"), color = "blue"),
                    FormattingValueStyle(listOf("die", "f"), color = "red", bold = true),
                    FormattingValueStyle(listOf("das", "n"), color = "green", highlight = "amber"),
                ),
            ),
            FormattingRule("Word", listOf("Word"), FormattingMatch.StartsWith, listOf(FormattingValueStyle(listOf("l'"), italic = true))),
        )
        val source = buildJsonObject {
            putJsonArray("flds") { listOf("Word", "Gender", "Meaning").forEach { addJsonObject { put("name", it) } } }
            putJsonArray("tmpls") {
                addJsonObject {
                    put("name", "Recognise")
                    put("ord", 0)
                    put("qfmt", "<div class=word>{{Word}}</div>{{#Gender}}<small>{{Gender}}</small>{{/Gender}}")
                    put("afmt", "{{FrontSide}}<hr id=answer>{{Meaning}}")
                }
                addJsonObject {
                    put("name", "Produce")
                    put("ord", 1)
                    put("qfmt", "{{Meaning}}")
                    put("afmt", "{{FrontSide}}<hr id=answer><img alt=\"{{Word}}\" src=\"x.png\">{{text:Word}}")
                }
            }
            put("css", ".card { font-family: serif; }\n")
        }.withFormattingRules(rules)
        val definition = NotetypeFormatting.compile(source)
        val notetype = SyncNotetype(1_700_000_000_123, "German noun", definition, checksum = "fixture")
        val notes = listOf(
            listOf("Hund", "der", "dog"),
            listOf("Katze", "<b>DIE</b>", "cat"),
            listOf("Haus", "das&nbsp;", "house"),
            listOf("Mensch", "m f", "person"),
            listOf("l'homme", "", "the man"),
            listOf("Ding", "", "say \"thing\""),
        )
        return buildJsonObject {
            put("version", 1)
            put("notetype", JsonObject(mapOf("notetype_id" to JsonPrimitive(notetype.notetypeId.toString()), "definition" to definition)))
            putJsonArray("cases") {
                notes.forEachIndexed { index, fields ->
                    listOf(0, 1).forEach { ord ->
                        val note = SyncNote("fixture-$index", notetype.notetypeId, fields)
                        val card = CardTemplateRenderer.render(SyncCard(index * 2L + ord, note.guid, "German", ord), note, notetype, emptyMap())
                        addJsonObject {
                            put("fields", JsonArray(fields.map(::JsonPrimitive)))
                            put("ord", ord)
                            put("question_html", card.frontHtml.orEmpty())
                            put("full_answer_html", card.fullAnswerHtml.orEmpty())
                        }
                    }
                }
            }
        }
    }
}
