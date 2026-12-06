package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccountSchedulerSummaryTest {
    @Test
    fun namesTheAccountsSchedulerAndHowThisDeviceDiffers() {
        val state = SchedulerProfileState(
            local = LocalSchedulerProfile(
                version = 1,
                settings = SchedulerProfileSettings(
                    parameterSource = SchedulerProfileSource.Manual,
                    desiredRetention = 0.85,
                    retentionSource = SchedulerProfileSource.Manual,
                ),
                createdAtMillis = 1,
            ),
            cloud = OptimizedFsrs7Cloud,
            projections = SchedulerProjectionSummary(pending = 1_100, running = 134),
            syncStatus = SchedulerProfileSyncStatus.Pending,
        )
        val summary = state.summary(signedIn = true)
        assertEquals(
            "Your account schedules with FSRS-7 (parameters optimized for your reviews, desired retention 90%). " +
                "All your Kelma apps follow these settings.",
            summary.account,
        )
        // "Manual" parameters that equal the defaults are the defaults.
        assertEquals(
            "This device uses different settings: FSRS-6 (default parameters, desired retention 85%).",
            summary.device,
        )
        assertEquals(
            listOf(
                "Your change goes to your account at the next sync.",
                "The server is still updating due dates for 1,234 cards.",
            ),
            summary.status,
        )
        assertTrue(summary.deviceDiffers)
    }

    @Test
    fun theSameSettingsSayNothingMoreThanThat() {
        val state = SchedulerProfileState(
            local = LocalSchedulerProfile(1, OptimizedFsrs7Cloud.asSettings(), 1),
            cloud = OptimizedFsrs7Cloud.copy(version = 9),
        )
        val summary = state.summary(signedIn = true)
        assertEquals("This device uses your account's settings.", summary.device)
        assertEquals(emptyList(), summary.status)
        assertFalse(summary.deviceDiffers)
        val oneCard = state.copy(projections = SchedulerProjectionSummary(running = 1)).summary(signedIn = true)
        assertEquals(listOf("The server is still updating due dates for 1 card."), oneCard.status)
    }

    @Test
    fun signedOutAndNotYetSyncedSayWhatHappensNext() {
        val signedOut = SchedulerProfileState().summary(signedIn = false)
        assertEquals(
            "These settings stay on this device. Sign in to use them in all your Kelma apps.",
            signedOut.account,
        )
        assertEquals("This device uses FSRS-6 (default parameters, desired retention 90%).", signedOut.device)

        val notSynced = SchedulerProfileState().summary(signedIn = true)
        assertEquals("Your account's settings arrive with the next sync.", notSynced.account)
        assertNull(notSynced.device)
        assertFalse(notSynced.deviceDiffers)
    }

    @Test
    fun conflictsRwkvAndNonDefaultSettingsAreSpelledOut() {
        val rwkv = SchedulerProfileState(
            cloud = CloudSchedulerProfile(version = 3, accountAlgorithm = "rwkv"),
            syncStatus = SchedulerProfileSyncStatus.Conflict,
        ).summary(signedIn = true)
        assertEquals(
            "Your account schedules with RWKV, and with FSRS-6 (default parameters, desired retention 90%) until " +
                "its dates arrive. All your Kelma apps follow these settings.",
            rwkv.account,
        )
        assertEquals(
            listOf("Another app changed your account's settings at the same time. Sync to choose which to keep."),
            rwkv.status,
        )
        val custom = SchedulerProfileSettings(
            parameters = DefaultFsrs6Parameters.mapIndexed { index, value -> if (index == 0) 0.3 else value },
            desiredRetention = 0.875,
            maximumInterval = 365,
            learningStepsSeconds = listOf(60, 600, 3_600),
            relearningStepsSeconds = emptyList(),
        )
        assertEquals(
            "FSRS-6 (parameters you set, maximum interval 365 days, learning steps 1m 10m 60m, " +
                "relearning steps none, desired retention 87.5%)",
            custom.plainWords(),
        )
    }

    @Test
    fun whereSettingsCameFromDoesNotMakeThemDifferent() {
        val optimized = OptimizedFsrs7Cloud.asSettings()
        assertTrue(optimized.schedulesLike(optimized.copy(retentionSource = SchedulerProfileSource.Manual)))
        assertFalse(optimized.schedulesLike(optimized.copy(desiredRetention = 0.91)))
        assertFalse(optimized.schedulesLike(optimized.copy(fsrs7 = Fsrs7ProfileSettings())))
        // The FSRS-6 set kept for switching back doesn't count while FSRS-7 is active.
        assertTrue(optimized.schedulesLike(optimized.copy(parameters = DefaultFsrs6Parameters.map { it * 1.01 })))
    }
}

private val OptimizedFsrs7Cloud = CloudSchedulerProfile(
    version = 4,
    algorithm = "fsrs-7",
    fsrs7 = Fsrs7ProfileSettings(
        parameters = DefaultFsrs7Parameters.mapIndexed { index, value -> if (index == 30) 0.6 else value },
        parameterSource = SchedulerProfileSource.ServerOptimized,
        optimizer = "fsrs-rs",
        optimizerVersion = "7.0.0",
        optimizationHistoryHash = "a".repeat(64),
        optimizationThroughReviewId = 42,
    ),
)
