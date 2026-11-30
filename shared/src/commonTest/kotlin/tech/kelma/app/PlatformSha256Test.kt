package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals

class PlatformSha256Test {
    @Test
    fun nativeDigestMatchesKnownVectors() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            platformSha256Hex(byteArrayOf()),
        )
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            platformSha256Hex("abc".encodeToByteArray()),
        )
    }

    @Test
    fun nativeDigestMatchesThePortableOneSoStoredChecksumsAndCacheKeysStayValid() {
        val sizes = listOf(1, 55, 56, 63, 64, 65, 119, 120, 128, 1_000, 70_001)
        sizes.forEach { size ->
            val bytes = ByteArray(size) { index -> (index * 31 + size).toByte() }
            assertEquals(SchedulerHistorySha256().update(bytes).hexDigest(), platformSha256Hex(bytes), "size $size")
        }
        listOf("photo one.png", "Ünïcödé 日本語.mp3", "sync-stage:data:a.png").forEach { name ->
            assertEquals(SchedulerHistorySha256().update(name).hexDigest(), mediaCacheKey(name), name)
        }
    }
}
