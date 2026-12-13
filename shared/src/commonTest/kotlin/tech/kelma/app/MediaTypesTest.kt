package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals

class MediaTypesTest {
    @Test
    fun aFilesTypeComesFromItsExtension() {
        assertEquals("image/png", mimeTypeForFilename("screenshot.PNG"), "imports, repairs and plugins store PNGs")
        assertEquals("image/jpeg", mimeTypeForFilename("photo.jpeg"))
        assertEquals("audio/mpeg", mimeTypeForFilename("word.mp3"))
        assertEquals("application/octet-stream", mimeTypeForFilename("notes.txt"))
    }
}
