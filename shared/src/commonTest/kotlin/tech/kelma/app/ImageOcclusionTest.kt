package tech.kelma.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImageOcclusionTest {
    private val occlusions = "{{c1::image-occlusion:rect:left=.1:top=.2:width=.3:height=.1:oi=1}}" +
        "{{c2::image-occlusion:ellipse:left=.5:top=.5:rx=.1:ry=.05:oi=1}}" +
        "{{c3::image-occlusion:polygon:left=.6:top=.1:points=0.6,0.1 0.8,0.1 0.7,0.3:oi=1}}" +
        "{{c3::image-occlusion:rect:left=.05:top=.8:width=.1:height=.1:oi=1}}" +
        "{{c4::image-occlusion:text:left=.2:top=.6:text=Label: A:scale=1}}"

    private val definition = Json.parseToJsonElement(
        """{
          "type": 1,
          "flds": [{"name":"Occlusion"},{"name":"Image"},{"name":"Header"},{"name":"Back Extra"},{"name":"Comments"}],
          "tmpls": [{"name":"Image Occlusion","qfmt":"{{#Header}}{{Header}}{{/Header}}<div style=\"display:none\">{{cloze:Occlusion}}</div><div id=\"image-occlusion-container\">{{Image}}</div>","afmt":"{{cloze:Occlusion}}{{Image}}{{Back Extra}}"}]
        }""",
    ) as JsonObject

    private fun render(ord: Int, fields: List<String> = listOf(occlusions, "<img src=\"heart.png\">", "The heart", "Aorta", "")) =
        CardTemplateRenderer.render(
            SyncCard(cardId = 1, noteGuid = "n1", deckName = "Anatomy", ord = ord),
            SyncNote(guid = "n1", notetypeId = 7, fields = fields),
            SyncNotetype(7, "Image Occlusion", definition),
            mapOf("heart.png" to SyncMediaFile("heart.png", "", byteArrayOf(1))),
        )

    @Test
    fun everyShapeKindIsParsedWithItsCardNumberAndProperties() {
        val shapes = ImageOcclusion.parse(occlusions)
        assertEquals(listOf(1, 2, 3, 3, 4), shapes.map { it.ordinal })
        assertEquals(listOf("rect", "ellipse", "polygon", "rect", "text"), shapes.map { it.kind })
        assertEquals("0.6,0.1 0.8,0.1 0.7,0.3", shapes[2].properties["points"])
        assertEquals("Label: A", shapes[4].properties["text"])
        assertTrue(shapes[0].hidesInactive)
        assertFalse(shapes[4].hidesInactive)
    }

    @Test
    fun theQuestionCoversTheAskedShapesAndKeepsTheOthersHiddenWhenTheNoteHidesAll() {
        val card = render(ord = 2) // card 3: a polygon and a rectangle
        val html = card.frontHtml.orEmpty()
        assertEquals(2, Regex("""kelma-io-mask active""").findAll(html).count())
        assertTrue(html.contains("<polygon points=\"0.6,0.1 0.8,0.1 0.7,0.3\""))
        assertTrue(html.contains("<rect x=\"0.1\" y=\"0.2\" width=\"0.3\" height=\"0.1\" class=\"kelma-io-mask\""))
        assertTrue(html.contains("<ellipse cx=\"0.6\" cy=\"0.55\" rx=\"0.1\" ry=\"0.05\""))
        assertTrue(html.contains("<img class=kelma-io-image data-kelma-masked=1 style=\"display:block;max-width:100%;height:auto\" src=\"heart.png\">"))
        assertFalse(html.contains("<style"), "no style element: the plain renderer would show it as text")
        // The plain renderer (Browse, desktop overlays) cannot draw masks: no image there, but kept for the masked view.
        assertTrue(card.frontBlocks.none { it is CardImageBlock })
        assertTrue(card.frontBlocks.any { it is CardTextBlock && it.text.contains("Image with masks") })
        assertEquals(listOf("heart.png"), card.frontImages.map { it.filename })
        // Outlines keep a screen width; an unquoted value before "/>" would be ignored by the browser.
        assertTrue(html.contains("vector-effect=\"non-scaling-stroke\"/>"))
        assertTrue(html.contains("The heart"))
        assertFalse(html.contains("Aorta"))
        assertTrue(html.contains(">Label: A</div>"))
        assertTrue(card.frontImages.isNotEmpty())
    }

    @Test
    fun theAnswerRevealsTheAskedShapesAsOutlinesAndAddsTheExtras() {
        val html = render(ord = 0).backHtml.orEmpty()
        assertTrue(html.contains("fill:none;stroke:#E8710A"))
        assertEquals(1, Regex("""kelma-io-mask active""").findAll(html).count())
        assertEquals(3, Regex("""class="kelma-io-mask" style="fill:#FDE293""").findAll(html).count())
        assertTrue(html.contains("Aorta"))
        assertFalse(html.contains("data-kelma-masked"))
        assertTrue(render(ord = 0).backBlocks.any { it is CardImageBlock })
    }

    @Test
    fun hideOneGuessOneLeavesTheOtherShapesUncovered() {
        val hideOne = occlusions.replace(":oi=1", "")
        val html = render(ord = 0, fields = listOf(hideOne, "<img src=\"heart.png\">", "", "", "")).frontHtml.orEmpty()
        assertEquals(1, Regex("""kelma-io-mask[ "]""").findAll(html).count())
    }

    @Test
    fun olderNotesWithPixelCoordinatesSizeTheMaskLayerToTheImage() {
        val pixels = "{{c1::image-occlusion:rect:left=120:top=80:width=200:height=40:oi=1}}"
        val html = render(ord = 0, fields = listOf(pixels, "<img src=\"heart.png\">", "", "", "")).frontHtml.orEmpty()
        assertTrue(html.contains("data-pixel-units=1"))
        assertTrue(html.contains("naturalWidth"))
    }

    @Test
    fun laterClozeCardsUseTheSharedClozeTemplate() {
        val cloze = Json.parseToJsonElement(
            """{"type": 1, "flds": [{"name":"Text"}],
                "tmpls": [{"name":"Cloze","qfmt":"<b>{{cloze:Text}}</b>","afmt":"{{cloze:Text}}"}]}""",
        ) as JsonObject
        val card = CardTemplateRenderer.render(
            SyncCard(cardId = 2, noteGuid = "n2", deckName = "Geo", ord = 1),
            SyncNote(guid = "n2", notetypeId = 8, fields = listOf("{{c1::Paris}} is the capital of {{c2::France}}")),
            SyncNotetype(8, "Cloze", cloze),
            emptyMap(),
        )
        assertEquals("<b>Paris is the capital of <span class=cloze>[…]</span></b>", card.frontHtml)
        assertTrue(card.backHtml.orEmpty().contains("<span class=cloze>France</span>"))
    }

    @Test
    fun importedClozeNotetypesWithoutAKindStillShareTheirTemplate() {
        val imported = Json.parseToJsonElement(
            """{"flds": [{"name":"Text"}], "tmpls": [{"name":"Cloze","ord":0,"qfmt":"{{cloze:Text}}","afmt":"{{cloze:Text}}"}]}""",
        ) as JsonObject
        val card = CardTemplateRenderer.render(
            SyncCard(cardId = 3, noteGuid = "n3", deckName = "Geo", ord = 2),
            SyncNote(guid = "n3", notetypeId = 9, fields = listOf("{{c1::A}} {{c2::B}} {{c3::C}}")),
            SyncNotetype(9, "Cloze", imported),
            emptyMap(),
        )
        assertEquals("A B <span class=cloze>[…]</span>", card.frontHtml)
    }

    @Test
    fun ordinaryClozeNotesAreNotTreatedAsOcclusion() {
        assertNull(ImageOcclusion.occlusionField("{{cloze:Text}}", mapOf("Text" to "{{c1::Paris}} is in France")))
        val card = render(ord = 0, fields = listOf("{{c1::Paris}} is in France", "", "", "", ""))
        assertFalse(card.frontHtml.orEmpty().contains("kelma-io"))
        assertTrue(card.frontHtml.orEmpty().contains("[…]"))
    }
}
