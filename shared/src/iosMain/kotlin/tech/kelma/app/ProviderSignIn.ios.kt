package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.AuthenticationServices.ASPresentationAnchor
import platform.AuthenticationServices.ASWebAuthenticationPresentationContextProvidingProtocol
import platform.AuthenticationServices.ASWebAuthenticationSession
import platform.AuthenticationServices.ASWebAuthenticationSessionErrorCodeCanceledLogin
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIWindow
import platform.darwin.NSObject
import kotlin.coroutines.resume

/**
 * On iPhone and iPad: the provider sign-in in the system's sign-in sheet (ASWebAuthenticationSession), which closes
 * itself when kelma.tech answers kelma-review://signin.
 */
@Composable
internal actual fun rememberProviderSignInLauncher(): ProviderSignInLauncher = remember {
    ProviderSignInLauncher { provider, accountBase -> openSession(providerStartUrl(accountBase, provider)) }
}

private class KeyWindowAnchor : NSObject(), ASWebAuthenticationPresentationContextProvidingProtocol {
    override fun presentationAnchorForWebAuthenticationSession(session: ASWebAuthenticationSession): ASPresentationAnchor =
        UIApplication.sharedApplication.keyWindow ?: UIWindow()
}

// Held while a session runs (the session keeps only a weak reference to its anchor).
private var activeSession: Pair<ASWebAuthenticationSession, KeyWindowAnchor>? = null

@OptIn(ExperimentalForeignApi::class)
private suspend fun openSession(start: String): ProviderAnswer = suspendCancellableCoroutine { continuation ->
    val url = NSURL.URLWithString(start)
    if (url == null) {
        continuation.resume(ProviderAnswer.Failed("The sign-in address is not valid."))
        return@suspendCancellableCoroutine
    }
    val anchor = KeyWindowAnchor()
    val session = ASWebAuthenticationSession(url, ProviderReturnScheme) { callback, error ->
        activeSession = null
        val answer = when {
            callback != null -> providerAnswerFrom(callback.absoluteString ?: "")
            error != null && error.code == ASWebAuthenticationSessionErrorCodeCanceledLogin -> ProviderAnswer.Cancelled
            error != null -> ProviderAnswer.Failed(error.localizedDescription)
            else -> ProviderAnswer.Cancelled
        }
        if (continuation.isActive) continuation.resume(answer)
    }
    session.presentationContextProvider = anchor
    activeSession = session to anchor
    continuation.invokeOnCancellation { session.cancel() }
    if (!session.start()) {
        activeSession = null
        if (continuation.isActive) continuation.resume(ProviderAnswer.Failed("The sign-in sheet could not open."))
    }
}
