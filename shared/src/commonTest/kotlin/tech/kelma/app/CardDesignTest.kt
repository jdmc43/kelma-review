package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CardDesignTest {
    @Test
    fun ankiBasicBackBecomesFrontSideDividerAndField() {
        val layout = CardLayout.parse("{{FrontSide}}\n\n<hr id=answer>\n\n{{Back}}")
        assertIs<FrontSideBlock>(layout.blocks[0])
        assertEquals(DividerBlock(answer = true, lead = "\n\n", source = "<hr id=answer>"), layout.blocks[1])
        assertEquals("Back", (layout.blocks[2] as FieldBlock).field)
        assertEquals("\n\n", layout.blocks[2].lead)
    }

    @Test
    fun recognisesStyledFieldsTextTypedAnswersAndCloze() {
        val layout = CardLayout.parse(
            "<div style=\"text-align: center; font-size: 1.4em; font-weight: bold; color: var(--kelma-blue,#2563EB)\">{{Word}}</div>" +
                "<p>Translate:</p>{{type:nc:Word}}{{cloze:Text}}{{#Extra}}<div class=extra>{{Extra}}</div>{{/Extra}}",
        )
        val word = layout.blocks[0] as FieldBlock
        assertEquals(BlockStyle(bold = true, fontSize = "1.4em", align = BlockAlign.Center, colour = "var(--kelma-blue,#2563EB)"), word.style)
        assertEquals(CardPalette.colours.first { it.name == "blue" }, CardPalette.colourOf(word.style.colour))
        assertEquals("Translate:", (layout.blocks[1] as TextBlock).text)
        assertEquals(TypeAnswerBlock("Word", "nc:", source = "{{type:nc:Word}}"), layout.blocks[2])
        assertTrue((layout.blocks[3] as FieldBlock).isCloze)
        val extra = layout.blocks[4] as FieldBlock
        assertEquals("Extra", extra.onlyWhen)
        assertEquals(listOf(HtmlAttribute("class", "extra")), extra.wrapper?.attributes)
    }

    @Test
    fun unknownMarkupIsMergedIntoOneCustomBlock() {
        val template = "{{Front}}\n<script>var a = '{{Back}}';</script>\n<br>\n<table><tr><td>{{Back}}</td></tr></table>\n{{Back}}"
        val layout = CardLayout.parse(template)
        assertEquals(3, layout.blocks.size)
        assertEquals("<script>var a = '{{Back}}';</script>\n<br>\n<table><tr><td>{{Back}}</td></tr></table>", (layout.blocks[1] as CustomBlock).markup)
        assertEquals(template, layout.html())
    }

    @Test
    fun editedBlocksRenderFromTheirSettings() {
        val layout = CardLayout.parse("{{Front}}\n<hr id=answer>\n<div class=\"back\">{{Back}}</div>")
        val bold = layout.replace(0, (layout.blocks[0] as FieldBlock).copy(style = BlockStyle(bold = true)))
        assertEquals("<div style=\"font-weight: bold\">{{Front}}</div>\n<hr id=answer>\n<div class=\"back\">{{Back}}</div>", bold.html())
        val back = bold.blocks[2] as FieldBlock
        val styled = bold.replace(2, back.copy(style = BlockStyle(italic = true, colour = "var(--kelma-red,#DC2626)"), onlyWhen = "Back"))
        assertEquals(
            "{{#Back}}<div class=\"back\" style=\"font-style: italic; color: var(--kelma-red,#DC2626)\">{{Back}}</div>{{/Back}}",
            styled.blocks[2].html,
        )
    }

    @Test
    fun keepsStyleDeclarationsWithoutButtons() {
        val style = BlockStyle.parse("font-family: 'Noto; Serif'; font-weight: 700; margin: 0 auto; text-decoration: underline")
        assertEquals(BlockStyle(bold = true, underline = true, other = listOf("font-family" to "'Noto; Serif'", "margin" to "0 auto")), style)
        assertEquals("font-weight: bold; text-decoration: underline; font-family: 'Noto; Serif'; margin: 0 auto", style.css())
    }

    @Test
    fun insertingRemovingAndMovingBlocks() {
        val layout = CardLayout.parse("{{Front}}")
        val withText = layout.insert(0, TextBlock("Q:"))
        assertEquals("<div>Q:</div>\n{{Front}}", withText.html())
        val withDivider = withText.insert(2, DividerBlock(answer = false))
        assertEquals("<div>Q:</div>\n{{Front}}\n<hr>", withDivider.html())
        assertEquals("<div>Q:</div>\n<hr>", withDivider.remove(1).html())
        // A moved bare field is wrapped so it can't run into its new neighbour.
        assertEquals("<div>Q:</div>\n<hr>\n<div>{{Front}}</div>", withDivider.move(1, 2).html())
    }

    @Test
    fun bareTextAndUnclosedElementsStayCustom() {
        val layout = CardLayout.parse("Q: {{Front}} <div>open")
        assertIs<CustomBlock>(layout.blocks[0])
        assertEquals("Front", (layout.blocks[1] as FieldBlock).field)
        assertIs<CustomBlock>(layout.blocks[2])
        assertNull(CardLayoutParser.recogniseBlock("<div>{{Front}}<br>{{Back}}</div>"))
    }

    @Test
    fun formattingRuleSpansAreTransparent() {
        val rule = "<span class=\"kelma-fmt kelma-fmt-word\" data-kelma-gender=\"{{text:Gender}}\">{{Word}}</span>"
        val layout = CardLayout.parse("$rule\n<div style=\"font-size: 2em\">$rule</div>")
        assertEquals(listOf("Word", "Word"), layout.blocks.map { (it as FieldBlock).field })
        assertNull((layout.blocks[0] as FieldBlock).wrapper)
        assertEquals("2em", (layout.blocks[1] as FieldBlock).style.fontSize)
        assertEquals("<div style=\"font-size: 2em\">{{Word}}</div>", layout.blocks[1].edited().html)
    }

    @Test
    fun paletteCssIsAddedOnceAndKeptCurrent() {
        val templates = listOf("<div style=\"color: var(--kelma-green,#15803D)\">{{Front}}</div>")
        val css = CardPalette.ensureNightCss(".card { color: black; }", templates)
        assertEquals(".card { color: black; }\n${CardPalette.nightCss}\n", css)
        assertEquals(css, CardPalette.ensureNightCss(css, templates))
        val stale = css.replace("--kelma-green: #86EFAC;", "--kelma-green: #000;")
        assertEquals(css, CardPalette.ensureNightCss(stale, templates))
        assertEquals(".card {}", CardPalette.ensureNightCss(".card {}", listOf("{{Front}}")))
    }
}
