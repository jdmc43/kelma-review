package tech.kelma.app

/**
 * SHA-256 of [bytes] as lowercase hex, computed by the platform's native implementation
 * (CommonCrypto on iOS, MessageDigest on Android and desktop). Media files can be large and numerous,
 * so they are hashed here rather than with the portable [SchedulerHistorySha256]; both give identical digests.
 */
internal expect fun platformSha256Hex(bytes: ByteArray): String

/** Checksum stored for an attachment or imported media file. */
internal fun mediaChecksum(bytes: ByteArray): String = platformSha256Hex(bytes)

internal fun ByteArray.toLowerHex(): String {
    val digits = "0123456789abcdef"
    val out = CharArray(size * 2)
    forEachIndexed { index, byte ->
        val value = byte.toInt() and 0xff
        out[index * 2] = digits[value ushr 4]
        out[index * 2 + 1] = digits[value and 0x0f]
    }
    return out.concatToString()
}
