package tech.kelma.app.assistant

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import tech.kelma.app.InMemoryCredentialVault
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Contract for assistant v2 on the wire: the Kelma stream route (SSE framing, thinking, tool starts, errors),
 * the model menu (`GET /user/assistant/review/models`) and the chosen model, and OpenRouter's streamed chunks.
 */
class AssistantStreamingContractTest {
    private val seen = mutableListOf<HttpRequestData>()

    private fun client(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData) =
        HttpClient(MockEngine { request -> seen += request; handler(request) }) { install(ContentNegotiation) { json(AssistantJson) } }

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun MockRequestHandleScope.events(vararg events: Pair<String, String>) = respond(
        events.joinToString("") { (event, data) -> ": ping\n\nevent: $event\ndata: $data\n\n" },
        HttpStatusCode.OK,
        headersOf(HttpHeaders.ContentType, "text/event-stream; charset=utf-8"),
    )

    private fun HttpRequestData.bodyJson() = Json.parseToJsonElement((body as TextContent).text).jsonObject

    @Test
    fun kelmaStreamRelaysThinkingToolStartsAndTextThenTheFullReply() = runBlocking {
        val http = client {
            events(
                "reasoning" to """{"text":"The answer says Sydney. "}""",
                "reasoning" to """{"text":"Canberra is right."}""",
                "tool" to """{"name":"edit_notes"}""",
                "content" to """{"text":"I prepared "}""",
                "content" to """{"text":"the fix."}""",
                "done" to """{"message":{"role":"assistant","content":"I prepared the fix.","tool_calls":[{"id":"c1","type":"function","function":{"name":"edit_notes","arguments":"{}"}}],"reasoning":"The answer says Sydney. Canberra is right."},"model":"anthropic/claude-sonnet-4.6","keyId":"k1","effort":"low","usage":{"prompt_tokens":9000,"completion_tokens":300,"cost":0.0027}}""",
            )
        }
        val deltas = mutableListOf<AssistantDelta>()
        val reply = KelmaAssistantClient("https://rolling.kelma.tech/async", { "jwt" }, http, model = "k1::anthropic/claude-sonnet-4.6", effort = "low")
            .complete(listOf(AssistantApiMessage.user("fix it")), deltas::add)

        val request = seen.single()
        assertEquals("https://rolling.kelma.tech/async/user/assistant/review/chat/stream", request.url.toString())
        assertEquals("text/event-stream", request.headers[HttpHeaders.Accept])
        assertEquals("kelma-review", request.headers["X-Kelma-Distribution"])
        assertEquals("k1::anthropic/claude-sonnet-4.6", request.bodyJson().getValue("model").jsonPrimitive.content)
        assertEquals("low", request.bodyJson().getValue("effort").jsonPrimitive.content)
        assertEquals(
            listOf(
                AssistantDelta.Thinking("The answer says Sydney. "),
                AssistantDelta.Thinking("Canberra is right."),
                AssistantDelta.ToolStarted("edit_notes"),
                AssistantDelta.Text("I prepared "),
                AssistantDelta.Text("the fix."),
            ),
            deltas,
        )
        assertEquals("I prepared the fix.", reply.message.content)
        assertEquals("edit_notes", reply.message.toolCalls?.single()?.function?.name)
        assertEquals("The answer says Sydney. Canberra is right.", reply.reasoning)
        assertEquals("anthropic/claude-sonnet-4.6", reply.model)
        assertEquals(AssistantUsage(9000, 300, 0.0027), reply.usage)
    }

    @Test
    fun kelmaStreamErrorsMapLikeHttpStatusesAndACutOffStreamSaysSo() = runBlocking {
        suspend fun failure(vararg events: Pair<String, String>) = assertFailsWith<AssistantModelException> {
            KelmaAssistantClient("https://kelma.invalid/async", { "jwt" }, client { events(*events) })
                .complete(listOf(AssistantApiMessage.user("hi")))
        }
        val plan = failure("error" to """{"code":"AI_CREDIT_PLAN_REQUIRED","error":"The assistant needs a Basic or Pro plan.","statusCode":402}""")
        assertEquals(AssistantModelException.Kind.PlanRequired, plan.kind)
        assertEquals("The assistant needs a Basic or Pro plan.", plan.message)
        val model = failure("error" to """{"code":"ASSISTANT_MODEL_UNAVAILABLE","error":"That model isn't available for your account. Choose another one.","statusCode":400}""")
        assertEquals(AssistantModelException.Kind.Invalid, model.kind)
        val outage = failure("error" to """{"code":"ASSISTANT_FAILED","error":"The assistant could not answer right now. Try again.","statusCode":502}""")
        assertEquals(AssistantModelException.Kind.Unavailable, outage.kind)
        val cut = failure("reasoning" to """{"text":"Hmm"}""")
        assertEquals(AssistantModelException.Kind.Unavailable, cut.kind)
        // Consent is refused before the stream starts, with the JSON route's status.
        val consent = assertFailsWith<AssistantModelException> {
            KelmaAssistantClient("https://kelma.invalid/async", { "jwt" }, client { json("""{"code":"AI_CONSENT_REQUIRED","error":"Allow AI processing first."}""", HttpStatusCode(428, "Precondition Required")) })
                .complete(listOf(AssistantApiMessage.user("hi")))
        }
        assertEquals(AssistantModelException.Kind.ConsentRequired, consent.kind)
    }

