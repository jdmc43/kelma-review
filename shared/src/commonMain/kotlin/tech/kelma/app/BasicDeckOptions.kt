package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** What "Show advanced options" adds, in the learner's words. */
internal const val AdvancedOptionsSummary =
    "Scheduler (FSRS-7, RWKV), learning steps, display order, burying, prerequisites, presets, note types, " +
        "the study day and the account profile."

/**
 * The switch between the basic options (daily limits, how much to remember, appearance, audio) and every option.
 * It is remembered for the account and synced, so a learner chooses once.
 */
@Composable
internal fun AdvancedOptionsSwitch(show: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val desktop = isDesktopApp
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = if (desktop) KelmaDesktopColors.Surface else KelmaColors.Surface,
        shape = RoundedCornerShape(if (desktop) 14.dp else 16.dp),
        border = BorderStroke(1.dp, if (desktop) KelmaDesktopColors.Border else KelmaColors.SurfaceBorder),
    ) {
        Row(Modifier.padding(horizontal = 15.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Show advanced options", color = onboardingText(), fontSize = if (desktop) 13.sp else 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    if (show) "Every option is shown." else AdvancedOptionsSummary,
                    color = onboardingMuted(),
                    fontSize = if (desktop) 12.sp else 13.sp,
                    lineHeight = if (desktop) 16.sp else 18.sp,
                )
            }
            Switch(
                checked = show,
                onCheckedChange = onChange,
                modifier = Modifier.testTag("options-show-advanced"),
                colors = if (desktop) SwitchDefaults.colors(checkedTrackColor = KelmaDesktopColors.Gold) else SwitchDefaults.colors(),
            )
        }
    }
}

/** The parts of Options the basic options show. */
internal val BasicOptionsSections = setOf(OptionsSectionId.DailyLimits, OptionsSectionId.Retention, OptionsSectionId.Appearance)

/** The learner's choice, or, for one visit, the advanced options when the learner was sent to a part only they show. */
internal fun showsAdvancedOptions(chosen: Boolean, target: OptionsSectionId?): Boolean =
    chosen || (target != null && target !in BasicOptionsSections)

/** Desktop basic options: daily limits and how much to remember on the left, appearance and audio on the right. */
@Composable
internal fun DesktopBasicOptions(draft: DeckOptionsDraft, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OptionsSection("Daily limits", listOf(OptionsSectionId.DailyLimits)) {
                NumberOption("New cards/day", draft.newLimit, { draft.newLimit = it }, "options-new-limit", OptionGuides.NewCardsPerDay)
                NumberOption("Maximum reviews/day", draft.reviewLimit, { draft.reviewLimit = it }, guide = OptionGuides.MaximumReviewsPerDay)
            }
            OptionsSection("Remembering", listOf(OptionsSectionId.Retention)) {
                NumberOption("Desired retention (%)", draft.retention, { draft.retention = it }, "options-retention", OptionGuides.DesiredRetention)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            OptionsSection("Appearance", listOf(OptionsSectionId.Appearance)) {
                ColorSchemeOption(desktop = true)
                ReviewRoundTimerOption(desktop = true)
                ReviewFinishedCountOption(desktop = true)
            }
            OptionsSection("Audio") {
                ToggleOption("Automatically play audio", draft.autoplay, guide = OptionGuides.AutoplayAudio) { draft.autoplay = it }
            }
        }
    }
}

/** Phone basic options, stacked: daily limits, how much to remember, appearance, audio. */
@Composable
internal fun MobileBasicOptions(draft: DeckOptionsDraft) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        MobileOptionSection("Daily limits", shows = listOf(OptionsSectionId.DailyLimits)) {
            MobileOptionField("New cards per day", draft.newLimit, { draft.newLimit = it }, "mobile-options-new-limit", guide = OptionGuides.NewCardsPerDay)
            MobileOptionField("Maximum reviews per day", draft.reviewLimit, { draft.reviewLimit = it }, guide = OptionGuides.MaximumReviewsPerDay)
        }
        MobileOptionSection("Remembering", shows = listOf(OptionsSectionId.Retention)) {
            MobileOptionField("Desired retention (%)", draft.retention, { draft.retention = it }, "mobile-options-retention", guide = OptionGuides.DesiredRetention)
        }
        MobileOptionSection("Appearance", shows = listOf(OptionsSectionId.Appearance)) {
            ColorSchemeOption(desktop = false)
            ReviewRoundTimerOption(desktop = false)
            ReviewFinishedCountOption(desktop = false)
        }
        MobileOptionSection("Audio") {
            MobileToggleOption("Automatically play audio", draft.autoplay, "mobile-options-autoplay", OptionGuides.AutoplayAudio) {
                draft.autoplay = it
            }
        }
    }
}
