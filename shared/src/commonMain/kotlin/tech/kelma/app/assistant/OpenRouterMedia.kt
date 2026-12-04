package tech.kelma.app.assistant

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.io.encoding.Base64

/** OpenRouter's image model for "add a picture" (Gemini 2.5 Flash Image: about $0.04 per picture). */
internal const val DefaultOpenRouterImageModel = "google/gemini-2.5-flash-image"

/**
 * OpenRouter's speech model and voice for "add audio": Grok Voice speaks every language with every voice,
 * returns MP3 and costs about $0.015 per 1,000 characters.
 */
internal const val DefaultOpenRouterSpeechModel = "x-ai/grok-voice-tts-1.0"
internal const val DefaultOpenRouterSpeechVoice = "eve"

/**
 * Pictures through OpenRouter's Images API (`POST /images`) and speech through its OpenAI-compatible
 * speech API (`POST /audio/speech`), straight from this device with the learner's key.
 */
internal class OpenRouterMediaClient(
    baseUrl: String,
    private val imageModel: String,
    private val speechModel: String,
    private val speechVoice: String,
    private val apiKey: () -> String?,
    private val httpClient: HttpClient,
) : AssistantMediaClient {
    private val base = normalizeAssistantBaseUrl(baseUrl)

    override val capabilities: Set<AssistantMediaKind> = buildSet {
        if (imageModel.isNotBlank()) add(AssistantMediaKind.Image)
        if (speechModel.isNotBlank()) add(AssistantMediaKind.Speech)
    }

    override suspend fun image(prompt: String, aspect: AssistantImageAspect): GeneratedMedia {
        val response = call {
            httpClient.post("$base/images") {
                authorize()
                contentType(ContentType.Application.Json)
                setBody(ImageRequest(imageModel, prompt, aspect.ratio))
            }
        }
        response.throwIfFailed(unauthorized = OpenRouterUnauthorized, paymentRequired = OpenRouterNoCredits)
        val body = response.body<ImageResponse>()
        val image = body.data.firstOrNull { !it.b64Json.isNullOrBlank() } ?: throw AssistantModelException(
            AssistantModelException.Kind.Unavailable,
            "$imageModel returned no picture. Try again or choose another image model.",
        )
        val encoded = image.b64Json.orEmpty().substringAfter("base64,")
        if (encoded.length > MaxGeneratedMediaBytes / 3 * 4 + 4) {
            throw AssistantModelException(AssistantModelException.Kind.Unavailable, "The generated picture is larger than 8 MiB.")
        }
        return GeneratedMedia(
            AssistantMediaKind.Image,
            image.mediaType ?: "image/png",
            Base64.Default.decode(encoded),
            imageModel,
            body.usage?.cost,
        )
    }

    override suspend fun speech(text: String, language: String, voice: String?): GeneratedMedia {
        val response = call {
            httpClient.post("$base/audio/speech") {
                authorize()
                contentType(ContentType.Application.Json)
                setBody(speechRequest(text, language, voice ?: speechVoice))
            }
        }
        response.throwIfFailed(unauthorized = OpenRouterUnauthorized, paymentRequired = OpenRouterNoCredits)
        val bytes = response.readRawBytes()
        val type = response.headers[HttpHeaders.ContentType]?.substringBefore(';')?.trim()
            ?.takeIf { it.startsWith("audio/") } ?: "audio/mpeg"
        return GeneratedMedia(AssistantMediaKind.Speech, if (type == "audio/mp3") "audio/mpeg" else type, bytes, speechModel)
    }

    private fun io.ktor.client.request.HttpRequestBuilder.authorize() {
        val key = apiKey() ?: throw AssistantModelException(
            AssistantModelException.Kind.SignInRequired,
            "Add your OpenRouter key in the assistant settings.",
        )
        bearerAuth(key)
        OpenRouterAttributionHeaders.forEach { (name, value) -> header(name, value) }
    }

    /**
     * Speech requests have no language field; most models detect it from the text. Provider options are
     * keyed by provider, so the default voice's provider (xAI) also gets the language as a hint and a
     * one-word card is spoken in the right language; other providers never see it.
     */
    private fun speechRequest(text: String, language: String, voice: String): JsonObject = buildJsonObject {
        put("model", speechModel)
        put("input", text)
        if (voice.isNotBlank()) put("voice", voice)
        put("response_format", "mp3")
        val tag = language.trim()
        if (tag.isNotEmpty()) {
            putJsonObject("provider") {
                putJsonObject("options") {
                    putJsonObject("xai") { put("language", tag) }
                }
            }
        }
    }
}

private const val OpenRouterUnauthorized = "OpenRouter rejected the key. Check it in the assistant settings."
private const val OpenRouterNoCredits =
    "Your OpenRouter account has no credits left. Add credits on openrouter.ai, then try again."

@Serializable
private data class ImageRequest(
    val model: String,
    val prompt: String,
    @SerialName("aspect_ratio") val aspectRatio: String,
    @SerialName("response_format") val responseFormat: String = "b64_json",
    val n: Int = 1,
)

@Serializable
private data class ImageResponse(val data: List<ImageData> = emptyList(), val usage: UsageBody? = null)

@Serializable
private data class ImageData(
    @SerialName("b64_json") val b64Json: String? = null,
    @SerialName("media_type") val mediaType: String? = null,
)
