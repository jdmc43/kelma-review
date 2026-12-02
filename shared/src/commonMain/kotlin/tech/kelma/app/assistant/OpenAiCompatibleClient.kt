package tech.kelma.app.assistant

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.Url
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * A learner-provided OpenAI-compatible endpoint (OpenAI, OpenRouter, a self-hosted server…). Requests go
 * straight from this device to [baseUrl] with this app's prompt and tools; Kelma is not involved or billed.
 */
internal class OpenAiCompatibleClient(
    baseUrl: String,
    private val model: String,
    private val apiKey: () -> String?,
    private val httpClient: HttpClient,
    private val today: () -> String,
) : AssistantModelClient {
    private val base = normalizeAssistantBaseUrl(baseUrl)
    override val destination: String = runCatching { Url(base).host }.getOrDefault(base)

    override suspend fun complete(messages: List<AssistantApiMessage>): AssistantModelReply {
        val system = AssistantApiMessage(role = "system", content = AssistantSpec.systemPrompt(today()))
        val response = call {
            httpClient.post("$base/chat/completions") {
                apiKey()?.takeIf(String::isNotBlank)?.let(::bearerAuth)
                contentType(ContentType.Application.Json)
                setBody(
                    CompletionRequest(
                        model = model,
                        messages = listOf(system) + messages.map { it.copy(reasoningDetails = null) },
                        tools = AssistantTools,
                    ),
                )
            }
        }
        response.throwIfFailed(unauthorized = "The endpoint rejected the API key.")
        val body = response.body<CompletionResponse>()
        val message = body.choices.firstOrNull()?.message ?: throw AssistantModelException(
            AssistantModelException.Kind.Unavailable,
            "The endpoint returned no answer.",
        )
        return AssistantModelReply(
            message.copy(role = "assistant", toolCalls = message.toolCalls?.filter { it.function.name in AssistantSpec.toolNames }),
            body.model.ifBlank { model },
            body.usage?.let { AssistantUsage(it.promptTokens, it.completionTokens) },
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
)

@Serializable
private data class CompletionResponse(
    val choices: List<CompletionChoice> = emptyList(),
    val model: String = "",
    val usage: UsageBody? = null,
)

@Serializable
private data class CompletionChoice(val message: AssistantApiMessage? = null)
