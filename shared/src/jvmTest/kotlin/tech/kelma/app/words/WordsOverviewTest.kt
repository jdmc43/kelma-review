package tech.kelma.app.words

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Words view's model: the learner's words, filters, search by any form, coverage, next to learn, forms. */
class WordsOverviewTest {
    // Frequencies add up to 1000: ich 400, sein 300, gehen 150, Haus 100, Katze 40, blicken 10.
    private val net = LemmaNet.parse(
        """{"language":"de","rules":{},"tags":["","dative plural","plural","nominative singular","genitive singular","dative singular","accusative singular","nominative plural","genitive plural","accusative plural","first-person present singular","third-person present singular","first-person past singular","third-person past singular","first-person present plural","diminutive"],"names":["john"],
           "lemmas":[["ich","pron",400,[],"w"],["sein","verb",300,[["bin",[10]],["ist",[11]],["war",[12,13]],["sind",[14]]],"w"],
                     ["gehen","verb",150,[["gehe",[10]],["geht",[11]],["ging",[12,13]]],"w"],
                     ["Haus","noun",100,[["Haus",[3,5,6]],["Hauses",[4]],["Häuser",[7,8,9]],["Häusern",[1]]],"w"],
                     ["Katze","noun",40,[["Katzen",[2]]],"w"],["blicken","verb",10,[],"w"]]}""",
    )

    private val data = WordData(
        marks = listOf(WordMark("de:ich", "stable", 1), WordMark("de:Katze", "ignored", 2), WordMark("user:de:moin", "inreview", 3)),
        links = listOf(WordLink("de:Haus", "n1", "card-maker", 4)),
        userLemmas = listOf(UserLemma("user:de:moin", "moin")),
        meanings = listOf(WordMeaning("de:Haus", "house", "you")),
        cards = listOf(WordCard("n1", 1, phase = "review", scheduledDays = 5, lastReview = 10)),
    )

    @Test
    fun theLearnersWordsWithTheirStagesRanksAndMeanings() {
        val overview = wordsOverview("de", net, data)
        val rows = overview.byId
        assertEquals(setOf("de:ich", "de:Katze", "user:de:moin", "de:Haus"), rows.keys)
        assertEquals(WordStage.Memorizing, rows.getValue("de:Haus").stage)
        assertEquals(StateSource.Cards, rows.getValue("de:Haus").from)
        assertEquals("house", rows.getValue("de:Haus").meaning)
        assertEquals(4, rows.getValue("de:Haus").rank)
        assertEquals(0, rows.getValue("user:de:moin").rank, "their own word: not in the lexicon")
        assertEquals("moin", rows.getValue("user:de:moin").headword)
        assertEquals(3, overview.count(WordFilter.All), "ignored words aren't counted among all")
        assertEquals(1, overview.count(WordFilter.Ignored))
        assertEquals(2, overview.count(WordFilter.WithoutCard), "ich and moin have no card")
        assertEquals(2, overview.count(WordFilter.Marked))
    }

    @Test
    fun coverageCountsKnownWordsByFrequencyAndSaysHowManyMakeTheNextPercent() {
        val overview = wordsOverview("de", net, data)
        // Known: ich 400 + Katze (ignored) 40 + Haus (memorizing) 100 = 540 of 1000 → 54%; sein (300) makes it 84 ≥ 55.
        assertEquals(WordCoverage(54, 55, 1, 0.54), overview.coverage)
        assertEquals("54%", overview.coverage?.label)
        assertEquals("0.4%", WordCoverage(0, 1, 30, 0.0042).label)
        assertEquals("3%", WordCoverage(3, 4, 30, 0.03).label)
        assertEquals(listOf("de:sein", "de:gehen", "de:blicken"), overview.nextToLearn.map { it.id })
    }

    @Test
    fun aSearchFindsAWordByAnyFormAndFiltersAndSortsShow() {
        val overview = wordsOverview("de", net, data)
        assertEquals(listOf("de:Haus"), overview.visible(WordFilter.All, WordSort.Common, "Häusern", net).map { it.id })
        assertEquals(listOf("de:Haus"), overview.visible(WordFilter.All, WordSort.Common, "hou", net).map { it.id }, "by meaning")
        assertEquals(listOf("de:ich", "de:Haus", "user:de:moin"), overview.visible(WordFilter.All, WordSort.Common, "", net).map { it.id })
        assertEquals(listOf("de:Katze"), overview.visible(WordFilter.Ignored, WordSort.Common, "", net).map { it.id })
        assertEquals(listOf("de:Haus", "user:de:moin", "de:ich"), overview.visible(WordFilter.All, WordSort.Recent, "", net).map { it.id })
        assertEquals(listOf("de:Haus", "de:ich", "user:de:moin"), overview.visible(WordFilter.All, WordSort.Alphabetical, "", net).map { it.id })
    }

    @Test
    fun aNounsFormsAsCasesByNumberAndAVerbsAsPersonsByTense() {
        val haus = net.lemma("de:Haus")!!.let { formsTable(it.forms, it.spelling, it.pos) }
        val table = haus.grids.single()
        assertEquals(listOf("Singular", "Plural"), table.columns)
        assertEquals(listOf("Nominative", "Accusative", "Genitive", "Dative"), table.rows.map { it.label })
        assertEquals(listOf(listOf("Haus"), listOf("Häuser")), table.rows.first().cells)
        assertEquals(listOf(listOf("Haus"), listOf("Häusern")), table.rows.last().cells)
        assertTrue(haus.others.isEmpty())
        val sein = net.lemma("de:sein")!!.let { formsTable(it.forms, it.spelling, it.pos) }
        assertEquals(listOf("Present", "Past"), sein.grids.first().columns)
        assertEquals("1st sg.", sein.grids.first().rows.first().label)
        assertEquals(listOf(listOf("bin"), listOf("war")), sein.grids.first().rows.first().cells)
        val katze = net.lemma("de:Katze")!!.let { formsTable(it.forms, it.spelling, it.pos) }
        assertEquals(listOf("Singular", "Plural"), katze.grids.single().columns)
        assertEquals(listOf(listOf("Katze"), listOf("Katzen")), katze.grids.single().rows.single().cells, "the headword in its cell")
    }

    @Test
    fun aWordsDetailItsNotesAndWhatAPlainArabicSpellingCanAlsoBe() {
        val overview = wordsOverview("de", net, data)
        val notes = NoteLookup { guid ->
            if (guid == "n1") Triple("Haus", "house", "Deutsch") to listOf(WordNoteCard(0, WordStage.Memorizing, false, 99)) else null
        }
        val detail = wordDetail(overview.byId.getValue("de:Haus"), net, data, notes)
        assertEquals(listOf("Haus → house"), detail.notes.map { "${it.front} → ${it.back}" })
        assertEquals("card-maker", detail.notes.single().how)
        val ar = LemmaNet.parse(
            """{"language":"ar","rules":{"arabic":true},"tags":[""],"lemmas":[["علم","verb",60,[],"w","عَلِمَ"],["علم","verb",40,[],"w","عَلَّمَ"],["علم","noun",30,[],"w","عِلْم"]]}""",
        )
        val arData = WordData(marks = listOf(WordMark("ar:عَلَّمَ", "stable", 1)))
        val teach = wordsOverview("ar", ar, arData).byId.getValue("ar:عَلَّمَ")
        assertEquals(setOf("ar:عَلِمَ", "ar:عِلْم"), wordDetail(teach, ar, arData, NoteLookup { null }).plainAlso.map { it.id }.toSet())
    }
}
