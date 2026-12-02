package tech.kelma.app

import kotlin.test.Test
import kotlin.test.assertEquals

class AssistantMarkdownTest {
    @Test
    fun rendersTheSmallSubsetAndLeavesEverythingElseLiteral() {
        val text = assistantMarkdown("## Why\n- **Visual** *ba* and `code`\n<b>not html</b> 2 * 3 = 6")
        assertEquals("Why\n  • Visual ba and code\n<b>not html</b> 2 * 3 = 6", text.text)
        val styles = text.spanStyles.map { text.text.substring(it.start, it.end) }
        assertEquals(setOf("Why", "Visual", "ba", "code"), styles.toSet())
        assertEquals(4, styles.size)
    }
}
