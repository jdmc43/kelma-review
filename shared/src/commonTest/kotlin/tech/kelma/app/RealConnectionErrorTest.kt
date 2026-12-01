package tech.kelma.app

import io.ktor.client.request.get
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlinx.coroutines.test.runTest

/** The app's own HTTP client, on each platform, fails against a closed local port in a way we recognise. */
class RealConnectionErrorTest {
    @Test
    fun aRefusedConnectionReadsAsCouldNotReachTheServer() = runTest {
        val client = defaultHttpClient()
        val failure = assertFails { client.get("https://127.0.0.1:9/v2/auth/login") }
        client.close()
        assertEquals(ConnectionProblem.Unreachable, connectionProblem(failure), "${failure::class.simpleName}: ${failure.message}")
    }
}
