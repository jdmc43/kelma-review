package tech.kelma.app.words

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * @kelma/words' shared fixtures (resources/words, copied from github.com/jdmc43/kelma-words tests/fixtures): the
 * Kotlin port answers every case as the JavaScript rules (the Immersion API, the extension) and KelmaSync do.
 */
class WordsFixtureTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun fixture(name: String): JsonObject =
        json.parseToJsonElement(checkNotNull(javaClass.getResource("/words/$name.json")) { "fixture $name missing" }.readText()).jsonObject

    private fun cases(name: String): List<JsonObject> = fixture(name).getValue("cases").jsonArray.map { it.jsonObject }
    private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content

    private fun rulesOf(element: JsonElement?): LexiconRules {
        val rules = element as? JsonObject ?: return LexiconRules()
        fun flag(name: String) = rules[name]?.jsonPrimitive?.booleanOrNull == true
        return LexiconRules(flag("arabic"), flag("stress"), flag("romanian"), flag("fold"))
    }

    private fun dataOf(element: JsonElement?): WordData {
        val data = element as? JsonObject ?: return WordData()
        return WordData(
            marks = data["marks"]?.let { json.decodeFromJsonElement<List<WordMark>>(it) }.orEmpty(),
            links = data["links"]?.let { json.decodeFromJsonElement<List<WordLink>>(it) }.orEmpty(),
            forms = data["forms"]?.let { json.decodeFromJsonElement<List<WordFormCorrection>>(it) }.orEmpty(),
            userLemmas = data["userLemmas"]?.let { json.decodeFromJsonElement<List<UserLemma>>(it) }.orEmpty(),
            cards = data["cards"]?.let { json.decodeFromJsonElement<List<WordCard>>(it) }.orEmpty(),
        )
    }

    @Test
    fun keys() {
        cases("keys").forEach { case ->
            val word = case.getValue("word").jsonPrimitive.content
            assertEquals(case.getValue("key").jsonPrimitive.content, wordKey(word, rulesOf(case["rules"])), word)
        }
    }

    @Test
    fun arabicSpellings() {
        cases("spellings").forEach { case ->
            val a = case.getValue("a").jsonPrimitive.content
            val b = case.getValue("b").jsonPrimitive.content
            assertEquals(case.getValue("result").jsonPrimitive.content, compareSpellings(a, b).id, "$a / $b")
        }
    }

    @Test
    fun cardStages() {
        cases("stages").forEach { case ->
            val schedule = case["schedule"] as? JsonObject
            val stage = cardStage(schedule?.get("phase").text(), schedule?.get("scheduledDays")?.jsonPrimitive?.longOrNull ?: 0)
            assertEquals(case.getValue("stage").jsonPrimitive.content, stage.id, case.toString())
        }
    }

    @Test
    fun lemmaStatesFixture() {
        cases("states").forEach { case ->
            val states = lemmaStates(dataOf(case["data"]))
            case.getValue("expect").jsonObject.forEach { (lemma, state) ->
                assertEquals(state.text(), states[lemma]?.state?.id, "${case["name"].text()}: $lemma")
            }
        }
    }

    @Test
    fun resolveFixture() = resolveWith { name, nets -> LemmaNet.fromJson(nets.getValue(name).jsonObject) }

    /** The same cases over the nets as databases (nets-db: netdb.mjs's files), as the app reads them. */
    @Test
    fun resolveFixtureFromNetDatabases() {
        val opened = mutableMapOf<String, LemmaNet>()
        resolveWith { name, _ -> opened.getOrPut(name) { LemmaNet(SqlNetIndex(openNetDatabase(netDatabase(name)))) } }
    }

    @Test
    fun netDatabasesAnswerAsTheirJson() {
        val nets = fixture("nets")
        for ((name, element) in nets) {
            val json = element as? JsonObject ?: continue
            if (json["lemmas"] == null) continue
            val inMemory = LemmaNet.fromJson(json)
            val fromDatabase = LemmaNet(SqlNetIndex(openNetDatabase(netDatabase(name))))
            val words = json.getValue("lemmas").jsonArray.flatMap { row ->
                val cells = row.jsonArray
                listOf(cells[0].jsonPrimitive.content) + (cells.getOrNull(3) as? JsonArray).orEmpty().map { it.jsonArray[0].jsonPrimitive.content }
            }
            for (word in words) {
                assertEquals(inMemory.lookup(word), fromDatabase.lookup(word), "$name: $word")
                assertEquals(inMemory.formsOf(word), fromDatabase.formsOf(word), "$name: forms of $word")
            }
            inMemory.byFrequency().forEach { entry -> assertEquals(inMemory.lemma(entry.id), fromDatabase.lemma(entry.id), "$name: ${entry.id}") }
            assertEquals(inMemory.byFrequency(), fromDatabase.byFrequency(), name)
            assertEquals(inMemory.lemmaCount, fromDatabase.lemmaCount, name)
        }
    }

    private fun netDatabase(name: String): String =
        java.io.File(checkNotNull(javaClass.getResource("/words/nets-db/$name.sqlite")) { "net database $name missing" }.toURI()).absolutePath

    private fun resolveWith(netOf: (String, JsonObject) -> LemmaNet) {
        val nets = fixture("nets")
        cases("resolve").forEach { case ->
            val name = case["name"].text()
            val net = netOf(case.getValue("net").jsonPrimitive.content, nets)
            val theirs = dataOf(case["theirs"])
            val words = resolveWords(
                case.getValue("lines").jsonArray.map { it.jsonPrimitive.content },
                LearnerNet(net, theirs.forms, theirs.userLemmas),
                lemmaStates(dataOf(case["data"])),
            )
            val expected = case.getValue("expect").jsonArray.map { it.jsonObject }
            assertEquals(expected.size, words.size, "$name: ${words.map { it.text }}")
            expected.forEachIndexed { index, want ->
                val got = words[index]
                assertEquals(want["text"].text(), got.text, name)
                assertEquals(want["lemma"].text(), got.lemma, "$name: ${got.text} lemma")
                assertEquals(want["state"].text(), got.state?.id, "$name: ${got.text} state")
                assertEquals(want["dot"]?.jsonPrimitive?.booleanOrNull, got.dot, "$name: ${got.text} dot")
                want["sureBelow"]?.jsonPrimitive?.doubleOrNull?.let { below ->
                    assertTrue((got.sure ?: 1.0) < below, "$name: ${got.text} sure ${got.sure}")
                }
            }
        }
    }

    @Test
    fun operations() {
        cases("ops").forEach { case ->
            val name = case["name"].text()
            val tables = WordTables()
            val applied = case.getValue("ops").jsonArray.mapIndexed { index, raw ->
                val op = json.decodeFromJsonElement<WordOperation>(
                    JsonObject(raw.jsonObject + mapOf("id" to JsonPrimitive("op-$index"), "language" to JsonPrimitive("de"))),
                )
                tables.apply(op)
            }
            assertEquals(case.getValue("applied").jsonArray.map { it.jsonPrimitive.booleanOrNull }, applied, "$name: applied")
            val live = tables.data()
            case.getValue("expect").jsonObject.forEach { (table, rows) ->
                val got: List<Any> = when (table) {
                    "marks" -> live.marks
                    "links" -> live.links
                    "forms" -> live.forms
                    "userLemmas" -> live.userLemmas
                    "meanings" -> live.meanings
                    else -> error("unknown table $table")
                }
                val want: List<Any> = when (table) {
                    "marks" -> json.decodeFromJsonElement<List<WordMark>>(rows)
                    "links" -> json.decodeFromJsonElement<List<WordLink>>(rows)
                    "forms" -> json.decodeFromJsonElement<List<WordFormCorrection>>(rows)
                    "userLemmas" -> json.decodeFromJsonElement<List<UserLemma>>(rows)
                    else -> json.decodeFromJsonElement<List<WordMeaning>>(rows)
                }
                assertEquals(want, got, "$name: $table")
            }
        }
    }

    @Test
    fun romanization() {
        cases("romanize").forEach { case ->
            val language = case.getValue("language").jsonPrimitive.content
            val text = case.getValue("text").jsonPrimitive.content
            assertEquals(case["roman"].text(), romanize(text, language), "$language $text")
        }
        // A lemma: Darija's own Latin spellings by their tags, the rest by the rules.
        val kla = listOf(
            LemmaForm("kla", listOf("latin")), LemmaForm("klit", listOf("past first-person singular latin")),
            LemmaForm("كليت", listOf("past first-person singular")), LemmaForm("كلاو", listOf("past third-person plural")),
        )
        val romanized = romanizationsOf("كْلَا", kla, "ary")
        assertEquals("kla", romanized.headword)
        assertEquals("klit", romanized.of("كليت"))
        assertEquals("klaw", romanized.of("كلاو"))
        assertEquals(null, romanized.of("klit"))
        assertEquals(null, romanizationsOf("Haus", emptyList(), "de").headword)
    }

    @Test
    fun theFixturesAreAllHere() {
        listOf("keys", "spellings", "stages", "states", "resolve", "nets", "ops", "romanize").forEach { name ->
            assertTrue((fixture(name)["cases"] as? JsonArray)?.isNotEmpty() == true || name == "nets", name)
        }
    }
}
