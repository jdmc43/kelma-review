package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal const val KelmaReviewPrivacyUrl = "https://kelmareview.net/privacy"
internal const val KelmaReviewTermsUrl = "https://kelmareview.net/terms"
internal const val KelmaReviewSupportUrl = "https://kelmareview.net/support"
internal const val KelmaReviewSourceUrl = "https://github.com/jdmc43/kelma-review"
internal const val KelmaReviewLicenseUrl = "https://github.com/jdmc43/kelma-review/blob/main/LICENSE"
internal const val KelmaReviewNoticesUrl =
    "https://github.com/jdmc43/kelma-review/blob/main/" +
        "shared/src/commonMain/composeResources/files/legal/THIRD_PARTY_NOTICES.md"

private enum class AccountConfirmation {
    RemoveFromDevice,
    DeleteKelmaAccount,
}

@Composable
internal fun AccountLegalControlsDialog(
    signedIn: Boolean,
    username: String?,
    working: Boolean,
    server: String? = null,
    onChooseAccount: () -> Unit,
    onSwitchAccount: () -> Unit,
    onSignOut: () -> Unit,
    onRemoveFromDevice: () -> Unit,
    onDeleteKelmaAccount: (String) -> Unit,
    onOpenUri: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var confirmation by remember { mutableStateOf<AccountConfirmation?>(null) }
    val providerConfirm = LocalProviderConfirm.current
    when (confirmation) {
        AccountConfirmation.RemoveFromDevice -> RemoveFromDeviceConfirmation(
            username = username,
            onConfirm = {
                confirmation = null
                onRemoveFromDevice()
            },
            onBack = { confirmation = null },
        )
        AccountConfirmation.DeleteKelmaAccount -> DeleteKelmaAccountConfirmation(
            username = username,
            working = working,
            onConfirmWith = { provider ->
                confirmation = null
                onDismiss()
                providerConfirm.deleteAccount(provider)
            },
            offered = providerConfirm.offered,
            onConfirm = { password ->
                confirmation = null
                onDeleteKelmaAccount(password)
            },
            onBack = { confirmation = null },
        )
        null -> AccountLegalOverview(
            signedIn = signedIn,
            username = username,
            server = server,
            working = working,
            onChooseAccount = onChooseAccount,
            onSwitchAccount = onSwitchAccount,
            onSignOut = onSignOut,
            onRemoveFromDevice = { confirmation = AccountConfirmation.RemoveFromDevice },
            onDeleteKelmaAccount = { confirmation = AccountConfirmation.DeleteKelmaAccount },
            onOpenUri = onOpenUri,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun AccountLegalOverview(
    signedIn: Boolean,
    username: String?,
    server: String?,
    working: Boolean,
    onChooseAccount: () -> Unit,
    onSwitchAccount: () -> Unit,
    onSignOut: () -> Unit,
    onRemoveFromDevice: () -> Unit,
    onDeleteKelmaAccount: () -> Unit,
    onOpenUri: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        title = { Text("Account & privacy", fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                val kelmaAccount = server == null || SyncServerAddress.isDefault(server)
                val onServer = if (kelmaAccount) "" else " on ${SyncServerAddress.label(server.orEmpty())}"
                Text(
                    text = when {
                        username != null -> "Signed in as $username$onServer"
                        signedIn -> "Signed in$onServer"
                        else -> "Not signed in. Your cards are only on this device."
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
                Spacer(Modifier.height(18.dp))
                AccountSectionTitle("On this device")
                if (signedIn) {
                    AccountAction(
                        title = "Switch account",
                        description = "Keep this account saved and open the account chooser.",
                        testTag = "account-switch",
                        enabled = !working,
                        onClick = onSwitchAccount,
                    )
                    AccountAction(
                        title = "Sign out",
                        description = "Forget this account's sign-in but keep its cards on this device.",
                        testTag = "account-sign-out",
                        enabled = !working,
                        onClick = onSignOut,
                    )
                    AccountAction(
                        title = "Remove from this device",
                        description = "Delete this account's cards, media, plugins, settings and sign-in from " +
                            "this device. The synced data in your account stays.",
                        testTag = "account-remove-device",
                        enabled = !working,
                        destructive = true,
                        onClick = onRemoveFromDevice,
                    )
                } else {
                    AccountAction(
                        title = "Choose or add an account",
                        description = "Sign in to sync, or open an account saved on this device.",
                        testTag = "account-choose",
                        enabled = !working,
                        onClick = onChooseAccount,
                    )
                }

                SectionDivider()
                AccountSectionTitle("Synced data")
                if (kelmaAccount) {
                    Text(
                        text = "Your synced cards and history belong to your Kelma account, which Kelma Immersion " +
                            "and kelma.tech share. Kelma Review has no separate delete for them: deleting the " +
                            "Kelma account deletes the synced data of every Kelma app.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    )
                }
                if (signedIn && !kelmaAccount) {
                    Text(
                        text = "This account is on ${SyncServerAddress.label(server.orEmpty())}, a self-hosted " +
                            "sync server. Its synced data and the account itself are managed by whoever " +
                            "runs that server.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        modifier = Modifier.testTag("account-self-hosted"),
                    )
                }
                if (signedIn && kelmaAccount) {
                    Spacer(Modifier.height(10.dp))
                    AccountAction(
                        title = "Delete Kelma account",
                        description = "Permanently delete your Kelma account for every Kelma app. " +
                            "You confirm with your password, Apple or Google.",
                        testTag = "account-delete-kelma",
                        enabled = !working,
                        destructive = true,
                        onClick = onDeleteKelmaAccount,
                    )
                }

                SectionDivider()
                AccountSectionTitle("Legal & help")
                ResourceLink("Privacy Policy", "What Kelma Review stores on this device and in sync", "legal-privacy") {
                    onOpenUri(KelmaReviewPrivacyUrl)
                }
                ResourceLink("Terms of Use", "Terms for Kelma Review and sync", "legal-terms") {
                    onOpenUri(KelmaReviewTermsUrl)
                }
                ResourceLink("Support", "Private account help and public issue reporting", "legal-support") {
                    onOpenUri(KelmaReviewSupportUrl)
                }

                SectionDivider()
                AccountSectionTitle("About & licenses")
                PlatformAppVersionSection(onOpenUri)
                Text(
                    text = "Kelma Review is an Apache-2.0 clean room application from Kelma Tech LLC. " +
                        "License and third-party notices are included in every release package.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                )
                Spacer(Modifier.height(8.dp))
                ResourceLink("Source code", "Public Kelma Review repository", "about-source") {
                    onOpenUri(KelmaReviewSourceUrl)
                }
                ResourceLink("Apache License 2.0", "Kelma Review application license", "about-license") {
                    onOpenUri(KelmaReviewLicenseUrl)
                }
                ResourceLink("Third-party notices", "Dependency and vendored-runtime licenses", "about-notices") {
                    onOpenUri(KelmaReviewNoticesUrl)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun AccountSectionTitle(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onSurface,
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold,
    )
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun AccountAction(
    title: String,
    description: String,
    testTag: String,
    enabled: Boolean,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag(testTag),
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, if (enabled) color.copy(alpha = 0.55f) else Color.Transparent),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
            Text(title, fontWeight = FontWeight.Bold, textAlign = TextAlign.Start)
            Text(
                description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                textAlign = TextAlign.Start,
            )
        }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun ResourceLink(title: String, description: String, testTag: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag(testTag),
        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.Start) {
            Text(title, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Text(
                description,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
        }
    }
}

@Composable
private fun SectionDivider() {
    Spacer(Modifier.height(10.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Spacer(Modifier.height(16.dp))
}

@Composable
private fun RemoveFromDeviceConfirmation(username: String?, onConfirm: () -> Unit, onBack: () -> Unit) {
    AlertDialog(
        onDismissRequest = onBack,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        title = { Text("Remove local account data?", fontWeight = FontWeight.ExtraBold) },
        text = {
            Text(
                "This permanently deletes the cards on this device, changes not synced yet, downloaded media, " +
                    "plugins, settings and sign-in for ${username ?: "this account"}. The synced data in your " +
                    "account is not deleted. Export anything you need first.",
                lineHeight = 21.sp,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm, modifier = Modifier.testTag("confirm-remove-device")) {
                Text("Remove local data", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onBack) { Text("Cancel") } },
    )
}

@Composable
private fun DeleteKelmaAccountConfirmation(
    username: String?,
    working: Boolean,
    onConfirm: (String) -> Unit,
    onConfirmWith: (SignInProvider) -> Unit,
    offered: Set<SignInProvider>,
    onBack: () -> Unit,
) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onBack,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        title = { Text("Permanently delete account?", fontWeight = FontWeight.ExtraBold) },
        text = {
            Column {
                Text(
                    "Deleting ${username ?: "this Kelma account"} permanently removes the account and its synced " +
                        "decks, cards, review history, settings and media, including Kelma Immersion's. Active Kelma " +
                        "subscriptions are canceled. Files you exported stay until you delete them.",
                    lineHeight = 21.sp,
                )
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    modifier = Modifier.fillMaxWidth().testTag("delete-account-password"),
                    enabled = !working,
                    label = { Text("Account password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                // An account made with Apple or Google has no password.
                if (offered.isNotEmpty()) {
                    Text(
                        "No password? Confirm with the account you sign in with. Kelma deletes it right after.",
                        modifier = Modifier.padding(top = 16.dp, bottom = 10.dp),
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )
                    SignInProvider.entries.filter { it in offered }.forEach { provider ->
                        ProviderButton(
                            provider,
                            enabled = !working,
                            label = "Delete with ${provider.label}",
                            tag = "delete-account-${provider.key}",
                        ) { onConfirmWith(provider) }
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(password) },
                modifier = Modifier.testTag("confirm-delete-kelma"),
                enabled = password.isNotEmpty() && !working,
            ) {
                Text("Delete permanently", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onBack, enabled = !working) { Text("Cancel") } },
    )
}
