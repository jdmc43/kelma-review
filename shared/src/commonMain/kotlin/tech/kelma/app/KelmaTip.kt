package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A tip shown the first time its feature appears (`tips.<key>`), once per account. */
enum class Tip(val key: String, val title: String, val text: String) {
    Waiting(
        "waiting",
        "Cards waiting for prerequisites",
        "A card can wait until you've answered the cards it builds on correctly. It joins your reviews by " +
            "itself and doesn't use today's limits while it waits.",
    ),
    TypedAnswer(
        "typed-answer",
        "Type your answer",
        "Type it in the box, then Show answer (or Enter): the back marks what you got right, letter by letter.",
    ),
    AnswerButtons(
        "answer-buttons",
        "Forgot, Slow, Normal, Quick",
        "Slow still counts as remembered. Press Forgot only if you didn't recall it.",
    ),
    Maths(
        "maths",
        "Maths on cards",
        "Formulas are typeset for you. To write your own, put LaTeX between \\( and \\) in a field.",
    ),
    Assistant(
        "assistant",
        "Ask in plain words",
        "Ask in your own words, in any language. During a review it sees the card on screen and can fix it " +
            "in place, add a picture or speech, or split a hard card into easier ones.",
    ),
    SyncConflict(
        "sync-conflict",
        "What's a sync conflict?",
        "This device and KelmaSync both changed the same thing since the last sync. Choose which version to " +
            "keep; nothing else is affected.",
    ),
    DeckGear(
        "deck-gear",
        "One menu for every deck",
        "The ⚙ at the top left: choose a deck, then open its options, add or browse its cards, or rename, export " +
            "or delete it.",
    ),
    BrowseSearch(
        "browse-search",
        "Search with filters",
        "Combine words with filters: deck:French tag:verbs is:due is:new is:suspended created:2026-12-01. " +
            "Quote names with spaces: deck:\"French verbs\".",
    ),
    StorageFull(
        "storage-full",
        "When storage is full",
        "Pictures and audio fill it. Delete notes whose media you no longer need, or get more storage if your " +
            "server offers it. Reviews and card text keep syncing either way.",
    ),
    FsrsSwitch(
        "fsrs-switch",
        "Changing the scheduler",
        "FSRS-6 and FSRS-7 plan the same reviews differently. Preview shows how many cards would be due before " +
            "you apply anything; your review history is kept and you can switch back.",
    ),
}

/**
 * Shows [tip] the first time its feature appears and records it as seen right away, so it never comes back
 * (on any device of the account); it stays until dismissed or the screen goes. Nothing shows without
 * onboarding (isolated screens) or before the collection's preferences have loaded.
 */
@Composable
internal fun KelmaTip(tip: Tip, modifier: Modifier = Modifier) {
    val onboarding = LocalOnboarding.current ?: return
    val loaded = onboarding.loaded
    var visible by remember(tip, loaded) { mutableStateOf(loaded && !onboarding.state.tipSeen(tip)) }
    LaunchedEffect(tip, visible) { if (visible) onboarding.markTipSeen(tip) }
    if (!visible) return
    OnboardingCard(
        title = tip.title,
        text = tip.text,
        icon = Icons.Rounded.Lightbulb,
        modifier = modifier.testTag("tip-${tip.key}"),
    ) {
        TextButton(onClick = { visible = false }, modifier = Modifier.testTag("tip-${tip.key}-dismiss")) {
            Text("Got it", color = onboardingAccent(), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        }
    }
}

/**
 * The card tips and the guided review share: an icon or an eyebrow, a short title with the actions beside it,
 * and the text under them, so it takes little room above the answer controls.
 */
@Composable
internal fun OnboardingCard(
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    eyebrow: String? = null,
    actions: @Composable RowScope.() -> Unit,
) {
    val desktop = isDesktopApp
    Surface(
        modifier = modifier.widthIn(max = 680.dp).fillMaxWidth(),
        color = if (desktop) KelmaDesktopColors.Surface else KelmaColors.SurfaceElevated,
        shape = RoundedCornerShape(if (desktop) 12.dp else 14.dp),
        border = BorderStroke(1.dp, onboardingAccent().copy(alpha = 0.55f)),
    ) {
        Row(Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 12.dp), verticalAlignment = Alignment.Top) {
            icon?.let {
                Box(Modifier.padding(top = 10.dp, end = 10.dp)) {
                    Icon(it, contentDescription = null, tint = onboardingAccent(), modifier = Modifier.size(18.dp))
                }
            }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(top = 4.dp)) {
                        eyebrow?.let {
                            Text(it.uppercase(), color = onboardingMuted(), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp)
                        }
                        Text(title, color = onboardingText(), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
                }
                Text(
                    text,
                    modifier = Modifier.padding(end = 10.dp),
                    color = onboardingSecondary(),
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
            }
        }
    }
}

internal fun onboardingAccent(): Color = if (isDesktopApp) KelmaDesktopColors.Gold else KelmaColors.GoldSoft

internal fun onboardingText(): Color = if (isDesktopApp) KelmaDesktopColors.TextPrimary else KelmaColors.TextPrimary

internal fun onboardingSecondary(): Color = if (isDesktopApp) KelmaDesktopColors.TextSecondary else KelmaColors.TextSecondary

internal fun onboardingMuted(): Color = if (isDesktopApp) KelmaDesktopColors.TextMuted else KelmaColors.TextMuted
