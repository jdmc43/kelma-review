package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals

class NetworkErrorMessagesTest {
    private class UnknownHostException(message: String) : Exception(message)
    private class SocketTimeoutException(message: String) : Exception(message)
    private class DarwinHttpRequestException(message: String) : Exception(message)

    private val iosOffline = DarwinHttpRequestException(
        "Exception in http request: Error Domain=NSURLErrorDomain Code=-1009 \"The Internet connection appears " +
            "to be offline.\" UserInfo={_kCFStreamErrorCodeKey=50, NSErrorFailingURLStringKey=https://sync2.kelma.tech/v2/auth/login}",
    )

    @Test
    fun iosOfflineDumpBecomesOneSentence() {
        assertEquals("You're offline. Connect to the internet and try again.", iosOffline.userMessage("Could not sign in"))
    }

    @Test
    fun otherConnectionFailuresNameTheServer() {
        assertEquals(
            "Couldn't reach Kelma · sync2.kelma.tech. Check your internet connection and try again.",
            UnknownHostException("Unable to resolve host \"sync2.kelma.tech\"").userMessage("x", "Kelma · sync2.kelma.tech"),
        )
        assertEquals(
            "KelmaSync took too long to answer. Try again in a moment.",
            Exception("sync failed", SocketTimeoutException("Read timed out")).userMessage("x", "KelmaSync"),
        )
        assertEquals(
            "Couldn't reach the server. Check your internet connection and try again.",
            DarwinHttpRequestException("Error Domain=NSURLErrorDomain Code=-1004 \"Could not connect to the server.\"").userMessage("x"),
        )
    }

    @Test
    fun serverAnswersAndOtherErrorsKeepTheirMessage() {
        assertEquals("invalid username or password", KelmaSyncException("invalid username or password").userMessage("x"))
        assertEquals("Could not sync with KelmaSync", RuntimeException().userMessage("Could not sync with KelmaSync"))
    }
}
