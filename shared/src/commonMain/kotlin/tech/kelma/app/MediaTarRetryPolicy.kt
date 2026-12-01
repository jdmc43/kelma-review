package tech.kelma.app

import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpStatusCode
import kotlin.random.Random

/**
 * Retry policy for KelmaSync's mass media (prepared TAR) transfers.
 *
 * Prepared TARs are produced by a server with a small, server-wide pool of
 * preparation slots that answers 429 (with `Retry-After`) when it is busy, and
 * a short outage must not abort a multi-gigabyte initial sync. Delays grow
 * exponentially from [baseDelayMillis] up to [maxDelayMillis], each scaled by
 * a random factor in [0.5, 1.0) so that parallel preparations and other
 * clients do not retry in lockstep, and are never shorter than the server's
 * `Retry-After` (capped at [maxServerDelayMillis]). With the defaults a request
 * gets ten attempts spread over 75 to 150 seconds (plus any `Retry-After`).
 */
internal class MediaTarRetryPolicy(
    val maxAttempts: Int = 10,
    private val baseDelayMillis: Long = 1_000L,
    private val maxDelayMillis: Long = 30_000L,
    private val maxServerDelayMillis: Long = 120_000L,
    private val random: () -> Double = { Random.nextDouble() },
) {
    init {
        require(maxAttempts >= 1) { "maxAttempts must be positive" }
        require(baseDelayMillis >= 0 && maxDelayMillis >= baseDelayMillis) { "invalid retry delays" }
    }

    /** Delay before retrying after failed attempt number [attempt] (0-based). */
    fun delayMillis(attempt: Int, retryAfterMillis: Long? = null): Long {
        val exponent = attempt.coerceIn(0, 30)
        val ceiling = minOf(maxDelayMillis, baseDelayMillis * (1L shl exponent))
        val jitter = 0.5 + 0.5 * random().coerceIn(0.0, 1.0)
        val backoff = (ceiling * jitter).toLong()
        val server = retryAfterMillis?.coerceIn(0L, maxServerDelayMillis) ?: 0L
        return maxOf(backoff, server)
    }
}

internal fun HttpStatusCode.isTransientMediaTarFailure(): Boolean =
    value == 408 || value == 425 || value == 429 || value in 500..599

/** Delta-seconds `Retry-After`, or null (HTTP-date values are ignored). */
internal fun HttpResponse.retryAfterMillis(): Long? = headers["Retry-After"]
    ?.trim()
    ?.toLongOrNull()
    ?.takeIf { it >= 0 }
    ?.times(1_000L)

/** "HTTP 503 Service Unavailable: <server message>" without request details. */
internal fun describeHttpFailure(status: HttpStatusCode, serverMessage: String?): String {
    val base = "HTTP ${status.value}" + status.description.takeIf { it.isNotBlank() }?.let { " $it" }.orEmpty()
    val message = serverMessage?.trim()?.take(MaximumServerMessageLength)?.takeIf { it.isNotEmpty() }
    return if (message == null) base else "$base: $message"
}

/**
 * Network failures are described by class only (their messages can embed
 * URLs); our own archive validation messages are safe and more useful.
 */
internal fun describeConnectionFailure(failure: Throwable): String = when (failure) {
    is IllegalArgumentException, is KelmaSyncException -> failure.message ?: "invalid media archive"
    else -> "connection error (${failure::class.simpleName ?: "unknown"})"
}

private const val MaximumServerMessageLength = 200
