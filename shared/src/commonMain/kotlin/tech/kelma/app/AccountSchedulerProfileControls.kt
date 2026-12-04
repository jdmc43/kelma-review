package tech.kelma.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
internal fun DesktopAccountSchedulerProfileControls(
    state: SchedulerProfileState,
    signedIn: Boolean,
    enabled: Boolean,
    onApplyCurrent: suspend (publish: Boolean) -> String?,
    onApplyCloud: suspend () -> String?,
) {
    AccountSchedulerProfileControls(
        state = state,
        signedIn = signedIn,
        enabled = enabled,
        compact = true,
        onApplyCurrent = onApplyCurrent,
        onApplyCloud = onApplyCloud,
    )
}

@Composable
internal fun MobileAccountSchedulerProfileControls(
    state: SchedulerProfileState,
    signedIn: Boolean,
    enabled: Boolean,
    onApplyCurrent: suspend (publish: Boolean) -> String?,
    onApplyCloud: suspend () -> String?,
) {
    AccountSchedulerProfileControls(
        state = state,
        signedIn = signedIn,
        enabled = enabled,
        compact = false,
        onApplyCurrent = onApplyCurrent,
        onApplyCloud = onApplyCloud,
    )
}

/**
 * Options › Account settings: which scheduler settings the account uses (all Kelma apps follow them), how this
 * device compares, and the three choices: try the settings above on this device only, use them for the account,
 * or bring the account's settings to this device.
 */
@Composable
private fun AccountSchedulerProfileControls(
    state: SchedulerProfileState,
    signedIn: Boolean,
    enabled: Boolean,
    compact: Boolean,
    onApplyCurrent: suspend (publish: Boolean) -> String?,
    onApplyCloud: suspend () -> String?,
) {
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val summary = remember(state, signedIn) { state.summary(signedIn) }
    val textSize = if (compact) 11.sp else 13.sp

    fun run(done: String, action: suspend () -> String?) {
        if (working) return
        working = true
        message = null
        scope.launch {
            val result = runCatching { action() }
            val error = result.exceptionOrNull()?.message ?: result.getOrNull()
            working = false
            failed = error != null
            message = error ?: done
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text("Account settings", fontSize = if (compact) 12.sp else 14.sp, fontWeight = FontWeight.Bold)
        Text(summary.account, fontSize = textSize, modifier = Modifier.testTag("account-settings-account"))
        summary.device?.let { Text(it, fontSize = textSize, modifier = Modifier.testTag("account-settings-device")) }
        summary.status.forEach { Text(it, fontSize = textSize) }
        val tryHere: () -> Unit = { run("This device now uses these settings.") { onApplyCurrent(false) } }
        val useForAccount: () -> Unit = {
            run("Saved for your account. Your other apps follow at their next sync.") { onApplyCurrent(true) }
        }
        val tryLabel = "Try on this device only"
        val accountLabel = "Use for my account (all apps)"
        if (compact) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                OutlinedButton(
                    onClick = tryHere,
                    enabled = enabled && !working,
                    modifier = Modifier.weight(1f).testTag("profile-apply-local"),
                ) { Text(tryLabel, fontSize = 11.sp) }
                Button(
                    onClick = useForAccount,
                    enabled = enabled && signedIn && !working,
                    modifier = Modifier.weight(1f).testTag("profile-apply-publish"),
                ) { Text(accountLabel, fontSize = 11.sp) }
            }
        } else {
            OutlinedButton(
                onClick = tryHere,
                enabled = enabled && !working,
                modifier = Modifier.fillMaxWidth().testTag("mobile-profile-apply-local"),
            ) { Text(tryLabel) }
            Button(
                onClick = useForAccount,
                enabled = enabled && signedIn && !working,
                modifier = Modifier.fillMaxWidth().testTag("mobile-profile-apply-publish"),
            ) { Text(accountLabel) }
        }
        if (summary.deviceDiffers) {
            OutlinedButton(
                onClick = { run("This device now uses your account's settings.", onApplyCloud) },
                enabled = !working,
                modifier = Modifier.fillMaxWidth().testTag(
                    if (compact) "profile-use-cloud" else "mobile-profile-use-cloud",
                ),
            ) { Text("Use my account's settings here", fontSize = if (compact) 11.sp else TextUnit.Unspecified) }
        }
        if (compact) OptionWhy(AccountSettingsGuide) else MobileOptionWhy(AccountSettingsGuide)
        message?.let {
            Text(
                it,
                color = if (failed) KelmaColors.Bad else KelmaColors.Good,
                fontSize = textSize,
            )
        }
    }
}
