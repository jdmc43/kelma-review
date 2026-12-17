package tech.kelma.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Account scheduler algorithm. FSRS-7 is Kelma's scheduler, and an account on it can optimize it on KelmaSync.
 * FSRS-6 is no longer offered: an account still on it (from before FSRS-7 became the default) gets one action,
 * Switch to FSRS-7, then previews how due dates move and publishes the switch with an optional spread of newly due
 * cards.
 */
@Composable
internal fun SchedulerSwitchControls(
    accountAlgorithm: String,
    selected: SchedulerAlgorithm,
    signedIn: Boolean,
    enabled: Boolean,
    compact: Boolean,
    onSelect: (SchedulerAlgorithm) -> Unit,
    onOptimizeFsrs7: suspend () -> String?,
    onPreview: suspend () -> SchedulerSwitchPreview,
    onApply: suspend (publish: Boolean, spreadDays: Int) -> String?,
    /** "Spread out due dates" (FSRS-7's policy v4), as the account has it now. */
    spreading: Boolean = false,
    onSetSpreading: suspend (Boolean) -> String? = { null },
    /** "Wait longer after repeated Agains" (FSRS-7's spaced retries), as the account has it now. */
    spacedRetries: Boolean = false,
    onSetSpacedRetries: suspend (Boolean) -> String? = { null },
) {
    var working by remember { mutableStateOf(false) }
    var preview by remember(selected) { mutableStateOf<SchedulerSwitchPreview?>(null) }
    var spread by remember { mutableStateOf(true) }
    var spreadDays by remember { mutableStateOf("7") }
    var message by remember { mutableStateOf<String?>(null) }
    // A switch flipped shows its new position at once while the account applies (and publishes) it.
    var pendingSpreading by remember { mutableStateOf<Boolean?>(null) }
    var pendingSpacedRetries by remember { mutableStateOf<Boolean?>(null) }
    val scope = rememberCoroutineScope()
    val textSize = if (compact) 11.sp else 13.sp
    val active = SchedulerAlgorithm.fromProfileName(accountAlgorithm)
    // The only change offered is to FSRS-7: an account (or a deck's draft) on FSRS-6 never switches back.
    val changing = active != null && active != SchedulerAlgorithm.Fsrs7 && selected == SchedulerAlgorithm.Fsrs7

    fun run(action: suspend () -> String?) {
        if (working) return
        working = true
        message = null
        scope.launch {
            message = try {
                action()
            } catch (failure: IllegalArgumentException) {
                failure.message ?: "Check the scheduler values"
            } catch (failure: KelmaSyncException) {
                failure.message
            }
            working = false
            pendingSpreading = null
            pendingSpacedRetries = null
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Algorithm", fontSize = if (compact) 12.sp else 14.sp, fontWeight = FontWeight.Bold)
        Text(
            "Account: ${active?.accountLabel ?: accountAlgorithm.uppercase()}",
            fontSize = textSize,
            modifier = Modifier.testTag("scheduler-account-algorithm"),
        )
        if (selected == SchedulerAlgorithm.Fsrs6) {
            Text(
                "Kelma schedules with FSRS-7 now. Switching re-plans your cards; you see a preview first, and " +
                    "your review history is kept.",
                fontSize = textSize,
            )
            OutlinedButton(
                onClick = { onSelect(SchedulerAlgorithm.Fsrs7) },
                enabled = enabled && !working,
                modifier = Modifier.testTag("scheduler-algorithm-fsrs7")
                    .semantics { contentDescription = "Switch to FSRS-7" },
            ) { Text("Switch to FSRS-7", fontSize = textSize) }
        }
        if (active == SchedulerAlgorithm.Fsrs7) {
            SpreadDueDatesSwitch(pendingSpreading ?: spreading, enabled, textSize) { on ->
                if (!working) {
                    pendingSpreading = on
                    run { onSetSpreading(on) }
                }
            }
            SpacedRetriesSwitch(pendingSpacedRetries ?: spacedRetries, enabled, textSize) { on ->
                if (!working) {
                    pendingSpacedRetries = on
                    run { onSetSpacedRetries(on) }
                }
            }
        }
        if (selected == SchedulerAlgorithm.Fsrs7) {
            Text(Fsrs7Description, fontSize = textSize)
            OutlinedButton(
                onClick = { run(onOptimizeFsrs7) },
                enabled = enabled && signedIn && !working,
                modifier = Modifier.testTag("scheduler-optimize-fsrs7"),
            ) { Text(if (working) "Working…" else "Optimize FSRS-7 on KelmaSync", fontSize = textSize) }
        }
        if (changing) {
            OutlinedButton(
                onClick = { run { preview = onPreview(); null } },
                enabled = enabled && !working,
                modifier = Modifier.testTag("scheduler-switch-preview"),
            ) { Text("Preview the change", fontSize = textSize) }
        }
        preview?.let { value ->
            SwitchPreviewSummary(value, textSize)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Checkbox(checked = spread, onCheckedChange = { spread = it }, modifier = Modifier.testTag("scheduler-spread"))
                Text("Spread newly due cards over", fontSize = textSize)
                OutlinedTextField(
                    value = spreadDays,
                    onValueChange = { spreadDays = it.filter(Char::isDigit).take(2) },
                    singleLine = true,
                    modifier = Modifier.width(72.dp).testTag("scheduler-spread-days"),
                )
                Text("days", fontSize = textSize)
            }
            Button(
                onClick = {
                    val days = if (spread) (spreadDays.toIntOrNull() ?: 0).coerceIn(0, MaxSchedulerSpreadDays) else 0
                    run { onApply(true, days) ?: "Switched to ${selected.label}; KelmaSync updates due dates" }
                },
                enabled = enabled && signedIn && !working,
                modifier = Modifier.testTag("scheduler-switch-apply"),
            ) { Text("Switch to ${selected.label} & publish", fontSize = textSize) }
            if (!signedIn) Text("Sign in to switch the account scheduler.", fontSize = textSize)
        }
        message?.let { Text(it, fontSize = textSize) }
    }
}

