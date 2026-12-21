package tech.kelma.app

import androidx.compose.runtime.Composable
import io.ktor.http.parseQueryString

/**
 * Continue with Apple / Google: kelma.tech's sign-in with the provider (Fastify's routes/oauth_sign_in.js), opened in
 * the system's browser. It comes back to the app (kelma-review://signin on phones, a port of its own on 127.0.0.1 on
 * computers) with a one-time code, which KelmaSync trades for the sync sign-in (`/v2/auth/code`), or, for Apple's
 * "Hide My Email" address matching no Kelma account, a pending sign-in the person settles: a new account, or the
 * account they sign in to next (which then signs in with Apple too).
 */
enum class SignInProvider(val key: String, val label: String) {
    Apple("apple", "Apple"),
    Google("google", "Google"),
}

internal sealed interface ProviderAnswer {
    data class Code(val code: String) : ProviderAnswer
    data class Pending(val token: String) : ProviderAnswer
    data object Cancelled : ProviderAnswer
    data class Failed(val message: String) : ProviderAnswer
}

internal const val ProviderReturnScheme = "kelma-review"

/** kelma.tech's start for this provider: the app's return address, or the computer's port. */
internal fun providerStartUrl(accountBase: String, provider: SignInProvider, port: Int? = null): String {
    val site = if (port != null) "review-desktop" else "review-app"
    val portQuery = port?.let { "&port=$it" }.orEmpty()
    return "${accountBase.trimEnd('/')}/anon/oauth/${provider.key}/start?site=$site&legal=$KelmaAccountLegalConsentVersion$portQuery"
}

/** The answer in the return address's query (after `?`, or the whole string). */
internal fun providerAnswerFrom(address: String): ProviderAnswer {
    val query = if ('?' in address) address.substringAfter('?') else address
    val params = parseQueryString(query.substringBefore('#'))
    params["error"]?.takeIf { it.isNotBlank() }?.let { return ProviderAnswer.Failed(it) }
    params["link"]?.takeIf { it.isNotBlank() }?.let { return ProviderAnswer.Pending(it) }
    params["code"]?.takeIf { it.isNotBlank() }?.let { return ProviderAnswer.Code(it) }
    return ProviderAnswer.Cancelled
}

/** Opens the provider's sign-in and waits for its answer. */
internal fun interface ProviderSignInLauncher {
    suspend fun launch(provider: SignInProvider, accountBase: String): ProviderAnswer
}

@Composable
internal expect fun rememberProviderSignInLauncher(): ProviderSignInLauncher
