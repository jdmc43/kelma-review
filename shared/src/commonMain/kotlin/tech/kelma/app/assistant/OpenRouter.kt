package tech.kelma.app.assistant

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** OpenRouter's OpenAI-compatible API. Requests go straight from this device; Kelma is not involved. */
internal const val OpenRouterBaseUrl = "https://openrouter.ai/api/v1"

/**
 * The model Kelma's own assistant uses by default: tested with these tools end to end and cheap
 * (about $0.002 for a typical request). Learners can pick any tool-capable model.
 */
internal const val DefaultOpenRouterModel = "google/gemini-3.1-flash-lite"

/** OpenRouter's optional app attribution headers (https://openrouter.ai/docs/api-reference/overview). */
internal val OpenRouterAttributionHeaders = mapOf(
    "HTTP-Referer" to "https://kelma.tech",
    "X-Title" to "Kelma Review",
)

/** The default model's reasoning, as OpenRouter lists it, until the learner picks another model in the menu. */
internal val DefaultOpenRouterReasoning = AssistantReasoning(listOf("high", "medium", "low", "minimal", "none"), "minimal")

/** OpenRouter streams the reply (thinking, tool starts, text) and asks for [effort] when the model reasons. */
internal fun openRouterClient(
    baseUrl: String,
    model: String,
    apiKey: () -> String?,
    httpClient: HttpClient,
    media: Set<AssistantMediaKind> = emptySet(),
    effort: String? = null,
    today: () -> String,
) = OpenAiCompatibleClient(
    baseUrl = baseUrl,
    model = model,
    apiKey = apiKey,
    httpClient = httpClient,
    today = today,
    extraHeaders = OpenRouterAttributionHeaders,
    requestUsageCost = true,
    destinationLabel = "OpenRouter",
    unauthorizedMessage = "OpenRouter rejected the key. Check it in the assistant settings.",
    paymentRequiredMessage = "Your OpenRouter account has no credits left. Add credits on openrouter.ai, then try again.",
    tools = assistantTools(media),
    stream = true,
    reasoningEffort = effort,
)

/**
 * A model a picker offers: chat models that support tool calling, image models, or speech models (with
 * the voices OpenRouter lists for them).
 */
internal data class OpenRouterModel(
    val id: String,
    val name: String,
    val contextLength: Int? = null,
    /** US dollars per million tokens, when OpenRouter lists a price. */
    val promptPerMillion: Double? = null,
    val completionPerMillion: Double? = null,
    val voices: List<String> = emptyList(),
    val reasoning: AssistantReasoning? = null,
) {
    val priceLabel: String?
        get() = if (promptPerMillion == null || completionPerMillion == null) {
            null
        } else if (promptPerMillion == 0.0 && completionPerMillion == 0.0) {
            "free"
        } else {
            "\$${formatPrice(promptPerMillion)} in · \$${formatPrice(completionPerMillion)} out per 1M tokens"
        }

    /** As an entry of the chat header's model menu. */
    fun option(): AssistantModelOption {
        val (maker, shortName) = splitModelName(name, id)
        return AssistantModelOption(id, shortName, maker, detail = priceLabel.orEmpty(), reasoning = reasoning)
    }
}

/** Reads the public model list and checks keys. Neither call is billed. */
internal class OpenRouterCatalog(baseUrl: String, private val httpClient: HttpClient) {
    private val base = normalizeAssistantBaseUrl(baseUrl)

    /** Tool-capable models, sorted by name. The listing is public, so no key is sent. */
    suspend fun toolModels(): List<OpenRouterModel> {
        val response = call {
            httpClient.get("$base/models") {
                parameter("supported_parameters", "tools")
                OpenRouterAttributionHeaders.forEach { (name, value) -> header(name, value) }
            }
        }
        response.throwIfFailed()
        return response.body<ModelList>().data
            .filter { listing -> listing.supportedParameters?.contains("tools") ?: true }
            .map { listing ->
                OpenRouterModel(
                    id = listing.id,
                    name = listing.name.ifBlank { listing.id },
                    contextLength = listing.contextLength,
                    promptPerMillion = listing.pricing?.prompt?.toDoubleOrNull()?.times(1_000_000),
                    completionPerMillion = listing.pricing?.completion?.toDoubleOrNull()?.times(1_000_000),
                    reasoning = listing.reasoningOption(),
                )
            }
            .distinctBy { it.id }
            .sortedBy { it.name.lowercase() }
    }

