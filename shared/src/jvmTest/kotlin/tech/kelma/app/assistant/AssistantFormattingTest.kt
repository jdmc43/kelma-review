package tech.kelma.app.assistant

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import tech.kelma.app.FormattingMatch
import tech.kelma.app.NotetypeFormatting
import tech.kelma.app.VocabTypeId
import tech.kelma.app.css
import tech.kelma.app.formattingRules
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class AssistantFormattingTest {
    private val derBlue = args {
        put("note_type", "Vocab")
        putJsonArray("rules") {
            addJsonObject {
                put("field", "article")
                putJsonArray("targets") { add("Word") }
                putJsonArray("styles") {
                    addJsonObject { putJsonArray("values") { add("der") }; put("color", "blue") }
                    addJsonObject { putJsonArray("values") { add("die") }; put("color", "red") }
                    addJsonObject { putJsonArray("values") { add("das") }; put("color", "green"); put("bold", true) }
                }
            }
        }
    }

    @Test
    fun colourDerNounsBlueBecomesARuleWithARenderedPreviewAndUndo() = runBlocking {
        val fixture = AssistantFixture()
        val outcome = fixture.executor().run(AssistantToolNames.SetFormattingRules, derBlue)
        val proposal = assertNotNull(outcome.proposal, outcome.result)
        assertEquals("Formatting rules for Vocab", proposal.preview.title)
        val card = proposal.preview.cards.first()
        assertTrue("data-kelma-article=\"der\"" in card.after.frontHtml.orEmpty(), card.after.frontHtml)
        assertTrue("kelma-fmt" !in card.before?.frontHtml.orEmpty())
        assertTrue(".kelma-fmt-word[data-kelma-article~=\"der\" i]" in card.after.cardCss, card.after.cardCss)
        assertTrue("der: blue" in proposal.preview.diffs.single().rows.single().after)

        val undo = assertNotNull(fixture.collection.apply(proposal.liveChange))
        val saved = fixture.snapshot().collection.notetypes.getValue(VocabTypeId).definition
        assertEquals("Article", saved.formattingRules().single().field)
        assertEquals(FormattingMatch.Is, saved.formattingRules().single().match)
        assertTrue(NotetypeFormatting.CssBegin in saved.css())
        assertEquals(1, fixture.store.prepareSyncUpload().notetypeEdits.size)
        fixture.collection.apply(undo)
        assertEquals(".card {}", fixture.snapshot().collection.notetypes.getValue(VocabTypeId).definition.css())
    }

    @Test
    fun mistakesGoBackToTheModelAsActionableErrors() = runBlocking {
        val executor = AssistantFixture().executor()
        val badField = executor.run(
            AssistantToolNames.SetFormattingRules,
            args {
                put("note_type", "Vocab")
                putJsonArray("rules") {
                    addJsonObject {
                        put("field", "Gender")
                        putJsonArray("targets") { add("Word") }
                        putJsonArray("styles") { addJsonObject { putJsonArray("values") { add("der") }; put("color", "blue") } }
                    }
                }
            },
        )
        assertTrue("no field \\\"Gender\\\". Fields: Word, Meaning, Article" in badField.result, badField.result)
        val badColour = executor.run(
            AssistantToolNames.SetFormattingRules,
            JsonObject(derBlue + ("rules" to rulesWith("color", "ultraviolet"))),
        )
        assertTrue("is not a colour" in badColour.result, badColour.result)
        val noStyle = executor.run(AssistantToolNames.SetFormattingRules, JsonObject(derBlue + ("rules" to rulesWith("note", "x"))))
        assertTrue("give a colour, highlight" in noStyle.result, noStyle.result)
    }

    @Test
    fun noteTypeReadsAndTemplateEditsKeepRulesOutOfTheModelsWay() = runBlocking {
        val fixture = AssistantFixture()
        val executor = fixture.executor()
        fixture.collection.apply(assertNotNull(executor.run(AssistantToolNames.SetFormattingRules, derBlue).proposal).liveChange)

        val read = executor.run(AssistantToolNames.GetNoteType, args { put("note_type", "Vocab") }).result
        assertTrue("kelma-fmt" !in read && "kelma-formatting" !in read, read)
        assertTrue("\"formatting_rules\":[{\"field\":\"Article\"" in read, read)

        // A template edit without the wrappers keeps the formatting on the new template.
        val edit = assertNotNull(
            executor.run(
                AssistantToolNames.EditNoteType,
                args {
                    put("note_type", "Vocab")
                    putJsonArray("templates") { addJsonObject { put("template", "Recognise"); put("front", "<h1>{{Word}}</h1>") } }
                },
            ).proposal,
        )
        val change = edit.change as AssistantChange.UpdateNotetype
        val front = ((change.after.definition["tmpls"] as JsonArray)[0].jsonObject["qfmt"]).toString()
        assertTrue("<h1><span class=\\\"kelma-fmt kelma-fmt-word\\\" data-kelma-article=\\\"{{text:Article}}\\\">{{Word}}</span></h1>" in front, front)
        assertEquals(listOf("Front"), edit.preview.diffs.single().rows.map { it.label })
        assertTrue("kelma-fmt" !in edit.preview.diffs.single().rows.single().after)
    }

    private fun rulesWith(key: String, value: String): JsonArray = JsonArray(
        listOf(
            args {
                put("field", "Article")
                putJsonArray("targets") { add("Word") }
                putJsonArray("styles") { addJsonObject { putJsonArray("values") { add("der") }; put(key, value) } }
            },
        ),
    )
}
