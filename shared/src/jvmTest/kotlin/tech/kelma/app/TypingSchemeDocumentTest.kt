package tech.kelma.app

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The typing schemes are a cross-repository contract: the web review checks in the same bytes
 * (anki_ai_frontend `src/utils/typing-schemes.v1.json`) and runs the same algorithm on them. Regenerate with
 * KELMA_WRITE_TYPING_SCHEMES=1 and copy the file.
 */
class TypingSchemeDocumentTest {
    private val fixture = File("../docs/typing/typing-schemes.v1.json")
    private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }

    @Test
    fun schemeDocumentMatchesTheCheckedInFile() {
        val text = pretty.encodeToString(JsonObject.serializer(), TypingSchemeDocument.document()) + "\n"
        if (System.getenv("KELMA_WRITE_TYPING_SCHEMES") == "1") fixture.writeText(text)
        assertEquals(fixture.readText(), text, "Regenerate the file and update the web copy")
        println("typing-schemes.v1.json sha256 " + sha256(text))
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}
