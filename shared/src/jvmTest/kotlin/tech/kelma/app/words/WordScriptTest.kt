package tech.kelma.app.words

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Words in a language written in another script: Original, Hybrid, Romanized only; search by romanization. */
class WordScriptTest {
    private val russian = LemmaNet.parse(
        """{"language":"ru","rules":{"stress":true},"tags":["","first-person present singular","genitive singular"],
           "lemmas":[["читать","verb",500,[["чита́ю",[1]]],"w"],["дом","noun",400,[["до́ма",[2]]],"w"]]}""",
    )
    private val darija = LemmaNet.parse(
        """{"language":"ary","rules":{"arabic":true},"tags":["","latin","past first-person singular latin","past first-person singular"],
           "lemmas":[["كلا","verb",300,[["kla",[1]],["klit",[2]],["كليت",[3]]],"w","كْلَا"]]}""",
    )

    @Test
    fun theThreeWaysAWordIsShown() {
        val original = WordDisplay("ru", WordScript.Original, russian)
        val hybrid = WordDisplay("ru", WordScript.Hybrid, russian)
        val romanized = WordDisplay("ru", WordScript.Romanized, russian)
        assertEquals(ShownText("читать"), original.headword("ru:читать", "читать"))
        assertEquals(ShownText("читать", "chitatʹ"), hybrid.headword("ru:читать", "читать"))
        assertEquals(ShownText("chitatʹ"), romanized.headword("ru:читать", "читать"))
        // An Arabic word written without its vowels has no romanization: as written either way.
        assertEquals(ShownText("كتاب"), WordDisplay("ar", WordScript.Romanized, null).headword("user:ar:كتاب", "كتاب"))
        // A Latin-script language has no setting.
        val german = WordDisplay("de", WordScript.Hybrid, null)
        assertEquals(false, german.romanizes)
        assertEquals(ShownText("Haus"), german.headword("de:Haus", "Haus"))
    }

    @Test
    fun darijaTakesTheDatasetsLatinSpellings() {
        val display = WordDisplay("ary", WordScript.Hybrid, darija)
        assertEquals(ShownText("كْلَا", "kla"), display.headword("ary:كْلَا", "كْلَا"))
        val entry = checkNotNull(darija.lemma("ary:كْلَا"))
        val romanized = romanizationsOf(entry.spelling, entry.forms, "ary")
        assertEquals("klit", romanized.of("كليت"))
        // The Latin spellings are romanizations, not forms in the table or apart.
        val table = formsTable(entry.forms, entry.spelling, entry.pos)
        assertTrue(table.others.none { it.form == "klit" || it.form == "kla" })
        assertTrue(table.grids.none { grid -> grid.rows.any { row -> row.cells.flatten().any { it == "klit" } } })
    }

    @Test
    fun aSearchFindsAWordByItsRomanization() {
        val display = WordDisplay("ru", WordScript.Original, russian)
        val overview = wordsOverview(
            "ru",
            russian,
            WordData(marks = listOf(WordMark("ru:читать", "stable", 1), WordMark("ru:дом", "inreview", 2))),
        )
        val romanOf = { row: WordRow -> display.headwordRoman(row.id, row.headword) }
        assertEquals(listOf("ru:читать"), overview.visible(WordFilter.All, WordSort.Common, "chitat", russian, romanOf).map { it.id })
        assertEquals(listOf("ru:дом"), overview.visible(WordFilter.All, WordSort.Common, "Dom", russian, romanOf).map { it.id })
        assertEquals("kitab", foldRoman("kitāb"))
        assertEquals("ashshams", foldRoman("ash-shams"))
    }
}
