package tech.kelma.app.words

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A lemma's forms as tables, from the lexicon's tags (as kelma-lexicon's nets give them). */
class FormsTableTest {
    private fun forms(vararg rows: Pair<String, String>): List<LemmaForm> =
        rows.groupBy({ it.first }, { it.second }).map { (form, tags) -> LemmaForm(form, tags) }

    private fun FormsTable.cell(grid: Int, row: String, column: String): List<String> {
        val table = grids[grid]
        return table.rows.first { it.label == row }.cells[table.columns.indexOf(column)]
    }

    @Test
    fun aNounsCasesByNumberWithTheHeadwordInItsOwnCells() {
        val haus = formsTable(
            forms(
                "Haus" to "nominative singular", "Haus" to "dative singular", "Haus" to "accusative singular",
                "Hauses" to "genitive singular", "Häuser" to "accusative genitive nominative plural",
                "Hause" to "dative singular", "Häusern" to "dative plural", "Hauß" to "alternative obsolete",
            ),
            headword = "Haus",
            pos = "noun",
        )
        assertEquals(listOf("Singular", "Plural"), haus.grids.single().columns)
        assertEquals(listOf("Nominative", "Accusative", "Genitive", "Dative"), haus.grids.single().rows.map { it.label })
        assertEquals(listOf("Haus"), haus.cell(0, "Nominative", "Singular"))
        assertEquals(listOf("Haus"), haus.cell(0, "Accusative", "Singular"))
        assertEquals(listOf("Haus", "Hause"), haus.cell(0, "Dative", "Singular"))
        assertEquals(listOf("Hauß"), haus.others.map { it.form }, "an old spelling, apart")
    }

    @Test
    fun withoutItsOwnCellsTheHeadwordTakesTheCitationCell() {
        val casa = formsTable(forms("casas" to "plural", "casas" to "feminine plural"), headword = "casa", pos = "noun")
        assertEquals(listOf(listOf("casa"), listOf("casas")), casa.grids.single().rows.single().cells)
        // Arabic: a dual is tagged singular too; it is a dual.
        val kitab = formsTable(
            forms(
                "كِتَاب" to "indefinite informal singular triptote", "كِتَابٌ" to "indefinite nominative singular triptote",
                "الْكِتَابُ" to "definite nominative singular triptote", "كِتَابَانِ" to "dual indefinite nominative singular triptote",
                "كُتُبٌ" to "broken-form indefinite nominative plural triptote", "كِتَابِي" to "possessive singular",
                "كِتَابًا" to "accusative indefinite singular triptote", "كِتَابَ" to "accusative construct singular triptote",
                "الْكِتَابَ" to "accusative definite singular triptote", "كُتُب" to "broken-form indefinite informal plural triptote",
            ),
            headword = "كِتَاب",
            pos = "noun",
        )
        assertEquals(listOf("Singular", "Dual", "Plural"), kitab.grids.single().columns)
        assertEquals(listOf("كِتَابٌ", "الْكِتَابُ"), kitab.cell(0, "Nominative", "Singular"))
        assertEquals(listOf("كِتَابَانِ"), kitab.cell(0, "Nominative", "Dual"))
        assertEquals(listOf("كِتَابًا", "الْكِتَابَ"), kitab.cell(0, "Accusative", "Singular"), "the construct state after")
        assertEquals(listOf("Informal", "Nominative", "Accusative"), kitab.grids.single().rows.map { it.label }, "said without case")
        assertEquals(listOf("كُتُب"), kitab.cell(0, "Informal", "Plural"))
        assertFalse(kitab.others.any { it.form == "كِتَابِي" }, "with a possessive pronoun: not listed")
    }

    @Test
    fun aVerbsPersonsByTenseItsNonFiniteFormsAndNotItsDeclinedParticiples() {
        val gehen = formsTable(
            forms(
                "gehen" to "infinitive", "gehen" to "first-person indicative plural present",
                "gehen" to "indicative plural present third-person", "gehe" to "first-person indicative present singular",
                "gehst" to "indicative present second-person singular", "geht" to "indicative present singular third-person",
                "geht" to "indicative plural present second-person", "ging" to "first-person indicative preterite singular",
                "ging" to "indicative preterite singular third-person", "gingst" to "indicative preterite second-person singular",
                "gingen" to "first-person indicative plural preterite", "geh" to "imperative second-person singular",
                "geht" to "imperative plural second-person", "gehe" to "first-person singular subjunctive subjunctive-i",
                "gehest" to "second-person singular subjunctive subjunctive-i", "ginge" to "first-person singular subjunctive subjunctive-ii",
                "gingest" to "second-person singular subjunctive subjunctive-ii", "gegangen" to "participle past",
                "gehend" to "participle present", "gehende" to "nominative participle singular weak",
                "gegangene" to "accusative nominative participle plural strong", "Gehens" to "genitive singular",
                "gehn" to "alternative",
            ),
            headword = "gehen",
            pos = "verb",
        )
        val persons = gehen.grids.first()
        assertEquals(listOf("Present", "Preterite", "Imperative", "Subjunctive I"), persons.columns)
        assertEquals(listOf("gehe"), gehen.cell(0, "1st sg.", "Present"))
        assertEquals(listOf("ging"), gehen.cell(0, "3rd sg.", "Preterite"))
        assertEquals(listOf("geh"), gehen.cell(0, "2nd sg.", "Imperative"))
        val nonFinite = gehen.grids.last()
        assertEquals(listOf("Infinitive", "Present participle", "Past participle"), nonFinite.rows.map { it.label })
        assertEquals(listOf(listOf("gegangen")), nonFinite.rows.last().cells)
        val others = gehen.others.map { it.form }
        assertTrue("gehn" in others && "Gehens" in others, "a variant and a stray form, apart")
        assertFalse("gehende" in others || "gegangene" in others, "declined participles: not listed")
    }

    @Test
    fun aPastByGenderAndPersonsByGenderWhereTheyDiffer() {
        val chitat = formsTable(
            forms(
                "читать" to "imperfective infinitive", "чита́ю" to "first-person present singular",
                "чита́ешь" to "present second-person singular", "чита́ет" to "present singular third-person",
                "чита́ет" to "dated present singular third-person", "чита́етъ" to "dated present singular third-person",
                "чита́л" to "masculine past singular", "чита́ла" to "feminine past singular", "чита́ло" to "neuter past singular",
                "чита́ли" to "masculine past plural", "чита́ющий" to "active participle present",
                "чита́я" to "adverbial participle present",
            ),
            headword = "читать",
            pos = "verb",
        )
        assertEquals(listOf("чита́ет"), chitat.cell(0, "3rd sg.", "Present"), "the dated spelling: not a cell")
        val past = chitat.grids.first { it.title == "Past" }
        assertEquals(listOf("Masculine", "Feminine", "Neuter", "Plural"), past.columns)
        assertEquals(listOf(listOf("чита́л"), listOf("чита́ла"), listOf("чита́ло"), listOf("чита́ли")), past.rows.single().cells)
        val nonFinite = chitat.grids.last().rows.map { it.label }
        val czytac = formsTable(
            forms(
                "czytać" to "infinitive", "czytam" to "first-person present singular", "czytasz" to "present second-person singular",
                "czytamy" to "first-person plural present", "czytałem" to "first-person masculine past singular",
                "czytałam" to "feminine first-person past singular", "czytaliśmy" to "first-person past plural virile",
                "czytałyśmy" to "first-person nonvirile past plural", "czytali" to "past plural third-person virile",
                "czytały" to "nonvirile past plural third-person", "czytał" to "masculine past singular third-person",
                "czytając" to "adjectival contemporary participle", "czytając" to "adverbial contemporary participle",
            ),
            headword = "czytać",
            pos = "verb",
        )
        assertEquals(listOf("czytam"), czytac.cell(0, "1st sg. f.", "Present"), "a present without gender in both rows")
        assertEquals(listOf("czytałam"), czytac.cell(0, "1st sg. f.", "Past"))
        assertEquals(listOf("czytałyśmy"), czytac.cell(0, "1st pl. nonvir.", "Past"), "the plural by virility")
        assertEquals(listOf("czytali"), czytac.cell(0, "3rd pl. vir.", "Past"))
        assertTrue(czytac.grids.none { it.title == "Past" }, "persons show the past")
        assertEquals(1, czytac.grids.last().rows.count { row -> "czytając" in row.cells.single() }, "a form once")
        assertEquals(listOf("Infinitive", "Active present participle", "Adverbial present participle"), nonFinite)

        val kataba = formsTable(
            forms(
                "كَتَبَ" to "active indicative masculine past perfective singular third-person",
                "كَتَبَتْ" to "active feminine indicative past perfective singular third-person",
                "كَتَبْتُ" to "active first-person indicative masculine past perfective singular",
                "كَتَبْتُ" to "active feminine first-person indicative past perfective singular",
                "يَكْتُبُ" to "active imperfective indicative masculine non-past singular third-person",
                "تَكْتُبُ" to "active feminine imperfective indicative non-past singular third-person",
                "أَكْتُبُ" to "active first-person imperfective indicative masculine non-past singular",
                "كُتِبَ" to "indicative masculine passive past perfective singular third-person",
                "كُتِبَتْ" to "feminine indicative passive past perfective singular third-person",
                "كَتَبَهُ" to "active combined-form object-third-person object-singular past singular third-person",
                "كَاتِب" to "active participle", "مَكْتُوب" to "participle passive",
            ),
            headword = "كَتَبَ",
            pos = "verb",
        )
        val arabic = kataba.grids.first()
        assertEquals(listOf("Non-past", "Past", "Past passive"), arabic.columns)
        assertEquals(listOf("1st sg.", "3rd sg. m.", "3rd sg. f."), arabic.rows.map { it.label }, "1st person: one form for both")
        assertEquals(listOf("كَتَبَتْ"), kataba.cell(0, "3rd sg. f.", "Past"))
        assertFalse(kataba.others.any { it.form == "كَتَبَهُ" }, "with an object pronoun: not listed")
        assertEquals(listOf("Active participle", "Passive participle"), kataba.grids.last().rows.map { it.label })
    }

    @Test
    fun anAdjectivesDegreesAndItsStrongDeclension() {
        val alt = formsTable(
            forms(
                "alt" to "masculine predicative singular", "alt" to "nominative singular",
                "alter" to "masculine nominative singular strong", "alter" to "dative feminine singular strong",
                "alte" to "feminine nominative singular strong", "alte" to "nominative plural strong",
                "alte" to "nominative singular weak", "altes" to "neuter nominative singular strong",
                "altem" to "dative masculine singular strong", "alten" to "dative plural strong",
                "älter" to "comparative", "älterer" to "comparative masculine nominative singular strong",
                "ältesten" to "superlative", "älteste" to "feminine nominative singular strong superlative",
                "Alts" to "genitive masculine singular",
            ),
            headword = "alt",
            pos = "adj noun",
        )
        val degrees = alt.grids.first()
        assertEquals(listOf("Positive", "Comparative", "Superlative"), degrees.columns)
        assertEquals(listOf(listOf("alt"), listOf("älter"), listOf("ältesten")), degrees.rows.single().cells)
        assertEquals(listOf("Masculine", "Feminine", "Neuter", "Plural"), alt.grids[1].columns)
        assertEquals(listOf("alter"), alt.cell(1, "Nominative", "Masculine"))
        assertEquals(listOf("alte"), alt.cell(1, "Nominative", "Plural"))
        assertEquals(listOf("alter"), alt.cell(1, "Dative", "Feminine"))
        val others = alt.others.map { it.form }
        assertEquals(listOf("Alts"), others, "the noun's form apart; declined comparatives and superlatives not listed")
    }

    @Test
    fun anAdjectiveWithoutCasesGendersByNumber() {
        val nuevo = formsTable(
            forms(
                "nueva" to "feminine", "nueva" to "feminine singular", "nuevos" to "masculine plural", "nuevas" to "feminine plural",
                "nuevísimo" to "superlative", "nuevísimos" to "superlative masculine plural",
            ),
            headword = "nuevo",
            pos = "adj",
        )
        assertEquals(listOf("Positive", "Superlative"), nuevo.grids.first().columns)
        val genders = nuevo.grids[1]
        assertEquals(listOf("Singular", "Plural"), genders.columns)
        assertEquals(listOf(listOf("nuevo"), listOf("nuevos")), genders.rows.first { it.label == "Masculine" }.cells)
        assertEquals(listOf(listOf("nueva"), listOf("nuevas")), genders.rows.first { it.label == "Feminine" }.cells)
        assertTrue(nuevo.others.isEmpty())
        val nouveau = formsTable(
            forms("nouvel" to "before-vowel masculine singular", "nouvelle" to "feminine singular", "nouveaux" to "masculine plural"),
            headword = "nouveau",
            pos = "adj noun",
        )
        assertEquals(listOf("nouveau", "nouvel"), nouveau.cell(0, "Masculine", "Singular"))
    }

    /** With KELMA_LEXICON_NETS=<kelma-lexicon/nets>: real lemmas' tables, written out to look at (and sane). */
    @Test
    fun realNetsTables() {
        val dir = System.getenv("KELMA_LEXICON_NETS")?.let(::File)?.takeIf { it.isDirectory } ?: return
        val words = mapOf(
            "de" to listOf("Haus", "gehen", "alt", "ich", "sein"), "ru" to listOf("дом", "читать", "новый"),
            "es" to listOf("casa", "hablar", "nuevo"), "fr" to listOf("maison", "parler", "nouveau"),
            "it" to listOf("parlare"), "pl" to listOf("dom", "czytać", "nowy"), "ar" to listOf("كتب", "كتاب", "كبير"),
        )
        val out = StringBuilder()
        val problems = mutableListOf<String>()
        for ((code, list) in words) {
            val net = LemmaNet.parse(gunzipText(File(dir, "$code.json.gz").readBytes()))
            for (word in list) {
                val hit = net.lookup(word).firstOrNull { it.self } ?: net.lookup(word).first()
                val entry = net.lemma(hit.id) ?: continue
                val table = formsTable(entry.forms, entry.spelling, entry.pos)
                out.appendLine("== ${entry.id} (${entry.pos})")
                for (grid in table.grids) {
                    out.appendLine("  [${grid.title}] ${grid.columns.joinToString(" | ")}")
                    grid.rows.forEach { row -> out.appendLine("    ${row.label}: ${row.cells.joinToString(" | ") { it.joinToString(" · ").ifEmpty { "—" } }}") }
                }
                out.appendLine("  others: ${table.others.joinToString(" ") { it.form }}")
                if (table.grids.isEmpty()) problems += "${entry.id}: no table"
                if (entry.spelling !in table.grids.flatMap { g -> g.rows.flatMap { it.cells.flatten() } }) problems += "${entry.id}: no headword"
            }
        }
        File(System.getProperty("java.io.tmpdir"), "kelma-forms-tables.txt").writeText(out.toString())
        assertTrue(problems.isEmpty(), problems.joinToString("; "))
    }
}
