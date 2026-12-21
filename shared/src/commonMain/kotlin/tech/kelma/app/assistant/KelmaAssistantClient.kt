package tech.kelma.app.assistant

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.preparePost
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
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
import kotlinx.serialization.json.decodeFromJsonElement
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
 * (`/anon/log_in`; KelmaSync tokens are not accepted by Fastify) and account-level AI consent. [model] is an
 * id from the model menu (blank: the account's kelma.tech choice) and [effort] a reasoning effort it accepts.
 * Replies stream (thinking, tool starts, text); a server without the stream route answers through the JSON route.
 */
internal class KelmaAssistantClient(
    endpoint: String,
    private val token: () -> String?,
    private val httpClient: HttpClient,
    private val model: String = "",
    private val effort: String = "",
) : AssistantModelClient {
    private val base = endpoint.trimEnd('/')
    override val destination: String = runCatching { Url(base).host }.getOrDefault(base)

    override suspend fun complete(messages: List<AssistantApiMessage>, onDelta: (AssistantDelta) -> Unit): AssistantModelReply {
        val bearer = token() ?: throw AssistantModelException(
            AssistantModelException.Kind.SignInRequired,
            "Sign in to your kelma.tech account to use the Kelma assistant.",
        )
        val request = ReviewChatRequest(messages, AssistantSpec.Version, model.ifBlank { null }, effort.ifBlank { null })
        return stream(bearer, request, onDelta) ?: single(bearer, request)
    }

    private fun HttpRequestBuilder.review(bearer: String, body: ReviewChatRequest) {
        bearerAuth(bearer)
        header("X-Kelma-Distribution", KelmaReviewDistribution)
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    private suspend fun single(bearer: String, body: ReviewChatRequest): AssistantModelReply {
        val response = call { httpClient.post("$base/user/assistant/review/chat") { review(bearer, body) } }
        response.throwIfFailed()
        return reviewReply(response.body<JsonObject>())
    }

    /** Server-Sent Events from the stream route; null when the server predates it (404). */
    private suspend fun stream(bearer: String, body: ReviewChatRequest, onDelta: (AssistantDelta) -> Unit): AssistantModelReply? = call {
        httpClient.preparePost("$base/user/assistant/review/chat/stream") {
            review(bearer, body)
            header(HttpHeaders.Accept, "text/event-stream")
        }.execute { response ->
            if (response.status == HttpStatusCode.NotFound) return@execute null
            response.throwIfFailed()
            // A proxy that buffers the stream may hand back the JSON route's body instead.
            if (response.contentType()?.match(ContentType.Application.Json) == true) return@execute reviewReply(response.body<JsonObject>())
            var done: AssistantModelReply? = null
            response.bodyAsChannel().readServerSentEvents { event, data ->
                val payload = AssistantJson.parseToJsonElement(data).jsonObject
                when (event) {
                    "reasoning" -> payload.field("text")?.let { onDelta(AssistantDelta.Thinking(it)) }
                    "content" -> payload.field("text")?.let { onDelta(AssistantDelta.Text(it)) }
                    "tool" -> payload.field("name")?.let { onDelta(AssistantDelta.ToolStarted(it)) }
                    "done" -> done = reviewReply(payload)
                    "error" -> throw assistantFailure(
                        status = payload.field("statusCode")?.toIntOrNull() ?: 502,
                        error = serverError(payload),
                    )
                }
            }
            done ?: throw AssistantModelException(AssistantModelException.Kind.Unavailable, "The answer was cut off. Try again.")
        }
    }
}

/** A review chat reply (the JSON route's body, or the stream's `done`), with the model's readable thinking. */
private fun reviewReply(body: JsonObject): AssistantModelReply {
    val message = body["message"] as? JsonObject
        ?: throw AssistantModelException(AssistantModelException.Kind.Unavailable, "The assistant returned no answer.")
    return AssistantModelReply(
        message = AssistantJson.decodeFromJsonElement<AssistantApiMessage>(message),
        model = body.field("model").orEmpty(),
        usage = (body["usage"] as? JsonObject)?.let { AssistantJson.decodeFromJsonElement<UsageBody>(it) }
            ?.let { AssistantUsage(it.promptTokens, it.completionTokens, it.cost) },
        reasoning = message.readableReasoning(),
    )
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

    /** Trades kelma.tech's one-time sign-in code (Continue with Apple / Google) for the account's email and token. */
    suspend fun redeem(code: String): Pair<String, String> {
        val response = call {
            httpClient.post("$base/anon/redeem_sign_in_code") {
                header("X-Kelma-Distribution", KelmaReviewDistribution)
                contentType(ContentType.Application.Json)
                setBody(CodeRequest(code))
            }
        }
        if (response.status.value == 400) {
            throw AssistantModelException(AssistantModelException.Kind.SignInRequired, "That sign-in has expired. Try again.")
        }
        response.throwIfFailed()
        val signedIn = response.body<LoginResponse>()
        if (signedIn.token.isBlank() || signedIn.email.isBlank()) {
            throw AssistantModelException(AssistantModelException.Kind.Unavailable, "kelma.tech did not return a sign-in token.")
        }
        return signedIn.email to signedIn.token
    }

    suspend fun consentAccepted(token: String): Boolean {
        val response = call { httpClient.get("$base/user/ai-consent") { bearerAuth(token) } }
        response.throwIfFailed()
        val status = response.body<ConsentStatus>()
        return status.accepted && status.version == KelmaAiConsentVersion
    }

    /**
     * The model menu: every model the account may pick (`GET /user/assistant/review/models`). A server without
     * the menu answers 404; then only the account's kelma.tech choice (Automatic) is offered.
     */
    suspend fun models(token: String): List<AssistantModelOption> {
        val response = call {
            httpClient.get("$base/user/assistant/review/models") {
                bearerAuth(token)
                header("X-Kelma-Distribution", KelmaReviewDistribution)
            }
        }
        if (response.status == HttpStatusCode.NotFound) return emptyList()
        response.throwIfFailed()
        return response.body<ReviewModelList>().models.map(ReviewModel::option)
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
internal suspend fun <T> call(request: suspend () -> T): T = try {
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
    throw assistantFailure(status.value, error, unauthorized, paymentRequired, retryAfterMillis())
}

/** The failure for an HTTP status and error body (also a streamed `error` event, which carries the status). */
internal fun assistantFailure(
    status: Int,
    error: ServerError?,
    unauthorized: String = "Your kelma.tech sign-in expired. Sign in again.",
    paymentRequired: String? = null,
    retryAfterMillis: Long? = null,
): AssistantModelException {
    val message = error?.error?.ifBlank { null } ?: error?.message?.ifBlank { null } ?: "The assistant failed (HTTP $status)."
    if (paymentRequired != null && status == 402) {
        return AssistantModelException(AssistantModelException.Kind.Invalid, paymentRequired)
    }
    val kind = when {
        status == 401 -> AssistantModelException.Kind.SignInRequired
        status == 428 || error?.code == "AI_CONSENT_REQUIRED" -> AssistantModelException.Kind.ConsentRequired
        // Kelma's billing service being down is a temporary outage, not a plan problem: try again later.
        error?.code == "AI_CREDIT_UNAVAILABLE" -> AssistantModelException.Kind.Unavailable
        paymentRequired == null && (status == 402 || error?.code.orEmpty().startsWith("AI_CREDIT")) ->
            AssistantModelException.Kind.PlanRequired
        status == 429 -> AssistantModelException.Kind.Busy
        status in 400..499 -> AssistantModelException.Kind.Invalid
        else -> AssistantModelException.Kind.Unavailable
    }
    val text = if (kind == AssistantModelException.Kind.SignInRequired) unauthorized else message
    return AssistantModelException(kind, text, retryAfterMillis = retryAfterMillis)
}

/** Retry-After in seconds (what Kelma and OpenRouter send); an HTTP date or nonsense counts as unknown. */
private fun HttpResponse.retryAfterMillis(): Long? =
    headers[HttpHeaders.RetryAfter]?.trim()?.toLongOrNull()?.takeIf { it > 0 }?.times(1_000)

@Serializable
private data class ReviewChatRequest(
    val messages: List<AssistantApiMessage>,
    @SerialName("spec_version") val specVersion: Int,
    val model: String? = null,
    val effort: String? = null,
)

@Serializable
internal data class UsageBody(
    @SerialName("prompt_tokens") val promptTokens: Int = 0,
    @SerialName("completion_tokens") val completionTokens: Int = 0,
    /** US dollars, when the provider reports it (OpenRouter usage accounting). */
    val cost: Double? = null,
)

@Serializable
private data class ReviewModelList(val models: List<ReviewModel> = emptyList())

@Serializable
private data class ReviewModel(
    val id: String,
    val name: String = "",
    val provider: String = "",
    @SerialName("key_name") val keyName: String = "",
    @SerialName("own_key") val ownKey: Boolean = false,
    @SerialName("good_for") val goodFor: String = "",
    @SerialName("price_tier") val priceTier: String? = null,
    val allowed: Boolean = true,
    val default: Boolean = false,
    val reasoning: ReviewReasoning? = null,
) {
    fun option() = AssistantModelOption(
        id = id,
        name = name.ifBlank { assistantModelLabel(id) },
        provider = provider,
        detail = goodFor,
        priceTier = priceTier,
        billing = keyName.ifBlank { null },
        ownKey = ownKey,
        allowed = allowed,
        isDefault = default,
        reasoning = reasoning?.takeIf { it.efforts.isNotEmpty() }?.let { AssistantReasoning(it.efforts, it.defaultEffort) },
    )
}

@Serializable
private data class ReviewReasoning(val efforts: List<String> = emptyList(), @SerialName("default_effort") val defaultEffort: String = "")

@Serializable
private data class LoginRequest(val email: String, val password: String)

@Serializable
private data class LoginResponse(val token: String = "", val email: String = "")

@Serializable
private data class CodeRequest(val code: String)

@Serializable
private data class ConsentStatus(val accepted: Boolean = false, val version: String = "")

@Serializable
private data class ConsentRequest(val version: String)

internal data class ServerError(val error: String = "", val message: String = "", val code: String = "")

internal fun serverError(body: JsonElement): ServerError {
    val root = body.jsonObject
    fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
    val nested = root["error"] as? JsonObject
    return if (nested != null) {
        ServerError(message = nested.text("message"), code = nested.text("code"))
    } else {
        ServerError(error = root.text("error"), message = root.text("message"), code = root.text("code"))
    }
}
