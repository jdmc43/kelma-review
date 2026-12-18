package tech.kelma.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The four answers as quiet keys, each marked in its colour ([Rating.color]): when the card comes back on top, then
 * the answer's face and name. Desktop adds each answer's key.
 */
@Composable
internal fun AnswerButtons(
    desktopLayout: Boolean,
    ratingIntervals: Map<Rating, String>,
    onRate: (Rating) -> Unit,
) {
    Row(
        modifier = Modifier
            .widthIn(max = if (desktopLayout) 620.dp else 640.dp)
            .fillMaxWidth()
            .coachTarget(TourStep.Rate),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Rating.entries.forEach { rating ->
            val keyModifier = Modifier
                .weight(1f)
                .testTag("answer-${rating.name.lowercase()}")
                .then(
                    if (desktopLayout) {
                        Modifier.focusProperties { canFocus = false }.pointerHoverIcon(PointerIcon.Hand)
                    } else {
                        Modifier
                    },
                )
            // The Kelma scheme's keys are the sites' paper bevel; the others' flat raised tiles.
            if (kelmaLook) {
                OutlinedButton(
                    modifier = keyModifier,
                    contentPadding = PaddingValues(0.dp),
                    onClick = { onRate(rating) },
                ) { AnswerTile(rating, ratingIntervals[rating], desktopLayout) }
                return@forEach
            }
            Button(
                modifier = keyModifier,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (desktopLayout) KelmaDesktopColors.SurfaceHigh else KelmaColors.SurfaceHigh,
                    contentColor = if (desktopLayout) KelmaDesktopColors.TextPrimary else KelmaColors.TextPrimary,
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (desktopLayout) KelmaDesktopColors.Border else KelmaColors.SurfaceBorder,
                ),
                shape = kelmaRounded(8.dp),
                contentPadding = PaddingValues(0.dp),
                onClick = { onRate(rating) },
            ) {
                AnswerTile(rating, ratingIntervals[rating], desktopLayout)
            }
        }
    }
}

@Composable
private fun AnswerTile(rating: Rating, interval: String?, desktopLayout: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        // The interval line is always laid out (a no-break space until the answer side has intervals), so every
        // button keeps one height. An empty string can measure shorter than a line of text.
        Text(
            interval ?: "\u00A0",
            modifier = Modifier.padding(top = if (desktopLayout) 6.dp else 9.dp),
            color = rating.color,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
        Row(
            modifier = Modifier.padding(
                start = 4.dp,
                end = 4.dp,
                top = if (desktopLayout) 0.dp else 2.dp,
                bottom = if (desktopLayout) 7.dp else 9.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (desktopLayout) {
                Text(
                    (rating.ordinal + 1).toString(),
                    modifier = Modifier.padding(end = 7.dp),
                    color = KelmaDesktopColors.TextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Icon(
                rating.face,
                contentDescription = null,
                modifier = Modifier.size(if (desktopLayout) 16.dp else 17.dp),
                tint = rating.color,
            )
            Text(
                rating.label,
                modifier = Modifier.padding(start = 5.dp),
                fontSize = if (desktopLayout) 14.sp else 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }
}
