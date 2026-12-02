package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals

class KelmaSyncSummaryTest {
    private val synced = SyncedCollection(
        notes = mapOf("g1" to SyncNote("g1", fields = listOf("Haus", "house")), "g2" to SyncNote("g2")),
        cards = mapOf(1L to card(1, "g1"), 2L to card(2, "g2")),
        media = mapOf("a.mp3" to SyncMediaFile("a.mp3", "", ByteArray(0), sizeBytes = 2_000)),
        serverTime = "2026-12-01T00:00:00Z",
    )

    @Test
    fun summaryUsesWhatThisDeviceHoldsFromTheLastSync() {
        val local = LocalContentSnapshot(
            notes = mapOf("new" to SyncNote("new", fields = listOf("not uploaded"))),
            cards = mapOf(3L to card(3, "new")),
            overrides = mapOf("g1" to LocalNoteOverride(listOf("Häuser", "houses"), listOf("de"))),
            deletedNoteGuids = setOf("g2"),
        )

        val state = kelmaSyncSummary(synced, synced.withLocalContent(local))

        // g1 as edited here: "Häuser" 7 + "houses" 6 + "de" 2 bytes; g2 deleted here; the new note waits.
        assertEquals(KelmaSyncSummaryState.Ready(KelmaSyncSummary(1, 1, 2_015)), state)
        assertEquals("KelmaSync: 1 card · 2 KB · 1 waiting to sync", kelmaSyncSummaryLine(state))
    }

    @Test
    fun neverSyncedSaysSo() {
        val state = kelmaSyncSummary(SyncedCollection(), SyncedCollection())
        assertEquals(KelmaSyncSummaryState.NotSyncedYet, state)
        assertEquals("KelmaSync: not synced yet", kelmaSyncSummaryLine(state))
    }

    @Test
    fun sizesAreBinaryLikeTheQuota() {
        assertEquals("5.00 GB", formatKelmaSyncSize(5L * 1024 * 1024 * 1024))
        assertEquals("2.92 GB", formatKelmaSyncSize(3_134_474_704))
        assertEquals("1.0 MB", formatKelmaSyncSize(1_048_064))
        assertEquals("1023 B", formatKelmaSyncSize(1_023))
    }

    @Test
    fun utf8LengthMatchesTheEncoder() {
        listOf("", "abc", "été", "日本語", "😀 smile", "Ελληνικά").forEach { text ->
            assertEquals(text.encodeToByteArray().size.toLong(), utf8Length(text), text)
        }
    }

    private fun card(id: Long, guid: String) = SyncCard(cardId = id, noteGuid = guid, deckName = "Default")
}
