package tech.kelma.app

/**
 * Plain messages for connection failures. The platforms report them very differently (iOS: a long
 * NSURLErrorDomain dump; Android and desktop: java.net exceptions), and those raw texts used to be shown
 * as they were. Any other error keeps its own message.
 */
internal fun Throwable.userMessage(fallback: String, server: String? = null): String =
    connectionProblemMessage(this, server) ?: message?.takeIf(String::isNotBlank) ?: fallback

internal fun connectionProblemMessage(error: Throwable, server: String? = null): String? {
    val where = server?.takeIf(String::isNotBlank) ?: "the server"
    return when (connectionProblem(error)) {
        ConnectionProblem.Offline -> "You're offline. Connect to the internet and try again."
        ConnectionProblem.Unreachable -> "Couldn't reach $where. Check your internet connection and try again."
        ConnectionProblem.TimedOut -> "$where took too long to answer. Try again in a moment."
        null -> null
    }
}

internal enum class ConnectionProblem { Offline, Unreachable, TimedOut }

private val NsUrlErrorCode = Regex("""NSURLErrorDomain Code=(-?\d+)""")

internal fun connectionProblem(error: Throwable): ConnectionProblem? {
    generateSequence(error) { it.cause }.take(8).forEach { failure ->
        val text = failure.message.orEmpty()
        when (NsUrlErrorCode.find(text)?.groupValues?.get(1)?.toIntOrNull()) {
            -1009, -1018, -1020 -> return ConnectionProblem.Offline
            -1001 -> return ConnectionProblem.TimedOut
            -1003, -1004, -1005, -1006, -1200 -> return ConnectionProblem.Unreachable
        }
        when (failure::class.simpleName) {
            "SocketTimeoutException", "HttpRequestTimeoutException", "ConnectTimeoutException" ->
                return ConnectionProblem.TimedOut
            "UnknownHostException", "UnresolvedAddressException", "ConnectException", "NoRouteToHostException",
            "PortUnreachableException", "SSLHandshakeException" -> return ConnectionProblem.Unreachable
        }
    }
    return null
}

/**
 * A refused sign-in in plain words. The server's own codes come first (its messages are written for
 * logs, e.g. "invalid username or password"); an unknown code keeps the server's message.
 */
internal fun signInErrorMessage(error: SyncError?): String = when (error?.error) {
    "invalid_credentials" -> "That email or password isn't right."
    "account_service_unavailable" -> "The account service isn't answering right now. Try again in a few minutes."
    "account_deletion_pending" -> "This account is being deleted, so it can't sign in."
    else -> error?.message?.ifBlank { error.error } ?: "Sign-in failed"
}
