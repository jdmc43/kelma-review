package tech.kelma.app

import java.security.MessageDigest

internal actual fun platformSha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).toLowerHex()
