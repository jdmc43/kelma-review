package tech.kelma.app

import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import kelmareview.shared.generated.resources.Res
import kelmareview.shared.generated.resources.atkinson_hyperlegible_next
import kelmareview.shared.generated.resources.lexend
import org.jetbrains.compose.resources.Font
import org.jetbrains.compose.resources.FontResource

/*
 * The Kelma scheme's type, as on Kelma's websites and Kelma Immersion: Lexend for headings and titles, Atkinson
 * Hyperlegible Next for everything else (SIL Open Font License; files/legal/OFL-*.txt). Both are variable fonts,
 * bundled unmodified; each weight the app uses is an instance of the one file. Cards keep their own fonts.
 */

private val KelmaWeights = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)

@Composable
private fun variableFamily(resource: FontResource): FontFamily = FontFamily(
    KelmaWeights.map { weight ->
        Font(resource, weight, FontStyle.Normal, FontVariation.Settings(FontVariation.weight(weight.weight)))
    },
)

/** The same styles in Kelma's fonts: Lexend for display, headline and title styles, Atkinson for body and labels. */
@Composable
internal fun Typography.inKelmaFonts(): Typography {
    val heading = variableFamily(Res.font.lexend)
    val body = variableFamily(Res.font.atkinson_hyperlegible_next)
    fun TextStyle.heading() = copy(fontFamily = heading)
    fun TextStyle.body() = copy(fontFamily = body)
    return Typography(
        displayLarge = displayLarge.heading(),
        displayMedium = displayMedium.heading(),
        displaySmall = displaySmall.heading(),
        headlineLarge = headlineLarge.heading(),
        headlineMedium = headlineMedium.heading(),
        headlineSmall = headlineSmall.heading(),
        titleLarge = titleLarge.heading(),
        titleMedium = titleMedium.heading(),
        titleSmall = titleSmall.heading(),
        bodyLarge = bodyLarge.body(),
        bodyMedium = bodyMedium.body(),
        bodySmall = bodySmall.body(),
        labelLarge = labelLarge.body(),
        labelMedium = labelMedium.body(),
        labelSmall = labelSmall.body(),
    )
}
