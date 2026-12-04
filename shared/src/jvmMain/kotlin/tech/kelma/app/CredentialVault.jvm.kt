package tech.kelma.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

private const val DesktopVaultService = "tech.kelma.app"

@Composable
actual fun rememberCredentialVault(): CredentialVault = remember { DesktopCredentialVault() }

internal class DesktopCredentialVault(
    private val osName: String = System.getProperty("os.name").lowercase(),
) : CredentialVault {
    override fun read(key: String): String? = when {
        osName.contains("mac") -> runVaultCommand(
            listOf("/usr/bin/security", "find-generic-password", "-a", key, "-s", DesktopVaultService, "-w"),
            missingExitCodes = setOf(44),
        )
        osName.contains("win") -> runPowerShell(WindowsReadScript, key, missingExitCodes = setOf(3))
        else -> runVaultCommand(
            listOf("secret-tool", "lookup", "service", DesktopVaultService, "account", key),
            missingWhenSilent = SecretToolNothingFound,
        )?.ifBlank { null }
    }

    override fun write(key: String, token: String) {
        require(token.isNotBlank() && '\n' !in token && '\r' !in token) { "Authentication token is invalid" }
        when {
            osName.contains("mac") -> runVaultCommand(
                listOf(
                    "/usr/bin/security", "add-generic-password", "-a", key,
                    "-s", DesktopVaultService, "-U", "-X", token.encodeToByteArray().toHex(),
                ),
            )
            osName.contains("win") -> runPowerShell(WindowsWriteScript, key, token)
            else -> runVaultCommand(
                listOf(
                    "secret-tool", "store", "--label=Kelma Review sync token",
                    "service", DesktopVaultService, "account", key,
                ),
                standardInput = token,
            )
        }
    }

    override fun delete(key: String) {
        when {
            osName.contains("mac") -> runVaultCommand(
                listOf("/usr/bin/security", "delete-generic-password", "-a", key, "-s", DesktopVaultService),
                missingExitCodes = setOf(44),
            )
            osName.contains("win") -> runPowerShell(WindowsDeleteScript, key, missingExitCodes = setOf(3))
            else -> runVaultCommand(
                listOf("secret-tool", "clear", "service", DesktopVaultService, "account", key),
                missingWhenSilent = SecretToolNothingFound,
            )
        }
    }
}

/**
 * Windows Credential Manager through Windows PowerShell's WinRT PasswordVault.
 * The script goes in -EncodedCommand (UTF-16LE base64: no command-line quoting
 * to get wrong), the account in KELMA_VAULT_ACCOUNT and the token on standard
 * input, so neither is ever part of a command line.
 */
internal fun windowsVaultCommand(script: String): List<String> = listOf(
    "powershell.exe", "-NoLogo", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
    "-EncodedCommand", java.util.Base64.getEncoder().encodeToString((WindowsVaultPrelude + script).toByteArray(Charsets.UTF_16LE)),
)

private fun runPowerShell(
    script: String,
    key: String,
    standardInput: String? = null,
    missingExitCodes: Set<Int> = emptySet(),
): String? = runVaultCommand(
    windowsVaultCommand(script),
    standardInput,
    missingExitCodes,
    environment = mapOf(WindowsVaultAccountVariable to key),
)

/** Every vault command answers within this time, or fails instead of hanging the app. */
private const val VaultTimeoutSeconds = 30L

/** secret-tool exits 1 when nothing matches, and also on failures, which it explains on standard error. */
private val SecretToolNothingFound = setOf(1)

/**
 * Runs one vault command and returns its standard output, or null when the entry does not exist:
 * the exit code is in [missingExitCodes], or in [missingWhenSilent] with nothing on standard error.
 */
private fun runVaultCommand(
    command: List<String>,
    standardInput: String? = null,
    missingExitCodes: Set<Int> = emptySet(),
    environment: Map<String, String> = emptyMap(),
    missingWhenSilent: Set<Int> = emptySet(),
): String? {
    val process = try {
        ProcessBuilder(command).also { it.environment().putAll(environment) }.start()
    } catch (exception: Exception) {
        throw IllegalStateException("The operating-system credential service is unavailable", exception)
    }
    // The answer is standard output only: Windows PowerShell writes progress
    // records (#< CLIXML) to standard error when its output is redirected.
    val output = StringBuilder()
    val errors = StringBuilder()
    val reader = Thread { output.append(process.inputStream.bufferedReader().use { it.readText() }) }
        .apply { isDaemon = true; start() }
    val errorReader = Thread { errors.append(process.errorStream.bufferedReader().use { it.readText() }) }
        .apply { isDaemon = true; start() }
    try {
        process.outputStream.bufferedWriter().use { writer ->
            standardInput?.let(writer::write)
            if (standardInput != null) writer.newLine()
        }
    } catch (_: java.io.IOException) {
        // The command exited before reading its input; its exit code says why.
    }
    if (!process.waitFor(VaultTimeoutSeconds, java.util.concurrent.TimeUnit.SECONDS)) {
        process.destroyForcibly()
        throw IllegalStateException("The operating-system credential service did not answer")
    }
    reader.join(5_000)
    errorReader.join(5_000)
    val exitCode = process.exitValue()
    if (exitCode in missingExitCodes) return null
    if (exitCode in missingWhenSilent && errors.isBlank()) return null
    check(exitCode == 0) { "The operating-system credential service rejected the request (exit code $exitCode)" }
    return output.toString().trimEnd('\r', '\n')
}

private fun ByteArray.toHex(): String = joinToString(separator = "") { byte ->
    byte.toUByte().toString(16).padStart(2, '0')
}

private const val WindowsVaultAccountVariable = "KELMA_VAULT_ACCOUNT"

// Windows PowerShell only knows WinRT types once they are named this way.
private val WindowsVaultPrelude = """
    ${'$'}ErrorActionPreference = 'Stop'
    ${'$'}ProgressPreference = 'SilentlyContinue'
    [void][Windows.Security.Credentials.PasswordVault, Windows.Security.Credentials, ContentType = WindowsRuntime]
    ${'$'}vault = New-Object Windows.Security.Credentials.PasswordVault
    ${'$'}account = ${'$'}env:$WindowsVaultAccountVariable

""".trimIndent() + "\n"

private val WindowsReadScript = """
    try { ${'$'}credential = ${'$'}vault.Retrieve('$DesktopVaultService', ${'$'}account) }
    catch { exit 3 }
    ${'$'}credential.RetrievePassword()
    [Console]::Out.Write(${'$'}credential.Password)
""".trimIndent()

private val WindowsWriteScript = """
    ${'$'}token = [Console]::In.ReadToEnd().TrimEnd([char]13, [char]10)
    try { ${'$'}old = ${'$'}vault.Retrieve('$DesktopVaultService', ${'$'}account); ${'$'}vault.Remove(${'$'}old) } catch {}
    ${'$'}vault.Add((New-Object Windows.Security.Credentials.PasswordCredential('$DesktopVaultService', ${'$'}account, ${'$'}token)))
""".trimIndent()

private val WindowsDeleteScript = """
    try { ${'$'}credential = ${'$'}vault.Retrieve('$DesktopVaultService', ${'$'}account) }
    catch { exit 3 }
    ${'$'}vault.Remove(${'$'}credential)
""".trimIndent()
