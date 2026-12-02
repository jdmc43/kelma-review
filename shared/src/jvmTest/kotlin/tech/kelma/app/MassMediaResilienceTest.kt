package tech.kelma.app

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Mass media (prepared TAR) behaviour when the server is busy, failing or flaky. */
class MassMediaResilienceTest {
    @Test
    fun transientPreparationFailuresAreRetriedWithBackoffAndRetryAfter() = runBlocking {
        val server = TarServer()
        server.prepareFailures += listOf(
            Failure(HttpStatusCode.ServiceUnavailable, "database unavailable"),
            Failure(HttpStatusCode.TooManyRequests, "busy", retryAfterSeconds = 7),
            Failure(HttpStatusCode.InternalServerError, "disk full"),
        )
        val sleeps = Collections.synchronizedList(mutableListOf<Long>())
        val entries = entries(3)

        val files = server.puller(sleeps = sleeps).pull("token", entries, tracker(entries))

        assertEquals(entries.map { it.filename }.toSet(), files.keys)
        assertEquals(4, server.prepareCalls.get())
        assertEquals(listOf(500L, 7_000L, 2_000L), sleeps)
    }

    @Test
    fun persistentFailureExplainsTheCauseAndThatSyncResumes() = runBlocking {
        val server = TarServer()
        repeat(10) { server.prepareFailures += Failure(HttpStatusCode.InternalServerError, "media TAR preparation failed") }
        val sleeps = Collections.synchronizedList(mutableListOf<Long>())
        val entries = entries(2)

        val failure = assertFailsWith<KelmaSyncException> {
            server.puller(sleeps = sleeps).pull("token", entries, tracker(entries))
        }

        assertEquals(
            "Mass media preparation failed after 10 attempts (HTTP 500 Internal Server Error: media TAR " +
                "preparation failed). Sync again to resume: 0 of 2 media files are already downloaded and " +
                "will not be downloaded again.",
            failure.message,
        )
        assertEquals(10, server.prepareCalls.get())
        assertEquals(9, sleeps.size)
    }

    @Test
    fun nonTransientRejectionFailsImmediately() = runBlocking {
        val server = TarServer()
        server.prepareFailures += Failure(HttpStatusCode.PayloadTooLarge, "payload exceeds 128 MiB")
        val entries = entries(1)

        val failure = assertFailsWith<KelmaSyncException> {
            server.puller().pull("token", entries, tracker(entries))
        }

        assertTrue(failure.message.orEmpty().startsWith("Mass media preparation failed (HTTP 413"))
        assertEquals(1, server.prepareCalls.get())
    }

    @Test
    fun aRetryAfterFailureSkipsEveryCompletedBatch() = runBlocking {
        val cache = MemoryMediaCache()
        val entries = entries(10_001)
        val failing = TarServer()
        val smallDelivered = CompletableDeferred<Unit>()
        failing.onDeleted = { job -> if (failing.jobs[job]?.size == 1) smallDelivered.complete(Unit) }
        failing.beforePrepare = { names ->
            if (names.size == 10_000) {
                smallDelivered.await()
                Failure(HttpStatusCode.Forbidden, "account suspended")
            } else {
                null
            }
        }

        assertFailsWith<KelmaSyncException> {
            failing.puller(cache).pull("token", entries, tracker(entries))
        }
        val resumed = TarServer()
        val files = resumed.puller(cache).pull("token", entries, tracker(entries))

        assertEquals(listOf(10_000), resumed.prepared.map { it.size })
        assertTrue(entries.last().filename !in resumed.prepared.single())
        assertEquals(10_001, files.size)
    }

    @Test
    fun aBrokenDownloadRepreparesOnlyTheMissingFiles() = runBlocking {
        val server = TarServer()
        server.truncateFirstDownloadAfter = 1
        val entries = entries(3)

        val files = server.puller().pull("token", entries, tracker(entries))

        assertEquals(listOf(3, 2), server.prepared.map { it.size })
        assertEquals(entries.drop(1).map { it.filename }, server.prepared[1])
        assertEquals(3, files.size)
    }

    @Test
    fun anExpiredPreparedJobIsPreparedAgain() = runBlocking {
        val server = TarServer()
        server.expireFirstJob = true
        val entries = entries(2)

        val files = server.puller().pull("token", entries, tracker(entries))

        assertEquals(2, server.prepareCalls.get())
        assertEquals(2, files.size)
    }

