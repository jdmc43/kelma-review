package tech.kelma.app

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.addJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NotetypeFormattingTest {
    private val genderRule = FormattingRule(
        field = "Gender",
        targets = listOf("Word", "Gender"),
        styles = listOf(
            FormattingValueStyle(listOf("der", "m"), color = "blue"),
            FormattingValueStyle(listOf("die", "f"), color = "red", bold = true),
            FormattingValueStyle(listOf("das", "n"), color = "green"),
        ),
    )

    @Test
    fun targetsAreWrappedWithTheDecidingFieldAsAnAttribute() {
        val compiled = NotetypeFormatting.compile(vocabulary().withFormattingRules(listOf(genderRule)))
        val front = compiled.template(0, "qfmt")
        assertEquals(
            "<div class=word><span class=\"kelma-fmt kelma-fmt-word\" data-kelma-gender=\"{{text:Gender}}\">{{Word}}</span></div>",
            front,
        )
        val back = compiled.template(0, "afmt")
        assertTrue("<span class=\"kelma-fmt kelma-fmt-gender\" data-kelma-gender=\"{{text:Gender}}\">{{Gender}}</span>" in back)
        assertTrue("{{Meaning}}" in back && "kelma-fmt-meaning" !in back)
    }

    @Test
    fun referencesThatShowNothingOrSitInMarkupStayAsTheyAre() {
        val template = "<img src=\"{{Word}}.jpg\" alt='{{Word}}'>{{#Word}}x{{/Word}}{{^Word}}-{{/Word}}{{type:Word}}" +
            "{{tts de_DE:Word}}<script>var w = \"{{Word}}\"</script><style>.a{content:'{{Word}}'}</style><!-- {{Word}} -->" +
            "{{furigana:Word}}"
        val compiled = NotetypeFormatting.compile(vocabulary(front = template).withFormattingRules(listOf(genderRule)))
        val front = compiled.template(0, "qfmt")
        assertEquals(
            template.replace(
                "{{furigana:Word}}",
                "<span class=\"kelma-fmt kelma-fmt-word\" data-kelma-gender=\"{{text:Gender}}\">{{furigana:Word}}</span>",
            ),
            front,
        )
    }

    @Test
    fun cssHasOneRulePerValueRowAndNightModeColours() {
        val css = NotetypeFormatting.compile(vocabulary().withFormattingRules(listOf(genderRule))).string("css")
        assertTrue(css.startsWith(".card { font-size: 30px; }\n\n${NotetypeFormatting.CssBegin}"), css)
        assertTrue(css.endsWith(NotetypeFormatting.CssEnd), css)
        assertTrue(
            ".kelma-fmt-word[data-kelma-gender~=\"der\" i], .kelma-fmt-word[data-kelma-gender^=\"der\\a0 \" i], " +
                ".kelma-fmt-word[data-kelma-gender~=\"m\" i], .kelma-fmt-word[data-kelma-gender^=\"m\\a0 \" i], " +
                ".kelma-fmt-gender[data-kelma-gender~=\"der\" i]" in css,
            css,
        )
        assertTrue("[data-kelma-gender^=\"m\\a0 \" i] { color: #2563eb; }" in css, css)
        assertTrue(".nightMode .kelma-fmt-word[data-kelma-gender~=\"der\" i], .night_mode .kelma-fmt-word" in css, css)
        assertTrue("{ color: #93c5fd; }" in css)
        assertTrue("{ color: #dc2626; font-weight: bold; }" in css)
        assertTrue("/* Gender → Word, Gender */" in css)
    }

    @Test
    fun compilingIsIdempotentAndRemovingTheRulesRestoresTheOriginal() {
        val original = vocabulary()
        val once = NotetypeFormatting.compile(original.withFormattingRules(listOf(genderRule)))
        assertEquals(once, NotetypeFormatting.compile(once))
        val cleared = NotetypeFormatting.compile(once.withFormattingRules(emptyList()))
        assertEquals(original.template(0, "qfmt"), cleared.template(0, "qfmt"))
        assertEquals(original.template(0, "afmt"), cleared.template(0, "afmt"))
        assertEquals(original.string("css").trimEnd(), cleared.string("css"))
        assertTrue(cleared.formattingRules().isEmpty())
        // Without stored rules (lost on a trip through another app) the generated markup stays.
        val lost = JsonObject(once - FormattingKey)
        assertEquals(lost, NotetypeFormatting.compile(lost))
        assertEquals(original, original.withFormattingRules(emptyList()))
    }

    @Test
    fun noteTypesWithoutRulesAreLeftExactlyAlone() {
        val plain = vocabulary(front = "<b>{{Word}}</b>", css = ".card {}\n")
        assertEquals(plain, NotetypeFormatting.compile(plain))
        val noCss = JsonObject(plain - "css")
        assertEquals(noCss, NotetypeFormatting.compile(noCss))
    }

    @Test
    fun anyValueWorksBecauseValuesAreCssStrings() {
        assertEquals(listOf("~=\"der\" i", "^=\"der\\a0 \" i"), valueSelectors(FormattingMatch.Is, "der"))
        assertEquals(listOf("=\"die (pl)\" i"), valueSelectors(FormattingMatch.Is, "die (pl)"))
        assertEquals("~=\"m.\" i", valueSelectors(FormattingMatch.Is, "m.").first())
        // ASCII case is the `i` flag's job; other scripts get each spelling.
        assertEquals(listOf("~=\"м\" i", "~=\"М\" i"), valueSelectors(FormattingMatch.Is, "м").filter { it.startsWith("~") })
        assertEquals("~=\"a\\\"b\\\\c\\3c d\" i", valueSelectors(FormattingMatch.Is, "a\"b\\c<d").first())
        assertEquals(
            listOf("=\"der\" i", "^=\"der \" i", "^=\"der\\a0 \" i"),
            valueSelectors(FormattingMatch.StartsWith, "der"),
        )
        assertEquals(listOf("^=\"l'\" i"), valueSelectors(FormattingMatch.StartsWith, "l'"))
    }

    @Test
    fun fieldNamesBecomeDistinctAsciiSlugs() {
        assertEquals(
            mapOf("Gender" to "gender", "Word (de)" to "word-de", "性別" to "field-3", "gender" to "gender-4", "Género" to "g-nero"),
            formattingSlugs(listOf("Gender", "Word (de)", "性別", "gender", "Género")),
        )
    }

    @Test
    fun rulesAreCleanedAndFollowFieldRenamesAndDeletions() {
        val messy = genderRule.copy(
            targets = listOf(" Word ", "Word", ""),
            styles = listOf(
                FormattingValueStyle(listOf(" der ", "DER", ""), color = "blue"),
                FormattingValueStyle(listOf("x")),
                FormattingValueStyle(emptyList(), color = "red"),
            ),
        )
        val stored = vocabulary().withFormattingRules(listOf(messy)).formattingRules().single()
        assertEquals(listOf("Word"), stored.targets)
        assertEquals(listOf(FormattingValueStyle(listOf("der"), color = "blue")), stored.styles)

        val renamed = vocabulary().withFormattingRules(listOf(genderRule)).renameFormattingField("Gender", "Genus")
        assertEquals("Genus", renamed.formattingRules().single().field)
        assertEquals(listOf("Word", "Genus"), renamed.formattingRules().single().targets)
        assertTrue(vocabulary().withFormattingRules(listOf(genderRule)).brokenFormattingRules().isEmpty())
        assertEquals(1, renamed.brokenFormattingRules().size)
        assertTrue(vocabulary().withFormattingRules(listOf(genderRule)).removeFormattingField("Gender").formattingRules().isEmpty())
        assertEquals(
            listOf("Gender"),
            vocabulary().withFormattingRules(listOf(genderRule)).removeFormattingField("Word").formattingRules().single().targets,
        )
    }

    @Test
    fun unreadableOrNewerRulesReadAsNone() {
        assertTrue(JsonObject(vocabulary() + (FormattingKey to JsonPrimitive("x"))).formattingRules().isEmpty())
        val newer = buildJsonObject { put("version", 2); putJsonArray("rules") {} }
        assertTrue(JsonObject(vocabulary() + (FormattingKey to newer)).formattingRules().isEmpty())
    }

    @Test
    fun renderedCardsCarryThePlainTextValue() {
        val definition = NotetypeFormatting.compile(vocabulary().withFormattingRules(listOf(genderRule)))
        val notetype = SyncNotetype(7, "Vocabulary", definition)
        val note = SyncNote("n1", 7, listOf("Hund", "<b>der</b>", "dog"))
        val card = CardTemplateRenderer.render(SyncCard(1, "n1", "German", 0), note, notetype, emptyMap())
        assertTrue(
            "<span class=\"kelma-fmt kelma-fmt-word\" data-kelma-gender=\"der\">Hund</span>" in card.frontHtml.orEmpty(),
            card.frontHtml,
        )
        val quoted = note.copy(fields = listOf("Hund", "say \"hi\"", "dog"))
        val html = CardTemplateRenderer.render(SyncCard(1, "n1", "German", 0), quoted, notetype, emptyMap()).frontHtml
        assertTrue("data-kelma-gender=\"say &quot;hi&quot;\"" in html.orEmpty(), html)
    }

    @Test
    fun presetColoursAreReadableOnLightAndDarkCards() {
        FieldStylePresets.colors.forEach { preset ->
            assertTrue(FieldStylePresets.contrast(preset.light, "#ffffff") >= 4.5, "${preset.id} on white")
            listOf("#1e1e1e", "#2c2c2c", "#3a3a3a").forEach { background ->
                assertTrue(FieldStylePresets.contrast(preset.dark, background) >= 4.5, "${preset.id} on $background")
            }
        }
    }

    @Test
    fun customColoursAreLightenedForDarkCards() {
        val navy = FieldStylePresets.textCss("#000080")
        assertEquals("#000080", navy?.light)
        assertTrue(FieldStylePresets.contrast(navy?.dark.orEmpty(), "#2c2c2c") >= 4.5, navy?.dark)
        assertEquals(ThemedCss("#fde68a", "#fde68a"), FieldStylePresets.textCss("#FDE68A"))
        assertEquals(ThemedCss("rgba(255,0,0,0.35)", "rgba(255,0,0,0.32)"), FieldStylePresets.highlightCss("#f00"))
        assertEquals(null, FieldStylePresets.textCss("url(x)"))
    }

    private fun vocabulary(
        front: String = "<div class=word>{{Word}}</div>",
        css: String = ".card { font-size: 30px; }\n",
    ): JsonObject = buildJsonObject {
        putJsonArray("flds") {
            listOf("Word", "Gender", "Meaning").forEach { name -> addJsonObject { put("name", name) } }
        }
        putJsonArray("tmpls") {
            addJsonObject {
                put("name", "Card 1")
                put("ord", 0)
                put("qfmt", front)
                put("afmt", "{{FrontSide}}<hr id=answer>{{Gender}} · {{Meaning}}")
            }
        }
        put("css", css)
    }

    private fun JsonObject.template(index: Int, side: String): String =
        (((this["tmpls"] as JsonArray)[index] as JsonObject)[side] as JsonPrimitive).content

    private fun JsonObject.string(key: String): String = (this[key] as? JsonPrimitive)?.content.orEmpty()
}
