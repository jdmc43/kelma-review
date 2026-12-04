package tech.kelma.app.assistant

import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readUTF8Line
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.intOrNull

/**
 * Reads Server-Sent Events: [onEvent] gets each event's name ("message" when it has none) and its data lines
 * joined. Comments (keep-alive pings) are skipped.
 */
internal suspend fun ByteReadChannel.readServerSentEvents(onEvent: suspend (event: String, data: String) -> Unit) {
    var event = ""
    val data = StringBuilder()
    suspend fun dispatch() {
        if (data.isNotEmpty()) onEvent(event.ifEmpty { "message" }, data.toString())
        event = ""
        data.clear()
    }
    while (true) {
        val line = readUTF8Line() ?: break
        when {
            line.isEmpty() -> dispatch()
            line.startsWith(":") -> Unit
            line.startsWith("event:") -> event = line.removePrefix("event:").trim()
            line.startsWith("data:") -> {
                if (data.isNotEmpty()) data.append('\n')
                data.append(line.removePrefix("data:").removePrefix(" "))
            }
        }
    }
    dispatch()
}

/**
 * The thinking a model shares in a chat-completions message or stream delta: OpenRouter's `reasoning`,
 * `reasoning_content` (DeepSeek-style servers), or the readable parts of `reasoning_details`.
 */
internal fun JsonObject.readableReasoning(): String? {
    field("reasoning")?.let { return it }
    field("reasoning_content")?.let { return it }
    val details = (this["reasoning_details"] as? JsonArray).orEmpty().mapNotNull { detail ->
        val part = detail as? JsonObject ?: return@mapNotNull null
        when (part.field("type")) {
            "reasoning.text" -> part.field("text")
            "reasoning.summary" -> part.field("summary")
            else -> null
        }
    }
    return details.joinToString("").ifEmpty { null }
}

/** A non-empty string (or number) field, else null. */
internal fun JsonObject.field(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotEmpty)

/**
 * Rebuilds one streamed chat completion (OpenAI's `chat.completion.chunk` shape, as OpenRouter sends it) and
 * reports thinking, text and tool starts as they arrive.
 */
internal class CompletionStream(private val onDelta: (AssistantDelta) -> Unit) {
    private var model = ""
    private var usage: UsageBody? = null
    private var finished = false
    private val content = StringBuilder()
    private val reasoning = StringBuilder()
    private val calls = mutableMapOf<Int, ToolCallParts>()

    private class ToolCallParts(var id: String = "", var name: String = "", val arguments: StringBuilder = StringBuilder())

    fun add(chunk: JsonObject) {
        (chunk["error"] as? JsonObject)?.let { error ->
            val message = error.field("message") ?: "The model stopped with an error."
            throw AssistantModelException(AssistantModelException.Kind.Unavailable, message)
        }
        chunk.field("model")?.let { model = it }
        (chunk["usage"] as? JsonObject)?.let { usage = AssistantJson.decodeFromJsonElement<UsageBody>(it) }
        val choice = (chunk["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return
        if (choice.field("finish_reason") != null) finished = true
        val delta = choice["delta"] as? JsonObject ?: return
        delta.readableReasoning()?.let { thinking ->
            reasoning.append(thinking)
            onDelta(AssistantDelta.Thinking(thinking))
        }
        delta.field("content")?.let { text ->
            content.append(text)
            onDelta(AssistantDelta.Text(text))
        }
        (delta["tool_calls"] as? JsonArray).orEmpty().forEach { addToolCall(it) }
    }

    private fun addToolCall(element: JsonElement) {
        val call = element as? JsonObject ?: return
        val index = (call["index"] as? JsonPrimitive)?.intOrNull ?: calls.size
        val parts = calls.getOrPut(index) { ToolCallParts() }
        call.field("id")?.let { parts.id = it }
        val function = call["function"] as? JsonObject ?: return
        function.field("name")?.let { name ->
            val first = parts.name.isEmpty()
            parts.name += name
            if (first) onDelta(AssistantDelta.ToolStarted(parts.name))
        }
        function.field("arguments")?.let { parts.arguments.append(it) }
    }

    /** The whole reply; a stream that ended before the model finished is an error, not a half answer. */
    fun reply(fallbackModel: String): AssistantModelReply {
        if (!finished) throw AssistantModelException(AssistantModelException.Kind.Unavailable, "The answer was cut off. Try again.")
        val toolCalls = calls.entries.sortedBy { it.key }.map { it.value }.filter { it.name.isNotEmpty() }.mapIndexed { index, parts ->
            AssistantToolCall(
                id = parts.id.ifEmpty { "call_$index" },
                function = AssistantToolFunction(parts.name, parts.arguments.toString().ifEmpty { "{}" }),
            )
        }
        return AssistantModelReply(
            message = AssistantApiMessage(
                role = "assistant",
                content = content.toString().ifEmpty { null },
                toolCalls = toolCalls.ifEmpty { null },
            ),
            model = model.ifBlank { fallbackModel },
            usage = usage?.let { AssistantUsage(it.promptTokens, it.completionTokens, it.cost) },
            reasoning = reasoning.toString().ifBlank { null },
        )
    }
}