    @Test
    fun aFailedCleanupDoesNotFailTheSync() = runBlocking {
        val server = TarServer()
        server.deleteStatus = HttpStatusCode.InternalServerError
        val entries = entries(2)

        val files = server.puller().pull("token", entries, tracker(entries))

        assertEquals(2, files.size)
    }

    private fun entries(count: Int) = (0 until count).map {
        ManifestEntry(filename = "media-$it.bin", sizeBytes = 1, modifiedAt = "v1")
    }

    private fun tracker(entries: List<ManifestEntry>) =
        MediaPullProgressTracker(entries.size, entries.sumOf { it.sizeBytes }) {}
}

private data class Failure(val status: HttpStatusCode, val message: String, val retryAfterSeconds: Int? = null)

private class TarServer {
    val prepareFailures = Collections.synchronizedList(mutableListOf<Failure>())
    var beforePrepare: suspend (List<String>) -> Failure? = { null }
    var onDeleted: (String) -> Unit = {}
    var truncateFirstDownloadAfter: Int? = null
    var expireFirstJob = false
    var deleteStatus = HttpStatusCode.NoContent
    val prepareCalls = AtomicInteger()
    val prepared: MutableList<List<String>> = Collections.synchronizedList(mutableListOf())
    val jobs = ConcurrentHashMap<String, List<String>>()
    private var truncated = false
    private var expired = false

    fun puller(
        cache: MediaCache = MemoryMediaCache(),
        sleeps: MutableList<Long> = mutableListOf(),
    ): KelmaSyncTarPuller {
        val client = HttpClient(MockEngine { request -> handle(request) }) {
            install(ContentNegotiation) { json(TarJson) }
        }
        return KelmaSyncTarPuller(
            "https://tar.kelma.invalid",
            client,
            cache,
            MediaTarRetryPolicy(random = { 0.0 }),
            sleep = { sleeps += it },
        )
    }

    private suspend fun MockRequestHandleScope.handle(request: HttpRequestData) = when {
        request.url.encodedPath == "/v2/media/prepare-tar" -> prepare(request)
        request.method.value == "DELETE" -> {
            onDeleted(request.url.encodedPath.substringAfterLast('/'))
            respond(byteArrayOf(), deleteStatus)
        }
        else -> download(request.url.encodedPath.substringAfterLast('/'))
    }

    private suspend fun MockRequestHandleScope.prepare(request: HttpRequestData) = run {
        prepareCalls.incrementAndGet()
        val body = (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
        val names = TarJson.decodeFromString(MediaFilenamesRequest.serializer(), body).filenames
        val failure = beforePrepare(names) ?: synchronized(prepareFailures) { prepareFailures.removeFirstOrNull() }
        if (failure != null) {
            val headers = listOfNotNull(
                HttpHeaders.ContentType to listOf("application/json"),
                failure.retryAfterSeconds?.let { HttpHeaders.RetryAfter to listOf(it.toString()) },
            )
            respond(
                TarJson.encodeToString(SyncError("error", failure.message)),
                failure.status,
                headersOf(*headers.toTypedArray()),
            )
        } else {
            val job = "job-${jobs.size}-${names.size}"
            jobs[job] = names
            prepared += names
            respond(
                TarJson.encodeToString(PreparedMediaTarResponse(job, 1_024L * (names.size + 2), names.size.toLong(), names.size, "later")),
                HttpStatusCode.Created,
                headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
    }

    private fun MockRequestHandleScope.download(job: String) = run {
        val names = jobs.getValue(job)
        if (expireFirstJob && !expired) {
            expired = true
            return@run respond(TarJson.encodeToString(SyncError("not_found", "expired")), HttpStatusCode.NotFound)
        }
        var body = testMediaTar(names.map { byteArrayOf(it.length.toByte()) })
        truncateFirstDownloadAfter?.takeIf { !truncated }?.let { keep ->
            truncated = true
            body = body.copyOf(keep * 1_024)
        }
        respond(
            body,
            headers = headersOf(
                HttpHeaders.ContentType to listOf("application/x-tar"),
                "X-Kelma-Media-Files" to listOf(names.size.toString()),
                "X-Kelma-Media-Bytes" to listOf(names.size.toString()),
            ),
        )
    }
}

private class MemoryMediaCache : MediaCache {
    private val files = ConcurrentHashMap<String, ByteArray>()
    override fun read(filename: String): ByteArray? = files[filename]
    override fun write(filename: String, bytes: ByteArray) {
        files[filename] = bytes
    }
    override fun delete(filename: String) {
        files.remove(filename)
    }
    override fun clear() = files.clear()
}

private val TarJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
}
