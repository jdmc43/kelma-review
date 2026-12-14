package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.FormatColorText
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One card on a phone: the card as it looks, its facts in one group, then what can be done with it. */
@Composable
internal fun MobileBrowseDetail(
    row: BrowseCardRow,
    state: BrowseUiState,
    actions: BrowseActions,
    editing: Boolean,
    onStartEdit: () -> Unit,
    onStopEdit: () -> Unit,
    onDelete: () -> Unit,
    onPrerequisites: () -> Unit,
    onFormatting: (Long) -> Unit,
) {
    val detailScroll = rememberScrollState()
    MobileTopBar(
        title = if (editing) "Edit note" else "Card",
        onBack = { if (editing) onStopEdit() else actions.onSelect(null) },
    ) {
        if (!editing) {
            TextButton(onClick = onStartEdit) {
                Text("Edit", color = KelmaColors.GoldSoft, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .platformPointerScroll(detailScroll)
            .verticalScroll(detailScroll)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("browse-detail"),
    ) {
        if (editing) {
            state.selectedEdit?.let { target ->
                BrowseInlineEditor(
                    target = target,
                    titleColor = KelmaColors.TextMuted,
                    textSecondary = KelmaColors.TextSecondary,
                    accent = KelmaColors.Gold,
                    surfaceColor = KelmaColors.Surface,
                    borderColor = KelmaColors.SurfaceBorder,
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = 14.dp,
                    onAttach = actions.onAttach,
                    onSave = actions.onSaveEdit,
                    onSaved = onStopEdit,
                    onCancel = onStopEdit,
                )
            }
            return@Column
        }
        Text(
            deckTrail(row.deck),
            modifier = Modifier.padding(start = 4.dp, bottom = 10.dp),
            color = KelmaColors.TextMuted,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = KelmaColors.Surface,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, KelmaColors.SurfaceBorder),
        ) {
            Column(Modifier.padding(16.dp)) {
                state.selectedCard?.let { card ->
                    BrowseCardPreview(
                        card = card,
                        labelColor = KelmaColors.TextMuted,
                        dividerColor = KelmaColors.SurfaceBorder,
                        frontStyle = TextStyle(
                            fontSize = 17.sp,
                            color = KelmaColors.TextPrimary,
                            fontWeight = FontWeight.Medium,
                        ),
                        backStyle = TextStyle(fontSize = 16.sp, color = KelmaColors.TextSecondary),
                    )
                }
            }
        }
        LocalCardPrerequisites.current?.model?.waitingLabel(row.cardId)?.let { waiting ->
            Spacer(Modifier.height(12.dp))
            KelmaTip(Tip.Waiting)
            FactGroup { Fact("Waiting for", waiting) }
        }
        Spacer(Modifier.height(14.dp))
        FactGroup {
            Fact("Stage") {
                BrowseStateDot(row.state, desktop = false, size = 8.dp)
                Text(row.state.label, Modifier.padding(start = 8.dp), color = KelmaColors.TextPrimary, fontSize = 15.sp)
            }
            row.dueMillis?.let { due ->
                FactDivider()
                Fact("Due", browseDueLabel(due, state.nowMillis), browseFullDate(due))
            }
            row.createdAtMillis?.let { added ->
                FactDivider()
                Fact("Added", browseDayLabel(added, state.nowMillis), browseFullDate(added))
            }
            LocalNoteWords.current[row.noteGuid]?.let { words ->
                FactDivider()
                Fact("Teaches", words.joinToString(" · "))
            }
            FactDivider()
            Fact("Note type", row.notetype)
            FactDivider()
            Fact("Tags", row.tags.joinToString(" · ") { "#$it" }.ifBlank { "None" })
        }
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = { actions.onStudyDeck(row.deck) },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = KelmaColors.Gold,
                contentColor = KelmaColors.Background,
            ),
            shape = RoundedCornerShape(16.dp),
        ) {
            Text("Study this deck", fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryAction("Prerequisites", Icons.Rounded.AccountTree, Modifier.weight(1f), onPrerequisites)
            state.selectedEdit?.notetypeId?.let { notetypeId ->
                SecondaryAction("Formatting", Icons.Rounded.FormatColorText, Modifier.weight(1f)) {
                    onFormatting(notetypeId)
                }
            }
        }
        if (row.isLocal) {
            TextButton(onDelete, Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp)) {
                Text("Delete note", color = KelmaColors.Bad, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Text(
            "Card ID ${row.cardId}",
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp),
            color = KelmaColors.TextMuted,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun FactGroup(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = KelmaColors.Surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, KelmaColors.SurfaceBorder),
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) { content() }
    }
}

@Composable
private fun FactDivider() = HorizontalDivider(color = KelmaColors.Hairline)

@Composable
private fun Fact(label: String, value: String, detail: String? = null) = Fact(label) {
    Column(horizontalAlignment = Alignment.End) {
        Text(value, color = KelmaColors.TextPrimary, fontSize = 15.sp, textAlign = TextAlign.End)
        detail?.let { Text(it, color = KelmaColors.TextMuted, fontSize = 12.sp, textAlign = TextAlign.End) }
    }
}

@Composable
private fun Fact(label: String, value: @Composable () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, modifier = Modifier.weight(1f), color = KelmaColors.TextSecondary, fontSize = 15.sp)
        Row(verticalAlignment = Alignment.CenterVertically) { value() }
    }
}

@Composable
private fun SecondaryAction(label: String, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        modifier = modifier.height(46.dp).clickable(onClick = onClick),
        color = KelmaColors.Surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, KelmaColors.SurfaceBorder),
    ) {
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = KelmaColors.TextSecondary, modifier = Modifier.size(17.dp))
            Box(Modifier.size(8.dp))
            Text(label, color = KelmaColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
