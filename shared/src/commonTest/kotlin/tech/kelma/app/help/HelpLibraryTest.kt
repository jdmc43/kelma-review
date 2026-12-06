package tech.kelma.app.help

import tech.kelma.app.AppPlace
import tech.kelma.app.OptionsSectionId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HelpLibraryTest {
    private val help = HelpLibrary()

    @Test
    fun learnersQuestionsFindTheTopicThatAnswersThem() {
        mapOf(
            "colour my German nouns by gender" to "colour-by-gender",
            "make my daily reviews lighter" to "lighter-reviews",
            "why is this card waiting?" to "waiting",
            "how do I import from Anki?" to "import-anki",
            "too many reviews" to "lighter-reviews",
            "import apkg" to "import-anki",
            "start the tutorial again" to "tour",
            "where are my statistics" to "stats",
            "what does desired retention mean" to "retention",
            "keyboard shortcuts" to "shortcuts",
            "fix a typo on a card" to "fix-card",
            "use my own sync server" to "sync-server",
            "math formula" to "maths",
            "sync not working" to "sync",
        ).forEach { (question, id) ->
            assertEquals(id, help.search(question).firstOrNull()?.id, "best topic for \"$question\"")
        }
    }

    @Test
    fun searchReturnsOnlyRelevantTopicsAndNothingForNoise() {
        assertTrue(help.search("how do I").isEmpty(), "only little words")
        assertTrue(help.search("zqxw blorp").isEmpty())
        assertTrue(help.search("import from Anki").size <= 3)
    }

    @Test
    fun answersShowOnlyTheLearnersPlatform() {
        val import = help.topic("import-anki") ?: error("missing topic")
        val desktop = import.text(desktop = true)
        val phone = import.text(desktop = false)
        assertTrue("\n**Import File** under the deck list." in desktop && "⋮" !in desktop && "Desktop:" !in desktop, desktop)
        assertTrue("\nThe deck list's **⋮** menu › **Import File**." in phone && "under the deck list" !in phone, phone)
        assertTrue("past reviews come along" in desktop && "past reviews come along" in phone)
    }

    @Test
    fun topicsLinkTheirSettingsAndPlaces() {
        val lighter = help.topic("lighter-reviews") ?: error("missing topic")
        assertEquals(listOf("newCardsPerDay", "maximumReviewsPerDay", "desiredRetention"), lighter.guides.map { it.id })
        assertEquals(AppPlace.Options(OptionsSectionId.DailyLimits.id), lighter.places.first())
        assertEquals(listOf(AppPlace.Browse("is:waiting"), AppPlace.Options("prerequisites")), help.topic("waiting")?.places)
        assertEquals(listOf(AppPlace.Tutorial), help.topic("tour")?.places)
        assertTrue(help.version.matches(Regex("1\\.[0-9a-f]{8}")), help.version)
    }

    @Test
    fun wordsAreComparedAfterLightStemming() {
        assertEquals(listOf("review", "wait", "card", "study"), helpWords("Reviews waiting cards studies"))
        assertEquals(listOf("colour", "noun", "gender"), helpWords("How do I colour my nouns by gender?"))
    }
}
