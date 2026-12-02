package tech.kelma.app

import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.yield

internal const val TarBlockBytes = 512L

internal suspend fun ByteReadChannel.readTarBlock(): ByteArray =
    ByteArray(TarBlockBytes.toInt()).also { readTarBytes(it) }

internal suspend fun ByteReadChannel.discardTarBytes(size: Long) {
    val buffer = ByteArray(minOf(64 * 1_024L, size.coerceAtLeast(1)).toInt())
    var remaining = size
    while (remaining > 0) {
        val chunk = minOf(buffer.size.toLong(), remaining).toInt()
        readTarBytes(if (chunk == buffer.size) buffer else ByteArray(chunk))
        remaining -= chunk
    }
}

internal suspend fun ByteReadChannel.readTarBytes(
    bytes: ByteArray,
    onBytes: suspend (Long) -> Unit = {},
) {
    var offset = 0
    while (offset < bytes.size) {
        val read = readAvailable(bytes, offset, bytes.size - offset)
        if (read < 0) throw KelmaSyncException("Media TAR response ended early")
        if (read == 0) {
            yield()
        } else {
            offset += read
            onBytes(offset.toLong())
        }
    }
}

internal suspend fun ByteReadChannel.skipTarPadding(size: Long) {
    val padding = ((TarBlockBytes - size % TarBlockBytes) % TarBlockBytes).toInt()
    if (padding > 0) readTarBytes(ByteArray(padding))
}

internal fun ByteArray.tarString(offset: Int, length: Int): String =
    copyOfRange(offset, offset + length).takeWhile { it != 0.toByte() }.toByteArray().decodeToString().trim()

internal fun ByteArray.tarOctal(offset: Int, length: Int): Long =
    tarString(offset, length).trim().ifEmpty { "0" }.toLongOrNull(8)
        ?: throw KelmaSyncException("Media TAR contained an invalid number")

internal fun ByteArray.hasValidTarChecksum(): Boolean {
    val expected = tarOctal(148, 8)
    val actual = indices.sumOf { index ->
        if (index in 148..155) 32 else this[index].toInt() and 0xff
    }.toLong()
    return expected == actual
}
