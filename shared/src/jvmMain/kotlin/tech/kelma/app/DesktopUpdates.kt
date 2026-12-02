package tech.kelma.app

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.nio.file.FileSystemException
import java.security.MessageDigest

/**
 * Desktop updates: kelma.tech publishes the current release of every package in
 * [DesktopUpdateManifestUrl]. The installed app compares its own version (the
 * `jpackage.app-version` property every packaged launcher sets) with the entry
 * for how it was installed, downloads that file, checks its size and SHA-256,
 * and hands it to the system installer.
 */
const val DesktopUpdateManifestUrl = "https://kelma.tech/releases/kelma-review/latest.json"
const val DesktopDownloadPageUrl = "https://kelma.tech/releases/kelma-review/"

@Serializable
data class ReleaseManifest(val app: String = "", val platforms: Map<String, ReleaseFile> = emptyMap())

@Serializable
data class ReleaseFile(
    val version: String,
    val file: String = "",
    val url: String,
    val size: Long = 0,
    val sha256: String = "",
    val published: String = "",
    val format: String = "",
)

/** How this copy was installed, and its entry in the manifest. */
enum class DesktopInstallKind(val manifestKey: String, val label: String) {
    MacDmg("macos", "macOS"),
    WindowsMsi("windows", "Windows"),
    LinuxDeb("linux", "Linux (DEB)"),
    LinuxRpm("linux-rpm", "Linux (RPM)"),
    LinuxPortable("linux-portable", "Linux (portable)"),
}

private val manifestJson = Json { ignoreUnknownKeys = true }

fun parseReleaseManifest(text: String): ReleaseManifest = manifestJson.decodeFromString(ReleaseManifest.serializer(), text)

/** Numeric dotted versions ("1.0.28" < "1.0.29" < "1.1"); anything after a "-" is ignored. */
fun compareAppVersions(a: String, b: String): Int {
    fun parts(value: String) = value.trim().substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val x = parts(a)
    val y = parts(b)
    for (index in 0 until maxOf(x.size, y.size)) {
        val difference = x.getOrElse(index) { 0 } - y.getOrElse(index) { 0 }
        if (difference != 0) return difference
    }
    return 0
}

/** The release to install, or null when this version is current (or the manifest has none for it). */
fun availableDesktopUpdate(manifest: ReleaseManifest, currentVersion: String, kind: DesktopInstallKind): ReleaseFile? {
    val release = manifest.platforms[kind.manifestKey] ?: return null
    return release.takeIf { it.url.isNotBlank() && compareAppVersions(it.version, currentVersion) > 0 }
}

/**
 * [osName] and [appPath] are `os.name` and `jpackage.app-path`. DEB and RPM
 * packages install under /opt/kelmareview; anywhere else on Linux is the
 * portable folder. [dpkgOwnsApp] tells a DEB install from an RPM one.
 */
fun detectDesktopInstallKind(osName: String, appPath: String?, dpkgOwnsApp: Boolean): DesktopInstallKind? {
    val os = osName.lowercase()
    return when {
        os.startsWith("mac") -> DesktopInstallKind.MacDmg
        os.startsWith("windows") -> DesktopInstallKind.WindowsMsi
        os.contains("linux") -> when {
            appPath.isNullOrBlank() -> null
            appPath.startsWith("/opt/kelmareview/") -> if (dpkgOwnsApp) DesktopInstallKind.LinuxDeb else DesktopInstallKind.LinuxRpm
            else -> DesktopInstallKind.LinuxPortable
        }
        else -> null
    }
}

fun absoluteReleaseUrl(url: String): String =
    if (url.startsWith("http://") || url.startsWith("https://")) url else "https://kelma.tech" + (if (url.startsWith("/")) url else "/$url")

class UpdateVerificationException(message: String) : Exception(message)

/**
 * Copies [input] to [target] through a temporary file, reporting progress, and
 * keeps it only when its size and SHA-256 match [release].
 */