    @Test
    fun aBufferedJsonAnswerOnTheStreamRouteIsStillAReply() = runBlocking {
        val http = client { json("""{"message":{"role":"assistant","content":"Hello","reasoning":"Greeting."},"model":"g"}""") }
        val deltas = mutableListOf<AssistantDelta>()
        val reply = KelmaAssistantClient("https://kelma.invalid/async", { "jwt" }, http).complete(listOf(AssistantApiMessage.user("hi")), deltas::add)
        assertEquals("Hello", reply.message.content)
        assertEquals("Greeting.", reply.reasoning, "thinking also comes with non-streamed answers")
        assertTrue(deltas.isEmpty())
        assertEquals(1, seen.size)
    }

    @Test
    fun theModelMenuListsWhatTheAccountMayUseAfterAutomatic() = runBlocking {
        val http = client { request ->
            when (request.url.encodedPath) {
                "/async/user/assistant/review/models" -> json(
                    """{"models":[
                      {"id":"included::google/gemini-3.1-flash-lite","name":"Gemini 3.1 Flash Lite","provider":"Google","key_name":"Included Usage","own_key":false,"good_for":"Kelma's default: quick, tested with these tools","price_tier":"low","allowed":true,"default":true,"reasoning":{"efforts":["high","medium","low","minimal","none"],"default_effort":"minimal"}},
                      {"id":"included::anthropic/claude-sonnet-4.6","name":"Claude Sonnet 4.6","provider":"Anthropic","key_name":"Included Usage","own_key":false,"good_for":"Hard requests: thinks carefully, costs more","price_tier":"high","allowed":false,"default":false,"reasoning":null},
                      {"id":"k1::openai/gpt-5-mini","name":"GPT-5 Mini","provider":"OpenAI","key_name":"My OpenRouter","own_key":true,"good_for":"Quick everyday fixes","price_tier":"low","allowed":true,"default":false,"reasoning":null}
                    ]}""",
                )
                "/async/user/ai-consent" -> json("""{"accepted":true,"version":"$KelmaAiConsentVersion"}""")
                else -> error("unexpected ${request.url}")
            }
        }
        val vault = InMemoryCredentialVault().apply { write(kelmaAssistantVaultKey("https://kelma.invalid/async", "a@b.c"), "jwt") }
        val controller = AssistantController(
            InMemoryAssistantSettingsStorage(AssistantDeviceSettings(kelmaEndpoint = "https://kelma.invalid/async", kelmaEmail = "a@b.c")),
            vault, AssistantFixture().collection, http, Dispatchers.Unconfined, today = { "2026-12-03" },
        )
        controller.refresh()
        val menu = controller.modelMenu().getOrThrow()
        assertEquals(listOf("", "included::google/gemini-3.1-flash-lite", "included::anthropic/claude-sonnet-4.6", "k1::openai/gpt-5-mini"), menu.map { it.id })
        assertEquals("Automatic", menu[0].name)
        assertEquals("Your kelma.tech choice: Gemini 3.1 Flash Lite", menu[0].detail)
        assertEquals(AssistantReasoning(listOf("high", "medium", "low", "minimal", "none"), "minimal"), menu[1].reasoning)
        assertEquals(false, menu[2].allowed)
        assertEquals(true, menu[3].ownKey)
        assertEquals("Bearer jwt", seen.first { it.url.encodedPath.endsWith("/models") }.headers[HttpHeaders.Authorization])
        assertEquals("Automatic", controller.connection.value.modelLabel)

        controller.chooseModel(menu[1])
        controller.chooseEffort("high")
        assertEquals("gemini-3.1-flash-lite", controller.connection.value.modelLabel)
        assertEquals("high", controller.connection.value.effort)
        controller.chooseModel(menu[3])
        assertEquals("", controller.settings.value.kelmaEffort, "a new model starts at its default effort")
        assertEquals("k1::openai/gpt-5-mini", controller.settings.value.kelmaModel)
    }

