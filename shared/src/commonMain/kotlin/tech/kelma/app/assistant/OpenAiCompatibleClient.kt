package tech.kelma.app.assistant

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.Url
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * A learner-provided OpenAI-compatible endpoint (OpenRouter, OpenAI, a self-hosted server…). Requests go
 * straight from this device to [baseUrl] with this app's prompt and tools; Kelma is not involved or billed.
 * [extraHeaders] and [requestUsageCost] carry provider extras (OpenRouter's attribution and cost report).
 * [tools] are the tools this device can run with the provider (media tools only where it can generate).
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
    private val today: () -> String,
) : AssistantModelClient {
    private val base = normalizeAssistantBaseUrl(baseUrl)
    private val toolNames = tools.mapNotNull(::assistantToolName).toSet()
    override val destination: String = destinationLabel ?: runCatching { Url(base).host }.getOrDefault(base)

    override suspend fun complete(messages: List<AssistantApiMessage>): AssistantModelReply {
        val system = AssistantApiMessage(role = "system", content = AssistantSpec.systemPrompt(today()))
        val response = call {
            httpClient.post("$base/chat/completions") {
                apiKey()?.takeIf(String::isNotBlank)?.let(::bearerAuth)
                extraHeaders.forEach { (name, value) -> header(name, value) }
                contentType(ContentType.Application.Json)
                setBody(
                    CompletionRequest(
                        model = model,
                        messages = listOf(system) + messages.map { it.copy(reasoningDetails = null) },
                        tools = tools,
                        usage = if (requestUsageCost) UsageRequest(include = true) else null,
                    ),
                )
            }
        }
        response.throwIfFailed(unauthorized = unauthorizedMessage, paymentRequired = paymentRequiredMessage)
        val body = response.body<CompletionResponse>()
        val message = body.choices.firstOrNull()?.message ?: throw AssistantModelException(
            AssistantModelException.Kind.Unavailable,
            "The endpoint returned no answer.",
        )
        return AssistantModelReply(
            message.copy(role = "assistant", toolCalls = message.toolCalls?.filter { it.function.name in toolNames }),
            body.model.ifBlank { model },
            body.usage?.let { AssistantUsage(it.promptTokens, it.completionTokens, it.cost) },
        )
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
)

@Serializable
private data class UsageRequest(val include: Boolean)

@Serializable
private data class CompletionResponse(
    val choices: List<CompletionChoice> = emptyList(),
    val model: String = "",
    val usage: UsageBody? = null,
)

@Serializable
private data class CompletionChoice(val message: AssistantApiMessage? = null)
