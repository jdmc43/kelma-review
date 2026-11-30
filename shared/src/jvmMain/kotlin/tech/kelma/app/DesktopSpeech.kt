package tech.kelma.app

import java.io.File
import java.io.IOException

/**
 * Text-to-speech on desktop through the system's own voices: `say` on macOS, .NET speech on Windows,
 * `spd-say` or `espeak-ng` on Linux. Text is passed as an argument or on stdin, never through a shell.
 */
internal object DesktopSpeech {
    private val os = System.getProperty("os.name").orEmpty().lowercase()
    private var current: Process? = null
    private val macVoices: List<Pair<String, String>> by lazy { listMacVoices() }

    @Synchronized
    fun speak(request: SpeechRequest) {
        stop()
        val command = command(request) ?: return
        current = try {
            ProcessBuilder(command.arguments).redirectErrorStream(true).start().also { process ->
                command.stdin?.let { text -> process.outputStream.use { it.write(text.encodeToByteArray()) } }
            }
        } catch (error: IOException) {
            null // No speech engine on this system: the card stays silent.
        }
    }

    @Synchronized
    fun stop() {
        current?.destroy()
        current = null
    }

    private class Command(val arguments: List<String>, val stdin: String? = null)

    private fun command(request: SpeechRequest): Command? = when {
        "mac" in os -> Command(
            buildList {
                add("say")
                macVoice(request.language)?.let { addAll(listOf("-v", it)) }
                addAll(listOf("-r", (180 * request.speed).toInt().toString(), request.text))
            },
        )
        "win" in os -> Command(
            listOf("powershell", "-NoProfile", "-NonInteractive", "-Command", windowsScript(request)),
            stdin = request.text,
        )
        onPath("spd-say") -> Command(
            listOf("spd-say", "-l", request.language.substringBefore('_'), "-r", ((request.speed - 1) * 50).toInt().toString(), request.text),
        )
        onPath("espeak-ng") -> Command(listOf("espeak-ng", "-v", request.languageTag.lowercase(), request.text))
        else -> null
    }

    /** The first installed voice for the exact locale (en_US), else for the language (en). */
    internal fun macVoice(language: String, voices: List<Pair<String, String>> = macVoices): String? {
        val normalized = language.replace('-', '_')
        return voices.firstOrNull { it.second.equals(normalized, ignoreCase = true) }?.first
            ?: voices.firstOrNull { it.second.substringBefore('_').equals(normalized.substringBefore('_'), ignoreCase = true) }?.first
    }

    /** Parses `say -v '?'` lines: "Name    en_US    # Hello". */
    internal fun parseMacVoices(output: String): List<Pair<String, String>> = output.lines().mapNotNull { line ->
        Regex("""^(.+?)\s+([a-z]{2,3}_[A-Za-z0-9]{2,4})\s+#""").find(line)?.let { it.groupValues[1].trim() to it.groupValues[2] }
    }

    private fun listMacVoices(): List<Pair<String, String>> = try {
        val process = ProcessBuilder("say", "-v", "?").redirectErrorStream(true).start()
        parseMacVoices(process.inputStream.bufferedReader().readText())
    } catch (error: IOException) {
        emptyList()
    }

    private fun windowsScript(request: SpeechRequest): String {
        val culture = request.languageTag.filter { it.isLetterOrDigit() || it == '-' }
        val rate = ((request.speed - 1) * 10).toInt().coerceIn(-10, 10)
        return "Add-Type -AssemblyName System.Speech; " +
            "\$s = New-Object System.Speech.Synthesis.SpeechSynthesizer; " +
            "try { \$s.SelectVoiceByHints([System.Speech.Synthesis.VoiceGender]::NotSet, " +
            "[System.Speech.Synthesis.VoiceAge]::NotSet, 0, [System.Globalization.CultureInfo]::new('$culture')) } catch {}; " +
            "\$s.Rate = $rate; \$s.Speak([Console]::In.ReadToEnd())"
    }

    private fun onPath(name: String): Boolean = System.getenv("PATH").orEmpty().split(File.pathSeparator)
        .any { File(it, name).canExecute() }
}
