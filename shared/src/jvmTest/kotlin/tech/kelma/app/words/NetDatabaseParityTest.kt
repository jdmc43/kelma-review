package tech.kelma.app.words

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The lexicon's real nets: each language's SQLite file answers as its JSON (a sample of every language's lemmas and
 * forms: lookups, forms, lemmas with their ranks, readings, the frequency list). Runs when both are given:
 *   KELMA_LEXICON_NETS=<dir of <code>.json.gz> KELMA_LEXICON_DATABASES=<dir of <code>.sqlite>
 */
class NetDatabaseParityTest {
    @Test
    fun everyLanguagesDatabaseAnswersAsItsJson() {
        val jsonDir = System.getenv("KELMA_LEXICON_NETS")?.let(::File) ?: return
        val databaseDir = System.getenv("KELMA_LEXICON_DATABASES")?.let(::File) ?: return
        val codes = jsonDir.listFiles().orEmpty().map { it.name }.filter { it.endsWith(".json.gz") }.map { it.removeSuffix(".json.gz") }
            .filter { File(databaseDir, "$it.sqlite").isFile }.sorted()
        check(codes.isNotEmpty()) { "no nets in both directories" }
        for (code in codes) {
            val text = gunzipText(File(jsonDir, "$code.json.gz").readBytes())
            val inMemory = LemmaNet.parse(text)
            val fromDatabase = LemmaNet(SqlNetIndex(openNetDatabase(File(databaseDir, "$code.sqlite").absolutePath)))
            val lemmas = Json.parseToJsonElement(text).jsonObject.getValue("lemmas").jsonArray
            val words = lemmas.filterIndexed { index, _ -> index % 7 == 0 }.flatMap { row ->
                val cells = row.jsonArray
                listOf(cells[0].jsonPrimitive.content) + (cells.getOrNull(3) as? JsonArray).orEmpty().take(4).map { it.jsonArray[0].jsonPrimitive.content }
            }
            for (word in words) {
                assertEquals(inMemory.lookup(word), fromDatabase.lookup(word), "$code: $word")
                assertEquals(inMemory.romanOf(word), fromDatabase.romanOf(word), "$code: reading of $word")
                assertEquals(inMemory.isName(word), fromDatabase.isName(word), "$code: name $word")
            }
            lemmas.filterIndexed { index, _ -> index % 50 == 0 }.forEach { row ->
                val word = row.jsonArray[0].jsonPrimitive.content
                assertEquals(inMemory.formsOf(word), fromDatabase.formsOf(word), "$code: forms of $word")
            }
            val ranked = inMemory.byFrequency()
            assertEquals(ranked, fromDatabase.byFrequency(), "$code: by frequency")
            ranked.filterIndexed { index, _ -> index % 97 == 0 }.forEach { assertEquals(inMemory.lemma(it.id), fromDatabase.lemma(it.id), "$code: ${it.id}") }
            println("$code: ${words.size} words, ${ranked.size} lemmas: the same")
        }
    }
}
