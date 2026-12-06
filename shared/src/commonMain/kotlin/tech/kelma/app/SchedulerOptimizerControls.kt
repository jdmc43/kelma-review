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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.round
import kotlinx.coroutines.launch

@Composable
internal fun SchedulerOptimizerControls(
    state: SchedulerOptimizerState,
    signedIn: Boolean,
    enabled: Boolean,
    compact: Boolean,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onApply: suspend (publish: Boolean) -> String?,
    onDiscard: suspend () -> String?,
) {
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun run(success: String, action: suspend () -> String?) {
        if (working) return
        working = true
        message = null
        scope.launch {
            val result = runCatching { action() }
            val error = result.exceptionOrNull()?.message ?: result.getOrNull()
            working = false
            failed = error != null
            message = error ?: success
        }
    }
    val fontSize = if (compact) 11.sp else 13.sp
    val job = state.job
    val candidate = state.pendingCandidate
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text("Optimize on this device", fontWeight = FontWeight.Bold, fontSize = if (compact) 12.sp else 14.sp)
        Text(
            "Fits the scheduler to your own review history on this device. Nothing changes until you choose " +
                "to use the result.",
            fontSize = fontSize,
        )
        when {
            state.running -> {
                val runningJob = requireNotNull(job)
                Text(
                    if (runningJob.completedEpochs == 0) {
                        "Reading your review history…"
                    } else {
                        "Optimizing… step ${runningJob.completedEpochs} of ${runningJob.totalEpochs}"
                    },
                    fontSize = fontSize,
                    modifier = Modifier.testTag("optimizer-progress"),
                )
                OutlinedButton(
                    onClick = onCancel,
                    enabled = !runningJob.cancelRequested,
                    modifier = Modifier.fillMaxWidth().testTag("optimizer-cancel"),
                ) { Text(if (runningJob.cancelRequested) "Stopping…" else "Cancel") }
            }
            candidate != null -> CandidateReview(
                candidate = candidate,
                signedIn = signedIn,
                compact = compact,
                enabled = enabled && !working,
                onApply = { publish ->
                    run(if (publish) UsedForMyAccountMessage else TriedOnThisDeviceMessage) { onApply(publish) }
                },
                onDiscard = { run("Result discarded; your settings didn't change.", onDiscard) },
            )
            else -> {
                val statusMessage = state.candidate
                    ?.takeIf { it.jobId == job?.jobId }
                    ?.let(::candidateMessage)
                    ?: job?.let(::jobMessage)
                statusMessage?.let {
                    Text(it, fontSize = fontSize, modifier = Modifier.testTag("optimizer-status"))
                }
                Button(
                    onClick = onStart,
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth().testTag("optimizer-start"),
                ) { Text(if (job == null) "Optimize" else "Optimize again") }
            }
        }
        message?.let {
            Text(
                it,
                color = if (failed) KelmaColors.Bad else KelmaColors.Good,
                fontSize = fontSize,
            )
        }
    }
}

@Composable
private fun CandidateReview(
    candidate: SchedulerOptimizerCandidate,
    signedIn: Boolean,
    compact: Boolean,
    enabled: Boolean,
    onApply: (Boolean) -> Unit,
    onDiscard: () -> Unit,
) {
    val payload = candidate.payload
    val fontSize = if (compact) 11.sp else 13.sp
    Text(
        "Result ready · ${payload.qualifyingReviews} reviews across ${payload.qualifyingCards} cards",
        fontWeight = FontWeight.Bold,
        fontSize = fontSize,
        modifier = Modifier.testTag("optimizer-candidate"),
    )
    Text(
        "Prediction error (lower is better): ${payload.metrics.trainingLossBefore} → " +
            "${payload.metrics.trainingLossAfter}; on reviews it didn't learn from: " +
            "${payload.metrics.validationLossBefore} → ${payload.metrics.validationLossAfter}",
        fontSize = fontSize,
    )
    Text("Current parameters: ${parameterSummary(payload.previousParameters)}", fontSize = fontSize)
    Text("New parameters: ${parameterSummary(payload.parameters)}", fontSize = fontSize)
    if (compact) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Button(
                onClick = { onApply(false) },
                enabled = enabled,
                modifier = Modifier.weight(1f).testTag("optimizer-apply"),
            ) { Text(TryOnThisDeviceLabel, fontSize = 11.sp) }
            Button(
                onClick = { onApply(true) },
                enabled = enabled && signedIn,
                modifier = Modifier.weight(1f).testTag("optimizer-apply-publish"),
            ) { Text(UseForMyAccountLabel, fontSize = 11.sp) }
        }
    } else {
        Button(
            onClick = { onApply(false) },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().testTag("mobile-optimizer-apply"),
        ) { Text(TryOnThisDeviceLabel) }
        Button(
            onClick = { onApply(true) },
            enabled = enabled && signedIn,
            modifier = Modifier.fillMaxWidth().testTag("mobile-optimizer-apply-publish"),
        ) { Text(UseForMyAccountLabel) }
    }
    OutlinedButton(
        onClick = onDiscard,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().testTag(
            if (compact) "optimizer-discard" else "mobile-optimizer-discard",
        ),
    ) { Text("Discard result") }
}

private fun candidateMessage(candidate: SchedulerOptimizerCandidate): String = when (candidate.status) {
    SchedulerOptimizerCandidateStatus.Pending -> "Result ready."
    SchedulerOptimizerCandidateStatus.Applied -> "Result in use."
    SchedulerOptimizerCandidateStatus.Discarded -> "Result discarded; your settings didn't change."
    SchedulerOptimizerCandidateStatus.Stale -> "Your review history changed; optimize again."
}

private fun jobMessage(job: SchedulerOptimizerJob): String = when (job.status) {
    SchedulerOptimizerJobStatus.Running -> "Optimizing…"
    SchedulerOptimizerJobStatus.Completed -> "Result ready"
    SchedulerOptimizerJobStatus.Ineligible -> when (job.reasonCode) {
        "insufficient_reviews" -> "Needs more history: at least 1,000 reviews on different days."
        "insufficient_cards" -> "Needs at least 100 reviewed cards."
        "missing_recalled_outcome" -> "Needs at least one review you remembered."
        "missing_forgotten_outcome" -> "Needs at least one review you forgot."
        else -> "Your review history isn't enough to optimize yet."
    }
    SchedulerOptimizerJobStatus.Cancelled -> "Stopped; your settings didn't change."
    SchedulerOptimizerJobStatus.Interrupted -> "Interrupted; no result was made."
    SchedulerOptimizerJobStatus.Failed -> "Optimizing failed; your settings didn't change."
}

private fun parameterSummary(parameters: List<Double>): String =
    parameters.joinToString(", ") { value ->
        val rounded = round(value * 10_000.0) / 10_000.0
        rounded.toString()
    }
