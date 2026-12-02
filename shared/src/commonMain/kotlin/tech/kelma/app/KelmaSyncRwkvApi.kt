package tech.kelma.app

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitFormWithBinaryData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

private const val SchedulerAlgorithmsHeader = "X-Kelma-Scheduler-Algorithms"

/** KelmaSync's bring-your-own RWKV model endpoints. */
internal class KelmaSyncRwkvApi(
    private val baseUrl: String,
    private val httpClient: HttpClient,
) {
    suspend fun status(token: String): RwkvModelStatus {
        val response = httpClient.get("$baseUrl/v2/rwkv") { bearerAuth(token) }
        ensure(response, "RWKV status download failed")
        return response.body()
    }

    /** Uploads the release zip; KelmaSync reads only the weights and JSON files in it. */
    suspend fun upload(token: String, document: InterchangeDocument, licenseAcknowledged: Boolean): RwkvModelStatus {
        require(licenseAcknowledged) { "Confirm that you are responsible for the weights' license" }
        require(isRwkvPackageFilename(document.filename)) { "Choose the model package (.zip) you downloaded" }
        require(document.bytes.size <= MaxRwkvPackageBytes) { "The model package is larger than 48 MB" }
        val response = httpClient.submitFormWithBinaryData(
            url = "$baseUrl/v2/rwkv/weights",
            formData = formData {
                append("license_acknowledged", "true")
                append(
                    "package",
                    document.bytes,
                    Headers.build {
                        append(HttpHeaders.ContentType, "application/zip")
                        append(HttpHeaders.ContentDisposition, "filename=\"${document.filename.safeHeaderValue()}\"")
                    },
                )
            },
        ) {
            method = HttpMethod.Put
            bearerAuth(token)
        }
        ensure(response, "Model upload failed")
        return response.body()
    }

    suspend fun delete(token: String): RwkvModelStatus {
        val response = httpClient.delete("$baseUrl/v2/rwkv/weights") { bearerAuth(token) }
        ensure(response, "Model removal failed")
        return response.body()
    }

    /**
     * Switches the account profile to RWKV (keeping its FSRS variant as the
     * fallback for interim intervals) or back to that FSRS variant, keeping
     * every other profile setting.
     */
    suspend fun setAlgorithm(token: String, useRwkv: Boolean) {
        val current = httpClient.get("$baseUrl/v2/scheduler-profile") {
            bearerAuth(token)
            // Read the account's real profile, not the FSRS view sync clients get.
            header(SchedulerAlgorithmsHeader, "fsrs-6,fsrs-7,rwkv")
        }
        ensure(current, "Scheduler profile download failed")
        val profile = current.body<JsonObject>()["profile"]?.jsonObject
            ?: throw KelmaSyncException("KelmaSync returned no scheduler profile")
        val candidate = switchedAlgorithmCandidate(profile, useRwkv, randomUuidString())
        val response = httpClient.put("$baseUrl/v2/scheduler-profile") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(candidate)
        }
        if (response.status == HttpStatusCode.Conflict) {
            throw KelmaSyncException("The scheduler profile changed on another device; sync and try again")
        }
        ensure(response, "Scheduler change failed")
    }

    private suspend fun ensure(response: HttpResponse, fallback: String) {
        if (response.status.isSuccess()) return
        if (response.status == HttpStatusCode.NotFound) {
            throw KelmaSyncException("This KelmaSync server does not support RWKV models yet")
        }
        val error = runCatching { response.body<SyncError>() }.getOrNull()
        throw KelmaSyncException(error?.message?.ifBlank { error.error } ?: fallback)
    }
}

private val candidateFields = listOf(
    "parameters", "parameter_source", "desired_retention", "retention_source", "maximum_interval",
    "learning_steps_seconds", "relearning_steps_seconds", "enable_short_term", "enable_fuzzing",
    "optimizer", "optimizer_version", "optimization_history_hash", "optimization_through_review_id",
    "quality_metrics",
)

/** A profile candidate that changes only the algorithm (pure, for tests). */
internal fun switchedAlgorithmCandidate(profile: JsonObject, useRwkv: Boolean, idempotencyKey: String): JsonObject =
    buildJsonObject {
        val version = profile["version"]?.jsonPrimitive?.longOrNull ?: 0L
        put("base_profile_version", JsonPrimitive(version))
        put("idempotency_key", JsonPrimitive(idempotencyKey))
        val current = profile["algorithm"]?.jsonPrimitive?.content.orEmpty()
        val fallback = profile["fallback_algorithm"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
            ?: current.takeIf { it == "fsrs-6" || it == "fsrs-7" }
            ?: "fsrs-6"
        if (useRwkv) {
            put("algorithm", JsonPrimitive("rwkv"))
            put("fallback_algorithm", JsonPrimitive(fallback))
        } else {
            // Leaving RWKV returns to the FSRS variant it fell back to.
            put("algorithm", JsonPrimitive(fallback))
        }
        candidateFields.forEach { field ->
            val value: JsonElement? = profile[field]
            if (value != null) put(field, value)
        }
    }

private fun String.safeHeaderValue(): String = filter { it.code in 0x20..0x7e && it != '"' && it != '\\' }
