package tech.kelma.app

import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * File replacement rules that matter on Windows, where a file another process
 * holds open cannot be replaced. The lock is a FileInputStream (no
 * FILE_SHARE_DELETE), which is exactly what blocks MoveFileEx on Windows; on
 * other systems the same tests check that nothing regresses.
 */
class WindowsFileHandlingTest {
    private val windows = System.getProperty("os.name").lowercase().contains("win")

    @Test
    fun aReplaceWaitsForATransientLockToBeReleased() = withFolder { folder ->
        val target = File(folder, "entry").apply { writeText("old") }
        val source = File(folder, "entry.tmp").apply { writeText("new") }
        val lock = FileInputStream(target)
        val sleeps = mutableListOf<Long>()

        replaceFileWithRetry(source.toPath(), target.toPath(), sleep = { millis ->
            sleeps += millis
            lock.close() // the scanner lets go after the first back-off
        })
        lock.close()

        assertEquals("new", target.readText())
        assertFalse(source.exists())
        assertEquals(if (windows) listOf(20L) else emptyList(), sleeps)
    }

    @Test
    fun aReplaceGivesUpWithTheLastErrorWhenTheLockPersists() = withFolder { folder ->
        val target = File(folder, "entry").apply { writeText("old") }
        val source = File(folder, "entry.tmp").apply { writeText("new") }
        val sleeps = mutableListOf<Long>()
        FileInputStream(target).use {
            if (windows) {
                assertFailsWith<FileSystemException> {
                    replaceFileWithRetry(source.toPath(), target.toPath(), attempts = 4, sleep = { sleeps += it })
                }
                assertEquals(listOf(20L, 40L, 80L), sleeps)
            } else {
                replaceFileWithRetry(source.toPath(), target.toPath(), attempts = 4, sleep = { sleeps += it })
            }
        }
    }

    @Test
    fun mediaCacheWritesWaitForAConcurrentReader() = withFolder { folder ->
        val cache = JvmMediaCache(folder)
        cache.write("Sound:Clip?.mp3", byteArrayOf(1))
        val stored = folder.listFiles().orEmpty().single()
        // A card being rendered reads the entry while a sync rewrites it: the
        // write waits for the reader instead of failing.
        val reader = Files.newInputStream(stored.toPath())
        val writer = thread { cache.write("Sound:Clip?.mp3", byteArrayOf(2)) }
        reader.close()
        writer.join()

        assertContentEquals(byteArrayOf(2), cache.read("Sound:Clip?.mp3"))
        assertEquals(null, cache.read("sound:clip?.mp3"), "names differing only in case stay separate")
        assertTrue(stored.name.matches(Regex("[0-9a-f]{64}")), "cache files use hashed, Windows-safe names")
    }

    @Test
    fun aLockedEarlierInstallerDoesNotBlockTheUpdate() = withFolder { folder ->
        val bytes = "new installer".toByteArray()
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val release = ReleaseFile(
            version = "1.0.31", file = "KelmaReview-1.0.31.msi", url = "/x.msi",
            size = bytes.size.toLong(), sha256 = sha,
        )
        val target = File(folder, release.file).apply { writeText("old installer") }

        val saved = FileInputStream(target).use { saveVerifiedDownload(ByteArrayInputStream(bytes), release, target) }

        assertEquals("new installer", saved.readText())
        assertEquals(if (windows) "KelmaReview-1.0.31 (1).msi" else release.file, saved.name)
        assertFalse(File(folder, "${release.file}.part").exists())
    }

    @Test
    fun releaseFileNamesCannotEscapeTheDownloadFolder() {
        assertEquals("KelmaReview-1.0.31.msi", safeDownloadFileName("KelmaReview-1.0.31.msi", "fallback"))
        assertEquals("evil.msi", safeDownloadFileName("..\\..\\Windows\\evil.msi", "fallback"))
        assertEquals("evil.msi", safeDownloadFileName("../../evil.msi", "fallback"))
        assertEquals("fallback", safeDownloadFileName("bad:name.msi", "fallback"))
        assertEquals("fallback", safeDownloadFileName("..", "fallback"))
        assertEquals("trailing.msi", safeDownloadFileName("trailing.msi. ", "fallback"))
    }

    private fun withFolder(block: (File) -> Unit) {
        val folder = Files.createTempDirectory("kelma-windows-files").toFile()
        try {
            block(folder)
        } finally {
            folder.deleteRecursively()
        }
    }
}
