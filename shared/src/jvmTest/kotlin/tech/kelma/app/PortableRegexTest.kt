package tech.kelma.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Android compiles regexes with ICU, which rejects a `}` that does not close a `{m,n}` quantifier
 * (Java accepts it). Such a pattern crashed every card render on Android, so every regex literal in the
 * shared code is checked here, where the JVM tests would otherwise never notice.
 */
class PortableRegexTest {
    private val literal = Regex("Regex\\(\\s*\"\"\"(.*?)\"\"\"", RegexOption.DOT_MATCHES_ALL)

    private fun strayClosingBrace(pattern: String): Int? {
        var escaped = false
        var inClass = false
        var openQuantifiers = 0
        pattern.forEachIndexed { index, char ->
            when {
                escaped -> escaped = false
                char == '\\' -> escaped = true
                inClass -> if (char == ']') inClass = false
                char == '[' -> inClass = true
                char == '{' -> openQuantifiers++
                char == '}' -> if (openQuantifiers > 0) openQuantifiers-- else return index
            }
        }
        return null
    }

    @Test
    fun sharedRegexesCompileOnAndroid() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }
            .first { File(it, "shared/src/commonMain").isDirectory }
        val offenders = File(root, "shared/src/commonMain").walkTopDown()
            .filter { it.extension == "kt" }
            .flatMap { file ->
                literal.findAll(file.readText()).mapNotNull { match ->
                    strayClosingBrace(match.groupValues[1])?.let { "${file.name}: ${match.groupValues[1]}" }
                }
            }.toList()
        assertTrue(offenders.isEmpty(), "Unescaped '}' (Android rejects these):\n" + offenders.joinToString("\n"))
    }

    @Test
    fun theCheckCatchesTheCrashingPatternAndAllowsQuantifiers() {
        assertTrue(strayClosingBrace("""\{\{c(\d+)::image-occlusion:([a-z]+)((?::[^}]*)?)}}""") != null)
        assertTrue(strayClosingBrace("""\{\{c(\d+)::(.*?)\}\}""") == null)
        assertTrue(strayClosingBrace("""a{2,3}[}]""") == null)
    }
}
