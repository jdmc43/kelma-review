package tech.kelma.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.LocalSystemTheme
import androidx.compose.ui.SystemTheme
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.runDesktopComposeUiTest
import java.io.File
import javax.imageio.ImageIO
import kotlin.test.AfterTest
import kotlin.test.Test

/**
 * Screenshots of a review in each colour scheme, for design review: set KELMA_REVIEW_SCREENS to a directory to write
 * them (desktop and phone, the question and the answer). Without it, nothing is written.
 */
@OptIn(ExperimentalTestApi::class, InternalComposeUiApi::class, ExperimentalComposeUiApi::class)
class ReviewGalleryTest {
    private val dir = System.getenv("KELMA_REVIEW_SCREENS")?.takeIf(String::isNotBlank)?.let(::File)

    @AfterTest
    fun reset() {
        KelmaColorSchemeState.current = KelmaColorScheme.Default
        KelmaColorSchemeState.systemDark = true
    }

    @Test
    fun everyScheme() {
        val target = dir ?: return
        target.mkdirs()
        val schemes = listOf(
            Triple("classic", KelmaColorScheme.Classic, SystemTheme.Dark),
            Triple("olive", KelmaColorScheme.Olive, SystemTheme.Dark),
            Triple("kelma-light", KelmaColorScheme.Kelma, SystemTheme.Light),
            Triple("kelma-dark", KelmaColorScheme.Kelma, SystemTheme.Dark),
        )
        for ((name, scheme, system) in schemes) {
            for (desktop in listOf(true, false)) {
                for (answer in listOf(false, true)) {
                    val side = if (answer) "answer" else "question"
                    shoot(File(target, "$name-${if (desktop) "desktop" else "phone"}-$side.png"), scheme, system, desktop, answer)
                }
            }
        }
    }

    private fun shoot(file: File, scheme: KelmaColorScheme, system: SystemTheme, desktop: Boolean, answer: Boolean) {
        KelmaColorSchemeState.current = scheme
        val (width, height) = if (desktop) 1100 to 720 else 412 to 860
        runDesktopComposeUiTest(width, height) {
            val card = ReviewCard(
                id = 1,
                front = "la biblioteca",
                back = "the library",
                frontHtml = "la biblioteca",
                backHtml = "la biblioteca<hr id=answer>the library",
            )
            setContent {
                CompositionLocalProvider(LocalSystemTheme provides system) {
                    KelmaTheme {
                        ReviewScreen(
                            deck = DeckSummary("Spanish", "Spanish", listOf(card), 12, 3, 40),
                            syncing = false,
                            canUndo = true,
                            options = DeckOptions(autoplayAudio = false),
                            onSync = {},
                            previewSchedule = { cardId, rating, at ->
                                val days = when (rating) {
                                    Rating.Again -> 0
                                    Rating.Hard -> 1
                                    Rating.Good -> 3
                                    Rating.Easy -> 8
                                }
                                gallerySchedule(cardId, at + maxOf(days * MillisPerDay, 600_000L), days)
                            },
                            onCardReviewed = { cardId, _, at -> gallerySchedule(cardId, at + MillisPerDay, 1) },
                            onUndo = { null },
                            onBack = {},
                            desktopLayout = desktop,
                        )
                    }
                }
            }
            waitForIdle()
            if (answer) {
                onRoot().performKeyInput { pressKey(Key.Spacebar) }
                waitForIdle()
            }
            ImageIO.write(onRoot().captureToImage().toAwtImage(), "png", file)
        }
    }
}

private fun gallerySchedule(cardId: Long, dueAtMillis: Long, days: Int) = LocalCardSchedule(
    cardId = cardId,
    phase = if (days == 0) ReviewPhase.Learning else ReviewPhase.Review,
    dueAtMillis = dueAtMillis,
    stability = 1.0,
    difficulty = 5.0,
    scheduledDays = days,
    repetitions = 1,
    lapses = 0,
    lastReviewAtMillis = dueAtMillis - MillisPerDay,
    step = if (days == 0) 0 else null,
)
