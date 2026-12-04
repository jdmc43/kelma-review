package tech.kelma.app

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.timeout
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.post
import io.ktor.client.request.prepareGet
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class MediaTarUnsupported : Exception()

internal fun shouldUseMassMediaTar(entries: List<ManifestEntry>, totalBytes: Long): Boolean =
    entries.size >= MinimumMassMediaFiles ||
        (entries.size >= MinimumMassMediaFilesByBytes && totalBytes >= MinimumMassMediaBytes)

/**
 * Downloads large media sets as server-prepared TAR archives.
 *
 * At most [MaximumConcurrentMediaTarPreparations] archives are prepared or
 * waiting on the server at once (a slot is held until its archive has been
 * downloaded), archives are downloaded one at a time, and every received file
 * is staged in the [MediaCache] before it is reported, so a failed or
 * cancelled pull resumes with only the files that are still missing.
 */
internal class KelmaSyncTarPuller(
    private val baseUrl: String,
    private val httpClient: HttpClient,
    private val mediaCache: MediaCache,
    private val retryPolicy: MediaTarRetryPolicy = MediaTarRetryPolicy(),
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    suspend fun pull(
        token: String,
        entries: List<ManifestEntry>,
        progress: MediaPullProgressTracker,
    ): Map<String, SyncMediaFile> {
        val files = mutableMapOf<String, SyncMediaFile>()
        val pending = mutableListOf<ManifestEntry>()
        entries.forEach { entry ->
            val staged = readStagedMedia(entry)
            if (staged == null) {
                pending += entry
            } else {
                files[entry.filename] = staged
                progress.complete(entry.filename, entry.sizeBytes)
            }
        }
        val batches = pending.toMediaTarBatches()
        if (batches.isEmpty()) return files
        try {
            runPipeline(token, batches, files, progress)
        } catch (failure: MediaTarFailure) {
            throw KelmaSyncException(failure.userMessage(files.size, entries.size))
        }
        return files
    }

    private suspend fun runPipeline(
        token: String,
        batches: List<List<ManifestEntry>>,
        files: MutableMap<String, SyncMediaFile>,
        progress: MediaPullProgressTracker,
    ) {
        val slots = Semaphore(MaximumConcurrentMediaTarPreparations)
        val stateMutex = Mutex()
        val preparedJobs = mutableSetOf<String>()
        val status = MediaTarStatus(batches.size)
        suspend fun report() = progress.updateTransport(stateMutex.withLock { status.detail() })
        report()
        try {
            coroutineScope {
                val ready = Channel<PreparedTarBatch>(Channel.UNLIMITED)
                fun prepareLater(batch: List<ManifestEntry>, attempt: Int) = launch {
                    if (attempt > 1) sleep(retryPolicy.delayMillis(attempt - 2))
                    slots.acquire()
                    val prepared = try {
                        prepareBatch(token, batch)
                    } catch (failure: Throwable) {
                        slots.release()
                        throw failure
                    }
                    stateMutex.withLock {
                        preparedJobs += prepared.jobId
                        status.prepared++
                    }
                    report()
                    ready.send(PreparedTarBatch(batch, prepared, attempt))
                }
                batches.forEach { prepareLater(it, attempt = 1) }
                var outstanding = batches.size
                while (outstanding > 0) {
                    val next = ready.receive()
                    outstanding--
                    stateMutex.withLock { status.downloading = true }
                    report()
                    val failure = try {
                        downloadPreparedBatch(token, next.prepared, next.entries, files, progress)
                        null
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (tarFailure: MediaTarFailure) {
                        tarFailure
                    } finally {
                        stateMutex.withLock {
                            preparedJobs -= next.prepared.jobId
                            status.downloading = false
                        }
                        slots.release()
                        deletePreparedTar(token, next.prepared.jobId)
                    }
                    val remaining = next.entries.filter { it.filename !in files }
                    when {
                        remaining.isEmpty() -> stateMutex.withLock { status.completed++ }
                        failure != null && failure.retryable && next.attempt < MaximumMediaTarBatchAttempts -> {
                            // Re-prepare only what is still missing from this archive.
                            stateMutex.withLock { status.prepared-- }
                            prepareLater(remaining, next.attempt + 1)
                            outstanding++
                        }
                        else -> throw failure ?: MediaTarFailure("Mass media download was incomplete", retryable = false)
                    }
                    report()
                }
                ready.close()
            }
        } finally {
            val leftovers = stateMutex.withLock { preparedJobs.toList() }
            withContext(NonCancellable) { leftovers.forEach { deletePreparedTar(token, it) } }
        }
    }

    private suspend fun prepareBatch(token: String, batch: List<ManifestEntry>): PreparedMediaTarResponse {
        var lastCause = "no response"
        repeat(retryPolicy.maxAttempts) { attempt ->
            var serverDelayMillis: Long? = null
            try {
                val response = httpClient.post("$baseUrl/v2/media/prepare-tar") {
                    bearerAuth(token)
                    contentType(ContentType.Application.Json)
                    setBody(MediaFilenamesRequest(batch.map(ManifestEntry::filename)))
                    timeout {
                        requestTimeoutMillis = MediaTarRequestTimeoutMillis
                        socketTimeoutMillis = MediaTarSocketTimeoutMillis
                    }
                }
                if (response.status == HttpStatusCode.NotFound || response.status == HttpStatusCode.MethodNotAllowed) {
                    response.body<ByteArray>()
                    throw MediaTarUnsupported()
                }
                if (response.status.isSuccess()) return response.validatedPreparation(batch)
                lastCause = describeHttpFailure(response.status, response.serverMessage())
                if (!response.status.isTransientMediaTarFailure()) {
                    throw MediaTarFailure("Mass media preparation failed ($lastCause)", retryable = false)
                }
                serverDelayMillis = response.retryAfterMillis()
            } catch (failure: MediaTarUnsupported) {
                throw failure
            } catch (failure: MediaTarFailure) {
                throw failure
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                lastCause = describeConnectionFailure(failure)
            }
            if (attempt < retryPolicy.maxAttempts - 1) sleep(retryPolicy.delayMillis(attempt, serverDelayMillis))
        }
        throw MediaTarFailure(
            "Mass media preparation failed after ${retryPolicy.maxAttempts} attempts ($lastCause)",
            retryable = false,
        )
    }

    private suspend fun HttpResponse.validatedPreparation(batch: List<ManifestEntry>): PreparedMediaTarResponse =
        body<PreparedMediaTarResponse>().also { prepared ->
            require(prepared.jobId.isNotBlank() && prepared.files == batch.size) {
                "KelmaSync returned invalid prepared media metadata"
            }
            require(prepared.payloadBytes == batch.sumOf { it.sizeBytes } && prepared.archiveBytes > 0) {
                "KelmaSync returned inconsistent prepared media sizes"
            }
        }

    /**
     * Streams one prepared archive into [files]. The server hands each archive
     * out once, so a broken stream or an expired job is reported as retryable
     * and the caller re-prepares the files that did not arrive.
     */
    private suspend fun downloadPreparedBatch(
        token: String,
        prepared: PreparedMediaTarResponse,
        batch: List<ManifestEntry>,
        files: MutableMap<String, SyncMediaFile>,
        progress: MediaPullProgressTracker,
    ) {
        var lastCause = "no response"
        repeat(MaximumPreparedDownloadAttempts) { attempt ->
            var serverDelayMillis: Long? = null
            try {
                var completed = false
                httpClient.prepareGet("$baseUrl/v2/media/prepared-tar/${prepared.jobId}") {
                    bearerAuth(token)
                    timeout {
                        requestTimeoutMillis = MediaTarRequestTimeoutMillis
                        socketTimeoutMillis = MediaTarSocketTimeoutMillis
                    }
                }.execute { response ->
                    if (response.status.isSuccess()) {
                        validateResponseHeaders(response, batch)
                        response.readMediaTar(batch, files, progress)
                        completed = true
                    } else {
                        lastCause = describeHttpFailure(response.status, response.serverMessage())
                        when {
                            response.status == HttpStatusCode.NotFound ->
                                throw MediaTarFailure("Prepared media expired ($lastCause)", retryable = true)
                            !response.status.isTransientMediaTarFailure() ->
                                throw MediaTarFailure("Prepared media download failed ($lastCause)", retryable = false)
                        }
                        serverDelayMillis = response.retryAfterMillis()
                    }
                }
                if (completed) return
            } catch (failure: MediaTarFailure) {
                throw failure
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                // The server already handed this archive out; re-prepare instead.
                throw MediaTarFailure(
                    "Prepared media download failed (${describeConnectionFailure(failure)})",
                    retryable = true,
                )
            }
            if (attempt < MaximumPreparedDownloadAttempts - 1) {
                sleep(retryPolicy.delayMillis(attempt, serverDelayMillis))
            }
        }
        throw MediaTarFailure("Prepared media download failed ($lastCause)", retryable = true)
    }

    /** Best effort: jobs expire on the server, and a failed cleanup must not fail the sync. */
    private suspend fun deletePreparedTar(token: String, jobID: String) {
        try {
            httpClient.delete("$baseUrl/v2/media/prepared-tar/$jobID") { bearerAuth(token) }.body<ByteArray>()
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) {
            // Ignored deliberately; see KDoc.
        }
    }

    private fun validateResponseHeaders(response: HttpResponse, entries: List<ManifestEntry>) {
        require(response.headers["X-Kelma-Media-Files"]?.toIntOrNull() == entries.size) {
            "Mass media response contained an invalid file count"
        }
        require(
            response.headers["X-Kelma-Media-Bytes"]?.toLongOrNull() == entries.sumOf { it.sizeBytes },
        ) { "Mass media response contained an invalid byte count" }
    }

    private suspend fun HttpResponse.readMediaTar(
        entries: List<ManifestEntry>,
        files: MutableMap<String, SyncMediaFile>,
        progress: MediaPullProgressTracker,
    ) {
        val channel = bodyAsChannel()
        val completedIndexes = mutableSetOf<Int>()
        var zeroBlocks = 0
        while (zeroBlocks < 2) {
            val header = channel.readTarBlock()
            if (header.all { it == 0.toByte() }) {
                zeroBlocks++
                continue
            }
            require(zeroBlocks == 0) { "Media TAR resumed after its end marker" }
            require(header.hasValidTarChecksum()) { "Media TAR header checksum did not match" }
            val index = header.tarString(0, 100).toIntOrNull()
                ?: throw KelmaSyncException("Media TAR contained an invalid entry")
            require(index in entries.indices && completedIndexes.add(index)) {
                "Media TAR contained an unexpected entry"
            }
            val entry = entries[index]
            val size = header.tarOctal(124, 12)
            require(size == entry.sizeBytes && size in 0..MaximumTarMediaFileBytes) {
                "Media TAR entry size did not match the manifest"
            }
            require(header[156] == 0.toByte() || header[156] == '0'.code.toByte()) {
                "Media TAR contained a non-file entry"
            }
            if (entry.filename in files) {
                channel.discardTarBytes(size)
                channel.skipTarPadding(size)
            } else {
                readEntry(channel, entry, size, files, progress)
            }
        }
        require(completedIndexes.size == entries.size) { "Media TAR did not contain every requested file" }
    }

    private suspend fun readEntry(
        channel: ByteReadChannel,
        entry: ManifestEntry,
        size: Long,
        files: MutableMap<String, SyncMediaFile>,
        progress: MediaPullProgressTracker,
    ) {
        val bytes = ByteArray(size.toInt())
        try {
            channel.readTarBytes(bytes) { transferred ->
                progress.updateActive(entry.filename, transferred)
            }
            channel.skipTarPadding(size)
            stage(entry, bytes)
            files[entry.filename] = SyncMediaFile(
                entry.filename,
                entry.modifiedAt,
                if (mediaCache.retainsWrites) byteArrayOf() else bytes,
                size,
            )
            progress.complete(entry.filename, size)
        } catch (failure: Exception) {
            progress.updateActive(entry.filename, 0)
            throw failure
        }
    }

    private suspend fun stage(entry: ManifestEntry, bytes: ByteArray) {
        try {
            withContext(Dispatchers.Default) {
                mediaCache.write(syncMediaStagingDataKey(entry.filename), bytes)
                mediaCache.write(
                    syncMediaStagingVersionKey(entry.filename),
                    entry.modifiedAt.encodeToByteArray(),
                )
                mediaCache.write(entry.filename, bytes)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // Local storage problems (disk full, locked file) are not fixed by retrying the download.
            throw MediaTarFailure(
                "Could not save downloaded media on this device (${failure::class.simpleName}: ${failure.message})",
                retryable = false,
            )
        }
    }

    private suspend fun readStagedMedia(entry: ManifestEntry): SyncMediaFile? {
        if (entry.sizeBytes !in 0..MaximumTarMediaFileBytes) return null
        val (version, bytes) = withContext(Dispatchers.Default) {
            mediaCache.read(syncMediaStagingVersionKey(entry.filename))?.decodeToString() to
                mediaCache.read(syncMediaStagingDataKey(entry.filename))
        }
        return bytes?.takeIf { version == entry.modifiedAt && it.size.toLong() == entry.sizeBytes }
            ?.let {
                withContext(Dispatchers.Default) { mediaCache.write(entry.filename, it) }
                SyncMediaFile(
                    entry.filename,
                    entry.modifiedAt,
                    if (mediaCache.retainsWrites) byteArrayOf() else it,
                    entry.sizeBytes,
                )
            }
    }
}

/** A mass media step that gave up; [retryable] means re-preparing may help. */
internal class MediaTarFailure(val summary: String, val retryable: Boolean) : Exception(summary) {
    fun userMessage(completedFiles: Int, totalFiles: Int): String =
        "$summary. Sync again to resume: $completedFiles of $totalFiles media files are already " +
            "downloaded and will not be downloaded again."
}

private class MediaTarStatus(val total: Int) {
    var prepared = 0
    var completed = 0
    var downloading = false

    fun detail(): String =
        "KelmaSync TAR pipeline · $prepared/$total prepared · $completed/$total downloaded · " +
            if (downloading) "downloading 1 · sequential" else "sequential"
}

private data class PreparedTarBatch(
    val entries: List<ManifestEntry>,
    val prepared: PreparedMediaTarResponse,
    val attempt: Int,
)

private suspend fun HttpResponse.serverMessage(): String? =
    runCatching { body<SyncError>() }.getOrNull()?.let { error -> error.message.ifBlank { error.error } }

private fun List<ManifestEntry>.toMediaTarBatches(): List<List<ManifestEntry>> {
    val batches = mutableListOf<List<ManifestEntry>>()
    var batch = mutableListOf<ManifestEntry>()
    var bytes = 0L
    for (entry in this) {
        require(entry.sizeBytes in 0..MaximumTarMediaFileBytes) { "KelmaSync returned an invalid media size" }
        if (batch.isNotEmpty() &&
            (batch.size >= MaximumMediaTarFiles || bytes + entry.sizeBytes > MaximumMediaTarBytes)
        ) {
            batches += batch
            batch = mutableListOf()
            bytes = 0
        }
        batch += entry
        bytes += entry.sizeBytes
    }
    if (batch.isNotEmpty()) batches += batch
    return batches
}

private const val MaximumTarMediaFileBytes = 100L * 1_024L * 1_024L
private const val MaximumMediaTarFiles = 10_000
private const val MaximumMediaTarBytes = 128L * 1_024L * 1_024L
private const val MinimumMassMediaFiles = 1_000
private const val MinimumMassMediaFilesByBytes = 128
private const val MinimumMassMediaBytes = 128L * 1_024L * 1_024L
private const val MediaTarRequestTimeoutMillis = 30L * 60L * 1_000L
private const val MediaTarSocketTimeoutMillis = 120L * 1_000L

/**
 * KelmaSync admits only a few TAR preparations at once across all accounts and
 * answers 429 beyond that; two slots keep one archive downloading while the
 * next is prepared, without holding more prepared archives on the server.
 */
internal const val MaximumConcurrentMediaTarPreparations = 2
private const val MaximumMediaTarBatchAttempts = 4
private const val MaximumPreparedDownloadAttempts = 4
