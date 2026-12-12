package tech.kelma.app

import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The explanations under every deck option. kelma.tech's deck options read the same file
 * (anki_ai_frontend `src/review-core/option-guides.v1.json`, SHA-256 pinned there too). Regenerate with
 * `KELMA_WRITE_OPTION_GUIDES=1 ./gradlew :shared:jvmTest --tests tech.kelma.app.OptionGuidesTest` and copy it over.
 */
class OptionGuidesTest {
    private val json = Json { prettyPrint = true }

    private fun serialized(): String = json.encodeToString(
        JsonObject.serializer(),
        JsonObject(
            mapOf(
                "version" to JsonPrimitive(1),
                "guides" to JsonArray(
                    OptionGuides.all.map { guide ->
                        JsonObject(
                            listOfNotNull(
                                "id" to JsonPrimitive(guide.id),
                                "why" to JsonPrimitive(guide.why),
                                guide.recommended?.let { "recommended" to JsonPrimitive(it) },
                            ).toMap(),
                        )
                    },
                ),
            ),
        ),
    ) + "\n"

    @Test
    fun theSharedFixtureHasExactlyTheseWords() {
        val file = File("src/jvmTest/resources/options/option-guides.v1.json")
        if (System.getenv("KELMA_WRITE_OPTION_GUIDES") == "1") file.apply { parentFile.mkdirs() }.writeText(serialized())
        val bytes = requireNotNull(javaClass.classLoader.getResourceAsStream("options/option-guides.v1.json")).use { it.readBytes() }
        assertEquals(serialized(), bytes.decodeToString(), "regenerate the fixture (see the class comment)")
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        assertEquals(FixtureSha256, digest, "option-guides.v1.json must stay byte-identical with the web review's copy")
    }

    @Test
    fun recommendedValuesAreKelmasDefaults() {
        val defaults = DeckOptions()
        val onOff = { value: Boolean -> if (value) "on" else "off" }
        assertEquals(defaults.newCardsPerDay.toString(), OptionGuides.NewCardsPerDay.recommended)
        assertEquals(defaults.maximumReviewsPerDay.toString(), OptionGuides.MaximumReviewsPerDay.recommended)
        assertEquals(formatMinuteSteps(defaults.learningStepsMinutes), OptionGuides.LearningSteps.recommended)
        assertEquals(formatMinuteSteps(defaults.relearningStepsMinutes), OptionGuides.RelearningSteps.recommended)
        assertEquals(defaults.newCardGatherOrder.label, OptionGuides.NewCardGatherOrder.recommended)
        assertEquals(defaults.newCardSortOrder.label, OptionGuides.NewCardSortOrder.recommended)
        assertEquals(defaults.newReviewMixOrder.label, OptionGuides.NewReviewMix.recommended)
        assertEquals(defaults.interdayLearningMixOrder.label, OptionGuides.InterdayLearningMix.recommended)
        assertEquals(defaults.reviewSortOrder.label, OptionGuides.ReviewSortOrder.recommended)
        assertEquals("${(defaults.desiredRetention * 100).toInt()}%", OptionGuides.DesiredRetention.recommended)
        // A new collection's (and a new account's) scheduler; deck options without one still read as FSRS-6.
        assertEquals(SchedulerProfileSettings.NewCollection.algorithm.label, OptionGuides.Scheduler.recommended)
        assertEquals("${defaults.maximumIntervalDays} days", OptionGuides.MaximumInterval.recommended)
        assertEquals(onOff(defaults.buryNewSiblings), OptionGuides.BuryNewSiblings.recommended)
        assertEquals(onOff(defaults.buryReviewSiblings), OptionGuides.BuryReviewSiblings.recommended)
        assertEquals(onOff(defaults.buryInterdayLearningSiblings), OptionGuides.BuryInterdayLearningSiblings.recommended)
        assertEquals(onOff(defaults.usePrerequisites), OptionGuides.Prerequisites.recommended)
        assertEquals(onOff(defaults.autoplayAudio), OptionGuides.AutoplayAudio.recommended)
        assertEquals(defaults.maximumAnswerSeconds.toString(), OptionGuides.MaximumAnswerSeconds.recommended)
        assertEquals(onOff(defaults.confirmBeforeUndo), OptionGuides.ConfirmBeforeUndo.recommended)
        assertEquals("%02d:00".format(AccountStudyDayPolicy().dayStartHour), OptionGuides.StudyDay.recommended)
    }

    @Test
    fun everyExplanationIsShortAndUnique() {
        assertEquals(OptionGuides.all.size, OptionGuides.all.map { it.id }.toSet().size)
        OptionGuides.all.forEach { guide ->
            assertTrue(guide.why.length <= 220, "${guide.id} reads in one or two lines")
            assertTrue(guide.why.endsWith("."), guide.id)
        }
    }

    private companion object {
        const val FixtureSha256 = "cf71b708668d4ece05b3509f8584899e27db28dab6a1b00a9bd6e0cac9977460"
    }
}
