package tech.kelma.app

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/**
 * On Android: the provider sign-in opens in the browser and comes back to kelma-review://signin, which the app's
 * activity hands to [ProviderSignInReturn].
 */
object ProviderSignInReturn {
    private var waiting: CompletableDeferred<String>? = null

    internal fun expect(): CompletableDeferred<String> {
        waiting?.cancel()
        return CompletableDeferred<String>().also { waiting = it }
    }

    /** The activity got [uri]: true when it was the provider sign-in's answer. */
    fun deliver(uri: Uri?): Boolean {
        if (uri?.scheme != ProviderReturnScheme || uri.host != "signin") return false
        waiting?.complete(uri.toString())
        waiting = null
        return true
    }
}

@Composable
internal actual fun rememberProviderSignInLauncher(): ProviderSignInLauncher {
    val context = LocalContext.current
    return remember(context) {
        ProviderSignInLauncher { provider, accountBase ->
            val answer = ProviderSignInReturn.expect()
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(providerStartUrl(accountBase, provider)))
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            withTimeoutOrNull(10 * 60 * 1000L) { answer.await() }?.let(::providerAnswerFrom) ?: ProviderAnswer.Cancelled
        }
    }
}
