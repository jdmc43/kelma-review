package tech.kelma.app.words

import tech.kelma.app.normalizeNfc

// Kelma's Arabic rules (@kelma/words' known-word-keys.js, kept identical with Kelma's other apps): a word with
// clitics is a form of a word, never a word of its own making. See that file for the full reasoning.

private val Prefixes = listOf("وبال", "فبال", "وال", "فال", "بال", "كال", "ولل", "فلل", "لل", "ال", "وب", "فب", "ول", "فل", "و", "ف", "ب", "ل", "ك")
private val Suffixes = listOf("كما", "هما", "ها", "هم", "كم", "نا", "ني", "ه", "ك", "ي", "و", "ش")
private val ShortStop = setOf("لي", "له", "لك", "لا", "ان", "ما", "من", "هم", "هو", "هي", "ها", "كم", "في", "لو", "يا", "ني", "نا", "ذي", "مع", "او", "عن")
private val AfterConjunction = setOf("من", "ما", "هي", "هو", "مع", "كل", "عن", "في", "لا", "لن", "ان", "او", "لو", "شي", "نص")
private val BeforeEnding = setOf("كل", "عن", "من", "في", "مع")
private val Whole = setOf(
    "هناك", "هنالك", "فيلم", "فلم", "فكره", "بطاقه", "بطوله", "لعنه", "لدي", "لديك", "لديه", "لديها", "لدينا", "لديكم",
    "لديهم", "كلاهما", "كلام", "فعلا", "لحظه", "علاش", "علاه",
)
private val God = Regex("^[وفبت]?ا?لله(م?)$")
private val DarijaPresent = Regex("^ك[يتناأإ]")
private val ConjunctionOnly = Regex("^[وف]$")

private fun adjectiveLike(stem: String): Boolean = (stem.length >= 3 && stem.endsWith("ي")) ||
    (stem.length >= 4 && stem.startsWith("م")) ||
    (stem.length == 4 && stem[2] == 'ي') ||
    (stem.length >= 5 && stem.endsWith("ان"))

private fun articled(prefix: String): Boolean = "ال" in prefix || "لل" in prefix

/** A word's possible bases, the closest first: itself (as [arabicKey]), then without clitics, longer first. */
internal fun arabicBases(word: String): List<String> {
    val plain = stripArabicMarks(normalizeNfc(word)).trim()
    val key = arabicKey(plain)
    if (key.isEmpty()) return emptyList()
    God.find(key)?.let { match -> return listOf(key, "الله${match.groupValues[1]}").distinct() }
    val out = mutableListOf(key)
    fun add(base: String, least: Int = 3) {
        if (base.length >= least && base !in out) out += base
    }
    fun addEnding(base: String, suffix: String) {
        if (suffix == "ني" && base.endsWith("ا") && base.length > 3) return
        if (base.length >= 3 && base.endsWith("ا") && suffix != "ي") add(base.dropLast(1) + "ي")
        add(base, if (base in BeforeEnding) 2 else 3)
        if (base.length >= 3 && base.endsWith("ت")) add(base.dropLast(1) + "ه")
    }
    var prefixes = if (key in Whole) emptyList() else Prefixes.filter { prefix ->
        plain.startsWith(prefix) && (prefix != "ك" || DarijaPresent.containsMatchIn(plain))
    }
    prefixes.firstOrNull { key.drop(it.length) in Whole }?.let { wholeAt ->
        prefixes = prefixes.filter { it.length <= wholeAt.length }
    }
    val fronts = listOf(key) + prefixes.map { key.drop(it.length) }
    prefixes.forEachIndexed { index, prefix ->
        val front = fronts[index + 1]
        if (articled(prefix)) {
            if (front.length >= 3 || (front.length == 2 && front !in ShortStop)) add(front, 2)
        } else if (front.length >= 3 || front in AfterConjunction) {
            add(front, if (ConjunctionOnly.matches(prefix)) 2 else 3)
        }
    }
    if (key.startsWith("ما") && key.endsWith("ش")) add(key.substring(2, key.length - 1))
    val definite = prefixes.any(::articled) || plain.startsWith("ال")
    val feminineOnly = definite || plain.endsWith("ة")
    val stems = if (fronts.any { it in Whole }) emptyList() else fronts
    for (front in stems) {
        val stem = if (front.startsWith("ال")) front.drop(2) else front
        if (feminineOnly) {
            if (front.endsWith("ه") && adjectiveLike(stem.dropLast(1))) add(front.dropLast(1))
            continue
        }
        for (suffix in Suffixes) if (front.endsWith(suffix)) addEnding(front.dropLast(suffix.length), suffix)
    }
    return listOf(key) + out.drop(1).sortedByDescending { it.length }
}