/** "Spread out due dates": the account's FSRS-7 schedules spread a little, from the next answers on. */
@Composable
private fun SpreadDueDatesSwitch(
    spreading: Boolean,
    enabled: Boolean,
    textSize: androidx.compose.ui.unit.TextUnit,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text("Spread out due dates", fontSize = textSize, fontWeight = FontWeight.SemiBold)
            Text(
                "Cards you learn together come back on slightly different days instead of all at once. " +
                    "Applies to your answers from now on.",
                fontSize = textSize,
            )
        }
        Switch(
            checked = spreading,
            onCheckedChange = onChange,
            enabled = enabled,
            modifier = Modifier.testTag("scheduler-spread-due-dates")
                .semantics { contentDescription = "Spread out due dates" },
        )
    }
}

/** "Wait longer after repeated Agains": a card missed again and again waits longer instead of looping. */
@Composable
private fun SpacedRetriesSwitch(
    on: Boolean,
    enabled: Boolean,
    textSize: androidx.compose.ui.unit.TextUnit,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text("Wait longer after repeated Agains", fontSize = textSize, fontWeight = FontWeight.SemiBold)
            Text(
                "A card you miss a second time comes back after 10 minutes, a third time after an hour, and a " +
                    "fourth time tomorrow, instead of every minute.",
                fontSize = textSize,
            )
        }
        Switch(
            checked = on,
            onCheckedChange = onChange,
            enabled = enabled,
            modifier = Modifier.testTag("scheduler-spaced-retries")
                .semantics { contentDescription = "Wait longer after repeated Agains" },
        )
    }
}

@Composable
private fun SwitchPreviewSummary(preview: SchedulerSwitchPreview, textSize: androidx.compose.ui.unit.TextUnit) {
    Column(Modifier.testTag("scheduler-switch-summary"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(preview.headline, fontSize = textSize, fontWeight = FontWeight.SemiBold)
        preview.details.forEach { Text(it, fontSize = textSize) }
    }
}

/** The account's scheduler by name; FSRS-6 is marked as the older one it can switch from. */
private val SchedulerAlgorithm.accountLabel: String
    get() = if (this == SchedulerAlgorithm.Fsrs6) "FSRS-6 (older)" else label

/** What FSRS-7 does, wherever Kelma Review explains the scheduler. */
internal const val Fsrs7Description =
    "FSRS-7 plans each card from all its reviews, same-day ones included. New and forgotten cards go through " +
        "your learning steps first. Once you have a few hundred reviews, optimize it to fit your memory."

/** Callbacks for [SchedulerSwitchControls], supplied by the app shell. */
data class SchedulerSwitchActions(
    /** Due-date preview for publishing these options as the account profile. */
    val preview: suspend (DeckOptions) -> SchedulerSwitchPreview = { SchedulerSwitchPreview() },
    /** Optimizes FSRS-7 on KelmaSync and returns the 34 parameters. */
    val optimizeFsrs7: suspend () -> List<Double> = { throw KelmaSyncException("Sign in to optimize FSRS-7") },
    /** Applies (and optionally publishes) these options as the account profile, spreading over N days. */
    val apply: suspend (DeckOptions, Boolean, Int) -> String? = { _, _, _ -> null },
    /** Turns "Spread out due dates" on or off for the account (published when signed in); returns a message. */
    val setSpreading: suspend (Boolean) -> String? = { null },
    /** Turns "Wait longer after repeated Agains" on or off for the account (published when signed in). */
    val setSpacedRetries: suspend (Boolean) -> String? = { null },
)
