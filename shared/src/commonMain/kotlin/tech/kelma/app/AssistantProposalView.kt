package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tech.kelma.app.assistant.AssistantCardPreview
import tech.kelma.app.assistant.AssistantDiff
import tech.kelma.app.assistant.AssistantProposal

/** Actions a proposal card offers; the host decides what each does. */
internal data class AssistantProposalActions(
    val onApply: (String) -> Unit,
    val onDiscard: (String) -> Unit,
    val onUndo: (String) -> Unit,
)

@Composable
internal fun AssistantProposalView(
    proposal: AssistantProposal,
    canUndo: Boolean,
    palette: AssistantPalette,
    desktop: Boolean,
    actions: AssistantProposalActions,
    loadMedia: (String) -> ByteArray?,
    includePreview: Boolean = true,
    /** Desktop has one native card browser: the review panel previews with the lightweight renderer. */
    richPreview: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth().testTag("assistant-proposal-${proposal.id}"),
        color = palette.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, palette.border),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(proposal.preview.title, Modifier.weight(1f), color = palette.text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                ProposalStatus(proposal, palette)
            }
            proposal.preview.details.forEach { Text(it, color = palette.secondary, fontSize = 13.sp) }
            proposal.preview.diffs.forEach { ProposalDiff(it, palette) }
            if (proposal.preview.hiddenDiffs > 0) {
                Text("…and ${proposal.preview.hiddenDiffs} more", color = palette.muted, fontSize = 12.sp)
            }
            if (includePreview && proposal.preview.cards.isNotEmpty()) {
                AssistantCardPreviewPanel(
                    proposal.preview.cards,
                    palette,
                    desktop,
                    loadMedia,
                    showRichPreview = richPreview,
                )
            }
            proposal.error?.let { Text(it, color = palette.bad, fontSize = 13.sp) }
            ProposalButtons(proposal, canUndo, palette, actions)
        }
    }
}

@Composable
private fun ProposalStatus(proposal: AssistantProposal, palette: AssistantPalette) {
    val place = proposal.place != null
    val (label, color) = when (proposal.status) {
        AssistantProposal.Status.Pending -> (if (place) "" else "Waiting for you") to palette.accent
        AssistantProposal.Status.Applied -> (if (place) "Opened" else "Applied") to palette.good
        AssistantProposal.Status.Applying -> "Applying…" to palette.secondary
        AssistantProposal.Status.Discarded -> (if (place) "Dismissed" else "Discarded") to palette.muted
        AssistantProposal.Status.Undone -> "Undone" to palette.muted
        AssistantProposal.Status.Failed -> "Failed" to palette.bad
    }
    Text(label, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun ProposalDiff(diff: AssistantDiff, palette: AssistantPalette) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(diff.title, color = palette.secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        diff.rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(row.label, Modifier.width(118.dp), color = palette.muted, fontSize = 12.sp)
                Column(Modifier.weight(1f)) {
                    row.before?.takeIf { it != row.after }?.let {
                        Text(it.ifEmpty { "(empty)" }, color = palette.bad, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                            textDecoration = TextDecoration.LineThrough)
                    }
                    Text(row.after.ifEmpty { "(empty)" }, color = if (row.before == null) palette.text else palette.good,
                        fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

/** One rendered card at a time (desktop shares a single native browser panel), with side and version toggles. */
@Composable
internal fun AssistantCardPreviewPanel(
    cards: List<AssistantCardPreview>,
    palette: AssistantPalette,
    desktop: Boolean,
    loadMedia: (String) -> ByteArray?,
    showRichPreview: Boolean = true,
) {
    var index by remember(cards) { mutableStateOf(0) }
    var back by remember(cards) { mutableStateOf(cards.first().answerSide) }
    var before by remember(cards) { mutableStateOf(false) }
    val preview = cards[index.coerceIn(cards.indices)]
    val raw = if (before && preview.before != null) preview.before else preview.after
    val card by produceState(raw, raw) {
        value = if (raw.hasUnloadedMedia()) withContext(Dispatchers.Default) { raw.hydrateMedia(loadMedia) } else raw
    }
    val audioPlayer = remember { createAudioPlayer() }
    DisposableEffect(audioPlayer) { onDispose { audioPlayer.close() } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Preview: ${preview.title}", Modifier.weight(1f), color = palette.secondary, fontSize = 12.sp)
            if (cards.size > 1) {
                TextButton(onClick = { index = (index + 1) % cards.size }) { Text("Next (${index + 1}/${cards.size})", fontSize = 12.sp) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PreviewToggle("Question", !back, palette) { back = false }
            PreviewToggle("Answer", back, palette) { back = true }
            if (preview.before != null) {
                Spacer(Modifier.width(10.dp))
                PreviewToggle("Before", before, palette) { before = true }
                PreviewToggle("After", !before, palette) { before = false }
            }
        }
        Surface(
            Modifier.fillMaxWidth().height(if (desktop) 240.dp else 220.dp),
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, palette.border),
            color = palette.background,
        ) {
            StudyCard(
                card = card,
                showingAnswer = back,
                desktopLayout = desktop,
                onPlayAudio = audioPlayer::play,
                forceFallback = !showRichPreview,
            )
        }
    }
}

@Composable
private fun PreviewToggle(label: String, selected: Boolean, palette: AssistantPalette, onClick: () -> Unit) {
    val colors = if (selected) {
        ButtonDefaults.buttonColors(containerColor = palette.surfaceHigh, contentColor = palette.text)
    } else {
        ButtonDefaults.outlinedButtonColors(contentColor = palette.muted)
    }
    OutlinedButton(
        onClick = onClick,
        colors = colors,
        border = BorderStroke(1.dp, palette.border),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 2.dp),
        modifier = Modifier.height(30.dp),
    ) { Text(label, fontSize = 12.sp) }
}

@Composable
private fun ProposalButtons(
    proposal: AssistantProposal,
    canUndo: Boolean,
    palette: AssistantPalette,
    actions: AssistantProposalActions,
) {
    val place = proposal.place
    if (place != null) {
        PlaceButtons(proposal, place, palette, actions)
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        when (proposal.status) {
            AssistantProposal.Status.Pending -> {
                Button(
                    onClick = { actions.onApply(proposal.id) },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                ) { Text("Apply") }
                TextButton(onClick = { actions.onDiscard(proposal.id) }) { Text("Discard", color = palette.secondary) }
            }
            AssistantProposal.Status.Applied -> if (canUndo) {
                OutlinedButton(onClick = { actions.onUndo(proposal.id) }) { Text("Undo", color = palette.text) }
                Text("Syncs with your next sync", color = palette.muted, fontSize = 12.sp)
            } else {
                Text("Syncs with your next sync", color = palette.muted, fontSize = 12.sp)
            }
            else -> Unit
        }
    }
}

/** A place opens as often as the learner likes; until the first time it can also be dismissed. */
@Composable
private fun PlaceButtons(proposal: AssistantProposal, place: AppPlace, palette: AssistantPalette, actions: AssistantProposalActions) {
    val pending = proposal.status == AssistantProposal.Status.Pending
    if (!pending && proposal.status != AssistantProposal.Status.Applied) return
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(
            onClick = { actions.onApply(proposal.id) },
            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
            modifier = Modifier.testTag("assistant-place-${proposal.id}"),
        ) { Text(place.action) }
        if (pending) TextButton(onClick = { actions.onDiscard(proposal.id) }) { Text("Dismiss", color = palette.secondary) }
    }
}
