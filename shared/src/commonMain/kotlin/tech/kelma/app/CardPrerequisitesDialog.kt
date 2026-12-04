package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

/** Card prerequisites for every screen of the open collection: the current model and how to change links. */
internal class CardPrerequisitesHost(
    val model: CardPrerequisites,
    /** Links or unlinks; returns an error message (a loop, a limit) or null. */
    val setLinks: suspend (links: Collection<CardLink>, linked: Boolean) -> String?,
)

internal val LocalCardPrerequisites = compositionLocalOf<CardPrerequisitesHost?> { null }

internal const val PrerequisitesWhy = "Hold back cards until the cards they build on are answered correctly."

/**
 * A card's prerequisites ("Needs") and the cards it unlocks, with their states, why it waits, and adding or
 * removing links. Desktop: a dialog with the neighbourhood graph above the two lists. Phones: a full screen
 * with the lists stacked; tapping a card moves to it.
 */
@Composable
internal fun CardPrerequisitesDialog(cardId: Long, onDismiss: () -> Unit) {
    val host = LocalCardPrerequisites.current ?: return
    var focusId by remember(cardId) { mutableStateOf(cardId) }
    val view = host.model.view(focusId)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = if (isDesktopApp) Modifier.width(860.dp).heightIn(max = 760.dp) else Modifier.fillMaxSize(),
            color = if (isDesktopApp) KelmaDesktopColors.Background else KelmaColors.Background,
            shape = RoundedCornerShape(if (isDesktopApp) 16.dp else 0.dp),
            border = if (isDesktopApp) BorderStroke(1.dp, KelmaDesktopColors.Border) else null,
        ) {
            Column(
                Modifier.padding(if (isDesktopApp) 22.dp else 16.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                PrerequisitesHeader(view?.card?.front ?: "This card is no longer in the collection", onDismiss)
                if (view != null) {
                    PrerequisitesBody(host, view, onOpen = { card -> card.cardId?.let { focusId = it } })
                }
            }
        }
    }
}

