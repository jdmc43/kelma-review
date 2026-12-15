package tech.kelma.app.words

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import tech.kelma.db.KelmaDatabase

private val StoreJson = Json { ignoreUnknownKeys = true; explicitNulls = false }

/** One of this device's word operations waiting for KelmaSync. */
internal data class PendingWordOperation(val id: String, val language: String, val operation: WordOperation)

/**
 * A learner's words on this device (Words.sq): KelmaSync's rows per language as last pulled, with this device's
 * operations applied in order until a pull shows them, by the same rules as KelmaSync ([WordTables]). Every
 * write runs in a transaction; callers run it off the UI thread.
 */
internal class WordStore(private val database: KelmaDatabase) {
    private val queries = database.wordsQueries

    /** KelmaSync's rows for a language, as last pulled. */
    fun synced(language: String): WordData = WordData(
        marks = queries.selectSyncWordMarks(language) { lemma, state, at -> WordMark(lemma, state, at) }.executeAsList(),
        links = queries.selectSyncWordLinks(language) { lemma, note, how, at -> WordLink(lemma, note, how, at) }.executeAsList(),
        forms = queries.selectSyncWordForms(language) { form, lemma, action -> WordFormCorrection(form, lemma, action) }.executeAsList(),
        userLemmas = queries.selectSyncUserLemmas(language) { lemma, headword, pos, forms ->
            UserLemma(lemma, headword, pos, StoreJson.decodeFromString(ListSerializer(String.serializer()), forms))
        }.executeAsList(),
        meanings = queries.selectSyncWordMeanings(language) { lemma, meaning, source -> WordMeaning(lemma, meaning, source) }.executeAsList(),
    )

    /** The words in force for a language: KelmaSync's rows with this device's operations applied (no cards). */
    fun effective(language: String): WordData {
        val tables = WordTables(synced(language))
        operations(language).forEach { tables.apply(it) }
        return tables.data()
    }

    private fun operations(language: String): List<WordOperation> =
        queries.selectLocalWordOperations(language) { _, body, _ -> StoreJson.decodeFromString(WordOperation.serializer(), body) }
            .executeAsList()

    /** Records operations (each with its own UUID; recording one again changes nothing). */
    fun record(operations: List<WordOperation>, nowMillis: Long) = database.transaction {
        operations.forEach { op ->
            require(op.error().isEmpty()) { op.error() }
            queries.insertLocalWordOperation(op.id, op.language, StoreJson.encodeToString(WordOperation.serializer(), op), nowMillis)
        }
    }

    fun pending(): List<PendingWordOperation> = queries.selectPendingLocalWordOperations { id, language, body ->
        PendingWordOperation(id, language, StoreJson.decodeFromString(WordOperation.serializer(), body))
    }.executeAsList()

    /** KelmaSync answered: applied or duplicate ones wait for the pull that shows them; refused ones go. */
    fun uploaded(accepted: Collection<String>, refused: Collection<String>) = database.transaction {
        accepted.forEach(queries::markLocalWordOperationUploaded)
        refused.forEach(queries::deleteLocalWordOperation)
    }

    fun cursor(language: String): String? = queries.selectWordCursor(language).executeAsOneOrNull()

    fun cursors(): Map<String, String> = queries.selectWordCursors { language, cursor -> language to cursor }.executeAsList().toMap()

    /**
     * A pull for a language: a snapshot ([since] null) replaces its rows, changes replace or remove theirs (a
     * deleted note's links go too); the operations this device uploaded before it are shown by it, so they go.
     */
    fun applyPulled(language: String, pulled: WordDataResponse, snapshot: Boolean) = database.transaction {
        if (snapshot) queries.clearSyncWordsOfLanguage(language)
        pulled.marks.forEach { row ->
            if (row.deleted) queries.deleteSyncWordMark(language, row.lemma) else queries.upsertSyncWordMark(language, row.lemma, row.state, row.at)
        }
        pulled.links.forEach { row ->
            if (row.deleted) {
                queries.deleteSyncWordLink(language, row.lemma, row.note)
            } else {
                queries.upsertSyncWordLink(language, row.lemma, row.note, row.how, row.at)
            }
        }
        pulled.removedNotes.forEach { queries.deleteSyncWordLinksOfNote(language, it) }
        pulled.forms.forEach { row ->
            if (row.deleted) queries.deleteSyncWordForm(language, row.form, row.lemma) else queries.upsertSyncWordForm(language, row.form, row.lemma, row.action)
        }
        pulled.userLemmas.forEach { row ->
            if (row.deleted) {
                queries.deleteSyncUserLemma(language, row.lemma)
            } else {
                val forms = StoreJson.encodeToString(ListSerializer(String.serializer()), row.forms)
                queries.upsertSyncUserLemma(language, row.lemma, row.headword, row.pos, forms)
            }
        }
        pulled.meanings.forEach { row ->
            if (row.deleted) queries.deleteSyncWordMeaning(language, row.lemma) else queries.upsertSyncWordMeaning(language, row.lemma, row.meaning, row.source)
        }
        if (pulled.serverTime.isNotEmpty()) queries.upsertWordCursor(language, pulled.serverTime)
        queries.deleteUploadedLocalWordOperations(language)
    }

    /** The languages added on this device (before they have words). */
    fun addedLanguages(): List<String> = queries.selectWordLanguages().executeAsList()

    fun addLanguage(language: String, nowMillis: Long) = queries.insertWordLanguage(language, nowMillis)

    fun removeLanguage(language: String) = queries.deleteWordLanguage(language)

    /** Redownload: KelmaSync's rows and cursors go; this device's operations and languages stay. */
    fun clearDownloaded() = queries.clearSyncWords()

    /** Another account, or this account's data deleted: everything goes. */
    fun clear() = database.transaction {
        queries.clearSyncWords()
        queries.clearLocalWordOperations()
        queries.clearWordLanguages()
    }
}
