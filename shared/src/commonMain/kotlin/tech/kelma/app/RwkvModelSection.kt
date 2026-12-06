package tech.kelma.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun DesktopRwkvModelSection(actions: RwkvModelActions) = RwkvModelSection(actions, compact = true, linksToPlans)

@Composable
internal fun MobileRwkvModelSection(actions: RwkvModelActions, plansLinks: Boolean = linksToPlans) =
    RwkvModelSection(actions, compact = false, plansLinks)

/** Bring-your-own RWKV model: upload, status, replay progress, delete, and the scheduler switch. */
@Composable
private fun RwkvModelSection(actions: RwkvModelActions, compact: Boolean, plansLinks: Boolean) {
    var status by remember { mutableStateOf<RwkvModelStatus?>(null) }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var licenseAcknowledged by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(actions) {
        while (true) {
            try {
                status = actions.loadStatus()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failed = true
                message = error.message ?: "Could not load the RWKV status"
            }
            delay(rwkvStatusPollDelayMillis(status))
        }
    }

    fun run(done: String, action: suspend () -> RwkvModelStatus?) {
        if (working) return
        working = true
        message = null
        scope.launch {
            try {
                action()?.let {
                    status = it
                    failed = false
                    message = done
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failed = true
                message = error.message ?: "The request failed"
            } finally {
                working = false
            }
        }
    }

    val textSize = if (compact) 11.sp else 13.sp
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text("RWKV model", fontSize = if (compact) 12.sp else 14.sp, fontWeight = FontWeight.Bold)
        val current = status
        Text(
            "Scheduler: " + (current?.activeSchedulerLabel ?: "loading…"),
            fontSize = textSize,
            modifier = Modifier.testTag("rwkv-active-scheduler"),
        )
        if (current != null) {
            RwkvModelDetails(current, textSize, plansLinks)
        }
        Text(RwkvLicenseNotice, fontSize = textSize, color = KelmaColors.TextMuted)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = licenseAcknowledged,
                onCheckedChange = { licenseAcknowledged = it },
                modifier = Modifier.testTag("rwkv-license-ack").semantics {
                    contentDescription = "I supply these weights and am responsible for their license"
                },
            )
            Text("I supply these weights and am responsible for their license", fontSize = textSize)
        }
        RwkvModelButtons(
            status = current,
            compact = compact,
            enabled = !working,
            licenseAcknowledged = licenseAcknowledged,
            onUpload = { run("Model uploaded; replaying your history") { actions.pickAndUpload(licenseAcknowledged) } },
            onDelete = { confirmDelete = true },
            onSwitch = { useRwkv ->
                run(if (useRwkv) "Scheduling with RWKV" else "Scheduling with FSRS") {
                    actions.setRwkvScheduling(useRwkv)
                    actions.loadStatus()
                }
            },
        )
        message?.let {
            Text(it, color = if (failed) KelmaColors.Bad else KelmaColors.Good, fontSize = textSize)
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Remove the RWKV model?") },
            text = { Text("The sync server deletes your model and what it learned. Your cards go back to FSRS dates.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        run("Model removed") { actions.delete() }
                    },
                    modifier = Modifier.testTag("rwkv-delete-confirm"),
                ) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun RwkvModelDetails(status: RwkvModelStatus, textSize: androidx.compose.ui.unit.TextUnit, plansLinks: Boolean) {
    Text(status.stateLabel, fontSize = textSize, modifier = Modifier.testTag("rwkv-state"))
    status.replayProgress?.let { progress ->
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().testTag("rwkv-replay-progress"),
        )
    }
    status.weights?.let { RwkvWeightsLines(it, "", textSize, "rwkv-weights") }
    status.suspendedWeights?.let { RwkvWeightsLines(it, "Paused: ", textSize, "rwkv-suspended") }
    if (status.notice.isNotBlank()) {
        Text(status.notice, fontSize = textSize, color = KelmaColors.Bad, modifier = Modifier.testTag("rwkv-notice"))
    }
    if (status.bigNote.isNotBlank()) {
        Text(status.bigNote, fontSize = textSize, color = KelmaColors.TextMuted, modifier = Modifier.testTag("rwkv-big-note"))
    }
    status.plansUrl?.takeIf { plansLinks }?.let { url ->
        val uriHandler = LocalUriHandler.current
        TextButton(onClick = { uriHandler.openUri(url) }, modifier = Modifier.testTag("rwkv-plans")) {
            Text("Plans", fontSize = textSize)
        }
    }
}

@Composable
private fun RwkvWeightsLines(weights: RwkvWeightsInfo, prefix: String, textSize: androidx.compose.ui.unit.TextUnit, tag: String) {
    val name = weights.modelLabel.ifBlank { weights.architecture.ifBlank { "RWKV" } }
    val megabytes = weights.sizeBytes / 1_048_576.0
    val file = "$name · ${weights.format} · ${(megabytes * 10).toLong() / 10.0} MB"
    Text(
        prefix + listOf(weights.sizeLine, file).filter { it.isNotBlank() }.joinToString("\n"),
        fontSize = textSize,
        color = KelmaColors.TextMuted,
        modifier = Modifier.testTag(tag),
    )
}

@Composable
private fun RwkvModelButtons(
    status: RwkvModelStatus?,
    compact: Boolean,
    enabled: Boolean,
    licenseAcknowledged: Boolean,
    onUpload: () -> Unit,
    onDelete: () -> Unit,
    onSwitch: (Boolean) -> Unit,
) {
    val hasWeights = status?.weights != null || status?.suspendedWeights != null
    val label = if (hasWeights) "Replace model package (.zip)" else "Upload model package (.zip)"
    val size = if (compact) 11.sp else 14.sp
    OutlinedButton(
        onClick = onUpload,
        enabled = enabled && licenseAcknowledged,
        modifier = Modifier.fillMaxWidth().testTag("rwkv-upload"),
    ) { Text(label, fontSize = size) }
    if (status == null) return
    if (status.usesRwkv) {
        OutlinedButton(
            onClick = { onSwitch(false) },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().testTag("rwkv-use-fsrs"),
        ) { Text("Stop scheduling with RWKV", fontSize = size) }
    } else if (hasWeights) {
        Button(
            onClick = { onSwitch(true) },
            enabled = enabled && status.engineState == RwkvEngineState.Ready,
            modifier = Modifier.fillMaxWidth().testTag("rwkv-use-rwkv"),
        ) { Text("Schedule with RWKV", fontSize = size) }
    }
    if (hasWeights) {
        TextButton(
            onClick = onDelete,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().testTag("rwkv-delete"),
        ) { Text("Remove model", fontSize = size, color = KelmaColors.Bad) }
    }
}
