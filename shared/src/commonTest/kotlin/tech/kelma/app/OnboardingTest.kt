package tech.kelma.app

import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OnboardingTest {
    @Test
    fun aLocalChangeIsNewerThanWhatTheDeviceHasEvenWithAClockBehind() {
        val synced = AccountPreferences(mapOf("tips.deck-gear" to AccountPreference(JsonPrimitive(false), 5_000)))
        val changed = synced.set(mapOf("tips.deck-gear" to JsonPrimitive(true), "tour.on" to JsonPrimitive(true)), nowMillis = 1_000)
        assertEquals(5_001, changed.entries.getValue("tips.deck-gear").clientTimeMillis)
        assertEquals(1_000, changed.entries.getValue("tour.on").clientTimeMillis)
        assertEquals(setOf("tips.deck-gear", "tour.on"), changed.pending.keys)
        assertEquals(true, changed.boolean("tips.deck-gear"))
    }

    @Test
    fun kelmaSyncsValueWinsAtTheSameOrANewerTimeAndALaterLocalChangeStaysPending() {
        val local = AccountPreferences(
            mapOf(
                "options.advanced" to AccountPreference(JsonPrimitive(true), 2_000, pending = true),
                "tour.on" to AccountPreference(JsonPrimitive(true), 3_000, pending = true),
                "tips.maths" to AccountPreference(JsonPrimitive(true), 4_000, pending = true),
            ),
        )
        val merged = local.reconciledWith(
            mapOf(
                "options.advanced" to AccountPreference(JsonPrimitive(true), 2_000),
                "tour.on" to AccountPreference(JsonPrimitive(false), 9_000),
                "tips.maths" to AccountPreference(JsonPrimitive(false), 1_000),
                "onboarding.start" to AccountPreference(JsonPrimitive("anki"), 500),
            ),
        )
        assertFalse(merged.entries.getValue("options.advanced").pending, "the same time is KelmaSync confirming it")
        assertEquals(false, merged.boolean("tour.on"), "another device's newer value wins")
        assertEquals(true, merged.boolean("tips.maths"))
        assertTrue(merged.entries.getValue("tips.maths").pending, "this device's later change is sent next time")
        assertEquals("anki", merged.string("onboarding.start"))
        assertEquals(setOf("tips.maths"), merged.pending.keys)
    }

    @Test
    fun preferencesTravelAsRfc3339ClientTimes() {
        val wire = mapOf("tour.reveal" to AccountPreference(JsonPrimitive(true), 1_765_000_000_123, pending = true)).toWire()
        assertEquals("2025-12-06T05:46:40.123Z", wire.preferences.getValue("tour.reveal").clientTime)
        val back = wire.toPreferences().getValue("tour.reveal")
        assertEquals(1_765_000_000_123, back.clientTimeMillis)
        assertFalse(back.pending)
    }

    @Test
    fun onboardingStateReadsTheSharedKeys() {
        val state = OnboardingState()
        assertNull(state.start)
        assertTrue(state.showAdvancedOptions, "accounts from before onboarding keep every option")
        assertNull(state.tourStep)
        val started = OnboardingState(
            AccountPreferences().set(
                mapOf(
                    "onboarding.start" to JsonPrimitive("new"),
                    "options.advanced" to JsonPrimitive(false),
                    "tour.on" to JsonPrimitive(true),
                    "tour.reveal" to JsonPrimitive(true),
                    "tips.browse-search" to JsonPrimitive(true),
                ),
                nowMillis = 1,
            ),
        )
        assertEquals(StartChoice.New, started.start)
        assertFalse(started.showAdvancedOptions)
        assertEquals(TourStep.Rate, started.tourStep)
        assertTrue(started.tipSeen(Tip.BrowseSearch))
        assertFalse(started.tipSeen(Tip.DeckGear))
    }

    @Test
    fun choosingHowToStartSetsTheDefaults() = runTest {
        val (host, saved) = host()
        host.chooseStart(StartChoice.Anki)
        advanceUntilIdle()
        assertEquals(StartChoice.Anki, host.state.start)
        assertTrue(host.state.showAdvancedOptions, "Anki users see presets, steps and FSRS")
        assertNull(host.state.tourStep)
        host.chooseStart(StartChoice.New)
        advanceUntilIdle()
        assertTrue(host.state.showAdvancedOptions, "a later answer (from Help) keeps the learner's Basic/Advanced choice")
        assertEquals(TourStep.Reveal, host.state.tourStep, "and starts the guided review")
        val (newcomer, _) = host()
        newcomer.chooseStart(StartChoice.New)
        assertFalse(newcomer.state.showAdvancedOptions, "newcomers start with the basic options")
        assertEquals(JsonPrimitive("new"), saved.last()[OnboardingKeys.Start], "every change is written")
    }

    @Test
    fun theGuidedReviewGoesStepByStepAndEndsAfterTheLast() = runTest {
        val (host, _) = host()
        host.restartTour()
        TourStep.entries.forEach { step ->
            assertEquals(step, host.state.tourStep)
            host.completeTourStep(step)
        }
        advanceUntilIdle()
        assertNull(host.state.tourStep)
        assertFalse(host.state.tourOn, "finishing switches it off")
        host.restartTour()
        assertEquals(TourStep.Reveal, host.state.tourStep, "Help starts it again from the beginning")
        host.skipTour()
        assertNull(host.state.tourStep)
        host.startTourIfNew()
        assertNull(host.state.tourStep, "a collection that ran it doesn't start it by itself")
    }

    @Test
    fun aTipIsSeenOnceAndShowsAgainOnlyWhenReset() = runTest {
        val (host, saved) = host()
        host.markTipSeen(Tip.DeckGear)
        host.markTipSeen(Tip.DeckGear)
        advanceUntilIdle()
        assertTrue(host.state.tipSeen(Tip.DeckGear))
        assertEquals(1, saved.size, "seeing a seen tip writes nothing")
        host.resetTips()
        assertFalse(host.state.tipSeen(Tip.DeckGear))
    }

    @Test
    fun anAccountGetsTheDevicesFirstRunAnswerOnlyIfItHasNone() = runTest {
        val (host, _) = host(AccountPreferences().set(mapOf("options.advanced" to JsonPrimitive(true)), 1))
        host.reload()
        host.adoptStart(StartChoice.Immersion)
        assertEquals(StartChoice.Immersion, host.state.start)
        assertTrue(host.state.showAdvancedOptions, "a choice the account already made stays")
        host.adoptStart(StartChoice.Anki)
        assertEquals(StartChoice.Immersion, host.state.start)
    }

    @Test
    fun guidedStepsShowWhenTheReviewerShowsWhatTheyExplain() {
        val question = ReviewMoment(cardShown = true, showingAnswer = false, answered = 0, canUndo = false, complete = false)
        val answer = question.copy(showingAnswer = true)
        assertTrue(TourStep.Reveal.showsAt(question))
        assertFalse(TourStep.Reveal.showsAt(answer))
        assertTrue(TourStep.Rate.showsAt(answer))
        assertFalse(TourStep.Due.showsAt(question), "due is explained after the first answer")
        assertTrue(TourStep.Due.showsAt(question.copy(answered = 1)))
        assertFalse(TourStep.Undo.showsAt(question.copy(answered = 1)))
        assertTrue(TourStep.Undo.showsAt(question.copy(answered = 1, canUndo = true)))
        assertFalse(TourStep.Assistant.showsAt(question.copy(answered = GuidedReviewAssistantAfter - 1)))
        assertTrue(TourStep.Assistant.showsAt(question.copy(answered = GuidedReviewAssistantAfter)))
        assertTrue(TourStep.Assistant.showsAt(ReviewMoment(false, false, 2, canUndo = true, complete = true)))

        assertTrue(TourStep.Reveal.doneAt(answer, shown = question))
        assertTrue(TourStep.Rate.doneAt(question.copy(answered = 1), shown = answer))
        assertFalse(TourStep.Rate.doneAt(answer, shown = answer))
        assertTrue(TourStep.Undo.doneAt(question.copy(answered = 1), shown = question.copy(answered = 2)))
        assertFalse(TourStep.Due.doneAt(answer, shown = question), "due ends with Next")
    }

    private fun TestScope.host(initial: AccountPreferences = AccountPreferences()): Pair<OnboardingHost, MutableList<Map<String, JsonElement>>> {
        val saved = mutableListOf<Map<String, JsonElement>>()
        var stored = initial
        val host = OnboardingHost(
            scope = this,
            load = { stored },
            save = { values ->
                saved += values
                stored = stored.set(values, 1)
            },
            clock = { 1_000 },
        )
        return host to saved
    }
}
