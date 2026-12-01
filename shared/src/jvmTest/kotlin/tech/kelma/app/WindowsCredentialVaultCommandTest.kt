package tech.kelma.app

import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WindowsCredentialVaultCommandTest {
    @Test
    fun theScriptTravelsEncodedWithTheWinRtVaultLoaded() {
        val command = windowsVaultCommand("[Console]::Out.Write(\"x\")")
        assertEquals("powershell.exe", command.first())
        assertTrue("-NonInteractive" in command)
        val encoded = command[command.indexOf("-EncodedCommand") + 1]
        val script = String(Base64.getDecoder().decode(encoded), Charsets.UTF_16LE)
        assertTrue(script.contains("[Windows.Security.Credentials.PasswordVault, Windows.Security.Credentials, ContentType = WindowsRuntime]"))
        assertTrue(script.contains("\$account = \$env:KELMA_VAULT_ACCOUNT"))
        assertTrue(script.endsWith("[Console]::Out.Write(\"x\")"))
        // Nothing that could be split or misquoted on the command line.
        assertFalse(command.any { '"' in it || ' ' in it })
    }
}
