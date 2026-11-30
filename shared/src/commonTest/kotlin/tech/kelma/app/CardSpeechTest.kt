package tech.kelma.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CardSpeechTest {
    private fun render(qfmt: String, afmt: String, fields: List<String>, ord: Int = 0): ReviewCard {
        val definition = Json.parseToJsonElement(
            """{"flds":[{"name":"Front"},{"name":"Back"}],"tmpls":[{"name":"Card 1","qfmt":${Json.encodeToString(qfmt)},"afmt":${Json.encodeToString(afmt)}}]}""",
        ) as JsonObject
        return CardTemplateRenderer.render(
            SyncCard(cardId = 1, noteGuid = "n", deckName = "D", ord = ord),
            SyncNote(guid = "n", notetypeId = 1, fields = fields),
            SyncNotetype(1, "Basic", definition),
            emptyMap(),
        )
    }

    @Test
    fun aTtsFieldBecomesASpokenAudioEntryAndIsNotShownAsText() {
        val card = render("{{tts de_DE speed=1.2:Front}}", "{{Back}}", listOf("<b>der Hund</b>", "the dog"))
        val speech = card.frontAudio.single()
        assertTrue(CardSpeech.isSpeech(speech.filename))
        assertEquals(SpeechRequest("de_DE", "der Hund", 1.2), CardSpeech.decode(speech.filename))
        assertEquals("de-DE", CardSpeech.decode(speech.filename)?.languageTag)
        assertFalse(card.frontHtml.orEmpty().contains("der Hund"))
        assertTrue(card.frontBlocks.any { it is CardAudioBlock && it.media != null })
    }

    @Test
    fun textWithBracketsColonsAndAccentsSurvivesTheRoundTrip() {
        val request = SpeechRequest("fr_FR", "Où est-il? [voir: page 2] – « oui »", 0.8)
        val token = CardSpeech.soundToken(request)
        val filename = token.removePrefix("[sound:").removeSuffix("]")
        assertFalse(filename.contains('/'))
        assertEquals(request, CardSpeech.decode(filename))
    }

    @Test
    fun inlineTagsAndClozeFiltersAreSpokenForTheRightSide() {
        val inline = render("{{Front}}", "{{Back}}", listOf("Say [anki:tts lang=ja_JP]猫[/anki:tts]", ""))
        assertEquals("猫", CardSpeech.decode(inline.frontAudio.single().filename)?.text)

        val definition = Json.parseToJsonElement(
            """{"type":1,"flds":[{"name":"Text"}],"tmpls":[{"name":"Cloze","qfmt":"{{cloze:Text}}{{tts en_US:cloze:Text}}","afmt":"{{cloze:Text}}{{tts en_US:cloze-only:Text}}"}]}""",
        ) as JsonObject
        val card = CardTemplateRenderer.render(
            SyncCard(cardId = 2, noteGuid = "c", deckName = "D", ord = 1),
            SyncNote(guid = "c", notetypeId = 2, fields = listOf("{{c1::Paris}} is in {{c2::France}}")),
            SyncNotetype(2, "Cloze", definition),
            emptyMap(),
        )
        assertEquals("Paris is in blank", CardSpeech.decode(card.frontAudio.single().filename)?.text)
        assertEquals("France", CardSpeech.decode(card.backAudio.single().filename)?.text)
    }

    @Test
    fun emptyTextOrNoLanguageSpeaksNothingAndOtherSoundsAreUntouched() {
        assertEquals("", CardSpeech.soundToken(SpeechRequest("en_US", "  ")))
        val card = render("{{tts en_US:Back}}[sound:cat.mp3]", "{{Back}}", listOf("x", ""))
        assertEquals(listOf("cat.mp3"), card.frontBlocks.filterIsInstance<CardAudioBlock>().map { it.filename })
        assertNull(CardSpeech.decode("cat.mp3"))
    }
}
