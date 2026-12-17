package tech.kelma.app

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RwkvModelTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun statusDecodesAndDescribesReplayProgress() {
        val status = json.decodeFromString<RwkvModelStatus>(
            """{"weights":{"format":"f32","weights_sha256":"ab","model_label":"sm92","size_bytes":1351553},
               "state":"replaying","replay_done":250,"replay_total":1000,"active_algorithm":"rwkv",
               "fallback_algorithm":"fsrs-6","license_notice":"x","state_precision":"cards_int4_notes_int8"}""",
        )
        assertEquals(RwkvEngineState.Replaying, status.engineState)
        assertEquals(0.25f, status.replayProgress)
        assertEquals("RWKV (FSRS-6 between syncs)", status.activeSchedulerLabel)
        assertEquals("Replaying your history (250 of 1000 reviews)", status.stateLabel)
        assertEquals(2_000L, rwkvStatusPollDelayMillis(status))
        assertEquals(30_000L, rwkvStatusPollDelayMillis(status.copy(state = "ready")))
        assertNull(status.copy(state = "ready").replayProgress)
        assertEquals("FSRS-6", RwkvModelStatus().activeSchedulerLabel)
        assertEquals(RwkvEngineState.NoWeights, RwkvModelStatus(state = "unknown").engineState)
    }

    @Test
    fun bigModelSizePlanAndPauseAreDescribed() {
        val paused = json.decodeFromString<RwkvModelStatus>(
            """{"weights":null,"state":"plan_required","suspended_reason":"plan_required",
               "suspended_weights":{"slot":"big","size_class":"big","format":"f32","model_label":"sm91s2-big-showtime",
                 "parameter_count":2762884,"state_bytes_per_card":25616,"size_bytes":11082637},
               "notice":"The Big RWKV model needs a plan on this server, so it is paused.",
               "big":{"access":"plan","plans_url":"https://plans.example/","entitled":false,
                 "policy":"paid","billing":true},
               "active_algorithm":"rwkv","fallback_algorithm":"fsrs-6"}""",
        )
        assertEquals(RwkvEngineState.Paused, paused.engineState)
        assertEquals("Big model paused: it needs a plan on this server", paused.stateLabel)
        assertEquals("Big model · 2.76M parameters · ~25 KB per reviewed card", paused.suspendedWeights?.sizeLine)
        assertEquals("https://plans.example/", paused.plansUrl)
        assertTrue(paused.bigNote.contains("needs a plan on this server"))
        assertNull(paused.copy(big = paused.big.copy(entitled = true)).plansUrl)
        // A server that sells Big without a plans page: the note, but no link.
        val noPage = paused.copy(big = RwkvBigInfo(access = "plan"))
        assertTrue(noPage.bigNote.isNotBlank())
        assertNull(noPage.plansUrl)
        // Big for everyone: no plan talk, no link, even if a URL were sent.
        val everyone = paused.copy(big = RwkvBigInfo(access = "everyone", plansUrl = "https://plans.example/"))
        assertEquals("", everyone.bigNote)
        assertNull(everyone.plansUrl)
        assertTrue(paused.copy(big = RwkvBigInfo(access = "off")).bigNote.contains("not offered"))
        assertEquals("Small model · 0.33M parameters · ~4 KB per reviewed card",
            RwkvWeightsInfo(sizeClass = "small", parameterCount = 331_511, stateBytesPerCard = 4_496).sizeLine)
        assertEquals("", RwkvWeightsInfo(format = "f32").sizeLine, "servers before Big send no size")
    }

    @Test
    fun algorithmSwitchKeepsEveryOtherProfileSetting() {
        val profile = buildJsonObject {
            put("version", 7)
            put("algorithm", "fsrs-6")
            put("parameters", buildJsonArray { repeat(21) { add(JsonPrimitive(0.5)) } })
            put("desired_retention", 0.87)
            put("maximum_interval", 3650)
            put("config_hash", "not a candidate field")
            put("fsrs7", buildJsonObject { put("parameter_source", "default") })
        }
        val on = switchedAlgorithmCandidate(profile, useRwkv = true, idempotencyKey = "k1")
        assertEquals("rwkv", on.string("algorithm"))
        assertEquals("fsrs-6", on.string("fallback_algorithm"))
        assertEquals(7L, on.string("base_profile_version").toLong())
        assertEquals("0.87", on.string("desired_retention"))
        assertEquals("3650", on.string("maximum_interval"))
        assertFalse("config_hash" in on, "server-owned fields are not sent back")
        assertFalse("fsrs7" in on, "omitted fsrs7 settings are inherited by KelmaSync")

        val rwkvProfile = JsonObject(profile + mapOf("algorithm" to JsonPrimitive("rwkv"), "fallback_algorithm" to JsonPrimitive("fsrs-7")))
        val off = switchedAlgorithmCandidate(rwkvProfile, useRwkv = false, idempotencyKey = "k2")
        assertEquals("fsrs-7", off.string("algorithm"), "leaving RWKV returns to its fallback")
        assertFalse("fallback_algorithm" in off)
    }

    @Test
    fun uploadSendsTheReleaseZipWithTheLicenseAcknowledgement() = runBlocking<Unit> {
        var method: HttpMethod? = null
        var body = ""
        val api = api { request ->
            method = request.method
            body = String(request.body.toByteArray(), Charsets.ISO_8859_1)
            respond(
                """{"state":"pending","weights":{"format":"f32"},"active_algorithm":"fsrs-6"}""",
                headers = headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
        val status = api.upload("t", InterchangeDocument("rwkv-small-two-head.zip", byteArrayOf(80, 75, 3, 4)), true)
        assertEquals(HttpMethod.Put, method)
        assertTrue("name=license_acknowledged" in body && "\r\ntrue\r\n" in body, body)
        assertTrue("name=package" in body && "filename=\"rwkv-small-two-head.zip\"" in body, body)
        assertEquals(RwkvEngineState.Pending, status.engineState)
        assertFailsWith<IllegalArgumentException> {
            api.upload("t", InterchangeDocument("rwkv.zip", byteArrayOf(1)), licenseAcknowledged = false)
        }
        assertFailsWith<IllegalArgumentException> {
            api.upload("t", InterchangeDocument("master.pth", byteArrayOf(1)), licenseAcknowledged = true)
        }
    }

    @Test
    fun oldServersExplainThatRwkvIsUnsupported() = runBlocking<Unit> {
        val api = api { respond("not found", HttpStatusCode.NotFound) }
        val error = assertFailsWith<KelmaSyncException> { api.status("t") }
        assertEquals("This KelmaSync server does not support RWKV models yet", error.message)
    }

    @Test
    fun switchingReadsTheProfileThenPutsTheCandidate() = runBlocking<Unit> {
        val seen = mutableListOf<String>()
        var put: JsonObject? = null
        val api = api { request ->
            seen += "${request.method.value} ${request.url.encodedPath}"
            if (request.method == HttpMethod.Get) {
                assertEquals("fsrs-6,fsrs-7,fsrs-7-fuzz,fsrs-7-retries,rwkv", request.headers["X-Kelma-Scheduler-Algorithms"])
                respond(
                    """{"profile":{"version":3,"algorithm":"fsrs-6","desired_retention":0.9}}""",
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
            } else {
                put = json.parseToJsonElement(String(request.body.toByteArray())).jsonObject
                respond("{}", headers = headersOf(HttpHeaders.ContentType, "application/json"))
            }
        }
        api.setAlgorithm("t", useRwkv = true)
        assertEquals(listOf("GET /v2/scheduler-profile", "PUT /v2/scheduler-profile"), seen)
        assertEquals("rwkv", put?.string("algorithm"))
        assertEquals("3", put?.string("base_profile_version"))
    }

    private fun api(handler: suspend io.ktor.client.engine.mock.MockRequestHandleScope.(
        io.ktor.client.request.HttpRequestData,
    ) -> io.ktor.client.request.HttpResponseData): KelmaSyncRwkvApi {
        val client = HttpClient(MockEngine(handler)) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return KelmaSyncRwkvApi("https://sync.test", client)
    }

    private fun JsonObject.string(key: String): String = getValue(key).jsonPrimitive.content
}
