package tech.kelma.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.v2.runComposeUiTest
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import java.util.Collections
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** KelmaSync refuses new media when the account's storage is full; studying keeps syncing. */
@OptIn(ExperimentalTestApi::class)
class KelmaStorageFullTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val refusal = """{"error":"storage_quota_exceeded","message":"your storage on this server is full",
        "used_bytes":5368709120,"quota_bytes":5368709120,"plans_url":"https://kelma.tech/#pricing"}"""

    @Test
    fun aFullStorageLeavesTheRefusedMediaWaitingAndTheRestOfTheSyncGoesOn() = runBlocking {
        val mediaRequests = Collections.synchronizedList(mutableListOf<String>())
        val engine = MockEngine { request ->
            if (request.method == HttpMethod.Put) {
                val name = request.url.encodedPath.substringAfterLast('/')
                mediaRequests += name
                if (name == "b.png") {
                    respond(refusal, HttpStatusCode.InsufficientStorage, jsonHeaders)
                } else {
                    respond("{}", HttpStatusCode.Created, jsonHeaders)
                }
            } else {
                val body = json.decodeFromString<BatchPushRequest>((request.body as TextContent).text)
                val accepted = mapOf("reviews" to body.reviews.size, "notes" to body.notes.size).filterValues { it > 0 }
                respond(json.encodeToString(BatchPushResponse(accepted = accepted)), headers = jsonHeaders)
            }
        }
        val media = listOf("a.png", "b.png", "c.png", "d.png", "e.png", "f.png").map {
            PendingMediaUpload(it, "image/png", it, byteArrayOf(1))
        }
        val plan = SyncUploadPlan(reviews = listOf(review()), media = media, notes = listOf(note()))

        val result = pusher(engine).push("token", plan) {}

        assertEquals(setOf(1_784_420_000_123L), result.uploadedReviewIds)
        assertEquals(setOf("note-1"), result.uploadedNoteGuids, "note text syncs while media is refused")
        assertEquals(setOf("a.png", "c.png", "d.png"), result.uploadedMediaFilenames)
        assertEquals(4, mediaRequests.size, "after the refusal no further media is sent; it waits on this device")
        val full = result.storageFull ?: error("no storage-full result")
        assertEquals("https://kelma.tech/#pricing", full.plansLink)
        assertEquals(
            "Your sync storage is full (5.0 GB of 5.0 GB used). Reviews and edits still sync; new pictures " +
                "and sounds wait on this device until you delete some or get more storage.",
            full.message,
        )
    }

    @Test
    fun otherMediaFailuresStillFailTheSync() {
        val body = """{"error":"internal","message":"storage write failed"}"""
        val engine = MockEngine { respond(body, HttpStatusCode.InsufficientStorage, jsonHeaders) }
        val plan = SyncUploadPlan(media = listOf(PendingMediaUpload("a.png", "image/png", "a", byteArrayOf(1))))
        val failure = assertFailsWith<KelmaSyncException> { runBlocking { pusher(engine).push("token", plan) {} } }
        assertEquals("storage write failed", failure.message)
    }

    @Test
    fun thePlansLinkIsOnlyTheServersHttpsPage() {
        assertNull(KelmaStorageFull(plansUrl = "").plansLink)
        assertNull(KelmaStorageFull(plansUrl = "javascript:alert(1)").plansLink)
        assertTrue(KelmaStorageFull().message.startsWith("Your sync storage is full. "), "no quota numbers: no usage")
        assertEquals(
            "Your sync storage is full (20 GB of 20 GB used). Reviews and edits still sync; new pictures and " +
                "sounds wait on this device until you delete some or get more storage.",
            KelmaStorageFull(usedBytes = 21_474_836_480, quotaBytes = 21_474_836_480).message,
        )
        val merged = SyncPushResult(storageFull = KelmaStorageFull(usedBytes = 1)).mergedWith(SyncPushResult())
        assertEquals(1L, merged.storageFull?.usedBytes, "a second pass without media keeps the first pass's refusal")
    }

    @Test
    fun theDeckListSaysStorageIsFullWithPlansOnlyWhenTheServerSentThem() = runComposeUiTest {
        setContent {
            KelmaTheme {
                KelmaStorageFullNotice(
                    KelmaStorageFull(usedBytes = 1, quotaBytes = 1, plansUrl = "https://kelma.tech/#pricing"),
                )
            }
        }
        onNodeWithTag("kelma-storage-full").assertIsDisplayed()
        onNodeWithTag("kelma-storage-plans").assertIsDisplayed()
    }

    @Test
    fun phonesShowTheNoticeWithoutAPlansLink() = runComposeUiTest {
        setContent {
            KelmaTheme {
                KelmaStorageFullNotice(
                    KelmaStorageFull(usedBytes = 1, quotaBytes = 1, plansUrl = "https://kelma.tech/#pricing"),
                    plansLinks = false,
                )
            }
        }
        onNodeWithTag("kelma-storage-full").assertIsDisplayed()
        onNodeWithTag("kelma-storage-plans").assertDoesNotExist()
    }

    @Test
    fun withoutAPlansPageTheNoticeHasNoLink() = runComposeUiTest {
        setContent { KelmaTheme { KelmaStorageFullNotice(KelmaStorageFull(usedBytes = 1, quotaBytes = 1)) } }
        onNodeWithTag("kelma-storage-full").assertIsDisplayed()
        onNodeWithTag("kelma-storage-plans").assertDoesNotExist()
    }

    private fun review() = ReviewPushBody(
        reviewId = 1_784_420_000_123L, sourceCardId = 1, noteGuid = "note-1", cardOrd = 0, deckName = "Deck",
        ease = 3, interval = 3, lastInterval = 1, factor = 2500, takenMillis = 4000, reviewKind = 1,
    )

    private fun note() = PendingNoteUpload(
        guid = "note-1", operation = "upsert",
        body = NotePushBody(1, listOf("front", "back"), emptyList(), "2026-12-01T00:00:00Z", ""),
        notetype = null, deck = null, cards = emptyList(), forceOverride = false,
    )

    private fun pusher(engine: MockEngine) = KelmaSyncPusher(
        "https://contract.kelma.invalid",
        HttpClient(engine) { install(ContentNegotiation) { json(json) } },
    )

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
}
