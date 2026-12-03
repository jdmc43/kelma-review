package tech.kelma.app.assistant

import tech.kelma.app.mediaChecksum

/** What a provider can generate for a card. The tool list sent to the model follows these. */
internal enum class AssistantMediaKind { Image, Speech }

internal enum class AssistantImageAspect(val wire: String, val ratio: String) {
    Square("square", "1:1"),
    Landscape("landscape", "4:3"),
    Portrait("portrait", "3:4"),
    ;

    companion object {
        fun parse(value: String?): AssistantImageAspect =
            entries.firstOrNull { it.wire == value?.trim()?.lowercase() } ?: Square
    }
}

/**
 * A generated picture or recording. It stays in memory, inside a proposal, until the learner applies it.
 * [attribution] credits a reused recording (for example a Wikimedia Commons pronunciation and its licence).
 */
internal class GeneratedMedia(
    val kind: AssistantMediaKind,
    val contentType: String,
    val bytes: ByteArray,
    val model: String,
    val costUsd: Double? = null,
    val attribution: String? = null,
)

/**
 * Generates media for the assistant's media tools: Kelma's API with a Kelma account, OpenRouter with the
 * learner's key. Nothing here touches the collection: the bytes come back to the device and are written
 * only when a proposal is applied.
 */
internal interface AssistantMediaClient {
    val capabilities: Set<AssistantMediaKind>

    suspend fun image(prompt: String, aspect: AssistantImageAspect): GeneratedMedia

    suspend fun speech(text: String, language: String, voice: String?): GeneratedMedia
}

/** Providers without media (a custom endpoint): no media tools are offered. */
internal object NoAssistantMedia : AssistantMediaClient {
    override val capabilities: Set<AssistantMediaKind> = emptySet()

    override suspend fun image(prompt: String, aspect: AssistantImageAspect): GeneratedMedia = unavailable()

    override suspend fun speech(text: String, language: String, voice: String?): GeneratedMedia = unavailable()

    private fun unavailable(): Nothing =
        throw AssistantModelException(AssistantModelException.Kind.Unavailable, "This provider cannot generate media.")
}

/** Media files a proposal carries until Apply; the name is a placeholder the collection may change. */
internal class StagedMedia(val filename: String, val contentType: String, val bytes: ByteArray)

internal const val MaxGeneratedMediaBytes = 8 * 1024 * 1024
internal const val MaxImagePromptChars = 1_000
internal const val MaxSpeechTextChars = 500

private val MediaExtensions = mapOf(
    "image/png" to "png",
    "image/jpeg" to "jpg",
    "image/webp" to "webp",
    "audio/mpeg" to "mp3",
    "audio/ogg" to "ogg",
    "audio/wav" to "wav",
)

internal val GeneratedMediaTypes: Set<String> = MediaExtensions.keys

/** Stages [media] under a content-derived name, so the same bytes always propose the same file. */
internal fun GeneratedMedia.staged(): StagedMedia {
    val type = contentType.substringBefore(';').trim().lowercase()
    val extension = MediaExtensions[type] ?: throw AssistantModelException(
        AssistantModelException.Kind.Unavailable,
        "The provider returned an unsupported file type ($type).",
    )
    if (bytes.isEmpty()) throw AssistantModelException(AssistantModelException.Kind.Unavailable, "The provider returned an empty file.")
    if (bytes.size > MaxGeneratedMediaBytes) {
        throw AssistantModelException(AssistantModelException.Kind.Unavailable, "The generated file is larger than 8 MiB.")
    }
    val prefix = if (kind == AssistantMediaKind.Image) "kelma-picture" else "kelma-speech"
    return StagedMedia("$prefix-${mediaChecksum(bytes).take(12)}.$extension", type, bytes)
}

/** The field markup the reviewer renders: `<img src="…">` for pictures, `[sound:…]` for audio. */
internal fun StagedMedia.marker(filename: String = this.filename): String =
    if (contentType.startsWith("image/")) {
        "<img src=\"${filename.replace("&", "&amp;").replace("\"", "&quot;")}\">"
    } else {
        "[sound:$filename]"
    }
