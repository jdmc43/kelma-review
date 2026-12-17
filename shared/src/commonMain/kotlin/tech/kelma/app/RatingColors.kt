package tech.kelma.app

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SentimentNeutral
import androidx.compose.material.icons.rounded.SentimentSatisfied
import androidx.compose.material.icons.rounded.SentimentVerySatisfied
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

private val ForgotRed = Color(0xFFF87171)
private val ForgotRedOnLight = Color(0xFFDC2626)

/**
 * An answer's colour, the same hues in every theme (deeper on the Kelma scheme's light paper): Forgot is red, and
 * the others take the colour of the stage ([CardStage]) a remembered card is on its way to: Slow orange, Normal
 * violet, Quick green.
 */
internal val Rating.color: Color
    get() = when (this) {
        Rating.Again -> if (KelmaColorSchemeState.light) ForgotRedOnLight else ForgotRed
        Rating.Hard -> CardStage.InReview.color
        Rating.Good -> CardStage.Memorizing.color
        Rating.Easy -> CardStage.Stable.color
    }

/** An answer's mark: a cross for Forgot, then faces from flat to beaming. */
internal val Rating.face: ImageVector
    get() = when (this) {
        Rating.Again -> Icons.Rounded.Close
        Rating.Hard -> Icons.Rounded.SentimentNeutral
        Rating.Good -> Icons.Rounded.SentimentSatisfied
        Rating.Easy -> Icons.Rounded.SentimentVerySatisfied
    }
