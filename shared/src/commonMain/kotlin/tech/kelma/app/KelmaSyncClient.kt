package tech.kelma.app

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpResponseValidator
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.request
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

interface KelmaSyncService {
    suspend fun login(username: String, password: String): LoginResponse
    suspend fun push(token: String, plan: SyncUploadPlan): SyncPushResult
    suspend fun push(
        token: String,
        plan: SyncUploadPlan,
        onProgress: suspend (SyncPushProgress) -> Unit,
    ): SyncPushResult {
        val result = push(token, plan)
        return result.also {
            plan.progressTotals().forEach { (resource, total) ->
                onProgress(SyncPushProgress(resource, total, total))
            }
        }
    }

    suspend fun pull(token: String, current: SyncedCollection): PullReport
    suspend fun pull(
        token: String,
        current: SyncedCollection,
        onProgress: suspend (SyncPullProgress) -> Unit,
    ): PullReport = pull(token, current)

    suspend fun getSchedulerProfile(token: String): SchedulerProfileResponse = SchedulerProfileResponse()

    suspend fun getRwkvStatus(token: String): RwkvModelStatus = RwkvModelStatus()
    suspend fun uploadRwkvModel(token: String, document: InterchangeDocument, licenseAcknowledged: Boolean): RwkvModelStatus =
        throw KelmaSyncException("RWKV models need a KelmaSync account")
    suspend fun deleteRwkvModel(token: String): RwkvModelStatus = RwkvModelStatus()
    suspend fun setRwkvScheduling(token: String, useRwkv: Boolean): Unit =
        throw KelmaSyncException("RWKV models need a KelmaSync account")
    suspend fun getStudyDayPolicy(token: String): AccountStudyDayPolicy = AccountStudyDayPolicy.systemDefault()
    /** Optimizes FSRS-7 parameters from the account's history on KelmaSync (fsrs-rs). */
    suspend fun optimizeFsrs7(token: String): Fsrs7Optimization =
        throw KelmaSyncException("FSRS-7 optimization needs KelmaSync")

    /** The account's shared preferences (capability `account_preferences_v1`). */
    suspend fun getAccountPreferences(token: String): Map<String, AccountPreference> = emptyMap()

    /** Sends [changes] (newest client time wins per key) and returns every preference of the account. */
    suspend fun patchAccountPreferences(
        token: String,
        changes: Map<String, AccountPreference>,
    ): Map<String, AccountPreference> = changes.mapValues { it.value.copy(pending = false) }

    suspend fun putStudyDayPolicy(
        token: String,
        candidate: StudyDayPolicyCandidate,
    ): AccountStudyDayPolicy = AccountStudyDayPolicy(
        version = candidate.baseVersion + 1L,
        timezoneId = candidate.timezoneId,
        dayStartHour = candidate.dayStartHour,
        idempotencyKey = candidate.idempotencyKey,
    )
}

open class KelmaSyncException(message: String) : Exception(message)

/** [server] answered an authenticated request with 401: it no longer accepts this sign-in token. */
class KelmaSyncTokenRejected(server: String) :
    KelmaSyncException("$server no longer accepts this device's sign-in. Sign in again to keep syncing.")

