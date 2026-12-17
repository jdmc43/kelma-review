package tech.kelma.app

import tech.kelma.app.words.HardCardWords
import tech.kelma.app.words.foldKey
import tech.kelma.app.words.glosses
import tech.kelma.app.words.stripArabicMarks

/** Where the hard-card panel finds a note's lemmas (the learner's word lists), or null when none are known. */
class HardCardWordsSource internal constructor(internal val load: suspend (String) -> HardCardWords?) {
    companion object {
        val None = HardCardWordsSource { null }
    }
}

/** A card's answer side as text without its question repeated ({{FrontSide}} on the back). */
internal fun ReviewCard.answerText(): String {
    val answer = back.trim()
    val question = front.trim()
    return if (question.isNotEmpty() && answer.startsWith(question)) answer.removePrefix(question).trim() else answer
}

private fun folded(text: String): String =
    foldKey(stripArabicMarks(text).lowercase()).replace(Regex("[\\p{P}\\s]+"), " ").trim()

/**
 * Whether what the learner typed from memory is the answer: the whole answer, one of its meanings (a gloss), or one
 * of the card's lemmas, compared without case, accents or punctuation.
 */
internal fun recallMatches(typed: String, answer: String, lemmas: List<String> = emptyList()): Boolean {
    val attempt = folded(typed)
    if (attempt.isEmpty()) return false
    if (attempt == folded(answer)) return true
    if (glosses(answer).any { folded(it) == attempt }) return true
    return lemmas.any { folded(it) == attempt }
}

/** Field names a note type keeps a memory hint in (the hint replaces the field's text). */
private val HintFields = setOf("hint", "memory hint", "mnemonic", "mnemonics", "eselsbrücke")

/** Fields a hint is added to when the note type has no hint field: the answer side's, in this order. */
private val AnswerFields = listOf("back extra", "back", "answer", "meaning", "definition")

/**
 * A note's fields with the learner's memory [hint]: in its hint field when it has one, else added to its answer
 * side (Back Extra, Back…, else the second field, else the only one) as a line of its own.
 */
internal fun fieldsWithMemoryHint(names: List<String>, values: List<String>, hint: String): List<String> {
    val clean = hint.trim()
    if (clean.isEmpty() || values.isEmpty()) return values
    val escaped = clean.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    val lower = names.map { it.trim().lowercase() }
    lower.indexOfFirst { it in HintFields }.takeIf { it in values.indices }?.let { index ->
        return values.toMutableList().also { it[index] = escaped }
    }
    val index = AnswerFields.firstNotNullOfOrNull { name -> lower.indexOf(name).takeIf { it in values.indices } }
        ?: if (values.size > 1) 1 else 0
    val line = "<div class=\"kelma-hint\">Hint: $escaped</div>"
    return values.toMutableList().also { it[index] = if (it[index].isBlank()) line else it[index] + line }
}
