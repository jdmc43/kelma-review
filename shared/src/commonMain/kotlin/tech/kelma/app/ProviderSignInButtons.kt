package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kelmareview.shared.generated.resources.Res
import kelmareview.shared.generated.resources.apple_logo
import kelmareview.shared.generated.resources.google_g
import org.jetbrains.compose.resources.painterResource

/** What the sign-in screen needs for Continue with Apple / Google (ProviderSignIn.kt). */
data class ProviderSignInUi(
    val offered: Set<SignInProvider> = emptySet(),
    /** Apple's hidden email is waiting on the person's choice. */
    val pending: Boolean = false,
    val actions: ProviderSignInActions = ProviderSignInActions(),
)

/** Asking Apple or Google again once signed in: to delete the account, or to sign the assistant in. */
internal class ProviderConfirm(
    val offered: Set<SignInProvider> = emptySet(),
    val confirm: suspend (SignInProvider) -> ProviderAnswer = { ProviderAnswer.Cancelled },
    val deleteAccount: (SignInProvider) -> Unit = {},
)

internal val LocalProviderConfirm = staticCompositionLocalOf { ProviderConfirm() }

/**
 * Continue with Apple / Continue with Google, in the providers' own button styles (black with Apple's logo, white
 * with Google's G), above the email form, for Kelma's own server. While Apple's hidden email waits, the choice: a new
 * account, or the account signed in to below.
 */
@Composable
internal fun ProviderSignInSection(ui: ProviderSignInUi, enabled: Boolean, desktop: Boolean) {
    val textColor = if (desktop) KelmaDesktopColors.TextSecondary else KelmaColors.TextSecondary
    if (ui.pending) PendingProviderChoice(ui.actions, enabled, desktop)
    // (While Apple's sign-in waits, the account to add it to may sign in with Google.)
    val shown = SignInProvider.entries.filter { it in ui.offered && !(ui.pending && it == SignInProvider.Apple) }
    if (shown.isEmpty()) return
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        shown.forEach { provider ->
            ProviderButton(provider, enabled) { ui.actions.signIn(provider) }
        }
        Text("or with your email", modifier = Modifier.fillMaxWidth(), color = textColor, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun ProviderButton(
    provider: SignInProvider,
    enabled: Boolean,
    label: String = "Continue with ${provider.label}",
    tag: String = "sign-in-${provider.key}",
    onClick: () -> Unit,
) {
    val apple = provider == SignInProvider.Apple
    val shape = RoundedCornerShape(5.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .background(if (apple) Color.Black else Color.White, shape)
            .border(BorderStroke(1.dp, if (apple) Color.Black else Color(0xFF747775)), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(painterResource(if (apple) Res.drawable.apple_logo else Res.drawable.google_g), contentDescription = null)
        Spacer(Modifier.width(10.dp))
        Text(
            label,
            color = if (apple) Color.White else Color(0xFF1F1F1F),
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
        )
    }
}

@Composable
private fun PendingProviderChoice(actions: ProviderSignInActions, enabled: Boolean, desktop: Boolean) {
    var existing by remember { mutableStateOf(false) }
    val primary = if (desktop) KelmaDesktopColors.TextPrimary else KelmaColors.TextPrimary
    val secondary = if (desktop) KelmaDesktopColors.TextSecondary else KelmaColors.TextSecondary
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp).testTag("sign-in-pending"),
        color = if (desktop) KelmaDesktopColors.Background else KelmaColors.Surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, if (desktop) KelmaDesktopColors.Border else KelmaColors.SurfaceBorder),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Finish signing in with Apple", color = primary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            if (existing) {
                Text("Sign in to your Kelma account below, and Apple will sign in to it from now on.", color = secondary, fontSize = 14.sp)
            } else {
                Text("Apple kept your email private, so Kelma can't tell whether you already have an account.", color = secondary, fontSize = 14.sp)
                OutlinedButton(onClick = { existing = true }, enabled = enabled, modifier = Modifier.fillMaxWidth().testTag("sign-in-pending-existing")) {
                    Text("I already have a Kelma account")
                }
                OutlinedButton(onClick = actions.createPendingAccount, enabled = enabled, modifier = Modifier.fillMaxWidth().testTag("sign-in-pending-create")) {
                    Text("Make a new account")
                }
            }
            TextButton(onClick = actions.cancelPending, enabled = enabled) { Text("Cancel") }
            Spacer(Modifier.height(0.dp))
        }
    }
}