class KelmaSyncClient(
    endpoint: String = DefaultKelmaSyncEndpoint,
    private val clientLabel: String = "Kelma Review",
    httpClient: HttpClient = defaultHttpClient(),
    mediaCache: MediaCache = NoOpMediaCache,
) : KelmaSyncService, AutoCloseable {
    private val baseUrl = endpoint.trimEnd('/')
    private val http = httpClient.config {
        HttpResponseValidator {
            validateResponse { response ->
                val authenticated = response.request.headers.contains(HttpHeaders.Authorization)
                if (authenticated && response.status == HttpStatusCode.Unauthorized) {
                    throw KelmaSyncTokenRejected(SyncServerAddress.label(baseUrl))
                }
            }
        }
    }
    private val pusher = KelmaSyncPusher(baseUrl, http)
    private val puller = KelmaSyncPuller(baseUrl, http, mediaCache)
    private val rwkv = KelmaSyncRwkvApi(baseUrl, http)
    /** KelmaSync's word endpoints (capability `words_v1`). */
    internal val wordSync: tech.kelma.app.words.WordSyncApi = KelmaSyncWordApi(baseUrl, http)

    override suspend fun login(username: String, password: String): LoginResponse {
        val response = http.post("$baseUrl/v2/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(
                LoginRequest(
                    username = username.trim(),
                    password = password,
                    clientLabel = clientLabel,
                ),
            )
        }
        if (!response.status.isSuccess()) {
            val error = runCatching { response.body<SyncError>() }.getOrNull()
            throw KelmaSyncException(signInErrorMessage(error))
        }
        return response.body()
    }

    /** Signs in with kelma.tech's one-time code (from Continue with Google or Apple). */
    suspend fun loginWithCode(code: String): CodeLoginResponse {
        val response = http.post("$baseUrl/v2/auth/code") {
            contentType(ContentType.Application.Json)
            setBody(CodeLoginRequest(code = code, clientLabel = clientLabel))
        }
        if (!response.status.isSuccess()) {
            val error = runCatching { response.body<SyncError>() }.getOrNull()
            throw KelmaSyncException(
                when (error?.error) {
                    "invalid_code" -> "That sign-in has expired. Try again."
                    "account_deletion_pending" -> "This account is being deleted, so it can't sign in."
                    else -> "Kelma couldn't finish signing you in. Try again in a moment."
                },
            )
        }
        return response.body()
    }

    override suspend fun push(token: String, plan: SyncUploadPlan): SyncPushResult =
        pusher.push(token, plan) {}

    override suspend fun push(
        token: String,
        plan: SyncUploadPlan,
        onProgress: suspend (SyncPushProgress) -> Unit,
    ): SyncPushResult = pusher.push(token, plan, onProgress)

    override suspend fun pull(token: String, current: SyncedCollection): PullReport =
        puller.pull(token, current) {}

    override suspend fun pull(
        token: String,
        current: SyncedCollection,
        onProgress: suspend (SyncPullProgress) -> Unit,
    ): PullReport = puller.pull(token, current, onProgress)

    override suspend fun getSchedulerProfile(token: String): SchedulerProfileResponse =
        puller.getSchedulerProfile(token)

    override suspend fun getStudyDayPolicy(token: String): AccountStudyDayPolicy =
        puller.getStudyDayPolicy(token)

    override suspend fun optimizeFsrs7(token: String): Fsrs7Optimization {
        val response = http.post("$baseUrl/v2/scheduler-profile/fsrs7-optimizations") {
            bearerAuth(token)
            timeout { requestTimeoutMillis = 6 * 60_000L }
        }
        if (!response.status.isSuccess()) {
            throw KelmaSyncException(
                when (response.status.value) {
                    503 -> "The FSRS-7 optimizer isn't available on KelmaSync yet"
                    429 -> "KelmaSync is busy optimizing; try again in a minute"
                    422 -> "There are no reviews to optimize yet"
                    else -> "FSRS-7 optimization failed (${response.status.value})"
                },
            )
        }
        return response.body()
    }

    override suspend fun getRwkvStatus(token: String): RwkvModelStatus = rwkv.status(token)

    override suspend fun uploadRwkvModel(
        token: String,
        document: InterchangeDocument,
        licenseAcknowledged: Boolean,
    ): RwkvModelStatus = rwkv.upload(token, document, licenseAcknowledged)

    override suspend fun deleteRwkvModel(token: String): RwkvModelStatus = rwkv.delete(token)

    override suspend fun setRwkvScheduling(token: String, useRwkv: Boolean) = rwkv.setAlgorithm(token, useRwkv)

    override suspend fun getAccountPreferences(token: String): Map<String, AccountPreference> {
        val response = http.get("$baseUrl/v2/preferences") { bearerAuth(token) }
        if (!response.status.isSuccess()) throw KelmaSyncException("Preferences download failed (${response.status.value})")
        return response.body<AccountPreferencesWire>().toPreferences()
    }

    override suspend fun patchAccountPreferences(
        token: String,
        changes: Map<String, AccountPreference>,
    ): Map<String, AccountPreference> {
        val response = http.patch("$baseUrl/v2/preferences") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(changes.toWire())
        }
        if (!response.status.isSuccess()) {
            val error = runCatching { response.body<SyncError>() }.getOrNull()
            throw KelmaSyncException(error?.message?.ifBlank { error.error } ?: "Preferences upload failed")
        }
        return response.body<AccountPreferencesWire>().toPreferences()
    }

    override suspend fun putStudyDayPolicy(
        token: String,
        candidate: StudyDayPolicyCandidate,
    ): AccountStudyDayPolicy {
        val response = http.put("$baseUrl/v2/study-day-policy") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(candidate)
        }
        if (!response.status.isSuccess()) {
            val error = runCatching { response.body<SyncError>() }.getOrNull()
            val message = if (error?.error == "study_day_policy_conflict") {
                "Study-day policy changed on another device; sync and try again"
            } else {
                error?.message?.ifBlank { error.error } ?: "Study-day policy upload failed"
            }
            throw KelmaSyncException(message)
        }
        return response.body<AccountStudyDayPolicy>().validated()
    }

    override fun close() {
        http.close()
    }
}

private fun SyncUploadPlan.progressTotals(): Map<SyncPushResource, Int> = buildMap {
    if (reviews.isNotEmpty()) put(SyncPushResource.Reviews, reviews.size)
    if (notetypeEdits.isNotEmpty()) put(SyncPushResource.NoteTypes, notetypeEdits.size)
    if (reviewRetractions.isNotEmpty()) put(SyncPushResource.ReviewRetractions, reviewRetractions.size)
    if (notes.isNotEmpty()) put(SyncPushResource.Notes, notes.size)
    if (noteMarks.isNotEmpty()) put(SyncPushResource.NoteMarks, noteMarks.size)
    if (cardFlags.isNotEmpty()) put(SyncPushResource.CardFlags, cardFlags.size)
    if (cardLinks.isNotEmpty()) put(SyncPushResource.CardLinks, cardLinks.size)
    val cardCount = cardStudyStates.size + cardScheduleResets.size + cardDueDates.size +
        notes.sumOf { it.cards.size } + decks.sumOf { it.cards.size } + cardMoves.size
    if (cardCount > 0) put(SyncPushResource.Cards, cardCount)
    if (decks.isNotEmpty()) put(SyncPushResource.Decks, decks.size)
    if (media.isNotEmpty()) put(SyncPushResource.Media, media.size)
    if (schedulerProfile != null) put(SyncPushResource.SchedulerProfile, 1)
}

internal fun defaultHttpClient(): HttpClient = HttpClient {
    install(HttpTimeout) {
        connectTimeoutMillis = 30_000
        socketTimeoutMillis = 60_000
        requestTimeoutMillis = 300_000
    }
    install(ContentNegotiation) {
        json(
            Json {
                ignoreUnknownKeys = true
                explicitNulls = false
            },
        )
    }
}
