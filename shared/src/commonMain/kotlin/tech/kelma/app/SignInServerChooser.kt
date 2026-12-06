package tech.kelma.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Which KelmaSync server a new sign-in goes to: Kelma's, or one entered by the user. */
@Stable
internal class SignInServerState(private val desktop: Boolean = isDesktopApp) {
    var custom by mutableStateOf(false)
    var input by mutableStateOf("")

    /** The normalized server for the sign-in, or null while the address is invalid. */
    val endpoint: String?
        get() = if (!custom) {
            DefaultKelmaSyncEndpoint
        } else {
            runCatching { SyncServerAddress.normalize(input) }.getOrNull()
                ?.takeIf { SyncServerAddress.transportProblem(it, desktop) == null }
        }

    val error: String?
        get() {
            if (!custom || input.isBlank()) return null
            val normalized = runCatching { SyncServerAddress.normalize(input) }
            return normalized.exceptionOrNull()?.message
                ?: SyncServerAddress.transportProblem(normalized.getOrThrow(), desktop)
        }

    val isKelma: Boolean get() = endpoint?.let(SyncServerAddress::isDefault) ?: false

    /** Shows a saved account's server: Kelma's as the default choice, any other as its address. */
    fun show(endpoint: String) {
        custom = !SyncServerAddress.isDefault(endpoint)
        input = if (custom) endpoint else ""
    }
}

internal fun savedAccountServer(endpoint: String): String =
    if (SyncServerAddress.isDefault(endpoint)) "Kelma · ${SyncServerAddress.host(endpoint)}" else endpoint

/** Saved accounts come first; otherwise the heading says whose account to use. */
internal fun signInTitle(accounts: List<LocalAccountChoice>, server: SignInServerState): String = when {
    accounts.isNotEmpty() -> "Choose an account"
    server.custom -> "Sign in to your sync server"
    else -> "Sign in with your Kelma account"
}

internal fun signInSubtitle(accounts: List<LocalAccountChoice>, server: SignInServerState): String = when {
    accounts.isNotEmpty() -> "Open an account saved on this device without typing its password, or sign in " +
        "to another one."
    server.custom -> "Use the account the server's operator gave you. Signing in keeps your cards and progress " +
        "the same on all your devices."
    else -> "The same account as Kelma Immersion and kelma.tech. Signing in keeps your cards and progress " +
        "the same on all your devices."
}

@Composable
internal fun SignInServerChooser(state: SignInServerState, signingIn: Boolean, desktop: Boolean) {
    val secondary = if (desktop) KelmaDesktopColors.TextSecondary else KelmaColors.TextSecondary
    val primary = if (desktop) KelmaDesktopColors.TextPrimary else KelmaColors.TextPrimary
    if (!state.custom) {
        Row(
            modifier = Modifier.fillMaxWidth().testTag("sign-in-server-summary"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Sync server", color = secondary, style = MaterialTheme.typography.labelMedium)
                Text(
                    text = savedAccountServer(DefaultKelmaSyncEndpoint),
                    color = primary,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            TextButton(
                onClick = { state.custom = true },
                enabled = !signingIn,
                modifier = Modifier.testTag("sign-in-change-server"),
            ) {
                Text("Change", fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(if (desktop) 10.dp else 12.dp))
        return
    }
    val endpoint = state.endpoint
    OutlinedTextField(
        value = state.input,
        onValueChange = { state.input = it },
        modifier = Modifier.fillMaxWidth().testTag("sign-in-server"),
        enabled = !signingIn,
        label = { Text("KelmaSync server address") },
        placeholder = { Text("https://sync.example.org") },
        singleLine = true,
        isError = state.error != null,
    )
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        state.error?.let {
            Text(it, color = KelmaColors.Bad, style = MaterialTheme.typography.bodySmall)
        }
        if (endpoint != null && SyncServerAddress.isUnencryptedRemote(endpoint)) {
            Text(
                text = "http:// is not encrypted: your password and cards would be sent in the clear.",
                color = KelmaColors.Bad,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.testTag("sign-in-server-unencrypted"),
            )
        }
        Text(
            text = "This account will sync only with this server. Accounts on a self-hosted " +
                "server are created by whoever runs it.",
            color = secondary,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    TextButton(
        onClick = {
            state.custom = false
            state.input = ""
        },
        enabled = !signingIn,
        modifier = Modifier.testTag("sign-in-kelma-server"),
    ) {
        Text("Use Kelma's server")
    }
}
