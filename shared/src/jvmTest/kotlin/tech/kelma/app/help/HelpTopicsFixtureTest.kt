package tech.kelma.app.help

import tech.kelma.app.AppPlace
import tech.kelma.app.OptionGuides
import tech.kelma.app.assistant.AssistantSpec
import java.io.File
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The assistant's help topics are generated from the learner-facing help, `docs/HELP.md`, into
 * `HelpTopicsData.kt` (bundled in the app). Regenerate with KELMA_WRITE_HELP=1 after editing the doc.
 */
class HelpTopicsFixtureTest {
    private val doc = File("../docs/HELP.md")
    private val generated = File("src/commonMain/kotlin/tech/kelma/app/help/HelpTopicsData.kt")

    @Test
    fun theBundledTopicsAreGeneratedFromTheHelpDocument() {
        val text = doc.readText()
        val source = helpTopicsSource(parseHelpDocument(text), sha256(text))
        if (System.getenv("KELMA_WRITE_HELP") == "1") generated.writeText(source)
        assertEquals(generated.readText(), source, "Regenerate HelpTopicsData.kt with KELMA_WRITE_HELP=1")
        assertEquals(parseHelpDocument(text), GeneratedHelpTopics)
    }

    @Test
    fun topicsAreShortAndPointOnlyAtRealSettingsPlacesAndTools() {
        val topics = GeneratedHelpTopics
        assertEquals(topics.size, topics.map(HelpTopic::id).toSet().size, "topic ids are unique")
        val guides = OptionGuides.all.map { it.id }.toSet()
        topics.forEach { topic ->
            assertTrue(Regex("[a-z0-9]+(-[a-z0-9]+)*").matches(topic.id), topic.id)
            assertTrue(topic.question.endsWith("?"), "${topic.id}: the title is the learner's question")
            val words = topic.text.split(Regex("\\s+")).size
            assertTrue(words <= MaxWords, "${topic.id} has $words words; keep topics under $MaxWords")
            assertEquals(topic.opens.size, topic.places.size, "${topic.id}: every place parses (${topic.opens})")
            assertTrue(guides.containsAll(topic.settings), "${topic.id}: unknown settings ${topic.settings - guides}")
            assertTrue(AssistantSpec.toolNames.containsAll(topic.assistant), "${topic.id}: unknown tools ${topic.assistant}")
        }
        val explained = topics.flatMap(HelpTopic::settings).toSet()
        assertEquals(emptySet(), guides - explained, "every option explanation belongs to a topic")
        val places = topics.flatMap(HelpTopic::places).map { it::class }.toSet()
        assertTrue(AppPlace.Tutorial::class in places && AppPlace.Import::class in places)
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    private companion object {
        const val MaxWords = 170
    }
}

/**
 * `docs/HELP.md`: each `## ` heading is a topic (the learner's question), followed by an HTML comment with its
 * `id:`, and optionally `also:` (comma-separated search words), `settings:` (option guide ids), `open:` (places,
 * separated by `;`) and `assistant:` (tool names), then the Markdown answer up to the next heading.
 */
internal fun parseHelpDocument(text: String): List<HelpTopic> =
    text.split(Regex("(?m)^## ")).drop(1).map { section ->
        val question = section.substringBefore('\n').trim()
        val rest = section.substringAfter('\n')
        val comment = rest.substringAfter("<!--").substringBefore("-->")
        val fields = comment.lines().filter { ':' in it }.associate { it.substringBefore(':').trim() to it.substringAfter(':').trim() }
        fun list(name: String, separator: Char = ',') =
            fields[name].orEmpty().split(separator).map(String::trim).filter(String::isNotEmpty)
        HelpTopic(
            id = checkNotNull(fields["id"]) { "\"$question\" needs an id" },
            question = question,
            text = unwrapped(rest.substringAfter("-->").trim()),
            also = list("also"),
            settings = list("settings"),
            opens = list("open", ';'),
            assistant = list("assistant"),
        )
    }

/** Joins hard-wrapped lines, so each paragraph, bullet and numbered item is one line (the app renders lines). */
private fun unwrapped(markdown: String): String = markdown.lines().fold(mutableListOf<String>()) { lines, raw ->
    val line = raw.trim()
    val startsBlock = line.isEmpty() || line.startsWith("- ") || line.startsWith("* ") || line.matches(Regex("\\d+\\. .*"))
    if (startsBlock || lines.lastOrNull().isNullOrEmpty()) lines += line else lines[lines.lastIndex] += " $line"
    lines
}.joinToString("\n")

internal fun helpTopicsSource(topics: List<HelpTopic>, sha256: String): String = buildString {
    appendLine("// Generated from docs/HELP.md by HelpTopicsFixtureTest; regenerate with KELMA_WRITE_HELP=1. Do not edit.")
    appendLine("package tech.kelma.app.help")
    appendLine()
    appendLine("internal const val GeneratedHelpTopicsSha256 = \"$sha256\"")
    appendLine()
    appendLine("internal val GeneratedHelpTopics: List<HelpTopic> = listOf(")
    topics.forEach { topic ->
        appendLine("    HelpTopic(")
        appendLine("        id = ${topic.id.literal()},")
        appendLine("        question = ${topic.question.literal()},")
        appendLine("        text = ${topic.text.literal()},")
        appendLine("        also = ${topic.also.literal()},")
        appendLine("        settings = ${topic.settings.literal()},")
        appendLine("        opens = ${topic.opens.literal()},")
        appendLine("        assistant = ${topic.assistant.literal()},")
        appendLine("    ),")
    }
    appendLine(")")
}

private fun String.literal(): String = "\"" + replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$")
    .replace("\n", "\\n") + "\""

private fun List<String>.literal(): String = if (isEmpty()) "emptyList()" else joinToString(", ", "listOf(", ")") { it.literal() }
