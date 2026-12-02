package tech.kelma.app.assistant

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.io.encoding.Base64

/**
 * Media with a Kelma account: `POST /user/assistant/review/media` (contract C1). The server checks consent
 * and the plan like the review chat, bills the account and stores nothing; the bytes come back here.
 */
internal class KelmaMediaClient(
    endpoint: String,
    private val token: () -> String?,
    private val httpClient: HttpClient,
) : AssistantMediaClient {
    private val base = endpoint.trimEnd('/')

    override val capabilities: Set<AssistantMediaKind> = setOf(AssistantMediaKind.Image, AssistantMediaKind.Speech)

    override suspend fun image(prompt: String, aspect: AssistantImageAspect): GeneratedMedia =
        request(MediaRequest(kind = "image", prompt = prompt, aspect = aspect.wire), AssistantMediaKind.Image)

    override suspend fun speech(text: String, language: String, voice: String?): GeneratedMedia =
        request(MediaRequest(kind = "speech", text = text, language = language, voice = voice), AssistantMediaKind.Speech)

    private suspend fun request(body: MediaRequest, kind: AssistantMediaKind): GeneratedMedia {
        val bearer = token() ?: throw AssistantModelException(
            AssistantModelException.Kind.SignInRequired,
            "Sign in to your kelma.tech account to use the Kelma assistant.",
        )
        val response = call {
            httpClient.post("$base/user/assistant/review/media") {
                bearerAuth(bearer)
                header("X-Kelma-Distribution", KelmaReviewDistribution)
                contentType(ContentType.Application.Json)
                setBody(body)
            }
        }
        response.throwIfFailed()
        val media = response.body<MediaResponse>()
        val type = media.contentType.substringBefore(';').trim().lowercase()
        if (type !in GeneratedMediaTypes || media.kind != body.kind) {
            throw AssistantModelException(AssistantModelException.Kind.Unavailable, "Kelma returned an unexpected file ($type).")
        }
        if (media.dataBase64.length > MaxGeneratedMediaBytes / 3 * 4 + 4) {
            throw AssistantModelException(AssistantModelException.Kind.Unavailable, "The generated file is larger than 8 MiB.")
        }
        val credit = media.attribution?.let { listOf(it.text, it.license).filter(String::isNotBlank).joinToString(" · ") }
        return GeneratedMedia(kind, type, Base64.Default.decode(media.dataBase64), media.model, media.costUsd, credit?.ifBlank { null })
    }
}

@Serializable
private data class MediaRequest(
    val kind: String,
    val prompt: String? = null,
    val aspect: String? = null,
    val text: String? = null,
    val language: String? = null,
    val voice: String? = null,
)

@Serializable
private data class MediaResponse(
    val kind: String = "",
    @SerialName("content_type") val contentType: String = "",
    @SerialName("data_base64") val dataBase64: String = "",
    val model: String = "",
    @SerialName("cost_usd") val costUsd: Double? = null,
    val attribution: MediaAttribution? = null,
)

/** A reused recording's credit, for example `{text: "Hund.ogg by …", license: "CC BY-SA 4.0"}`. */
@Serializable
private data class MediaAttribution(val text: String = "", val license: String = "")
