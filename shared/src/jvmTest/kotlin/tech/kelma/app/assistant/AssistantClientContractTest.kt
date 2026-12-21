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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssistantClientContractTest {
    private val seen = mutableListOf<HttpRequestData>()

    private fun client(handler: suspend MockRequestHandleScope.(HttpRequestData) -> io.ktor.client.request.HttpResponseData) =
        HttpClient(MockEngine { request -> seen += request; handler(request) }) { install(ContentNegotiation) { json(AssistantJson) } }

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun HttpRequestData.bodyJson() = Json.parseToJsonElement((body as TextContent).text).jsonObject

    @Test
    fun kelmaClientPostsTheConversationWithSpecVersionAndReturnsToolCalls() = runBlocking {
        // A server without the stream route (404) answers through the JSON route, as before.
        val http = client { request ->
            if (request.url.encodedPath.endsWith("/stream")) {
                json("""{"error":"Not Found"}""", HttpStatusCode.NotFound)
            } else {
                json("""{"message":{"role":"assistant","content":null,"tool_calls":[{"id":"c1","type":"function","function":{"name":"search_notes","arguments":"{\"query\":\"\"}"}}],"reasoning_details":[{"type":"reasoning.encrypted","data":"x"}]},"model":"google/gemini","usage":{"prompt_tokens":5100,"completion_tokens":40}}""")
            }
        }
        val reply = KelmaAssistantClient("https://rolling.kelma.tech/async/", { "jwt" }, http)
            .complete(listOf(AssistantApiMessage.user("hi")))

        assertEquals("https://rolling.kelma.tech/async/user/assistant/review/chat/stream", seen.first().url.toString())
        val request = seen.last()
        assertEquals(2, seen.size)
        assertEquals("https://rolling.kelma.tech/async/user/assistant/review/chat", request.url.toString())
        assertTrue("model" !in request.bodyJson() && "effort" !in request.bodyJson(), "no choice: the account's kelma.tech model")
        assertEquals("Bearer jwt", request.headers[HttpHeaders.Authorization])
        assertEquals("kelma-review", request.headers["X-Kelma-Distribution"])
        assertEquals(2, request.bodyJson().getValue("spec_version").jsonPrimitive.content.toInt())
        assertEquals("search_notes", reply.message.toolCalls?.single()?.function?.name)
        assertTrue(reply.message.reasoningDetails != null, "reasoning details are echoed back on the next turn")
        assertEquals(AssistantUsage(5100, 40), reply.usage)
        assertEquals("rolling.kelma.tech", KelmaAssistantClient("https://rolling.kelma.tech/async", { null }, http).destination)
    }

    @Test
    fun kelmaErrorsMapToActionableKinds() = runBlocking {
        val cases = mapOf(
            HttpStatusCode.Unauthorized to AssistantModelException.Kind.SignInRequired,
            HttpStatusCode(428, "Precondition Required") to AssistantModelException.Kind.ConsentRequired,
            HttpStatusCode.PaymentRequired to AssistantModelException.Kind.PlanRequired,
            HttpStatusCode.TooManyRequests to AssistantModelException.Kind.Busy,
            HttpStatusCode.BadGateway to AssistantModelException.Kind.Unavailable,
        )
        cases.forEach { (status, kind) ->
            val http = client { json("""{"code":"X","error":"Server said no"}""", status) }
            val failure = assertFailsWith<AssistantModelException> {
                KelmaAssistantClient("https://kelma.invalid/async", { "jwt" }, http).complete(listOf(AssistantApiMessage.user("hi")))
            }
            assertEquals(kind, failure.kind, "HTTP ${status.value}")
        }
        val missing = assertFailsWith<AssistantModelException> {
            KelmaAssistantClient("https://kelma.invalid/async", { null }, client { error("no request") })
                .complete(listOf(AssistantApiMessage.user("hi")))
        }
        assertEquals(AssistantModelException.Kind.SignInRequired, missing.kind)
    }

    @Test
    fun billingOutagesAreTemporaryAndRateLimitsSayWhenToRetry() = runBlocking {
        suspend fun failure(status: HttpStatusCode, body: String, retryAfter: String? = null): AssistantModelException {
            val headers = listOfNotNull(HttpHeaders.ContentType to listOf("application/json"), retryAfter?.let { HttpHeaders.RetryAfter to listOf(it) })
            val http = client { respond(body, status, io.ktor.http.headersOf(*headers.toTypedArray())) }
            return assertFailsWith {
                KelmaMediaClient("https://kelma.invalid/async", { "jwt" }, http).image("A dog", AssistantImageAspect.Square)
            }
        }
        val outage = failure(HttpStatusCode.ServiceUnavailable, """{"code":"AI_CREDIT_UNAVAILABLE","error":"Billing is unavailable."}""")
        assertEquals(AssistantModelException.Kind.Unavailable, outage.kind, "a billing outage offers Retry, not Plans")
        val plan = failure(HttpStatusCode.PaymentRequired, """{"code":"AI_CREDIT_PLAN_REQUIRED","error":"Needs a plan."}""")
        assertEquals(AssistantModelException.Kind.PlanRequired, plan.kind)
        val limited = failure(
            HttpStatusCode.TooManyRequests,
            """{"code":"ASSISTANT_MEDIA_RATE_LIMITED","error":"Try again in 2 min."}""",
            retryAfter = "120",
        )
        assertEquals(AssistantModelException.Kind.Busy, limited.kind)
        assertEquals(120_000L, limited.retryAfterMillis)
        assertNull(failure(HttpStatusCode.TooManyRequests, """{"code":"ASSISTANT_MEDIA_BUSY","error":"Busy"}""").retryAfterMillis)
        assertNull(failure(HttpStatusCode.TooManyRequests, "{}", retryAfter = "Wed, 21 Oct 2026 07:28:00 GMT").retryAfterMillis)
    }

    @Test
    fun plansOpenThePricingSectionOfTheAccountsSite() {
        assertEquals("https://kelmaimmersion.com/#pricing", kelmaPlansUrl(DefaultAssistantKelmaEndpoint))
        assertEquals("https://rolling.kelma.tech/#pricing", kelmaPlansUrl("https://rolling.kelma.tech/async/"))
        assertEquals("http://localhost:3001/#pricing", kelmaPlansUrl("http://localhost:3001/async"))
        assertEquals("https://kelmaimmersion.com/#pricing", kelmaPlansUrl("not a url"))
    }

    @Test
    fun accountSignsInAndRecordsConsent() = runBlocking {
        val http = client { request ->
            when (request.url.encodedPath) {
                "/async/anon/log_in" -> json("""{"token":"jwt-1","isPaid":true}""")
                "/async/user/ai-consent" -> json("""{"version":"$KelmaAiConsentVersion","accepted":${request.method.value == "PUT"}}""")
                else -> error("unexpected ${request.url}")
            }
        }
        val account = KelmaAssistantAccount("https://kelma.invalid/async", http)
        assertEquals("jwt-1", account.signIn(" Me@Example.com ", "pw"))
        assertEquals("me@example.com", seen.first().bodyJson().getValue("email").jsonPrimitive.content)
        assertEquals(false, account.consentAccepted("jwt-1"))
        account.acceptConsent("jwt-1")
        assertEquals(KelmaAiConsentVersion, seen.last().bodyJson().getValue("version").jsonPrimitive.content)
    }

    @Test
    fun openAiCompatibleClientSendsPromptAndToolsAndDropsUnknownTools() = runBlocking {
        val http = client {
            json("""{"model":"gpt-x","choices":[{"message":{"role":"assistant","content":"ok","tool_calls":[{"id":"a","type":"function","function":{"name":"get_collection_overview","arguments":"{}"}},{"id":"b","type":"function","function":{"name":"rm_rf","arguments":"{}"}},{"id":"c","type":"function","function":{"name":"generate_image","arguments":"{}"}}]}}],"usage":{"prompt_tokens":10,"completion_tokens":2}}""")
        }
        val client = OpenAiCompatibleClient("https://api.example.com/v1/chat/completions", "gpt-x", { "sk-test" }, http) { "2026-12-01" }
        val reply = client.complete(listOf(AssistantApiMessage.user("hi"), AssistantApiMessage(role = "assistant", content = "x", reasoningDetails = Json.parseToJsonElement("[1]"))))

        val request = seen.single()
        assertEquals("https://api.example.com/v1/chat/completions", request.url.toString())
        assertEquals("Bearer sk-test", request.headers[HttpHeaders.Authorization])
        val body = request.bodyJson()
        val messages = body.getValue("messages").jsonArray
        assertEquals("system", messages.first().jsonObject.getValue("role").jsonPrimitive.content)
        assertTrue(messages.first().jsonObject.getValue("content").jsonPrimitive.content.endsWith("Today is 2026-12-01."))
        assertNull(messages.last().jsonObject["reasoning_details"])
        // A custom endpoint cannot generate media: no media tools are offered and a media call is dropped.
        val offered = body.getValue("tools").jsonArray.map { it.jsonObject.getValue("function").jsonObject.getValue("name").jsonPrimitive.content }
        assertEquals(AssistantTools.size - AssistantMediaTools.size, offered.size)
        assertTrue(AssistantToolNames.GenerateImage !in offered)
        assertEquals(listOf("get_collection_overview"), reply.message.toolCalls?.map { it.function.name })
        assertEquals("api.example.com", client.destination)
    }

    @Test
    fun customEndpointsMustUseHttpsUnlessLocal() {
        assertEquals("https://openrouter.ai/api/v1", normalizeAssistantBaseUrl(" https://openrouter.ai/api/v1/ "))
        assertEquals("http://localhost:11434/v1", normalizeAssistantBaseUrl("http://localhost:11434/v1"))
        assertEquals("http://192.168.1.20:1234/v1", normalizeAssistantBaseUrl("http://192.168.1.20:1234/v1"))
        assertFailsWith<IllegalArgumentException> { normalizeAssistantBaseUrl("http://api.example.com/v1") }
        assertFailsWith<IllegalArgumentException> { normalizeAssistantBaseUrl("api.example.com") }
    }
}
