package tech.kelma.app.words

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The lexicon net's rules (@kelma/words' tests/net.test.mjs, ported). */
class LemmaNetTest {
    private fun net(language: String, lemmas: String, extra: String = "", rules: String = "{}", tags: String = "[\"\",\"dative plural\",\"plural\",\"past\",\"imperative\"]") =
        LemmaNet.parse("""{"format":"kelma-lemma-net","version":1,"language":"$language","rules":$rules,"tags":$tags,"lemmas":$lemmas$extra}""")

    @Test
    fun wordKeysFollowKelma() {
        assertEquals("häusern", wordKey("Häusern"))
        assertEquals("المفضله", wordKey("المُفَضَّلة", LexiconRules(arabic = true)))
        assertEquals("انا", wordKey("أنا", LexiconRules(arabic = true)))
        assertEquals("собака", wordKey("соба́ка", LexiconRules(stress = true)))
        assertEquals("aujourd'hui", wordKey("aujourd’hui"))
        assertEquals("știu", wordKey("ştiu", LexiconRules(romanian = true)))
        assertEquals("asa", foldKey("așa"))
    }

    @Test
    fun aFormFindsItsLemmaWithItsTagsAndTheWordItselfComesFirst() {
        val de = net("de", """[["Haus","noun",900,[["Häusern",[1]],["Häuser",[2]]],"w"],["hausen","verb",100,[["haus",[4]]],"w"]]""")
        val hit = de.lookup("häusern").first()
        assertEquals("Haus", hit.lemma)
        assertEquals(listOf("dative plural"), hit.tags)
        assertEquals(0.97, hit.confidence)
        val both = de.lookup("Haus")
        assertEquals(listOf("Haus", "hausen"), both.map { it.lemma })
        assertTrue(both[0].self && both[0].confidence > both[1].confidence)
        assertEquals(listOf("Häusern", "Häuser"), de.formsOf("Haus").map { it.form })
        assertEquals(emptyList(), de.lookup("Katze"))
        assertEquals("de:Haus", de.byFrequency().first().id)
        assertEquals(1, de.lemma("de:Haus")?.rank)
        assertEquals(2, de.lemma("de:hausen")?.rank)
    }

    @Test
    fun aLinksSourceSetsItsConfidence() {
        val da = net("da", """[["flot","adj",50,[["flotte",[2],"a"]],"a"]]""")
        assertEquals(0.9, da.lookup("flotte").first().confidence)
    }

    @Test
    fun fallbacks() {
        val ru = net("ru", """[["ёж","noun",5,[],"w"]]""", rules = """{"stress":true}""", tags = "[\"\"]")
        assertEquals("", ru.lookup("ёж").first().via)
        val ro = net("ro", """[["așa","adv",5,[],"w"],["avea","verb",5,[["a",[0]]],"w"],["se","pron",5,[],"w"]]""", rules = """{"romanian":true,"fold":true}""", tags = "[\"\"]")
        assertEquals("așa", ro.lookup("asa").first().lemma)
        assertEquals("folded", ro.lookup("asa").first().via)
        assertTrue(ro.lookup("asa").first().confidence < 0.97)
        val ar = net("ar", """[["كتاب","noun",5,[],"w"]]""", rules = """{"arabic":true}""", tags = "[\"\"]")
        val clitic = ar.lookup("والكتاب").first()
        assertEquals("كتاب", clitic.lemma)
        assertEquals("clitics", clitic.via)
    }

    @Test
    fun aDialectFallsBackOnItsBaseLanguage() {
        val ary = net("ary", """[["شرب","verb",50,[["شربت",[1],"ad"]],"ad"]]""", extra = ""","base":{"language":"ar","confidence":0.6}""", rules = """{"arabic":true}""", tags = "[\"\",\"past\"]")
        val ar = net("ar", """[["سيارة","noun",50,[["سيارات",[0]]],"w"],["شرب","verb",50,[],"w"]]""", rules = """{"arabic":true}""", tags = "[\"\"]")
        val lexicon = BasedNet(ary, ar)
        val own = lexicon.lookup("شربت")
        assertEquals("ary", own.first().from)
        assertEquals(1, own.size)
        val fallback = lexicon.lookup("سيارات").first()
        assertEquals("سيارة", fallback.lemma)
        assertEquals("ar", fallback.from)
        assertEquals(roundConfidence(0.97 * 0.6), fallback.confidence)
        assertEquals("", lexicon.lemmaOf("nothing"))
    }

    @Test
    fun arabicSpellings() {
        assertEquals(SpellingComparison.Conflict, compareSpellings("عَلِمَ", "عَلَّمَ"))
        assertEquals(SpellingComparison.Conflict, compareSpellings("أَنْ", "أَنَّ"))
        assertEquals(SpellingComparison.Conflict, compareSpellings("إن", "أَنْ"))
        assertEquals(SpellingComparison.Exact, compareSpellings("كِتَابٌ", "كِتَاب"))
        assertEquals(SpellingComparison.Plain, compareSpellings("شرب", "شَرِبَ"))
        assertEquals(SpellingComparison.Compatible, compareSpellings("شَرَّبَ", "شرّب"))
        assertEquals(SpellingComparison.Different, compareSpellings("كتب", "شرب"))
    }

    @Test
    fun arabicHomographsAreSeparateLemmasAndAnAnnotatedWordPicksItsOwn() {
        val ar = net(
            "ar",
            """[["علم","verb",60,[["عَلِمْتُ",[1]]],"w","عَلِمَ"],["علم","verb",40,[["عَلَّمْتُ",[1]]],"w","عَلَّمَ"],["علم","noun",30,[["عُلُوم",[0]]],"w","عِلْم"]]""",
            rules = """{"arabic":true}""",
            tags = "[\"\",\"past\"]",
        )
        val plain = ar.lookup("علم")
        assertEquals(3, plain.size)
        assertTrue(plain.all { it.marks == "plain" && it.confidence < 0.6 })
        val teach = ar.lookup("عَلَّمَ")
        assertEquals("عَلَّمَ", teach.first().lemmaSpelling)
        assertEquals("exact", teach.first().marks)
        assertEquals(0.97, teach.first().confidence)
        assertEquals(1, teach.size)
        assertEquals("عِلْم", ar.lookup("عِلْمٌ").first().lemmaSpelling)
        assertEquals("عَلَّمَ", ar.lookup("عَلَّمْتُ").first().lemmaSpelling)
        assertEquals(false, ar.sameWord("عَلِمَ", "عَلَّمَ").same)
        assertEquals(true, ar.sameWord("عِلْمٌ", "عِلْم").same)
        val plainVsMarked = ar.sameWord("علم", "عَلَّمَ")
        assertNull(plainVsMarked.same)
        assertTrue(plainVsMarked.confidence > 0 && plainVsMarked.confidence < 0.95)
        assertEquals(false, ar.sameWord("علم", "كتب").same)
    }

    @Test
    fun lineWordsKeepApostrophesAndHyphensInsideWords() {
        assertEquals(listOf("aujourd'hui", "s-a", "peut-être"), lineWords("aujourd'hui, s-a 12 peut-être!").map { it.text })
        assertEquals(listOf(LineWord("Haus", 4, 8)), lineWords("Das-Haus".drop(0).let { "Das Haus" }).drop(1))
        assertEquals(listOf("كَتَبَ"), lineWords("كَتَبَ.").map { it.text })
    }
}
