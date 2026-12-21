package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalUriHandler
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * On a computer: a port of its own on 127.0.0.1 waits for the provider sign-in's answer (RFC 8252's loopback),
 * opened in the system's browser. The browser tab then says it can be closed. Ten minutes at most.
 */
@Composable
internal actual fun rememberProviderSignInLauncher(): ProviderSignInLauncher {
    val uriHandler = LocalUriHandler.current
    return remember(uriHandler) {
        ProviderSignInLauncher { provider, accountBase ->
            withContext(Dispatchers.IO) {
                ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
                    server.soTimeout = LoopbackWaitMillis
                    withContext(Dispatchers.Main) { uriHandler.openUri(providerStartUrl(accountBase, provider, server.localPort)) }
                    awaitLoopbackAnswer(server)
                }
            }
        }
    }
}

private const val LoopbackWaitMillis = 10 * 60 * 1000

/** The first request for /signin on the port: its answer, after telling the browser tab it's done. */
internal fun awaitLoopbackAnswer(server: ServerSocket): ProviderAnswer {
    val deadline = System.currentTimeMillis() + server.soTimeout
    while (System.currentTimeMillis() < deadline) {
        val socket = try {
            server.accept()
        } catch (_: SocketTimeoutException) {
            return ProviderAnswer.Cancelled
        }
        socket.use {
            it.soTimeout = 10_000
            val requestLine = it.getInputStream().bufferedReader().readLine().orEmpty()
            val target = requestLine.split(' ').getOrNull(1).orEmpty()
            val isAnswer = requestLine.startsWith("GET ") && target.startsWith("/signin")
            val body = if (isAnswer) LoopbackDonePage else "Not found"
            val status = if (isAnswer) "200 OK" else "404 Not Found"
            it.getOutputStream().write(
                ("HTTP/1.1 $status\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\n" +
                    "Connection: close\r\nContent-Length: ${body.toByteArray().size}\r\n\r\n$body").toByteArray(),
            )
            it.getOutputStream().flush()
            if (isAnswer) return providerAnswerFrom(target)
        }
    }
    return ProviderAnswer.Cancelled
}

private const val LoopbackDonePage = "<!doctype html><meta charset=utf-8><title>Kelma Review</title>" +
    "<body style=\"font:16px -apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;margin:15vh auto;max-width:28em;text-align:center\">" +
    "<h1 style=\"font-size:22px\">Back to Kelma Review</h1><p>You can close this tab.</p></body>"
