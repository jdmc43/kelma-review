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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import tech.kelma.app.CredentialVault
import tech.kelma.app.InMemoryCredentialVault
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * OpenRouter with the learner's own key, without any Kelma or KelmaSync account. A fake OpenRouter
 * (MockEngine) records every request, so the tests also prove nothing goes to a Kelma host.
 */
class OpenRouterAssistantTest {
    private val seen = mutableListOf<HttpRequestData>()
    private val goodKey = "sk-or-v1-test-good"

    private fun MockRequestHandleScope.json(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
        respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))

    private fun HttpRequestData.bodyJson() = Json.parseToJsonElement((body as TextContent).text).jsonObject

    /** A fake OpenRouter: key check, model listing, and chat completions answered from [turns]. */
    private fun fakeOpenRouter(turns: List<AssistantApiMessage> = emptyList(), chatStatus: HttpStatusCode = HttpStatusCode.OK): HttpClient {
        var turn = 0
        return HttpClient(MockEngine { request ->
            seen += request
            val authorized = request.headers[HttpHeaders.Authorization] == "Bearer $goodKey"
            when (request.url.encodedPath) {
                "/api/v1/key" -> if (authorized) {
                    json("""{"data":{"label":"sk-or-v1-tes...","limit":null,"usage":0.01}}""")
                } else {
                    json("""{"error":{"message":"No auth credentials found","code":401}}""", HttpStatusCode.Unauthorized)
                }
                "/api/v1/models" -> json(ModelsJson)
                "/api/v1/chat/completions" -> when {
                    !authorized -> json("""{"error":{"message":"User not found.","code":401}}""", HttpStatusCode.Unauthorized)
                    chatStatus != HttpStatusCode.OK ->
                        json("""{"error":{"message":"Insufficient credits","code":${chatStatus.value}}}""", chatStatus)
                    request.bodyJson()["stream"]?.jsonPrimitive?.boolean == true ->
                        respond(streamedCompletion(turns[turn++]), HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "text/event-stream"))
                    else -> json(completion(turns[turn++]))
                }
                else -> error("unexpected ${request.url}")
            }
        }) { install(ContentNegotiation) { json(AssistantJson) } }
    }

    private fun completion(message: AssistantApiMessage) =
        """{"model":"google/gemini-3.1-flash-lite","choices":[{"message":${AssistantJson.encodeToString(message)}}],""" +
            """"usage":{"prompt_tokens":2600,"completion_tokens":40,"total_tokens":2640,"cost":0.00071}}"""

    /** The same turn as OpenRouter streams it: thinking, text in pieces, tool calls in pieces, then usage. */
    private fun streamedCompletion(message: AssistantApiMessage): String {
        val chunks = buildList {
            add("""{"choices":[{"delta":{"role":"assistant","reasoning":"Checking the deck. "}}]}""")
            message.content?.let { text ->
                text.chunked((text.length + 1) / 2).forEach { add("""{"choices":[{"delta":{"content":${Json.encodeToString(it)}}}]}""") }
            }
            message.toolCalls.orEmpty().forEachIndexed { index, call ->
                val half = call.function.arguments.length / 2
                add(
                    """{"choices":[{"delta":{"tool_calls":[{"index":$index,"id":"${call.id}","type":"function",""" +
                        """"function":{"name":"${call.function.name}","arguments":${Json.encodeToString(call.function.arguments.take(half))}}}]}}]}""",
                )
                add("""{"choices":[{"delta":{"tool_calls":[{"index":$index,"function":{"arguments":${Json.encodeToString(call.function.arguments.drop(half))}}}]}}]}""")
            }
            add("""{"model":"google/gemini-3.1-flash-lite","choices":[{"delta":{},"finish_reason":"stop"}],""" +
                """"usage":{"prompt_tokens":2600,"completion_tokens":40,"total_tokens":2640,"cost":0.00071}}""")
        }
        return chunks.joinToString("") { ": OPENROUTER PROCESSING\n\ndata: $it\n\n" } + "data: [DONE]\n\n"
    }

    private fun controller(
        http: HttpClient,
        vault: CredentialVault = InMemoryCredentialVault(),
        storage: InMemoryAssistantSettingsStorage = InMemoryAssistantSettingsStorage(),
        fixture: AssistantFixture = AssistantFixture(),
    ) = AssistantController(storage, vault, fixture.collection, http, Dispatchers.Unconfined, today = { "2026-12-02" })

    @Test
    fun clientSendsAttributionHeadersAsksForCostAndReportsIt() = runBlocking {
        val http = fakeOpenRouter(listOf(textTurn("Hello")))
        val client = openRouterClient(OpenRouterBaseUrl, "google/gemini-3.1-flash-lite", { goodKey }, http) { "2026-12-02" }
        val reply = client.complete(listOf(AssistantApiMessage.user("hi")))

        val request = seen.single()
        assertEquals("https://openrouter.ai/api/v1/chat/completions", request.url.toString())
        assertEquals("Bearer $goodKey", request.headers[HttpHeaders.Authorization])
        assertEquals("https://kelma.tech", request.headers["HTTP-Referer"])
        assertEquals("Kelma Review", request.headers["X-Title"])
        val body = request.bodyJson()
        assertEquals("google/gemini-3.1-flash-lite", body.getValue("model").jsonPrimitive.content)
        assertTrue(body.getValue("usage").jsonObject.getValue("include").jsonPrimitive.boolean)
        assertEquals(AssistantUsage(2600, 40, 0.00071), reply.usage)
        assertEquals("OpenRouter", client.destination)
    }

    @Test
    fun openRouterErrorsSayWhatToFix() = runBlocking {
        val badKey = assertFailsWith<AssistantModelException> {
            openRouterClient(OpenRouterBaseUrl, "m", { "sk-or-wrong" }, fakeOpenRouter()) { "d" }.complete(listOf(AssistantApiMessage.user("hi")))
        }
        assertEquals(AssistantModelException.Kind.SignInRequired, badKey.kind)
        assertTrue("OpenRouter rejected the key" in badKey.message.orEmpty(), badKey.message)

        val noCredits = assertFailsWith<AssistantModelException> {
            openRouterClient(OpenRouterBaseUrl, "m", { goodKey }, fakeOpenRouter(chatStatus = HttpStatusCode.PaymentRequired)) { "d" }
                .complete(listOf(AssistantApiMessage.user("hi")))
        }
        // Not Kelma's "Plans": it is the learner's OpenRouter balance.
        assertEquals(AssistantModelException.Kind.Invalid, noCredits.kind)
        assertTrue("OpenRouter account has no credits" in noCredits.message.orEmpty())

        val provider = assertFailsWith<AssistantModelException> {
            openRouterClient(OpenRouterBaseUrl, "m", { goodKey }, fakeOpenRouter(chatStatus = HttpStatusCode.NotFound)) { "d" }
                .complete(listOf(AssistantApiMessage.user("hi")))
        }
        assertEquals("Insufficient credits", provider.message, "OpenRouter's nested {error:{message}} is shown")
    }

    @Test
    fun catalogListsOnlyToolModelsWithPricesAndSearch() = runBlocking {
        val models = OpenRouterCatalog(OpenRouterBaseUrl, fakeOpenRouter()).toolModels()
        assertEquals("tools", seen.single().url.parameters["supported_parameters"])
        assertNull(seen.single().headers[HttpHeaders.Authorization], "the public listing is fetched without the key")
        assertEquals(listOf("anthropic/claude-haiku-4.5", "google/gemini-3.1-flash-lite", "meta/free-tools"), models.map { it.id })
        val lite = models.single { it.id == "google/gemini-3.1-flash-lite" }
        assertEquals("\$0.25 in · \$1.50 out per 1M tokens", lite.priceLabel)
        assertEquals("free", models.single { it.id == "meta/free-tools" }.priceLabel)
        assertEquals(listOf("google/gemini-3.1-flash-lite"), models.matching("gemini lite").map { it.id })
        assertEquals(listOf("anthropic/claude-haiku-4.5"), models.matching("  HAIKU ").map { it.id })
        assertEquals(models, models.matching(""))
    }

    @Test
    fun keyIsCheckedThenKeptOnlyInTheVaultAndCanBeRemoved() = runBlocking {
        val vault = InMemoryCredentialVault()
        val storage = InMemoryAssistantSettingsStorage()
        val controller = controller(fakeOpenRouter(), vault, storage)
        controller.chooseProvider(AssistantProvider.OpenRouter)
        assertFalse(controller.connection.value.ready)

        val rejected = controller.saveOpenRouterKey("sk-or-wrong")
        assertEquals("OpenRouter rejected this key.", rejected)
        assertNull(vault.read(openRouterVaultKey(OpenRouterBaseUrl)), "a rejected key is not stored")

        assertNull(controller.saveOpenRouterKey("  $goodKey  "))
        assertEquals(goodKey, vault.read(openRouterVaultKey(OpenRouterBaseUrl)))
        assertTrue(controller.connection.value.ready)
        assertEquals(AssistantProvider.OpenRouter, storage.loadAssistantSettings().provider)
        val persisted = AssistantJson.encodeToString(storage.loadAssistantSettings())
        assertFalse(goodKey in persisted, "the key never reaches the device settings: $persisted")

        controller.removeOpenRouterKey()
        assertNull(vault.read(openRouterVaultKey(OpenRouterBaseUrl)))
        assertFalse(controller.connection.value.openRouterKeySaved)
        controller.session.send("hi")
        assertEquals(AssistantModelException.Kind.SignInRequired, controller.session.state.value.error?.kind)
        assertTrue(seen.none { it.url.encodedPath.endsWith("/chat/completions") }, "no chat request without a key")
    }

    @Test
    fun aKeyIsNeverSentToAnotherBaseUrl() = runBlocking {
        val vault = InMemoryCredentialVault()
        val controller = controller(fakeOpenRouter(), vault)
        assertNull(controller.saveOpenRouterKey(goodKey))
        assertNull(controller.setOpenRouterBaseUrl("https://proxy.example.com/api/v1/"))
        assertEquals("https://proxy.example.com/api/v1", controller.settings.value.openRouterBaseUrl)
        assertFalse(controller.connection.value.openRouterKeySaved, "the openrouter.ai key does not follow the URL")
        assertNull(vault.read(openRouterVaultKey("https://proxy.example.com/api/v1")))
        assertTrue(controller.setOpenRouterBaseUrl("http://proxy.example.com/v1") != null, "plain http to the internet is refused")
        assertNull(controller.setOpenRouterBaseUrl(OpenRouterBaseUrl))
        assertTrue(controller.connection.value.openRouterKeySaved)
    }

    @Test
    fun signedOutConversationCreatesNotesAppliesAndUndoesThroughOpenRouterOnly() = runBlocking {
        val fixture = AssistantFixture()
        val http = fakeOpenRouter(
            listOf(
                toolTurn(AssistantToolNames.CreateNotes to args {
                    put("deck", "German::Nouns")
                    put("note_type", "Vocab")
                    putJsonArray("notes") {
                        addJsonObject { putJsonObject("fields") { put("Word", "Baum"); put("Meaning", "tree") } }
                    }
                }),
                textTurn("I prepared 1 note."),
            ),
        )
        val controller = controller(http, fixture = fixture)
        assertNull(controller.saveOpenRouterKey(goodKey))
        controller.chooseModel(AssistantModelOption("anthropic/claude-haiku-4.5", "Claude Haiku 4.5"))
        assertEquals("anthropic/claude-haiku-4.5", controller.connection.value.chatModel)
        assertNull(controller.acceptConsent())

        controller.session.send("Turn this into a card: Baum - tree")
        val state = controller.session.state.value
        assertNull(state.error)
        val proposal = state.proposals.values.single()
        controller.session.apply(proposal.id)
        assertEquals(setOf("Baum"), fixture.store.loadLocalContent().notes.values.map { it.fields.first() }.toSet())
        controller.session.undo(proposal.id)
        assertTrue(fixture.store.loadLocalContent().notes.isEmpty())

        val chats = seen.filter { it.url.encodedPath.endsWith("/chat/completions") }
        assertEquals(2, chats.size)
        assertTrue(chats.all { it.bodyJson().getValue("model").jsonPrimitive.content == "anthropic/claude-haiku-4.5" })
        val offered = chats.first().bodyJson().getValue("tools").toString()
        assertTrue("generate_image" in offered && "generate_speech" in offered, "OpenRouter can generate media")
        assertEquals(setOf("openrouter.ai"), seen.map { it.url.host }.toSet(), "no request reaches Kelma or KelmaSync")
        val usage = assertNotNull(controller.session.state.value.usage)
        assertEquals(0.00142, assertNotNull(usage.cost), 1e-9)
        assertEquals(5200, usage.promptTokens)
        assertTrue(chats.all { it.bodyJson()["stream"]?.jsonPrimitive?.boolean == true }, "OpenRouter replies stream")
        assertTrue(chats.none { "reasoning" in it.bodyJson() }, "a model picked without reasoning metadata is not asked to reason")
    }

    @Test
    fun thirdPartyConsentIsAskedOncePerProviderAndBaseUrlAndCanBeRevoked() = runBlocking {
        val storage = InMemoryAssistantSettingsStorage()
        val vault = InMemoryCredentialVault()
        val http = fakeOpenRouter(listOf(textTurn("Hello")))
        val controller = controller(http, vault, storage)
        assertNull(controller.saveOpenRouterKey(goodKey))
        assertEquals(false, controller.connection.value.consentAccepted)

        controller.session.send("Hi")
        assertEquals(AssistantModelException.Kind.ConsentRequired, controller.session.state.value.error?.kind)
        assertTrue(seen.none { it.url.encodedPath.endsWith("/chat/completions") }, "nothing is sent before consent")

        assertNull(controller.acceptConsent())
        assertEquals(setOf("openrouter:$OpenRouterBaseUrl"), storage.loadAssistantSettings().providerConsents)
        val reopened = controller(http, vault, storage).apply { refresh() }
        assertEquals(true, reopened.connection.value.consentAccepted, "remembered on this device")

        assertNull(controller.setOpenRouterBaseUrl("https://router.example.com/api/v1"))
        assertEquals(false, controller.connection.value.consentAccepted, "another base URL asks again")
        assertNull(controller.setOpenRouterBaseUrl(OpenRouterBaseUrl))
        assertEquals(true, controller.connection.value.consentAccepted)

        controller.revokeConsent()
        assertEquals(false, controller.connection.value.consentAccepted)
        assertTrue(storage.loadAssistantSettings().providerConsents.isEmpty())
    }

    @Test
    fun mediaFollowsTheProvider() = runBlocking {
        val controller = controller(fakeOpenRouter())
        controller.refresh()
        assertEquals(AssistantMediaKind.entries.toSet(), controller.connection.value.media, "Kelma generates both")
        controller.chooseProvider(AssistantProvider.OpenRouter)
        assertEquals(AssistantMediaKind.entries.toSet(), controller.connection.value.media)
        assertEquals(DefaultOpenRouterImageModel, controller.connection.value.imageModel)
        controller.chooseOpenRouterSpeechModel(OpenRouterModel("elevenlabs/eleven-flash-v2.5", "Eleven", voices = listOf("sarah", "adam")))
        assertEquals("sarah", controller.settings.value.openRouterSpeechVoice, "a new speech model starts with its first voice")
        controller.chooseProvider(AssistantProvider.Custom)
        assertEquals(emptySet(), controller.connection.value.media, "a custom endpoint generates nothing")
    }

    @Test
    fun usageTextShowsTokensAndCost() {
        assertNull(AssistantUiState().usage)
        assertEquals("12,345 tokens in · 456 out", tech.kelma.app.usageText(AssistantUsage(12_345, 456)))
        assertEquals("5,200 tokens in · 80 out · \$0.0014", tech.kelma.app.usageText(AssistantUsage(5_200, 80, 0.00142)))
        assertEquals("<\$0.0001", tech.kelma.app.formatUsd(0.00004))
    }

    private companion object {
        val ModelsJson = """{"data":[
            {"id":"google/gemini-3.1-flash-lite","name":"Google: Gemini 3.1 Flash Lite","context_length":1048576,
             "pricing":{"prompt":"0.00000025","completion":"0.0000015"},"supported_parameters":["tools","tool_choice","temperature"]},
            {"id":"anthropic/claude-haiku-4.5","name":"Anthropic: Claude Haiku 4.5","context_length":200000,
             "pricing":{"prompt":"0.000001","completion":"0.000005"},"supported_parameters":["tools","tool_choice"]},
            {"id":"meta/free-tools","name":"Meta: Free tools","pricing":{"prompt":"0","completion":"0"},"supported_parameters":["tools"]},
            {"id":"someone/no-tools","name":"No tools","pricing":{"prompt":"0","completion":"0"},"supported_parameters":["temperature"]}
        ]}"""
    }
}
