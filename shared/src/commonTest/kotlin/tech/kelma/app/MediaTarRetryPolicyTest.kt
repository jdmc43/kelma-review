package tech.kelma.app

import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MediaTarRetryPolicyTest {
    @Test
    fun backoffGrowsExponentiallyWithJitterUpToTheCap() {
        val low = MediaTarRetryPolicy(random = { 0.0 })
        val high = MediaTarRetryPolicy(random = { 0.999_999 })

        assertEquals(listOf(500L, 1_000L, 2_000L, 4_000L, 8_000L, 15_000L, 15_000L), (0..6).map { low.delayMillis(it) })
        assertEquals(listOf(999L, 1_999L, 3_999L, 7_999L, 15_999L, 29_999L, 29_999L), (0..6).map { high.delayMillis(it) })
        assertEquals(29_999L, high.delayMillis(Int.MAX_VALUE))
    }

    @Test
    fun retryAfterIsHonouredButCapped() {
        val policy = MediaTarRetryPolicy(random = { 0.0 })

        assertEquals(5_000L, policy.delayMillis(0, retryAfterMillis = 5_000L))
        assertEquals(8_000L, policy.delayMillis(4, retryAfterMillis = 1_000L))
        assertEquals(120_000L, policy.delayMillis(0, retryAfterMillis = 3_600_000L))
    }

    @Test
    fun defaultPolicyIsPatientEnoughForAShortOutage() {
        val policy = MediaTarRetryPolicy(random = { 0.0 })
        val shortestTotal = (0 until policy.maxAttempts - 1).sumOf { policy.delayMillis(it) }

        assertEquals(10, policy.maxAttempts)
        assertTrue(shortestTotal >= 60_000L, "only waits $shortestTotal ms in total")
    }

    @Test
    fun onlyTimeoutsThrottlingAndServerErrorsAreTransient() {
        listOf(408, 425, 429, 500, 502, 503, 504).forEach {
            assertTrue(HttpStatusCode.fromValue(it).isTransientMediaTarFailure(), "$it")
        }
        listOf(400, 401, 403, 404, 413).forEach {
            assertFalse(HttpStatusCode.fromValue(it).isTransientMediaTarFailure(), "$it")
        }
    }

    @Test
    fun failureDescriptionsNameTheStatusAndNeverTheRequest() {
        assertEquals(
            "HTTP 503 Service Unavailable: database unavailable",
            describeHttpFailure(HttpStatusCode.ServiceUnavailable, " database unavailable "),
        )
        assertEquals("HTTP 500 Internal Server Error", describeHttpFailure(HttpStatusCode.InternalServerError, ""))
        assertEquals(
            "connection error (IllegalStateException)",
            describeConnectionFailure(IllegalStateException("timeout for https://host/v2/media/prepared-tar/job")),
        )
    }
}
