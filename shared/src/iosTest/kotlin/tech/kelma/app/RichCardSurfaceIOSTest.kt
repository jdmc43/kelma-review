package tech.kelma.app

import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

class RichCardSurfaceIOSTest {
    @AfterTest
    fun reset() {
        KelmaColorSchemeState.save = null
        KelmaColorSchemeState.current = KelmaColorScheme.Default
    }

    private fun assertComponents(expected: List<Int>, actual: List<Double>) {
        val want = expected.map { it / 255.0 } + 1.0
        assertTrue(want.zip(actual).all { (w, a) -> abs(w - a) < 0.002 }, "expected $want, got $actual")
    }

    @Test
    fun theReviewCardFollowsTheColourScheme() {
        KelmaColorSchemeState.current = KelmaColorScheme.Classic
        assertComponents(listOf(0x33, 0x33, 0x33), KelmaColors.Surface.uiColorComponents())

        KelmaColorSchemeState.current = KelmaColorScheme.Olive
        assertComponents(listOf(0x1B, 0x1D, 0x16), KelmaColors.Surface.uiColorComponents())
    }
}