    @Test
    fun aServerWithoutTheMenuOffersOnlyAutomatic() = runBlocking {
        val account = KelmaAssistantAccount("https://kelma.invalid/async", client { json("""{"error":"Not Found"}""", HttpStatusCode.NotFound) })
        assertEquals(emptyList(), account.models("jwt"))
    }

    @Test
    fun serverSentEventsJoinDataLinesAndSkipComments() = runBlocking {
        val events = mutableListOf<Pair<String, String>>()
        ByteReadChannel(": hello\r\nevent: done\r\ndata: {\"a\":\r\ndata: 1}\r\n\r\ndata: plain\n\n").readServerSentEvents { event, data -> events += event to data }
        assertEquals(listOf("done" to "{\"a\":\n1}", "message" to "plain"), events)
    }

    @Test
    fun openRouterChunksRebuildToolCallsThinkingAndUsage() {
        val deltas = mutableListOf<AssistantDelta>()
        val stream = CompletionStream(deltas::add)
        listOf(
            """{"choices":[{"delta":{"reasoning_details":[{"type":"reasoning.summary","summary":"Plan: read, then edit."}]}}]}""",
            """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"search_notes","arguments":"{\"que"}}]}}]}""",
            """{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"ry\":\"Hund\"}"}}]}}]}""",
            """{"choices":[{"delta":{"tool_calls":[{"index":1,"id":"call_2","type":"function","function":{"name":"get_notes","arguments":"{}"}}]}}]}""",
            """{"model":"google/gemini-3.1-flash-lite","choices":[{"delta":{},"finish_reason":"tool_calls"}],"usage":{"prompt_tokens":2600,"completion_tokens":40,"cost":0.00071}}""",
        ).forEach { stream.add(Json.parseToJsonElement(it).jsonObject) }
        val reply = stream.reply("fallback")
        assertEquals(
            listOf(AssistantDelta.Thinking("Plan: read, then edit."), AssistantDelta.ToolStarted("search_notes"), AssistantDelta.ToolStarted("get_notes")),
            deltas,
        )
        assertEquals(listOf("search_notes" to "{\"query\":\"Hund\"}", "get_notes" to "{}"), reply.message.toolCalls.orEmpty().map { it.function.name to it.function.arguments })
        assertNull(reply.message.content)
        assertEquals("Plan: read, then edit.", reply.reasoning)
        assertEquals(AssistantUsage(2600, 40, 0.00071), reply.usage)
        assertEquals("google/gemini-3.1-flash-lite", reply.model)
        val failed = assertFailsWith<AssistantModelException> {
            CompletionStream {}.add(Json.parseToJsonElement("""{"error":{"code":502,"message":"Provider returned error"}}""").jsonObject)
        }
        assertEquals("Provider returned error", failed.message)
        val cut = CompletionStream {}.apply { add(Json.parseToJsonElement("""{"choices":[{"delta":{"content":"Half"}}]}""").jsonObject) }
        assertEquals("The answer was cut off. Try again.", assertFailsWith<AssistantModelException> { cut.reply("m") }.message)
    }

    @Test
    fun openRouterIsAskedForTheChosenEffortOrTheModelsOwnDefault() {
        val reasoning = AssistantReasoning(listOf("high", "medium", "low", "minimal", "none"), "minimal")
        assertEquals("high", requestedEffort(reasoning, "high"))
        assertEquals("minimal", requestedEffort(reasoning, ""), "the default, sent so the provider shares its thoughts")
        assertEquals("minimal", requestedEffort(reasoning, "xhigh"), "an effort the model doesn't take falls back")
        assertNull(requestedEffort(AssistantReasoning(listOf("high", "low")), ""))
        assertNull(requestedEffort(null, "high"), "a model without reasoning is never asked to reason")
        assertEquals(
            AssistantReasoning(listOf("high", "medium", "low", "minimal"), "medium"),
            openRouterReasoning(listOf("tools", "reasoning"), listOf("high", "medium", "low", "minimal", "none"), "medium", mandatory = true, defaultEnabled = null),
        )
        assertNull(openRouterReasoning(listOf("tools"), null, null, mandatory = false, defaultEnabled = null))
    }
}
