package tech.kelma.app

import androidx.compose.ui.graphics.Color
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KelmaColorSchemeTest {
    @AfterTest
    fun reset() {
        KelmaColorSchemeState.save = null
        KelmaColorSchemeState.current = KelmaColorScheme.Default
        KelmaColorSchemeState.systemDark = true
    }

    @Test
    fun classicIsTheDefaultAndUnknownKeysFallBackToIt() {
        assertEquals(KelmaColorScheme.Classic, KelmaColorScheme.Default)
        assertEquals(KelmaColorScheme.Olive, KelmaColorScheme.fromKey("olive"))
        assertEquals(KelmaColorScheme.Classic, KelmaColorScheme.fromKey("classic"))
        assertEquals(KelmaColorScheme.Classic, KelmaColorScheme.fromKey(null))
        assertEquals(KelmaColorScheme.Classic, KelmaColorScheme.fromKey("pink"))
        assertEquals(KelmaColorScheme.Kelma, KelmaColorScheme.fromKey("kelma"))
    }

    @Test
    fun kelmaIsTheWebsitesLookLightOrDarkWithTheSystem() {
        KelmaColorSchemeState.choose(KelmaColorScheme.Kelma)
        KelmaColorSchemeState.systemDark = false
        assertTrue(KelmaColorSchemeState.light)
        assertEquals(Color(0xFFF5F0E4), KelmaDesktopColors.Background, "paper")
        assertEquals(Color(0xFF161513), KelmaDesktopColors.TextPrimary, "ink")
        assertEquals(Color(0xFF1D7A4C), KelmaColors.Gold, "one Kelma green for actions")
        assertEquals(Color(0xFF15803D), CardStage.Stable.color, "stage colours deepen on paper")
        assertEquals("card", cardBodyClasses(KelmaDesktopColors.TextPrimary), "light cards are not night-mode cards")

        KelmaColorSchemeState.systemDark = true
        assertFalse(KelmaColorSchemeState.light)
        assertEquals(Color(0xFF131518), KelmaDesktopColors.Background, "charcoal")
        assertEquals(Color(0xFF34D399), CardStage.Stable.color)
        assertEquals("card nightMode night_mode", cardBodyClasses(KelmaDesktopColors.TextPrimary))

        KelmaColorSchemeState.choose(KelmaColorScheme.Classic)
        KelmaColorSchemeState.systemDark = false
        assertFalse(KelmaColorSchemeState.light, "Classic stays dark in a light system")
        assertEquals(Color(0xFF2C2C2C), KelmaDesktopColors.Background)
    }

    @Test
    fun choosingASchemeRecoloursAtOnceAndKeepsTheChoice() {
        val saved = mutableListOf<KelmaColorScheme>()
        KelmaColorSchemeState.save = { saved += it }
        assertEquals(Color(0xFF2C2C2C), KelmaDesktopColors.Background)
        assertEquals(Color(0xFFFCFCFC), KelmaDesktopColors.TextPrimary)

        KelmaColorSchemeState.choose(KelmaColorScheme.Olive)
        assertEquals(Color(0xFF0F100B), KelmaDesktopColors.Background)
        assertEquals(Color(0xFFC9AC6B), KelmaColors.Gold)

        KelmaColorSchemeState.choose(KelmaColorScheme.Classic)
        assertEquals(Color(0xFF303030), KelmaDesktopColors.Surface)
        assertEquals(listOf(KelmaColorScheme.Olive, KelmaColorScheme.Classic), saved)
    }

    @Test
    fun cardHtmlColoursAreThePalettesAsCss() {
        assertEquals("#2C2C2C", Color(0xFF2C2C2C).cssHex())
        assertEquals("#C9AC6B", Color(0xFFC9AC6B).cssHex())
        assertEquals("#FCFCFC", ClassicDesktopPalette.textPrimary.cssHex())
    }
}
