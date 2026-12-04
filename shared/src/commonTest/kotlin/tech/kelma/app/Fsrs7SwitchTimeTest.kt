package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Which FSRS-7 switch time (kelma-fsrs7-policy v2) this device replays with. */
class Fsrs7SwitchTimeTest {
    private val fsrs7 = SchedulerProfileSettings(
        algorithm = SchedulerAlgorithm.Fsrs7,
        fsrs7 = Fsrs7ProfileSettings(),
        fsrs7SwitchedAtMillis = 1_000L,
    )

    @Test
    fun kelmaSyncDecidesWhileItSchedulesTheAccountWithFsrs7() {
        val cloud = CloudSchedulerProfile(version = 2, algorithm = "fsrs-7", fsrs7SwitchedAtMillis = 5_000L)
        assertEquals(5_000L, fsrs7SwitchedAtMillis(fsrs7, cloud))
        // A server without policy v2 sends none: replay like it does (v1).
        assertNull(fsrs7SwitchedAtMillis(fsrs7, cloud.copy(fsrs7SwitchedAtMillis = null)))
        // The FSRS-7 fallback of an RWKV account is shown to this app as fsrs-7.
        assertEquals(5_000L, fsrs7SwitchedAtMillis(fsrs7, cloud.copy(accountAlgorithm = "rwkv")))
    }

    @Test
    fun otherwiseThisDevicesOwnSwitchAndNothingOffFsrs7() {
        assertEquals(1_000L, fsrs7SwitchedAtMillis(fsrs7, cloud = null))
        assertEquals(1_000L, fsrs7SwitchedAtMillis(fsrs7, CloudSchedulerProfile(version = 1, algorithm = "fsrs-6")))
        val account = CloudSchedulerProfile(
            version = 1, algorithm = "fsrs-7", fsrs7 = Fsrs7ProfileSettings(), fsrs7SwitchedAtMillis = 5_000L,
        )
        // A device trying FSRS-6 while the account is on FSRS-7 replays FSRS-6: no switch time.
        assertNull(fsrs7SwitchedAtMillis(SchedulerProfileSettings(), account))
        // Using the account's settings here brings its switch time along.
        assertEquals(5_000L, account.asSettings().fsrs7SwitchedAtMillis)
        assertNull(account.copy(algorithm = "fsrs-6").asSettings().fsrs7SwitchedAtMillis)
    }
}