    /** Models of OpenRouter's Images API, sorted by name (public listing). */
    suspend fun imageModels(): List<OpenRouterModel> =
        listing<ModelList>("images/models").data.map { OpenRouterModel(it.id, it.name.ifBlank { it.id }) }.sortedForPicker()

    /** Models of OpenRouter's speech API with their published voices, sorted by name (public listing). */
    suspend fun speechModels(): List<OpenRouterModel> = listing<SpeechModelList>("audio/speech/models").data.map { model ->
        val voices = model.outputModalities.firstOrNull { it.type == "speech" }?.supportedParameters?.voice?.values.orEmpty()
        OpenRouterModel(model.id, model.name.ifBlank { model.id }, voices = voices)
    }.sortedForPicker()

    private suspend inline fun <reified T> listing(path: String): T {
        val response = call {
            httpClient.get("$base/$path") { OpenRouterAttributionHeaders.forEach { (name, value) -> header(name, value) } }
        }
        response.throwIfFailed()
        return response.body<T>()
    }

    private fun List<OpenRouterModel>.sortedForPicker() = distinctBy { it.id }.sortedBy { it.name.lowercase() }

    /** Confirms OpenRouter accepts [key] before it is stored. */
    suspend fun checkKey(key: String) {
        val response = call {
            httpClient.get("$base/key") {
                bearerAuth(key)
                OpenRouterAttributionHeaders.forEach { (name, value) -> header(name, value) }
            }
        }
        response.throwIfFailed(unauthorized = "OpenRouter rejected this key.")
    }
}

/** Case-insensitive search over model ids and names; every word must match. */
internal fun List<OpenRouterModel>.matching(query: String): List<OpenRouterModel> =
    filter { model -> matchesWords(query, model.id, model.name) }

private fun formatPrice(value: Double): String {
    val cents = kotlin.math.round(value * 100).toLong()
    return if (value >= 0.01 || value == 0.0) "${cents / 100}.${(cents % 100).toString().padStart(2, '0')}" else "<0.01"
}

@Serializable
private data class ModelList(val data: List<ModelListing> = emptyList())

@Serializable
private data class ModelListing(
    val id: String,
    val name: String = "",
    @SerialName("context_length") val contextLength: Int? = null,
    val pricing: ModelPricing? = null,
    @SerialName("supported_parameters") val supportedParameters: List<String>? = null,
    val reasoning: ReasoningListing? = null,
) {
    fun reasoningOption() = openRouterReasoning(
        supportedParameters,
        reasoning?.supportedEfforts,
        reasoning?.defaultEffort,
        mandatory = reasoning?.mandatory == true,
        defaultEnabled = reasoning?.defaultEnabled,
    )
}

/** OpenRouter's per-model reasoning metadata (`/models`). */
@Serializable
private data class ReasoningListing(
    @SerialName("supported_efforts") val supportedEfforts: List<String>? = null,
    @SerialName("default_effort") val defaultEffort: String? = null,
    val mandatory: Boolean? = null,
    @SerialName("default_enabled") val defaultEnabled: Boolean? = null,
)

@Serializable
private data class ModelPricing(val prompt: String? = null, val completion: String? = null)

@Serializable
private data class SpeechModelList(val data: List<SpeechModelListing> = emptyList())

@Serializable
private data class SpeechModelListing(
    val id: String,
    val name: String = "",
    @SerialName("output_modalities") val outputModalities: List<SpeechOutput> = emptyList(),
)

@Serializable
private data class SpeechOutput(
    val type: String = "",
    @SerialName("supported_parameters") val supportedParameters: SpeechParameters? = null,
)

@Serializable
private data class SpeechParameters(val voice: VoiceParameter? = null)

@Serializable
private data class VoiceParameter(val values: List<String>? = null)
