package tech.kelma.app

import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals

class SyncTextTest {
    private val utc = TimeZone.UTC
    private val now = 1_796_212_800_000L // Wed, Dec 2, 2026, 12:00 UTC
    private fun entry(at: Long, level: SyncLogLevel, phase: String, message: String) =
        SyncLogEntry(at, at, level, phase, message)

    @Test
    fun theStatusIsTheNewerOfTheLastCompletedAndFailedSync() {
        val done = entry(now - 3_600_000, SyncLogLevel.Success, "COMPLETE", "Up to date; nothing to upload")
        val failed = entry(now - 600_000, SyncLogLevel.Error, "FAILED", "KelmaSync is busy")
        assertEquals(
            SyncStatus(SyncState.UpToDate, "Up to date", "Last synced today at 11:00 AM"),
            syncStatus(listOf(done), signedIn = true, syncing = false, nowMillis = now, zone = utc),
        )
        assertEquals(
            SyncStatus(SyncState.Failed, "The last sync didn't finish", "KelmaSync is busy · today at 11:50 AM"),
            syncStatus(listOf(failed, done), signedIn = true, syncing = false, nowMillis = now, zone = utc),
        )
        val later = entry(now - 60_000, SyncLogLevel.Success, "COMPLETE", "Uploaded 3 reviews")
        assertEquals(SyncState.UpToDate, syncStatus(listOf(later, failed, done), true, false, now, utc).state)
        val uploading = entry(now, SyncLogLevel.Info, "UPLOAD", "Uploading cards · 5 / 9")
        assertEquals("Uploading cards · 5 / 9", syncStatus(listOf(uploading), true, true, now, utc).detail)
        assertEquals(SyncState.Ready, syncStatus(emptyList(), true, false, now, utc).state)
        assertEquals(SyncState.Off, syncStatus(listOf(done), false, false, now, utc).state)
    }

    @Test
    fun timesAndStepsReadAsPeopleSayThem() {
        assertEquals("12:00 PM", clockTime(now, utc))
        assertEquals("12:05 AM", clockTime(now - 11 * 3_600_000 - 55 * 60_000, utc))
        assertEquals("yesterday at 9:30 PM", syncMoment(now - 14 * 3_600_000 - 30 * 60_000, now, utc))
        assertEquals("Nov 28 at 12:00 PM", syncMoment(now - 4 * 86_400_000, now, utc))
        assertEquals("Download", syncPhaseLabel("PREFLIGHT"))
        assertEquals("This device", syncPhaseLabel("LOCAL"))
        assertEquals("Upload", syncPhaseLabel("UPLOAD"))
        assertEquals("Scheduler", syncPhaseLabel("SCHEDULER PROFILE"))
        assertEquals("Media", syncPhaseLabel("MEDIA"))
    }
}
