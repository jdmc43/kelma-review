package tech.kelma.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Whether the reviewer shows the review round timer (time since this review began) on the left. On by
 * default; kept on this device like the colour scheme, not with the deck's options.
 */
object KelmaReviewRoundTimerState {
    var enabled: Boolean by mutableStateOf(true)

    // Where the choice is kept (this device's registry; set by the app).
    internal var save: ((Boolean) -> Unit)? = null

    fun choose(show: Boolean) {
        enabled = show
        save?.invoke(show)
    }
}

/** Options' Appearance switch for the review round timer. */
@Composable
internal fun ReviewRoundTimerOption(desktop: Boolean) {
    ReviewOptionSwitch(
        title = "Review round timer",
        description = "Time since you started this review, on the left above the answer buttons.",
        checked = KelmaReviewRoundTimerState.enabled,
        onCheckedChange = KelmaReviewRoundTimerState::choose,
        testTag = "review-round-timer-option",
        desktop = desktop,
    )
}

/** One Appearance switch for the reviewer, styled for the desktop or phone Options screen. */
@Composable
internal fun ReviewOptionSwitch(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
    desktop: Boolean,
) {
    val primary = if (desktop) KelmaDesktopColors.TextPrimary else KelmaColors.TextPrimary
    val muted = if (desktop) KelmaDesktopColors.TextMuted else KelmaColors.TextMuted
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = primary, fontSize = if (desktop) 13.sp else 15.sp)
            Text(description, color = muted, fontSize = if (desktop) 11.sp else 13.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}
