package tech.kelma.app.assistant

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** C1 (Kelma's media route) and OpenRouter's Images and speech APIs, against Ktor's MockEngine. */
class AssistantMediaClientContractTest {
    private val seen = mutableListOf<HttpRequestData>()
    private val png = byteArrayOf(-119, 80, 78, 71, 1, 2, 3)

    private fun client(handler: suspend MockRequestHandleScope.(HttpRequestData) -> io.ktor.client.request.HttpResponseData) =
        HttpClient(MockEngine { request -> seen += request; handler(request) }) { install(ContentNegotiation) { json(AssistantJson) } }

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun HttpRequestData.bodyJson() = Json.parseToJsonElement((body as TextContent).text).jsonObject

    @Test
    fun kelmaMediaPostsC1RequestsAndDecodesTheFile() = runBlocking {
        val encoded = Base64.Default.encode(png)
        val http = client { request ->
            if (request.bodyJson().getValue("kind").jsonPrimitive.content == "image") {
                json("""{"kind":"image","content_type":"image/png","data_base64":"$encoded","model":"google/gemini-2.5-flash-image","cost_usd":0.039,"attribution":null}""")
            } else {
                json("""{"kind":"speech","content_type":"audio/mpeg","data_base64":"$encoded","model":"commons","cost_usd":0,"attribution":{"text":"Hund.ogg by X","source_url":"https://commons.wikimedia.org/x","license":"CC BY-SA 4.0","license_url":"https://creativecommons.org/licenses/by-sa/4.0/"}}""")
            }
        }
        val media = KelmaMediaClient("https://rolling.kelma.tech/async/", { "jwt" }, http)

        val image = media.image("A dog", AssistantImageAspect.Landscape)
        val speech = media.speech("der Hund", "de", voice = null)

        val (imageRequest, speechRequest) = seen
        assertEquals("https://rolling.kelma.tech/async/user/assistant/review/media", imageRequest.url.toString())
        assertEquals("Bearer jwt", imageRequest.headers[HttpHeaders.Authorization])
        assertEquals("kelma-review", imageRequest.headers["X-Kelma-Distribution"])
        assertEquals(mapOf("kind" to "image", "prompt" to "A dog", "aspect" to "landscape"), imageRequest.bodyJson().mapValues { it.value.jsonPrimitive.content })
        assertEquals(mapOf("kind" to "speech", "text" to "der Hund", "language" to "de"), speechRequest.bodyJson().mapValues { it.value.jsonPrimitive.content })
        assertTrue(image.bytes.contentEquals(png))
        assertEquals("image/png", image.contentType)
        assertEquals(0.039, image.costUsd)
        assertNull(image.attribution)
        assertEquals("Hund.ogg by X · CC BY-SA 4.0", speech.attribution)
    }

    @Test
    fun kelmaMediaErrorsUseTheChatRoutesKinds() = runBlocking {
        val cases = mapOf(
            HttpStatusCode(428, "Precondition Required") to AssistantModelException.Kind.ConsentRequired,
            HttpStatusCode.PaymentRequired to AssistantModelException.Kind.PlanRequired,
            HttpStatusCode.TooManyRequests to AssistantModelException.Kind.Busy,
            HttpStatusCode.PayloadTooLarge to AssistantModelException.Kind.Invalid,
            HttpStatusCode.BadGateway to AssistantModelException.Kind.Unavailable,
        )
        cases.forEach { (status, kind) ->
            val http = client { json("""{"code":"X","error":"Nope"}""", status) }
            val failure = assertFailsWith<AssistantModelException> {
                KelmaMediaClient("https://kelma.tech/async", { "jwt" }, http).image("A dog", AssistantImageAspect.Square)
            }
            assertEquals(kind, failure.kind, "$status")
        }
        val wrongType = client { json("""{"kind":"image","content_type":"text/html","data_base64":"PGI+","model":"x"}""") }
        assertFailsWith<AssistantModelException> {
            KelmaMediaClient("https://kelma.tech/async", { "jwt" }, wrongType).image("A dog", AssistantImageAspect.Square)
        }
        val signedOut = assertFailsWith<AssistantModelException> {
            KelmaMediaClient("https://kelma.tech/async", { null }, client { json("{}") }).speech("Hund", "de", null)
        }
        assertEquals(AssistantModelException.Kind.SignInRequired, signedOut.kind)
    }

    @Test
    fun openRouterImagesUseTheImagesApiWithTheLearnersKey() = runBlocking {
        val http = client {
            json("""{"created":1,"data":[{"b64_json":"${Base64.Default.encode(png)}","media_type":"image/png"}],"usage":{"prompt_tokens":0,"completion_tokens":1290,"cost":0.0387}}""")
        }
        val media = OpenRouterMediaClient("https://openrouter.ai/api/v1", DefaultOpenRouterImageModel, DefaultOpenRouterSpeechModel, "eve", { "sk-or-x" }, http)

        val image = media.image("A dog", AssistantImageAspect.Portrait)

        val request = seen.single()
        assertEquals("https://openrouter.ai/api/v1/images", request.url.toString())
        assertEquals("Bearer sk-or-x", request.headers[HttpHeaders.Authorization])
        assertEquals("Kelma Review", request.headers["X-Title"])
        val body = request.bodyJson()
        assertEquals("google/gemini-2.5-flash-image", body.getValue("model").jsonPrimitive.content)
        assertEquals("3:4", body.getValue("aspect_ratio").jsonPrimitive.content)
        assertEquals("b64_json", body.getValue("response_format").jsonPrimitive.content)
        assertTrue(image.bytes.contentEquals(png))
        assertEquals(0.0387, image.costUsd)
        assertEquals(AssistantMediaKind.entries.toSet(), media.capabilities)
    }

    @Test
    fun openRouterSpeechReturnsTheRawAudioAndHintsTheLanguage() = runBlocking {
        val mp3 = byteArrayOf(73, 68, 51, 4)
        val http = client { respond(mp3, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "audio/mpeg")) }
        val media = OpenRouterMediaClient("https://openrouter.ai/api/v1", DefaultOpenRouterImageModel, DefaultOpenRouterSpeechModel, "eve", { "sk-or-x" }, http)

        val speech = media.speech("der Hund", "de", voice = null)

        val request = seen.single()
        assertEquals("https://openrouter.ai/api/v1/audio/speech", request.url.toString())
        val body = request.bodyJson()
        assertEquals("x-ai/grok-voice-tts-1.0", body.getValue("model").jsonPrimitive.content)
        assertEquals("der Hund", body.getValue("input").jsonPrimitive.content)
        assertEquals("eve", body.getValue("voice").jsonPrimitive.content)
        assertEquals("mp3", body.getValue("response_format").jsonPrimitive.content)
        assertEquals("""{"options":{"xai":{"language":"de"}}}""", body.getValue("provider").toString())
        assertTrue(speech.bytes.contentEquals(mp3))
        assertEquals("audio/mpeg", speech.contentType)
    }

    @Test
    fun openRouterCreditAndKeyProblemsAreTheLearnersOpenRouterAccount() = runBlocking {
        val noCredit = client { json("""{"error":{"message":"Insufficient credits","code":402}}""", HttpStatusCode.PaymentRequired) }
        val failure = assertFailsWith<AssistantModelException> {
            OpenRouterMediaClient("https://openrouter.ai/api/v1", "m", "", "", { "k" }, noCredit).image("x", AssistantImageAspect.Square)
        }
        assertTrue("OpenRouter account has no credits" in failure.message.orEmpty())
        val noKey = assertFailsWith<AssistantModelException> {
            OpenRouterMediaClient("https://openrouter.ai/api/v1", "m", "", "", { null }, client { json("{}") }).image("x", AssistantImageAspect.Square)
        }
        assertEquals(AssistantModelException.Kind.SignInRequired, noKey.kind)
        assertEquals(setOf(AssistantMediaKind.Image), OpenRouterMediaClient("https://openrouter.ai/api/v1", "m", "", "", { null }, noCredit).capabilities)
    }
}
