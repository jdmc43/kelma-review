package tech.kelma.app

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals

class RatingColorsTest {
    @Test
    fun forgotIsRedAndTheOtherAnswersTakeTheirStagesColours() {
        assertEquals(Color(0xFFF87171), Rating.Again.color)
        assertEquals(CardStage.InReview.color, Rating.Hard.color)
        assertEquals(CardStage.Memorizing.color, Rating.Good.color)
        assertEquals(CardStage.Stable.color, Rating.Easy.color)
    }

    @Test
    fun answerColoursAreTheSameInEveryTheme() {
        val classic = Rating.entries.map { it.color }
        KelmaColorSchemeState.current = KelmaColorScheme.Olive
        try {
            assertEquals(classic, Rating.entries.map { it.color })
        } finally {
            KelmaColorSchemeState.current = KelmaColorScheme.Default
        }
    }
}