fun saveVerifiedDownload(input: InputStream, release: ReleaseFile, target: File, onProgress: (Float) -> Unit = {}): File {
    val partial = File(target.parentFile, target.name + ".part")
    val digest = MessageDigest.getInstance("SHA-256")
    var copied = 0L
    input.use { source ->
        partial.outputStream().use { out ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = source.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                digest.update(buffer, 0, read)
                copied += read
                if (release.size > 0) onProgress((copied.toDouble() / release.size).toFloat().coerceIn(0f, 1f))
            }
        }
    }
    val sha256 = digest.digest().joinToString("") { "%02x".format(it) }
    if (release.size > 0 && copied != release.size) {
        partial.delete()
        throw UpdateVerificationException("The download was incomplete (${copied} of ${release.size} bytes).")
    }
    if (release.sha256.isNotBlank() && !sha256.equals(release.sha256, ignoreCase = true)) {
        partial.delete()
        throw UpdateVerificationException("The download did not match the published checksum.")
    }
    return publishVerifiedDownload(partial, target)
}

/**
 * Moves the verified [partial] download to [target]. When an earlier copy of
 * the same installer is still open (Windows refuses to replace an MSI that
 * msiexec or an antivirus holds), the update is saved next to it as
 * `name (1).ext` instead of failing.
 */
internal fun publishVerifiedDownload(partial: File, target: File): File {
    val candidates = sequenceOf(target) + (1..MaximumAlternativeDownloadNames).asSequence().map { index ->
        File(target.parentFile, "${target.nameWithoutExtension} ($index)" +
            target.extension.takeIf { it.isNotEmpty() }?.let { ".$it" }.orEmpty())
    }
    var lastFailure: Exception? = null
    for (candidate in candidates) {
        try {
            replaceFileWithRetry(partial.toPath(), candidate.toPath(), attempts = 4)
            return candidate
        } catch (failure: FileSystemException) {
            lastFailure = failure
        }
    }
    partial.delete()
    throw UpdateVerificationException(
        "Could not save the update in ${target.parent} (${lastFailure?.javaClass?.simpleName ?: "unknown error"}).",
    )
}

/** A release file name that cannot escape the download folder or be invalid on Windows. */
internal fun safeDownloadFileName(name: String, fallback: String): String {
    val leaf = name.substringAfterLast('/').substringAfterLast('\\').trim().trimEnd('.', ' ')
    val valid = leaf.isNotEmpty() && leaf != ".." && leaf.none { it in "<>:\"|?*" || it.code < 32 }
    return if (valid) leaf else fallback
}

private const val MaximumAlternativeDownloadNames = 20

/** The command that opens a downloaded update with the system installer. */
fun installerCommand(kind: DesktopInstallKind, file: File): List<String> = when (kind) {
    DesktopInstallKind.WindowsMsi -> listOf("msiexec", "/i", file.absolutePath)
    DesktopInstallKind.MacDmg -> listOf("open", file.absolutePath)
    DesktopInstallKind.LinuxDeb, DesktopInstallKind.LinuxRpm -> listOf("xdg-open", file.absolutePath)
    DesktopInstallKind.LinuxPortable -> listOf("xdg-open", file.parentFile.absolutePath)
}

/** What to tell the learner once the installer is open. */
fun installerMessage(kind: DesktopInstallKind, file: File, appFolder: String?): String = when (kind) {
    DesktopInstallKind.WindowsMsi -> "The installer is starting. Kelma Review closes so it can be updated, and the new version keeps your data."
    DesktopInstallKind.MacDmg -> "Drag Kelma Review into Applications to replace this version, then open it again."
    DesktopInstallKind.LinuxDeb, DesktopInstallKind.LinuxRpm -> "Your software installer opened the update. Install it, then open Kelma Review again."
    DesktopInstallKind.LinuxPortable -> "Saved ${file.name}. Extract it in place of ${appFolder ?: "this folder"}, then open Kelma Review again."
}
