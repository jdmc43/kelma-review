package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import tech.kelma.app.assistant.AssistantProposal
import tech.kelma.app.assistant.AssistantUiState

/** The changes open in the modal, and the one shown. */
internal data class ProposalReview(val ids: List<String>, val current: String)

/** A change Approve writes: waiting, and still holding its change (one reopened from a saved chat can't be applied). */
private val AssistantProposal.approvable: Boolean
    get() = status == AssistantProposal.Status.Pending && change != null

/**
 * Changes the assistant prepared together, as one card in the chat: each change's title and state, one button that
 * approves all those still waiting, and the modal for looking at them one by one (to reject one and accept another).
 * Places the assistant suggests opening keep their own buttons.
 */
@Composable
internal fun AssistantProposalGroup(
    proposals: List<AssistantProposal>,
    undoableId: String?,
    palette: AssistantPalette,
    actions: AssistantProposalActions,
    onReview: (ProposalReview) -> Unit,
) {
    proposals.forEach { proposal -> proposal.place?.let { AssistantPlaceView(proposal, it, palette, actions) } }
    val changes = proposals.filter { it.place == null }
    if (changes.isEmpty()) return
    val ids = changes.map(AssistantProposal::id)
    val waiting = changes.filter(AssistantProposal::approvable)
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("assistant-changes-${ids.first()}"),
        color = palette.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, palette.border),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (changes.size == 1) "Proposed change" else "${changes.size} proposed changes",
                color = palette.text,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
            )
            changes.forEach { change ->
                val open = { onReview(ProposalReview(ids, change.id)) }
                ChangeRow(change, change.id == undoableId, palette, actions, open)
            }
            Row(
                Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (waiting.isNotEmpty()) {
                    Button(
                        onClick = { waiting.forEach { actions.onApply(it.id) } },
                        colors = accentButtonColors(palette),
                        modifier = Modifier.testTag("assistant-approve-all"),
                    ) { Text(if (waiting.size == 1) "Approve" else "Approve ${waiting.size}") }
                }
                TextButton(
                    onClick = { onReview(ProposalReview(ids, (waiting.firstOrNull() ?: changes.first()).id)) },
                    modifier = Modifier.testTag("assistant-review-changes"),
                ) { Text(if (changes.size == 1) "See the change" else "See each change", color = palette.secondary) }
                if (changes.any { it.status == AssistantProposal.Status.Applied }) {
                    Text("Applied changes sync with your next sync", color = palette.muted, fontSize = 12.sp)
                }
            }
        }
    }
}

