package tech.kelma.app

import java.io.ByteArrayOutputStream

/** Builds the index-named TAR stream KelmaSync serves for prepared media. */
internal fun testMediaTar(files: List<ByteArray>): ByteArray {
    val output = ByteArrayOutputStream()
    files.forEachIndexed { index, bytes ->
        val header = ByteArray(512)
        header.writeTarField(0, 100, index.toString())
        header.writeTarOctal(100, 8, 0x180)
        header.writeTarOctal(108, 8, 0)
        header.writeTarOctal(116, 8, 0)
        header.writeTarOctal(124, 12, bytes.size.toLong())
        header.writeTarOctal(136, 12, 0)
        for (offset in 148..155) header[offset] = ' '.code.toByte()
        header[156] = '0'.code.toByte()
        val checksum = header.sumOf { it.toInt() and 0xff }
        (checksum.toString(8).padStart(6, '0') + "\u0000 ")
            .encodeToByteArray()
            .copyInto(header, 148)
        output.write(header)
        output.write(bytes)
        repeat((512 - bytes.size % 512) % 512) { output.write(0) }
    }
    output.write(ByteArray(1_024))
    return output.toByteArray()
}

private fun ByteArray.writeTarField(offset: Int, length: Int, value: String) {
    val encoded = value.encodeToByteArray()
    encoded.copyInto(this, offset, endIndex = minOf(encoded.size, length - 1))
}

private fun ByteArray.writeTarOctal(offset: Int, length: Int, value: Long) {
    writeTarField(offset, length, value.toString(8).padStart(length - 1, '0'))
}
