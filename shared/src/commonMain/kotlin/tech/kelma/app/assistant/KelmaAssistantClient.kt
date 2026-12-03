package tech.kelma.app.assistant

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import tech.kelma.app.userMessage
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

internal const val KelmaAiConsentVersion = "2026-08-12"
internal const val KelmaReviewDistribution = "kelma-review"

internal val AssistantJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    encodeDefaults = true
}

/** HTTP client with timeouts sized for model calls (a tool-using answer can take a minute). */
internal fun assistantHttpClient(): HttpClient = HttpClient {
    install(HttpTimeout) {
        connectTimeoutMillis = 30_000
        socketTimeoutMillis = 180_000
        requestTimeoutMillis = 240_000
    }
    install(ContentNegotiation) { json(AssistantJson) }
}

/**
 * The kelma.tech assistant: Fastify runs the model with Kelma's prompt and the Kelma Review tool list,
 * bills the account, and returns tool calls for this device to execute. Requires a kelma.tech sign-in
 * (`/anon/log_in`; KelmaSync tokens are not accepted by Fastify) and account-level AI consent.
 */
internal class KelmaAssistantClient(
    endpoint: String,
    private val token: () -> String?,
    private val httpClient: HttpClient,
) : AssistantModelClient {
    private val base = endpoint.trimEnd('/')
    override val destination: String = runCatching { Url(base).host }.getOrDefault(base)

    override suspend fun complete(messages: List<AssistantApiMessage>): AssistantModelReply {
        val bearer = token() ?: throw AssistantModelException(
            AssistantModelException.Kind.SignInRequired,
            "Sign in to your kelma.tech account to use the Kelma assistant.",
        )
        val response = call {
            httpClient.post("$base/user/assistant/review/chat") {
                bearerAuth(bearer)
                header("X-Kelma-Distribution", KelmaReviewDistribution)
                contentType(ContentType.Application.Json)
                setBody(ReviewChatRequest(messages, AssistantSpec.Version))
            }
        }
        response.throwIfFailed()
        val body = response.body<ReviewChatResponse>()
        return AssistantModelReply(body.message, body.model, body.usage?.let { AssistantUsage(it.promptTokens, it.completionTokens, it.cost) })
    }
}

/** kelma.tech account calls the assistant settings need: sign-in and AI-processing consent. */
internal class KelmaAssistantAccount(endpoint: String, private val httpClient: HttpClient) {
    private val base = endpoint.trimEnd('/')

    suspend fun signIn(email: String, password: String): String {
        val response = call {
            httpClient.post("$base/anon/log_in") {
                header("X-Kelma-Distribution", KelmaReviewDistribution)
                contentType(ContentType.Application.Json)
                setBody(LoginRequest(email.trim().lowercase(), password))
            }
        }
        if (response.status.value == 401) {
            throw AssistantModelException(AssistantModelException.Kind.SignInRequired, "Wrong email or password.")
        }
        response.throwIfFailed()
        return response.body<LoginResponse>().token.ifBlank {
            throw AssistantModelException(AssistantModelException.Kind.Unavailable, "kelma.tech did not return a sign-in token.")
        }
    }

    suspend fun consentAccepted(token: String): Boolean {
        val response = call { httpClient.get("$base/user/ai-consent") { bearerAuth(token) } }
        response.throwIfFailed()
        val status = response.body<ConsentStatus>()
        return status.accepted && status.version == KelmaAiConsentVersion
    }

    suspend fun acceptConsent(token: String) {
        val response = call {
            httpClient.put("$base/user/ai-consent") {
                bearerAuth(token)
                contentType(ContentType.Application.Json)
                setBody(ConsentRequest(KelmaAiConsentVersion))
            }
        }
        response.throwIfFailed()
    }
}

/** Runs one request, turning platform network failures (which differ per engine) into a plain message. */
internal suspend fun call(request: suspend () -> HttpResponse): HttpResponse = try {
    request()
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: AssistantModelException) {
    throw failure
} catch (failure: Exception) {
    throw AssistantModelException(
        AssistantModelException.Kind.Unavailable,
        failure.userMessage("Could not reach the assistant."),
        failure,
    )
}

/**
 * Maps status codes and error bodies to something the learner can act on. Understands Fastify's
 * `{error, message, code}` and the OpenAI/OpenRouter `{error: {message, code}}` shapes. With
 * [paymentRequired] (a third-party provider), 402 is that provider's credit problem, not a Kelma plan.
 */
internal suspend fun HttpResponse.throwIfFailed(
    unauthorized: String = "Your kelma.tech sign-in expired. Sign in again.",
    paymentRequired: String? = null,
) {
    if (status.isSuccess()) return
    val error = runCatching { serverError(AssistantJson.parseToJsonElement(bodyAsText())) }.getOrNull()
    val message = error?.error?.ifBlank { null } ?: error?.message?.ifBlank { null } ?: "The assistant failed (HTTP ${status.value})."
    if (paymentRequired != null && status.value == 402) {
        throw AssistantModelException(AssistantModelException.Kind.Invalid, paymentRequired)
    }
    val kind = when {
        status.value == 401 -> AssistantModelException.Kind.SignInRequired
        status.value == 428 || error?.code == "AI_CONSENT_REQUIRED" -> AssistantModelException.Kind.ConsentRequired
        // Kelma's billing service being down is a temporary outage, not a plan problem: try again later.
        error?.code == "AI_CREDIT_UNAVAILABLE" -> AssistantModelException.Kind.Unavailable
        paymentRequired == null && (status.value == 402 || error?.code.orEmpty().startsWith("AI_CREDIT")) ->
            AssistantModelException.Kind.PlanRequired
        status.value == 429 -> AssistantModelException.Kind.Busy
        status.value in 400..499 -> AssistantModelException.Kind.Invalid
        else -> AssistantModelException.Kind.Unavailable
    }
    val text = if (kind == AssistantModelException.Kind.SignInRequired) unauthorized else message
    throw AssistantModelException(kind, text, retryAfterMillis = retryAfterMillis())
}

/** Retry-After in seconds (what Kelma and OpenRouter send); an HTTP date or nonsense counts as unknown. */
private fun HttpResponse.retryAfterMillis(): Long? =
    headers[HttpHeaders.RetryAfter]?.trim()?.toLongOrNull()?.takeIf { it > 0 }?.times(1_000)

@Serializable
private data class ReviewChatRequest(
    val messages: List<AssistantApiMessage>,
    @SerialName("spec_version") val specVersion: Int,
)

@Serializable
private data class ReviewChatResponse(
    val message: AssistantApiMessage,
    val model: String = "",
    val usage: UsageBody? = null,
)

@Serializable
internal data class UsageBody(
    @SerialName("prompt_tokens") val promptTokens: Int = 0,
    @SerialName("completion_tokens") val completionTokens: Int = 0,
    /** US dollars, when the provider reports it (OpenRouter usage accounting). */
    val cost: Double? = null,
)

@Serializable
private data class LoginRequest(val email: String, val password: String)

@Serializable
private data class LoginResponse(val token: String = "")

@Serializable
private data class ConsentStatus(val accepted: Boolean = false, val version: String = "")

@Serializable
private data class ConsentRequest(val version: String)

private data class ServerError(val error: String = "", val message: String = "", val code: String = "")

private fun serverError(body: JsonElement): ServerError {
    val root = body.jsonObject
    fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
    val nested = root["error"] as? JsonObject
    return if (nested != null) {
        ServerError(message = nested.text("message"), code = nested.text("code"))
    } else {
        ServerError(error = root.text("error"), message = root.text("message"), code = root.text("code"))
    }
}
