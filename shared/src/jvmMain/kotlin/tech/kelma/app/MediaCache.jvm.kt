package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import java.io.File
import java.nio.file.Files
import java.nio.file.NoSuchFileException

@Composable
actual fun rememberMediaCache(namespace: String): MediaCache = remember(namespace) {
    JvmMediaCache(File(desktopMediaCacheDirectory(), namespace))
}

internal class JvmMediaCache(private val directory: File) : MediaCache {
    // NIO opens with FILE_SHARE_DELETE on Windows, so a concurrent read does not
    // block deleting the entry (FileInputStream would). A replace still has to
    // wait for the reader, which replaceFileWithRetry does.
    override fun read(filename: String): ByteArray? = try {
        Files.readAllBytes(file(filename).toPath())
    } catch (_: NoSuchFileException) {
        null
    }

    override fun write(filename: String, bytes: ByteArray) {
        directory.mkdirs()
        val destination = file(filename)
        val temporary = File(directory, ".${destination.name}.${System.nanoTime()}.tmp")
        temporary.writeBytes(bytes)
        try {
            replaceFileWithRetry(temporary.toPath(), destination.toPath())
        } finally {
            temporary.delete()
        }
    }

    override fun delete(filename: String) {
        file(filename).delete()
    }

    override fun clear() {
        directory.listFiles()?.forEach(File::delete)
    }

    override fun pathFor(filename: String): String = directory.also(File::mkdirs).let { file(filename).absolutePath }

    private fun file(filename: String): File = File(directory, mediaCacheKey(filename))
}

private fun desktopMediaCacheDirectory(): File {
    val home = System.getProperty("user.home")
    val os = System.getProperty("os.name").lowercase()
    return when {
        os.contains("mac") -> File(home, "Library/Caches/Kelma/media")
        os.contains("win") -> File(System.getenv("LOCALAPPDATA") ?: home, "Kelma/cache/media")
        else -> File(home, ".cache/kelma/media")
    }
}