@Composable
private fun PrerequisitesHeader(title: String, onDismiss: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("PREREQUISITES", color = prerequisiteMuted(), fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text(
                title,
                color = prerequisitePrimary(),
                fontSize = if (isDesktopApp) 17.sp else 19.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        TextButton(onClick = onDismiss, modifier = Modifier.testTag("prerequisites-close")) {
            Text("Done", color = prerequisiteAccent(), fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ColumnScope.PrerequisitesBody(
    host: CardPrerequisitesHost,
    view: CardPrerequisitesView,
    onOpen: (PrerequisiteCard) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var message by remember(view.card.key) { mutableStateOf<String?>(null) }
    fun change(link: CardLink, linked: Boolean) {
        scope.launch { message = host.setLinks(listOf(link), linked) }
    }
    Text(
        if (view.waitingFor.isEmpty()) {
            "${view.card.state.label}. $PrerequisitesWhy"
        } else {
            "Waiting for: " + view.waitingFor.joinToString(" · ") { (card, why) -> "${card.front} (${why.label})" }
        },
        color = if (view.waitingFor.isEmpty()) prerequisiteMuted() else prerequisitePrimary(),
        fontSize = 13.sp,
        modifier = Modifier.testTag("prerequisites-status"),
    )
    message?.let { Text(it, color = KelmaColors.Bad, fontSize = 13.sp) }
    if (isDesktopApp) {
        view.card.cardId?.let(host.model::graph)?.takeIf { it.nodes.size > 1 }?.let { graph ->
            PrerequisiteGraphView(graph, onOpen = onOpen, modifier = Modifier.fillMaxWidth().height(260.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            LinkSide.entries.forEach { side ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinkedCardsSection(side, view, host, ::change, onOpen)
                }
            }
        }
    } else {
        LinkSide.entries.forEach { side -> LinkedCardsSection(side, view, host, ::change, onOpen) }
    }
}

/** The two lists of a card: its prerequisites, and the cards that wait for it. */
private enum class LinkSide(val title: String, val tag: String, val hint: String, val placeholder: String) {
    Needs("Needs", "needs", "Cards to answer correctly first.", "Add a prerequisite…"),
    Unlocks("Unlocks", "unlocks", "Cards that wait for this one.", "Add a card it unlocks…"),
}

/** One list (the card's prerequisites, or the cards it unlocks) with its picker. */
@Composable
private fun ColumnScope.LinkedCardsSection(
    side: LinkSide,
    view: CardPrerequisitesView,
    host: CardPrerequisitesHost,
    change: (CardLink, Boolean) -> Unit,
    onOpen: (PrerequisiteCard) -> Unit,
) {
    val focus = view.card.key
    val cards = if (side == LinkSide.Needs) view.needs else view.unlocks
    var query by remember(focus) { mutableStateOf("") }
    fun linkTo(other: CardKey) = if (side == LinkSide.Needs) CardLink(other, focus) else CardLink(focus, other)
    val heading = "${side.title.uppercase()} · ${cards.size}"
    Text(heading, color = prerequisiteMuted(), fontSize = 11.sp, fontWeight = FontWeight.Bold)
    Text(side.hint, color = prerequisiteMuted(), fontSize = 12.sp)
    cards.forEach { card ->
        LinkedCardRow(card, onOpen = { onOpen(card) }, onRemove = { change(linkTo(card.key), false) })
    }
    OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        modifier = Modifier.fillMaxWidth().testTag("prerequisites-search-${side.tag}"),
        singleLine = true,
        placeholder = { Text(side.placeholder) },
    )
    val linked = cards.mapTo(mutableSetOf(), PrerequisiteCard::key)
    host.model.search(query, excluding = focus).filter { it.key !in linked }.take(8).forEach { candidate ->
        LinkedCardRow(candidate, onOpen = {
            change(linkTo(candidate.key), true)
            query = ""
        }, onRemove = null, testTag = "prerequisites-add-${side.tag}")
    }
}

@Composable
private fun LinkedCardRow(
    card: PrerequisiteCard,
    onOpen: () -> Unit,
    onRemove: (() -> Unit)?,
    testTag: String = "prerequisites-card",
) {
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = if (isDesktopApp) 40.dp else 52.dp)
            .clickable(onClick = onOpen).testTag(testTag),
        color = if (isDesktopApp) KelmaDesktopColors.Surface else KelmaColors.Surface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, prerequisiteStateColor(card.state).copy(alpha = 0.6f)),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).semantics { contentDescription = card.state.label }) {
                Surface(Modifier.fillMaxSize(), shape = CircleShape, color = prerequisiteStateColor(card.state)) {}
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    card.front,
                    color = prerequisitePrimary(),
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOf(card.state.label, card.deckName).filter(String::isNotBlank).joinToString(" · "),
                    color = prerequisiteMuted(),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            onRemove?.let {
                val label = "Remove link to ${card.front}"
                TextButton(onClick = it, modifier = Modifier.semantics { contentDescription = label }) {
                    Text("Remove", color = prerequisiteMuted(), fontSize = 12.sp)
                }
            }
        }
    }
}

/** The legend colours: Good for passed, Again for failed, the accent for new, muted for waiting and the rest. */
internal fun prerequisiteStateColor(state: PrerequisiteCardState): Color = when (state) {
    PrerequisiteCardState.Passed -> KelmaColors.Good
    PrerequisiteCardState.Failed -> KelmaColors.Bad
    PrerequisiteCardState.New -> prerequisiteAccent()
    PrerequisiteCardState.Waiting, PrerequisiteCardState.Suspended, PrerequisiteCardState.Missing -> prerequisiteMuted()
}

internal fun prerequisitePrimary(): Color =
    if (isDesktopApp) KelmaDesktopColors.TextPrimary else KelmaColors.TextPrimary
internal fun prerequisiteMuted(): Color = if (isDesktopApp) KelmaDesktopColors.TextMuted else KelmaColors.TextMuted
private fun prerequisiteAccent(): Color = if (isDesktopApp) KelmaDesktopColors.Gold else KelmaColors.Gold
