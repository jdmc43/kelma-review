package tech.kelma.app

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable
import tech.kelma.app.words.WordDataResponse
import tech.kelma.app.words.WordLanguagesResponse
import tech.kelma.app.words.WordOperation
import tech.kelma.app.words.WordOperationsResponse
import tech.kelma.app.words.WordSyncApi

@Serializable
private data class WordOperationsRequest(val operations: List<WordOperation>)

/** KelmaSync's word endpoints (API.md, "Words"; capability words_v1). */
internal class KelmaSyncWordApi(private val baseUrl: String, private val http: HttpClient) : WordSyncApi {
    override suspend fun wordData(token: String, language: String, since: String?): WordDataResponse {
        val response = http.get("$baseUrl/v2/words/data" + if (since == null) "" else "/changes") {
            bearerAuth(token)
            parameter("language", language)
            since?.let { parameter("since", it) }
        }
        ensure(response, "Words download failed")
        return response.body()
    }

    override suspend fun wordOperations(token: String, operations: List<WordOperation>): WordOperationsResponse {
        val response = http.post("$baseUrl/v2/words/ops") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(WordOperationsRequest(operations))
        }
        ensure(response, "Words upload failed")
        return response.body()
    }

    override suspend fun wordLanguages(token: String): WordLanguagesResponse {
        val response = http.get("$baseUrl/v2/words/languages") { bearerAuth(token) }
        ensure(response, "Word languages download failed")
        return response.body()
    }

    private suspend fun ensure(response: HttpResponse, fallback: String) {
        if (response.status.isSuccess()) return
        val error = runCatching { response.body<SyncError>() }.getOrNull()
        throw KelmaSyncException("$fallback (${response.status.value}): " + (error?.message?.ifBlank { error.error } ?: ""))
    }
}
