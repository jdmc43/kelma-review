package tech.kelma.app

import tech.kelma.app.words.WordData
import tech.kelma.app.words.WordOperation
import tech.kelma.app.words.WordOperationResult
import tech.kelma.plugin.KelmaUserLemma
import tech.kelma.plugin.KelmaWordCard
import tech.kelma.plugin.KelmaWordForm
import tech.kelma.plugin.KelmaWordLink
import tech.kelma.plugin.KelmaWordMark
import tech.kelma.plugin.KelmaWordMeaning
import tech.kelma.plugin.KelmaWordOperation
import tech.kelma.plugin.KelmaWordResult
import tech.kelma.plugin.KelmaWords

/** The plugin API's words (public DTOs) from and to the app's word model (WordData, WordOperation). */
internal fun WordData.toKelma(language: String) = KelmaWords(
    language = language,
    marks = marks.map { KelmaWordMark(it.lemma, it.state, it.at) },
    links = links.map { KelmaWordLink(it.lemma, it.note, it.how, it.at) },
    forms = forms.map { KelmaWordForm(it.form, it.lemma, it.action) },
    userLemmas = userLemmas.map { KelmaUserLemma(it.lemma, it.headword, it.pos, it.forms) },
    meanings = meanings.map { KelmaWordMeaning(it.lemma, it.meaning, it.source) },
    cards = cards.map { KelmaWordCard(it.note, it.card, it.ord, it.phase, it.scheduledDays, it.suspended, it.lastReview) },
)

internal fun KelmaWordOperation.toWordOperation() = WordOperation(
    id = id, op = op, language = language, lemma = lemma, state = state, at = atMillis, note = noteGuid, how = how,
    form = form, headword = headword, pos = pos, forms = forms, meaning = meaning, source = source,
)

internal fun WordOperationResult.toKelma() = KelmaWordResult(id, recorded = applied, error = error)
