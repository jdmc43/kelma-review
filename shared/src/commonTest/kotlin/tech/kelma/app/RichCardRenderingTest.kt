package tech.kelma.app

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RichCardRenderingTest {
    @Test
    fun documentPreservesTemplateCssAndEmbedsOnlyLocalImages() {
        val document = buildCardHtmlDocument(
            CardHtmlFace(
                body = "<div class=accent><img src='photo.png'><img src='https://tracker.invalid/x.png'></div>",
                css = ".accent { color: rgb(1, 2, 3); text-align: right; }",
                images = listOf(CardMedia("photo.png", byteArrayOf(1, 2, 3))),
            ),
            desktop = false,
        )

        assertContains(document, ".accent { color: rgb(1, 2, 3); text-align: right; }")
        assertContains(document, "data:image/png;base64,AQID")
        assertContains(document, "Missing image: x.png")
        assertFalse(document.contains("tracker.invalid"))
        assertContains(document, "default-src 'none'")
        assertContains(document, "prefers-reduced-motion")
    }

    @Test
    fun soundTokensBecomeAccessiblePlatformBridgeControls() {
        val document = buildCardHtmlDocument(
            CardHtmlFace(
                body = "prompt [sound:voice clip.mp3] [sound:missing.mp3]",
                css = "",
                images = emptyList(),
                audio = listOf(CardMedia("voice clip.mp3", byteArrayOf(1))),
            ),
            desktop = false,
        )

        assertContains(document, "href=\"kelma-audio:voice%20clip.mp3\"")
        assertContains(document, "aria-label=\"Play voice clip.mp3\"")
        assertContains(document, "messageHandlers.kelmaAudio")
        assertContains(document, "messageHandlers.kelmaCardTap")
        // The colour schemes are dark, so the card gets the night-mode classes note styles expect.
        assertContains(document, "<body class=\"card nightMode night_mode\"")
        assertContains(cardDomUpdateScript(document), "document.body.className='card nightMode night_mode'")
        assertContains(document, "<!--kelma-card-body-start-->")
        assertContains(document, "class=\"kelma-audio-play\"")
        // The play mark takes the colour scheme's canvas colour (Classic by default).
        assertContains(document, "border-left:11px solid ${KelmaColors.Background.cssHex()}")
        assertContains(document, "Missing audio: missing.mp3")
    }

    @Test
    fun richRendererHonorsOnlyTheJvmTestEscapeHatch() {
        if (isDesktopApp) assertFalse(shouldUseRichReviewCard())
        else assertTrue(shouldUseRichReviewCard())
    }

    @Test
    fun desktopCardsStartAtAFixedInsetWithBoundedImages() {
        val document = buildCardHtmlDocument(
            CardHtmlFace("question<img src='photo.png'>", "", listOf(CardMedia("photo.png", byteArrayOf(1)))),
            desktop = true,
        )

        assertContains(document, "body.card{color:")
        assertContains(document, "display:block")
        assertContains(document, "#kelma-card-content{margin:clamp(24px,12vh,120px) 0 24px}")
        assertContains(document, "max-width:min(62%,520px)!important;max-height:42vh!important")
        assertContains(document, "<main id=\"kelma-card-content\">question")
    }

    @Test
    fun mobileCardsStartAtAFixedInsetWithViewportWidthImages() {
        val document = buildCardHtmlDocument(
            CardHtmlFace("question", "", emptyList()),
            desktop = false,
        )

        assertContains(document, "#kelma-card-content{margin:clamp(16px,6vh,56px) 0 24px}")
        assertFalse(document.contains("margin-block:auto"))
        assertContains(document, "img{max-width:100%!important;height:auto!important")
        assertFalse(document.contains("max-height:42vh"))
    }

    @Test
    fun answerDocumentScrollsToTheAnswerDividerAfterMediaLoads() {
        val document = buildCardHtmlDocument(
            CardHtmlFace("front<hr id=answer>back", "", emptyList()),
            desktop = false,
            scrollToAnswer = true,
        )

        assertContains(document, "getElementById('answer')")
        assertContains(document, "scrollIntoView")
        assertContains(document, "window.addEventListener('load'")
    }

    @Test
    fun preparedCardBuildsQuestionAndAnswerDocumentsAheadOfReveal() {
        val prepared = prepareStudyCard(
            ReviewCard(
                id = 1,
                front = "question",
                back = "answer",
                frontAudio = listOf(CardMedia("question.mp3", byteArrayOf(1))),
                backAudio = listOf(CardMedia("answer.mp3", byteArrayOf(2))),
            ),
            desktopLayout = false,
        )

        assertContains(prepared.question.document, "question")
        assertFalse(prepared.question.document.contains("answer"))
        assertContains(prepared.answer.document, "question<hr id=\"answer\">answer")
        assertEquals(setOf("question.mp3"), prepared.question.audioByName.keys)
        assertEquals(setOf("question.mp3", "answer.mp3"), prepared.answer.audioByName.keys)
    }

    @Test
    fun persistentBrowserUpdateReplacesBodyAndRetainsAnswerScrolling() {
        val document = buildCardHtmlDocument(
            CardHtmlFace("front<hr id=\"answer\">back", ".card { color: red; }", emptyList()),
            desktop = false,
            scrollToAnswer = true,
        )

        val script = cardDomUpdateScript(document)

        assertContains(script, "document.body.innerHTML")
        assertContains(script, "document.getElementById('kelma-card-style')")
        assertContains(script, "if(true){requestAnimationFrame")
    }

    @Test
    fun interactiveCardElementsRetainNativeClicksOnTouch() {
        val document = buildCardHtmlDocument(
            CardHtmlFace("<details><summary>Grammar</summary>Explanation</details>", "", emptyList()),
            desktop = false,
        )

        assertContains(document, "summary,details")
        assertContains(document, "if(resolve(e.target,sx)){handledAt=endedAt;e.preventDefault();}")
        assertContains(
            document,
            "if(!b&&interactive(e.target)){if(a)e.preventDefault();return;}" +
                "if(Date.now()-handledAt<700)",
        )
        assertFalse(document.contains("active=false;handledAt=Date.now()"))
    }

    @Test
    fun documentRetainsInlineScriptsButPreventsLinkNavigation() {
        val document = buildCardHtmlDocument(
            CardHtmlFace("<script>document.body.dataset.ready='yes'</script><a href='https://example.com'>link</a>", "", emptyList()),
            desktop = true,
        )

        assertContains(document, "document.body.dataset.ready='yes'")
        assertContains(document, "e.preventDefault()")
        assertContains(document, "script-src 'unsafe-inline'")
    }

    @Test
    fun nightModeClassesFollowTheCardTextColour() {
        assertEquals("card nightMode night_mode", cardBodyClasses(KelmaColors.TextPrimary))
        assertEquals("card nightMode night_mode", cardBodyClasses(Color(0xFFE8E8E8)))
        assertEquals("card", cardBodyClasses(Color(0xFF1A1A1A)))
    }
}