/** One change in the card: its title and state; tapping it opens the modal at it. */
@Composable
private fun ChangeRow(
    change: AssistantProposal,
    undoable: Boolean,
    palette: AssistantPalette,
    actions: AssistantProposalActions,
    onOpen: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(vertical = 4.dp)
            .testTag("assistant-change-${change.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                change.preview.title,
                color = palette.text,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            change.summary()?.let {
                Text(it, color = palette.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (undoable) {
            TextButton(onClick = { actions.onUndo(change.id) }) {
                Text("Undo", color = palette.secondary, fontSize = 12.sp)
            }
        }
        if (change.status == AssistantProposal.Status.Pending) {
            Text("Look ›", color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        } else {
            ProposalStatus(change, palette)
        }
    }
}

/** What a change does, in a line: its first field as it becomes ("Hund · Meaning: dog (m.)"), and how many more. */
private fun AssistantProposal.summary(): String? {
    val rows = preview.diffs.flatMap { diff -> diff.rows.map { row -> diff to row } }
    val (diff, row) = rows.firstOrNull() ?: return preview.details.firstOrNull()
    val more = rows.size - 1 + preview.hiddenDiffs
    return "${diff.title} · ${row.label}: ${row.after.readable().ifEmpty { "(empty)" }}" +
        if (more > 0) " · and $more more" else ""
}

/** A field's HTML as words: a picture or a sound named, other markup left out. */
private fun String.readable(): String = replace(Regex("<img\\b[^>]*>", RegexOption.IGNORE_CASE), " [picture] ")
    .replace(Regex("\\[sound:[^]]*]"), " [sound] ")
    .replace(Regex("<[^>]*>"), " ")
    .replace("&nbsp;", " ")
    .replace(Regex("\\s+"), " ")
    .trim()

/**
 * The changes modal: one change at a time, with what it does, its Accept and Reject (or Undo once applied), and the
 * way to the others. Accepting or rejecting moves on to the next change still waiting.
 */
@Composable
internal fun AssistantChangesDialog(
    review: ProposalReview,
    state: AssistantUiState,
    palette: AssistantPalette,
    desktop: Boolean,
    actions: AssistantProposalActions,
    loadMedia: (String) -> ByteArray?,
    onShow: (ProposalReview?) -> Unit,
) {
    val changes = review.ids.mapNotNull(state.proposals::get)
    val proposal = changes.firstOrNull { it.id == review.current } ?: changes.firstOrNull()
    if (proposal == null) {
        // The chat changed under it (a new chat, another saved one): nothing to show.
        SideEffect { onShow(null) }
        return
    }
    val index = changes.indexOf(proposal)
    val show = { target: AssistantProposal -> onShow(review.copy(current = target.id)) }
    // After a decision, the next change still waiting (after this one, then from the start), else this one again.
    val next = { (changes.drop(index + 1) + changes.take(index)).firstOrNull(AssistantProposal::approvable) }
    Dialog(onDismissRequest = { onShow(null) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.widthIn(max = if (desktop) 640.dp else 400.dp).padding(16.dp).testTag("assistant-changes-dialog"),
            color = palette.background,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, palette.border),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (changes.size == 1) "Proposed change" else "Change ${index + 1} of ${changes.size}",
                        Modifier.weight(1f),
                        color = palette.muted,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    ProposalStatus(proposal, palette)
                }
                Text(proposal.preview.title, color = palette.text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Box(Modifier.heightIn(max = if (desktop) 460.dp else 420.dp).verticalScroll(rememberScrollState())) {
                    AssistantProposalDetails(proposal, palette, desktop, loadMedia, richPreview = !desktop)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (changes.size > 1) {
                        TextButton(onClick = { show(changes[(index + changes.size - 1) % changes.size]) }) {
                            Text("‹ Previous", color = palette.secondary)
                        }
                        TextButton(onClick = { show(changes[(index + 1) % changes.size]) }) {
                            Text("Next ›", color = palette.secondary)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    DecisionButtons(proposal, proposal.id == state.undoableProposalId, palette, actions) {
                        next()?.let(show)
                    }
                    if (!proposal.approvable) {
                        TextButton(onClick = { onShow(null) }, modifier = Modifier.testTag("assistant-changes-close")) {
                            Text("Close", color = palette.secondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DecisionButtons(
    proposal: AssistantProposal,
    undoable: Boolean,
    palette: AssistantPalette,
    actions: AssistantProposalActions,
    onDecided: () -> Unit,
) {
    when {
        proposal.approvable -> {
            TextButton(
                onClick = { actions.onDiscard(proposal.id); onDecided() },
                modifier = Modifier.testTag("assistant-change-reject"),
            ) { Text("Reject", color = palette.secondary) }
            Spacer(Modifier.width(2.dp))
            Button(
                onClick = { actions.onApply(proposal.id); onDecided() },
                colors = accentButtonColors(palette),
                modifier = Modifier.testTag("assistant-change-accept"),
            ) { Text("Accept") }
        }
        undoable -> OutlinedButton(onClick = { actions.onUndo(proposal.id) }) { Text("Undo", color = palette.text) }
    }
}

/** The chat's proposals, grouped, with the changes modal they open: what every view of the conversation shows. */
internal class AssistantProposalViews(
    private val model: AssistantScreenModel,
    private val state: AssistantUiState,
    private val palette: AssistantPalette,
    private val desktop: Boolean,
) {
    @Composable
    fun Group(ids: List<String>) {
        AssistantProposalGroup(ids.mapNotNull(state.proposals::get), state.undoableProposalId, palette, model.actions) {
            model.review = it
        }
    }

    @Composable
    fun Dialog() {
        model.review?.let { review ->
            AssistantChangesDialog(review, state, palette, desktop, model.actions, model.loadMedia) {
                model.review = it
            }
        }
    }
}

@Composable
private fun accentButtonColors(palette: AssistantPalette) =
    ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent)

