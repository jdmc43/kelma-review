package tech.kelma.app.words

import kotlinx.serialization.Serializable

/** Listed in KelmaSync's manifest when it keeps word tables (the /v2/words endpoints). */
internal const val WordsSyncCapability = "words_v1"

/** KelmaSync's limit per POST /v2/words/ops. */
internal const val MaximumWordOperationsPerRequest = 1000

@Serializable
internal data class WordOperationResult(val id: String, val applied: Boolean = false, val duplicate: Boolean = false, val error: String = "")

@Serializable
internal data class WordOperationsResponse(val serverTime: String = "", val results: List<WordOperationResult> = emptyList())

@Serializable
internal data class WordLanguageCount(val language: String, val lemmas: Long = 0)

@Serializable
internal data class WordLanguagesResponse(val languages: List<WordLanguageCount> = emptyList())

/** KelmaSync's word endpoints (KelmaSyncClient implements them; tests give their own). */
internal interface WordSyncApi {
    suspend fun wordData(token: String, language: String, since: String?): WordDataResponse
    suspend fun wordOperations(token: String, operations: List<WordOperation>): WordOperationsResponse
    suspend fun wordLanguages(token: String): WordLanguagesResponse
}

/** What a words sync did, for the sync log. */
internal data class WordSyncReport(val uploaded: Int = 0, val refused: List<String> = emptyList(), val languages: List<String> = emptyList())

/**
 * Sends this device's word operations, then pulls each language's words (a snapshot the first time, then what
 * changed since its cursor): the languages KelmaSync has words in, those pulled before, and those added here.
 * Servers without [WordsSyncCapability] are skipped (the operations wait). Returns null when skipped.
 */
internal suspend fun syncWords(api: WordSyncApi, store: WordStore, token: String, capabilities: Set<String>): WordSyncReport? {
    if (WordsSyncCapability !in capabilities) return null
    var uploaded = 0
    val refused = mutableListOf<String>()
    store.pending().chunked(MaximumWordOperationsPerRequest).forEach { chunk ->
        val answer = api.wordOperations(token, chunk.map { it.operation })
        val byId = answer.results.associateBy { it.id }
        val accepted = chunk.filter { byId[it.id]?.error.isNullOrEmpty() && byId[it.id] != null }.map { it.id }
        val failed = chunk.filter { byId[it.id]?.error?.isNotEmpty() == true }
        if (accepted.size + failed.size != chunk.size) throw IllegalStateException("KelmaSync did not answer every word operation")
        store.uploaded(accepted, failed.map { it.id })
        uploaded += accepted.size
        // (The log names the kind of change and why, not the learner's words.)
        refused += failed.map { "${it.operation.op}: ${byId[it.id]?.error}" }
    }
    val languages = (api.wordLanguages(token).languages.map { it.language } + store.cursors().keys + store.addedLanguages()).distinct()
    languages.forEach { language ->
        val since = store.cursor(language)
        store.applyPulled(language, api.wordData(token, language, since), snapshot = since == null)
    }
    return WordSyncReport(uploaded, refused, languages)
}
