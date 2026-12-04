package tech.kelma.app.assistant

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.preparePost
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject

/**
 * A learner-provided OpenAI-compatible endpoint (OpenRouter, OpenAI, a self-hosted server…). Requests go
 * straight from this device to [baseUrl] with this app's prompt and tools; Kelma is not involved or billed.
 * [extraHeaders] and [requestUsageCost] carry provider extras (OpenRouter's attribution and cost report).
 * [tools] are the tools this device can run with the provider (media tools only where it can generate).
 * With [stream] the reply arrives as Server-Sent Events (OpenRouter), reporting thinking, tool starts and
 * text as they come; [reasoningEffort] asks a reasoning model for that effort.
 */
internal class OpenAiCompatibleClient(
    baseUrl: String,
    private val model: String,
    private val apiKey: () -> String?,
    private val httpClient: HttpClient,
    private val extraHeaders: Map<String, String> = emptyMap(),
    private val requestUsageCost: Boolean = false,
    destinationLabel: String? = null,
    private val unauthorizedMessage: String = "The endpoint rejected the API key.",
    private val paymentRequiredMessage: String? = null,
    private val tools: List<JsonObject> = assistantTools(emptySet()),
    private val stream: Boolean = false,
    private val reasoningEffort: String? = null,
    private val today: () -> String,
) : AssistantModelClient {
    private val base = normalizeAssistantBaseUrl(baseUrl)
    private val toolNames = tools.mapNotNull(::assistantToolName).toSet()
    override val destination: String = destinationLabel ?: runCatching { Url(base).host }.getOrDefault(base)

    override suspend fun complete(messages: List<AssistantApiMessage>, onDelta: (AssistantDelta) -> Unit): AssistantModelReply {
        val system = AssistantApiMessage(role = "system", content = AssistantSpec.systemPrompt(today()))
        val body = CompletionRequest(
            model = model,
            messages = listOf(system) + messages.map { it.copy(reasoningDetails = null) },
            tools = tools,
            usage = if (requestUsageCost) UsageRequest(include = true) else null,
            stream = stream.takeIf { it },
            reasoning = reasoningEffort?.let(::ReasoningRequest),
        )
        val reply = if (stream) streamed(body, onDelta) else single(body)
        return reply.copy(message = reply.message.copy(toolCalls = reply.message.toolCalls?.filter { it.function.name in toolNames }))
    }

    private fun HttpRequestBuilder.completion(body: CompletionRequest) {
        apiKey()?.takeIf(String::isNotBlank)?.let(::bearerAuth)
        extraHeaders.forEach { (name, value) -> header(name, value) }
        contentType(ContentType.Application.Json)
        setBody(body)
    }

    private suspend fun single(body: CompletionRequest): AssistantModelReply {
        val response = call { httpClient.post("$base/chat/completions") { completion(body) } }
        response.throwIfFailed(unauthorized = unauthorizedMessage, paymentRequired = paymentRequiredMessage)
        val json = response.body<JsonObject>()
        val message = ((json["choices"] as? JsonArray)?.firstOrNull() as? JsonObject)?.get("message") as? JsonObject
            ?: throw AssistantModelException(AssistantModelException.Kind.Unavailable, "The endpoint returned no answer.")
        val parsed = AssistantJson.decodeFromJsonElement<CompletionResponse>(json)
        return AssistantModelReply(
            AssistantJson.decodeFromJsonElement<AssistantApiMessage>(message).copy(role = "assistant"),
            parsed.model.ifBlank { model },
            parsed.usage?.let { AssistantUsage(it.promptTokens, it.completionTokens, it.cost) },
            message.readableReasoning(),
        )
    }

    private suspend fun streamed(body: CompletionRequest, onDelta: (AssistantDelta) -> Unit): AssistantModelReply = call {
        httpClient.preparePost("$base/chat/completions") {
            completion(body)
            header(HttpHeaders.Accept, "text/event-stream")
        }.execute { response ->
            response.throwIfFailed(unauthorized = unauthorizedMessage, paymentRequired = paymentRequiredMessage)
            val completion = CompletionStream(onDelta)
            response.bodyAsChannel().readServerSentEvents { _, data ->
                if (data != "[DONE]") completion.add(AssistantJson.parseToJsonElement(data).jsonObject)
            }
            completion.reply(model)
        }
    }
}

/**
 * Accepts `https://host/v1` style bases (a pasted `/chat/completions` suffix is removed). Plain HTTP is
 * allowed only for this machine or the local network, so a key never crosses the internet unencrypted.
 */
internal fun normalizeAssistantBaseUrl(raw: String): String {
    val trimmed = raw.trim().trimEnd('/').removeSuffix("/chat/completions").trimEnd('/')
    val url = runCatching { Url(trimmed) }.getOrNull()
    require(url != null && trimmed.contains("://")) { "Enter the endpoint's base URL, for example https://api.openai.com/v1" }
    val local = url.host == "localhost" || url.host == "127.0.0.1" || url.host.startsWith("192.168.") ||
        url.host.startsWith("10.") || url.host.endsWith(".local")
    require(url.protocol.name == "https" || (url.protocol.name == "http" && local)) {
        "Use https:// (plain http:// only for a server on this device or your local network)"
    }
    return trimmed
}

@Serializable
private data class CompletionRequest(
    val model: String,
    val messages: List<AssistantApiMessage>,
    val tools: List<JsonObject>,
    @SerialName("tool_choice") val toolChoice: String = "auto",
    /** OpenRouter usage accounting: the reply's usage then includes `cost` in US dollars. */
    val usage: UsageRequest? = null,
    val stream: Boolean? = null,
    /** OpenRouter's unified reasoning control; providers then share the model's thinking. */
    val reasoning: ReasoningRequest? = null,
)

@Serializable
private data class UsageRequest(val include: Boolean)

@Serializable
private data class ReasoningRequest(val effort: String)

@Serializable
private data class CompletionResponse(
    val model: String = "",
    val usage: UsageBody? = null,
)
