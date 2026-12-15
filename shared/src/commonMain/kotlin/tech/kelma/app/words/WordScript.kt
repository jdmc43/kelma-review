package tech.kelma.app.words

import tech.kelma.app.normalizeNfd

/** How Words shows a language written in another script than Latin (Russian, Greek, Arabic, Chinese…). */
internal enum class WordScript(val key: String, val label: String) {
    Original("original", "Original script"),
    Hybrid("hybrid", "Hybrid"),
    Romanized("romanized", "Romanized only"),
    ;

    companion object {
        fun fromKey(key: String?): WordScript = entries.firstOrNull { it.key == key } ?: Original
    }
}

/** A word as shown: its text and, Hybrid, its romanization with it. */
internal data class ShownText(val text: String, val roman: String? = null)

/**
 * Words' text in a language with its script setting: Original as written; Hybrid with its romanization; Romanized
 * only the romanization (the word as written when it has none: an Arabic word without its vowels). A lemma's
 * headword is romanized once (Darija: the Darija Open Dataset's Latin spelling first).
 */
internal class WordDisplay(val language: String, val script: WordScript, private val net: WordNet?) {
    /** Whether the language is written in another script (the setting applies). */
    val romanizes: Boolean = language in RomanLanguages
    private val active = romanizes && script != WordScript.Original
    private val headwords = mutableMapOf<String, String?>()

    fun show(text: String, roman: String?): ShownText = when {
        !active -> ShownText(text)
        script == WordScript.Romanized -> ShownText(roman ?: text)
        else -> ShownText(text, roman?.takeIf { it != text })
    }

    /** A lemma's headword romanized (null: the language isn't romanized, or the word has no vowels written). */
    fun headwordRoman(id: String, headword: String): String? {
        if (!romanizes) return null
        return headwords.getOrPut(id) {
            val entry = net?.lemma(id)
            val latin = if (language == "ary") entry?.forms?.filter { form -> form.tags.any { "latin" in it.split(' ') } } else null
            romanizationsOf(entry?.spelling ?: headword, latin.orEmpty(), language, net).headword
        }
    }

    fun headword(id: String, headword: String): ShownText = show(headword, if (active) headwordRoman(id, headword) else null)

    companion object {
        val Plain = WordDisplay("", WordScript.Original, null)
    }
}

/** A romanization for search: no accents, macrons or apostrophes, lower case (kitāb → kitab, Rossiya → rossiya). */
internal fun foldRoman(text: String): String =
    normalizeNfd(text).filter { !it.isCombiningMark() && it !in "ʹʺʾʿ'’-" }.lowercase()
