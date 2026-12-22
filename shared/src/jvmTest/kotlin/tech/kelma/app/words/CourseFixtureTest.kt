package tech.kelma.app.words

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.Test
import kotlin.test.assertEquals

/** @kelma/words' course cases (tests/fixtures/course.json): real sentences of six languages, answered as course.mjs does. */
class CourseFixtureTest {
    private val fixture: JsonObject =
        Json.parseToJsonElement(checkNotNull(javaClass.getResource("/words/course.json")).readText()).jsonObject
    private val nets = HashMap<String, WordNet>()
    private val courses = HashMap<String, Course>()

    private fun net(language: String): WordNet = nets.getOrPut(language) {
        val json = fixture.getValue("nets").jsonObject.getValue(language).jsonObject
        val base = (json["base"] as? JsonObject)?.getValue("language")?.jsonPrimitive?.content
        val own = LemmaNet.fromJson(json)
        if (base == null) own else BasedNet(own, net(base))
    }

    private fun course(language: String): Course =
        courses.getOrPut(language) { Course.fromJson(fixture.getValue("courses").jsonObject.getValue(language).jsonObject) }

    private fun cases(name: String) = fixture.getValue(name).jsonArray.map(JsonElement::jsonObject)
    private fun JsonObject.text(name: String) = getValue(name).jsonPrimitive.content
    private fun JsonElement.texts() = jsonArray.map { it.jsonPrimitive.content }
    private fun JsonElement.ints() = jsonArray.map { it.jsonPrimitive.int }

    @Test
    fun wordsAreSplitAndFoundAlike() {
        cases("segments").forEach { case ->
            val expected = case.getValue("expected").jsonArray.map(JsonElement::jsonObject)
                .map { LineWord(it.text("text"), it.getValue("start").jsonPrimitive.int, it.getValue("end").jsonPrimitive.int) }
            assertEquals(expected, net(case.text("language")).words(case.text("text")), case.text("text"))
        }
        cases("lookups").forEach { case ->
            case.getValue("words").jsonArray.map(JsonElement::jsonArray).forEach { (word, hits) ->
                val found = net(case.text("language")).lookup(word.jsonPrimitive.content).take(3)
                assertEquals(hits.jsonArray.map { it.texts() }, found.map { listOf(it.id, it.via, "${it.confidence}".removeSuffix(".0")) }, word.toString())
            }
        }
    }

    @Test
    fun grammarAndLemmas() {
        cases("grammar").forEach { case ->
            val expected = case.getValue("expected").jsonArray.map(JsonElement::jsonObject).map {
                GrammarFound(it.text("id"), it.getValue("words").ints(), it.text("sure") == "true", it.getValue("taught").ints())
            }
            val language = case.text("language")
            assertEquals(expected, course(language).grammarOf(case.text("text"), net(language)), case.text("text"))
        }
        cases("lemmas").forEach { case ->
            val expected = case.getValue("expected").jsonObject
            assertEquals(
                expected.getValue("lemmas").texts() to expected.getValue("unknown").texts(),
                lemmasOf(case.text("text"), net(case.text("language"))), case.text("text"),
            )
        }
    }

    @Test
    fun plans() {
        cases("plans").forEach { case ->
            val language = case.text("language")
            val learner = PathLearner(
                case.getValue("states").jsonObject.mapValues { checkNotNull(WordStage.of(it.value.jsonPrimitive.content)) },
                case.getValue("notes").jsonObject.mapValues { it.value.jsonPrimitive.content },
            )
            val expected = case.getValue("expected").jsonObject
            val plan = planCard(case.text("text"), net(language), course(language), learner)
            val label = "${case.text("text")} ${case.getValue("states")}"
            assertEquals(expected.text("deck"), plan.deck.title, label)
            assertEquals(expected.getValue("lemmas").texts(), plan.lemmas, label)
            assertEquals(expected.getValue("grammar").texts(), plan.grammar, label)
            assertEquals(expected.getValue("needs").texts(), plan.needs, label)
            assertEquals(expected.text("ask") == "true", plan.asks, label)
            assertEquals(
                expected.getValue("add").jsonArray.map(JsonElement::jsonObject).map { listOf(it.text("id"), it.text("guid"), it.text("deck"), it.text("front"), it.text("back")) },
                plan.add.map { listOf(it.id, it.guid, it.deck.title, it.front, it.back) }, label,
            )
        }
    }

    @Test
    fun readySentencesAndKnownGrammar() {
        cases("ready").forEach { case ->
            val learner = PathLearner(case.getValue("states").texts().associateWith { WordStage.Memorizing }, emptyMap())
            val found = readySentences(
                course(case.text("language")), learner, case.getValue("had").jsonArray.map { it.jsonPrimitive.long }.toSet(),
                case.getValue("fresh").jsonPrimitive.int, case.getValue("limit").jsonPrimitive.int,
            )
            assertEquals(
                case.getValue("expected").jsonArray.map(JsonElement::jsonObject).map { it.getValue("id").jsonPrimitive.long to it.getValue("missing").texts() },
                found.map { it.sentence.id to it.missing },
            )
        }
        cases("next").forEach { case ->
            val states = case.getValue("states").texts().associateWith { WordStage.Memorizing }.toMutableMap()
            val had = mutableSetOf<Long>()
            repeat(case.getValue("expected").jsonArray.size) {
                val next = checkNotNull(nextSentence(course(case.text("language")), PathLearner(states, emptyMap()), had))
                had += next.sentence.id
                next.missing.forEach { states[if (":g:" in it) grammarLemma(it) else it] = WordStage.Unreviewed }
            }
            assertEquals(case.getValue("expected").jsonArray.map { it.jsonPrimitive.long }, had.toList(), case.text("language"))
        }
        cases("known").forEach { case ->
            assertEquals(case.getValue("expected").texts(), knownGrammar(case.getValue("texts").texts(), net(case.text("language")), course(case.text("language"))))
        }
    }
}
