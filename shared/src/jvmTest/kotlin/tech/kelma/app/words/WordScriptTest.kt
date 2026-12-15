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

    @Test
    fun languagesReadFromTheirDictionaries() {
        // Chinese, Japanese, Hebrew…: the net's readings (@kelma/words reading.test.mjs, the same nets).
        val chinese = LemmaNet.parse(
            """{"language":"zh","rules":{"unspaced":true},"tags":["","traditional"],
               "lemmas":[["我们","",500,[["我們",[1]]],"c"]],"roman":{"我们":"wǒmen","我們":"wǒmen"}}""",
        )
        assertEquals("wǒmen", chinese.romanOf("我們"))
        assertEquals(ShownText("我们", "wǒmen"), WordDisplay("zh", WordScript.Hybrid, chinese).headword("zh:我们", "我们"))
        val entry = checkNotNull(chinese.lemma("zh:我们"))
        assertEquals("wǒmen", romanizationsOf(entry.spelling, entry.forms, "zh", chinese).of("我們"))
        // Japanese kana by the rules where the net has no reading.
        val japanese = LemmaNet.parse("""{"language":"ja","rules":{"unspaced":true},"tags":[""],"lemmas":[["私","pron",9,[],"w"]],"roman":{"私":"watashi"}}""")
        assertEquals(ShownText("watashi"), WordDisplay("ja", WordScript.Romanized, japanese).headword("ja:私", "私"))
        assertEquals("taberu", romanizationsOf("たべる", emptyList(), "ja", japanese).headword)
        // Hebrew without its points, Persian with Arabic's letters: found by their keys.
        val hebrew = LemmaNet.parse("""{"language":"he","rules":{"marks":true},"tags":[""],"lemmas":[["כלב","noun",9,[["כְּלָבִים",[0]]],"w"]],"roman":{"כלב":"kélev","כלבים":"klavím"}}""")
        assertEquals("klavím", hebrew.romanOf("כְּלָבִים"))
        val persian = LemmaNet.parse("""{"language":"fa","rules":{"persian":true},"tags":[""],"lemmas":[["نمی","particle",9,[],"w"]],"roman":{"نمی":"nemi"}}""")
        assertEquals("nemi", persian.romanOf("نمي"))
        assertEquals("نمیخواهم", wordKey("نمي\u200cخواهم", LexiconRules(persian = true)))
        // A rule language (Korean) needs no net.
        assertEquals(true, WordDisplay("ko", WordScript.Hybrid, null).romanizes)
        assertEquals(ShownText("서울", "seoul"), WordDisplay("ko", WordScript.Hybrid, null).headword("user:ko:서울", "서울"))
    }
}
