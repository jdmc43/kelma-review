package tech.kelma.app.assistant

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * One chat-completions message in the OpenAI-compatible shape that both the Kelma endpoint and
 * user-provided endpoints accept. `reasoning_details` is opaque and only echoed back (some models
 * need it to keep their reasoning across tool calls).
 */
@Serializable
internal data class AssistantApiMessage(
    val role: String,
    val content: String? = null,
    @SerialName("tool_calls") val toolCalls: List<AssistantToolCall>? = null,
    @SerialName("tool_call_id") val toolCallId: String? = null,
    @SerialName("reasoning_details") val reasoningDetails: JsonElement? = null,
) {
    companion object {
        fun user(text: String) = AssistantApiMessage(role = "user", content = text)

        fun toolResult(callId: String, result: String) =
            AssistantApiMessage(role = "tool", content = result, toolCallId = callId)
    }
}

@Serializable
internal data class AssistantToolCall(
    val id: String,
    val type: String = "function",
    val function: AssistantToolFunction,
)

@Serializable
internal data class AssistantToolFunction(
    val name: String,
    val arguments: String = "{}",
)

/** Token counts, and the cost in US dollars, when the endpoint reports them (shown in the info panel). */
@Serializable
internal data class AssistantUsage(val promptTokens: Int = 0, val completionTokens: Int = 0, val cost: Double? = null) {
    operator fun plus(other: AssistantUsage) = AssistantUsage(
        promptTokens + other.promptTokens,
        completionTokens + other.completionTokens,
        if (cost == null && other.cost == null) null else (cost ?: 0.0) + (other.cost ?: 0.0),
    )
}

/** One model call's answer; [reasoning] is the model's readable thinking, when it shares it. */
internal data class AssistantModelReply(
    val message: AssistantApiMessage,
    val model: String,
    val usage: AssistantUsage? = null,
    val reasoning: String? = null,
)

/** What a streaming endpoint reports while the model writes. */
internal sealed interface AssistantDelta {
    data class Thinking(val text: String) : AssistantDelta

    data class Text(val text: String) : AssistantDelta

    /** The model started calling the tool [name]; its arguments may take a while to arrive. */
    data class ToolStarted(val name: String) : AssistantDelta
}

/** Talks to one LLM endpoint. Implementations: Kelma (Fastify), a user's OpenAI-compatible endpoint, fakes. */
internal interface AssistantModelClient {
    /** Where requests go, shown in the privacy notice (for example "kelma.tech" or "api.openai.com"). */
    val destination: String

    /** One model call. Streaming endpoints report [onDelta] while the reply arrives; others just return it. */
    suspend fun complete(messages: List<AssistantApiMessage>, onDelta: (AssistantDelta) -> Unit = {}): AssistantModelReply
}

/**
 * A failure the UI can explain. [kind] drives the suggested fix (sign in, accept consent, upgrade…);
 * [retryAfterMillis] is how long a rate limit asks to wait (the response's Retry-After), when it says.
 */
internal class AssistantModelException(
    val kind: Kind,
    message: String,
    cause: Throwable? = null,
    val retryAfterMillis: Long? = null,
) : Exception(message, cause) {
    enum class Kind { SignInRequired, ConsentRequired, PlanRequired, Busy, Unavailable, Invalid }
}
