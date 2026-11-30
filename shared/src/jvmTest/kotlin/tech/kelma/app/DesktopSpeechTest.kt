package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DesktopSpeechTest {
    private val sayOutput = """
        Albert              en_US    # Hello! My name is Albert.
        Anna                de_DE    # Hallo! Ich heiße Anna.
        Grandma (English (UK)) en_GB    # Hello! My name is Grandma.
        Kyoko               ja_JP    # こんにちは！私の名前はKyokoです。
    """.trimIndent()

    @Test
    fun macVoicesAreMatchedByLocaleThenByLanguage() {
        val voices = DesktopSpeech.parseMacVoices(sayOutput)
        assertEquals(4, voices.size)
        assertEquals("Grandma (English (UK))" to "en_GB", voices[2])
        assertEquals("Anna", DesktopSpeech.macVoice("de_DE", voices))
        assertEquals("Albert", DesktopSpeech.macVoice("en-AU", voices))
        assertEquals("Kyoko", DesktopSpeech.macVoice("ja_JP", voices))
        assertNull(DesktopSpeech.macVoice("ar_SA", voices))
    }
}
