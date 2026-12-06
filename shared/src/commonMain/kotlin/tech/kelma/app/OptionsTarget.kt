package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * The part of the Options screen the learner was sent to (an assistant proposal's "Open", or a help topic), or
 * null. The Options screens provide it for one visit; the section that [shows][OptionsTargetSection] it scrolls into
 * view and is outlined.
 */
internal val LocalOptionsTarget = staticCompositionLocalOf<OptionsSectionId?> { null }

/** How an Options section reacts to [LocalOptionsTarget]: its modifier (scroll target) and whether it is the one. */
internal class OptionsTargetSection(val modifier: Modifier, val targeted: Boolean) {
    fun border(normal: Color, accent: Color): BorderStroke =
        if (targeted) BorderStroke(2.dp, accent) else BorderStroke(1.dp, normal)
}

/** For a section holding the settings of [shows]: when it holds the target, scrolls it into view once laid out. */
@Composable
internal fun rememberOptionsTargetSection(shows: List<OptionsSectionId>): OptionsTargetSection {
    val target = LocalOptionsTarget.current?.takeIf { it in shows } ?: return NotTargeted
    val requester = remember { BringIntoViewRequester() }
    var placed by remember { mutableStateOf(false) }
    LaunchedEffect(placed) { if (placed) requester.bringIntoView() }
    val modifier = Modifier.bringIntoViewRequester(requester).onGloballyPositioned { placed = true }
        .testTag("options-target-${target.id}")
    return OptionsTargetSection(modifier, targeted = true)
}

private val NotTargeted = OptionsTargetSection(Modifier, targeted = false)
