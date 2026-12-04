package tech.kelma.app

import java.nio.file.AccessDeniedException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileSystemException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Atomically replaces [target] with [source], retrying briefly while another
 * process holds [target] open.
 *
 * On Windows a file cannot be replaced while any process (an antivirus or
 * search indexer scanning a just-written file, a media player, a reader that
 * opened it without FILE_SHARE_DELETE) has it open; the move then fails with
 * [AccessDeniedException] or a "used by another process" [FileSystemException].
 * Such locks are normally released within milliseconds, so this backs off for
 * up to about two seconds before giving up with the last error.
 */
internal fun replaceFileWithRetry(
    source: Path,
    target: Path,
    attempts: Int = 8,
    sleep: (Long) -> Unit = Thread::sleep,
) {
    var delayMillis = 20L
    repeat(attempts) { attempt ->
        try {
            moveReplacing(source, target)
            return
        } catch (failure: NoSuchFileException) {
            throw failure
        } catch (failure: FileSystemException) {
            if (attempt == attempts - 1) throw failure
            sleep(delayMillis)
            delayMillis = minOf(delayMillis * 2, 500L)
        }
    }
}

private fun moveReplacing(source: Path, target: Path) {
    try {
        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    } catch (_: AtomicMoveNotSupportedException) {
        // Different volume (e.g. a redirected folder): fall back to a plain replace.
        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
    }
}
