package tech.kelma.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlin.system.exitProcess

sealed interface DesktopUpdateState {
    /** A development build (no packaged version) or an unknown install: nothing to compare. */
    data class Unsupported(val reason: String) : DesktopUpdateState
    data object Idle : DesktopUpdateState
    data object Checking : DesktopUpdateState
    data class UpToDate(val version: String) : DesktopUpdateState
    data class Available(val release: ReleaseFile) : DesktopUpdateState
    data class Downloading(val release: ReleaseFile, val fraction: Float) : DesktopUpdateState
    data class Installing(val release: ReleaseFile, val message: String) : DesktopUpdateState
    data class Failed(val message: String, val release: ReleaseFile? = null) : DesktopUpdateState
}

/** The desktop app's one updater: checks at start and every 12 hours, and installs on request. */
object DesktopUpdater {
    private const val FirstCheckDelayMs = 8_000L
    private const val CheckEveryMs = 12 * 60 * 60 * 1000L

    val currentVersion: String? = System.getProperty("jpackage.app-version")?.trim()?.takeIf { it.isNotEmpty() }
    val installKind: DesktopInstallKind? = detectDesktopInstallKind(
        osName = System.getProperty("os.name").orEmpty(),
        appPath = System.getProperty("jpackage.app-path"),
        dpkgOwnsApp = File("/var/lib/dpkg/info/kelmareview.list").exists(),
    )
    private val appFolder: String? = System.getProperty("jpackage.app-path")?.let { File(it).parentFile?.parentFile?.absolutePath }

    /** "stable", or "rolling" for test builds (written into the app's resources at build time). */
    val channel: String = System.getProperty("compose.application.resources.dir")
        ?.let { File(it, "update-channel.txt") }?.takeIf(File::isFile)?.readText()?.trim()?.ifEmpty { null } ?: "stable"

    private val mutableState = MutableStateFlow<DesktopUpdateState>(
        when {
            currentVersion == null -> DesktopUpdateState.Unsupported("This development build doesn't update itself.")
            channel == "rolling" -> DesktopUpdateState.Unsupported("Rolling test builds don't update themselves; the rolling release on GitHub has the newest.")
            installKind == null -> DesktopUpdateState.Unsupported("Updates aren't available for this system.")
            else -> DesktopUpdateState.Idle
        },
    )
    val state: StateFlow<DesktopUpdateState> = mutableState.asStateFlow()

    /** The banner stays hidden for this version after "Later". */
    val dismissedVersion = MutableStateFlow<String?>(null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false
    private val http: HttpClient by lazy {
        HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(15)).build()
    }

    /** Starts the background checks once per process. */
    fun start() {
        if (started || mutableState.value is DesktopUpdateState.Unsupported) return
        started = true
        scope.launch {
            delay(FirstCheckDelayMs)
            while (true) {
                check(manual = false)
                delay(CheckEveryMs)
            }
        }
    }

    fun checkNow() {
        scope.launch { check(manual = true) }
    }

    private suspend fun check(manual: Boolean) {
        val version = currentVersion ?: return
        val kind = installKind ?: return
        val now = mutableState.value
        if (now is DesktopUpdateState.Downloading || now is DesktopUpdateState.Installing || now is DesktopUpdateState.Checking) return
        mutableState.value = DesktopUpdateState.Checking
        mutableState.value = try {
            val manifest = parseReleaseManifest(fetchText(DesktopUpdateManifestUrl))
            availableDesktopUpdate(manifest, version, kind)?.let { DesktopUpdateState.Available(it) }
                ?: DesktopUpdateState.UpToDate(version)
        } catch (error: Exception) {
            // A failed background check stays quiet; a check the learner asked for says why.
            if (manual) DesktopUpdateState.Failed("Couldn't check for updates: ${error.message ?: "no connection"}.") else now.takeIf { it !is DesktopUpdateState.Checking } ?: DesktopUpdateState.Idle
        }
    }

    fun install(release: ReleaseFile) {
        val kind = installKind ?: return
        scope.launch {
            try {
                mutableState.value = DesktopUpdateState.Downloading(release, 0f)
                val folder = downloadFolder()
                val fromUrl = absoluteReleaseUrl(release.url).substringAfterLast('/').substringBefore('?')
                val target = File(folder, safeDownloadFileName(release.file.ifBlank { fromUrl }, "KelmaReview-update"))
                val request = HttpRequest.newBuilder(URI(absoluteReleaseUrl(release.url))).timeout(Duration.ofMinutes(30)).GET().build()
                val response = http.send(request, HttpResponse.BodyHandlers.ofInputStream())
                if (response.statusCode() != 200) throw UpdateVerificationException("The download failed (HTTP ${response.statusCode()}).")
                val file = saveVerifiedDownload(response.body(), release, target) { fraction ->
                    mutableState.value = DesktopUpdateState.Downloading(release, fraction)
                }
                ProcessBuilder(installerCommand(kind, file)).inheritIO().start()
                mutableState.value = DesktopUpdateState.Installing(release, installerMessage(kind, file, appFolder))
                if (kind == DesktopInstallKind.WindowsMsi) {
                    // The installer replaces this app's files; leave it room to do so.
                    delay(2_500)
                    withContext(Dispatchers.Main) { exitProcess(0) }
                }
            } catch (error: Exception) {
                mutableState.value = DesktopUpdateState.Failed(
                    "The update couldn't be installed: ${error.message ?: "unknown error"}. You can download it from kelma.tech.",
                    release,
                )
            }
        }
    }

    private fun fetchText(url: String): String {
        val request = HttpRequest.newBuilder(URI(url)).timeout(Duration.ofSeconds(20)).header("Cache-Control", "no-cache").GET().build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() != 200) throw IllegalStateException("HTTP ${response.statusCode()}")
        return response.body()
    }

    private fun downloadFolder(): File {
        val downloads = File(System.getProperty("user.home"), "Downloads")
        return if (downloads.isDirectory && downloads.canWrite()) downloads else File(System.getProperty("java.io.tmpdir"))
    }
}
