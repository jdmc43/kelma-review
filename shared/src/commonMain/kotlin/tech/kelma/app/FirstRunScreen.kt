package tech.kelma.app

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.safeContentPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Where the Kelma add-on for Anki is downloaded. */
internal const val KelmaAnkiAddonUrl = "https://kelma.tech/downloads"

/** What each answer to "How do you want to start?" does; the app records the answer before calling it. */
internal data class FirstRunActions(
    val onNew: () -> Unit,
    val onImmersion: () -> Unit,
    val onAnkiImport: () -> Unit,
    val onAnkiAddon: () -> Unit,
    val onSkip: () -> Unit,
)

/**
 * The first screen of a new install: one question, three ways in. Anki users bring their decks (a file, or the
 * add-on through KelmaSync), Immersion users sign in, and newcomers get the starter deck with a guided first
 * review. Skippable; Help opens it again.
 */
@Composable
internal fun FirstRunScreen(actions: FirstRunActions) {
    var ankiStep by remember { mutableStateOf(false) }
    val desktop = isDesktopApp
    Surface(
        Modifier.fillMaxSize().testTag("first-run"),
        color = if (desktop) KelmaDesktopColors.Background else KelmaColors.Background,
    ) {
        Box(Modifier.safeContentPadding().fillMaxSize(), contentAlignment = if (desktop) Alignment.Center else Alignment.TopCenter) {
            Column(
                Modifier
                    .widthIn(max = if (desktop) 620.dp else 560.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = if (desktop) 32.dp else 24.dp),
                verticalArrangement = Arrangement.spacedBy(if (desktop) 12.dp else 14.dp),
            ) {
                if (ankiStep) AnkiStep(actions, onBack = { ankiStep = false }) else StartQuestion(actions) { ankiStep = true }
            }
        }
    }
}

@Composable
private fun ColumnScope.StartQuestion(actions: FirstRunActions, onAnki: () -> Unit) {
    FirstRunHeading(
        eyebrow = "Welcome to Kelma Review",
        title = "How do you want to start?",
        text = "Pick one. You can change your mind later: Help brings you back here.",
    )
    StartOption(
        icon = Icons.Rounded.Layers,
        title = "I use Anki",
        text = "Bring your decks: import a file from Anki, or connect the Kelma add-on.",
        tag = "first-run-anki",
        onClick = onAnki,
    )
    StartOption(
        icon = Icons.AutoMirrored.Rounded.MenuBook,
        title = "I make cards in Kelma Immersion",
        text = "Sign in with your Kelma account and your decks appear.",
        tag = "first-run-immersion",
        onClick = actions.onImmersion,
    )
    StartOption(
        icon = Icons.Rounded.School,
        title = "I'm new to flashcards",
        text = "Try a small starter deck with a two-minute guided first review.",
        tag = "first-run-new",
        onClick = actions.onNew,
    )
    FirstRunFooter("Skip for now", "first-run-skip", actions.onSkip)
}

@Composable
private fun ColumnScope.AnkiStep(actions: FirstRunActions, onBack: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    FirstRunHeading(
        eyebrow = "I use Anki",
        title = "Bring your Anki decks",
        text = "Your cards, notes, media and review history come along. Kelma never changes your Anki collection.",
    )
    StartOption(
        icon = Icons.Rounded.FileOpen,
        title = "Import a file",
        text = "A deck (.apkg) or your whole collection (.colpkg), exported from Anki with File › Export.",
        tag = "first-run-anki-import",
        onClick = actions.onAnkiImport,
    )
    StartOption(
        icon = Icons.Rounded.Extension,
        title = "Connect the Kelma add-on",
        text = "Install the add-on in Anki and sign in to the same Kelma account there and here: your decks " +
            "then stay in sync both ways.",
        tag = "first-run-anki-addon",
        onClick = actions.onAnkiAddon,
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = onBack, modifier = Modifier.testTag("first-run-back")) {
            Text("‹ Back", color = onboardingSecondary(), fontWeight = FontWeight.SemiBold)
        }
        TextButton(onClick = { uriHandler.openUri(KelmaAnkiAddonUrl) }, modifier = Modifier.testTag("first-run-get-addon")) {
            Text("Get the add-on", color = onboardingAccent(), fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun FirstRunHeading(eyebrow: String, title: String, text: String) {
    val desktop = isDesktopApp
    Column(Modifier.padding(bottom = 6.dp)) {
        Text(eyebrow.uppercase(), color = onboardingAccent(), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
        Text(
            title,
            modifier = Modifier.padding(top = 6.dp),
            color = onboardingText(),
            fontSize = if (desktop) 28.sp else 32.sp,
            lineHeight = if (desktop) 34.sp else 38.sp,
            fontWeight = FontWeight.ExtraBold,
        )
        Text(text, modifier = Modifier.padding(top = 8.dp), color = onboardingSecondary(), fontSize = 15.sp, lineHeight = 22.sp)
    }
}

@Composable
private fun StartOption(icon: ImageVector, title: String, text: String, tag: String, onClick: () -> Unit) {
    val desktop = isDesktopApp
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = if (desktop) 76.dp else 88.dp).testTag(tag),
        color = if (desktop) KelmaDesktopColors.Surface else KelmaColors.Surface,
        shape = RoundedCornerShape(if (desktop) 14.dp else 18.dp),
        border = BorderStroke(1.dp, if (desktop) KelmaDesktopColors.Border else KelmaColors.SurfaceBorder),
    ) {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                color = onboardingAccent().copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(icon, contentDescription = null, tint = onboardingAccent(), modifier = Modifier.padding(10.dp).size(24.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                Text(title, color = onboardingText(), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(text, modifier = Modifier.padding(top = 3.dp), color = onboardingSecondary(), fontSize = 14.sp, lineHeight = 20.sp)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = onboardingMuted())
        }
    }
}

@Composable
private fun FirstRunFooter(label: String, tag: String, onClick: () -> Unit) {
    Spacer(Modifier.height(4.dp))
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        TextButton(onClick = onClick, modifier = Modifier.testTag(tag)) {
            Text(label, color = onboardingSecondary(), fontWeight = FontWeight.SemiBold)
        }
    }
}
