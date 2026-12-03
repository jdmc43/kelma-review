package tech.kelma.app

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TypingSchemeTest {
    @Test
    fun everySampleOfEveryBuiltInSchemeTypesAsDocumented() {
        TypingSchemes.builtIns.forEach { scheme ->
            assertTrue(scheme.samples.size >= 4, "${scheme.id} has samples")
            scheme.samples.forEach { (typed, shown) ->
                assertEquals(normalizeNfc(shown), normalizeNfc(scheme.convert(typed)), "${scheme.id}: $typed")
                assertEquals(normalizeNfc(shown), normalizeNfc(typeInEditor(scheme, typed)), "${scheme.id} editor: $typed")
            }
        }
    }

    @Test
    fun everyLetterOfEachScriptCanBeTyped() {
        val alphabets = mapOf(
            "ru" to "абвгдеёжзийклмнопрстуфхцчшщъыьэюя",
            "el" to "αβγδεζηθικλμνξοπρστυφχψως",
            "grc-beta" to "αβγδεζηθικλμνξοπρστυφχψως",
            "he" to "אבגדהוזחטיכךלמםנןסעפףצץקרשת",
            "ar" to "ءآأؤإئابةتثجحخدذرزسشصضطظعغفقكلمنهوىي",
            "ka" to "აბგდევზთიკლმნოპჟრსტუფქღყშჩცძწჭხჯჰ",
            "ka-kbd" to "აბგდევზთიკლმნოპჟრსტუფქღყშჩცძწჭხჯჰ",
        )
        alphabets.forEach { (id, letters) ->
            val scheme = TypingSchemes.builtIn(id) ?: error(id)
            val reachable = scheme.sequences.values.joinToString("").toSet() + scheme.finals.values
            val missing = letters.filterNot { it in reachable || normalizeNfd(it.toString()).first() in reachable }
            assertEquals("", missing, "$id cannot type")
        }
    }

    @Test
    fun outputFollowsTheTypedCaseWhereTheScriptHasCase() {
        assertEquals("Ч", RussianScheme.convert("Ch"))
        assertEquals("Ч", RussianScheme.convert("CH"))
        assertEquals("ЩИ", RussianScheme.convert("SHHI"))
        assertEquals("Τη", GreekScheme.convert("T'h"))
        assertEquals("ქართული", GeorgianScheme.convert("KARTULI"))
        // Exact schemes give each case its own letter.
        assertEquals("ტთ", GeorgianKeyboardScheme.convert("tT"))
        assertEquals(normalizeNfc("ב\u05B7"), normalizeNfc(HebrewScheme.convert("ba")))
        assertEquals(normalizeNfc("ב\u05B8"), normalizeNfc(HebrewScheme.convert("bA")))
    }

    @Test
    fun marksComposeReplaceEachOtherAndTypingOneAgainGivesTheKey() {
        assertEquals("ἄ", GreekScheme.convert("a)'"))
        assertEquals("ἄ", GreekScheme.convert("a')"))
        assertEquals("ὰ", GreekScheme.convert("a'`"))
        assertEquals("α'", GreekScheme.convert("a''"))
        assertEquals("τ'", GreekScheme.convert("t'"))
        assertEquals("(", GreekScheme.convert("("))
        assertEquals(normalizeNfc("ך\u05B2"), normalizeNfc(HebrewScheme.convert("k:a")))
    }

    @Test
    fun wordEndsGetFinalLettersWhileTyping() {
        assertEquals("λόγος λόγοι", GreekScheme.convert("lo'gos lo'goi"))
        assertEquals("σα", GreekScheme.withFinals("ςα", 1))
        // A letter typed after a final one turns it back; typing inside a word leaves the final letter final.
        assertEquals("λογοσι", GreekScheme.afterEdit(TypedText("λογος", 5, 5), TypedText("λογοςi", 6, 6)).text)
        assertEquals("λογοις", GreekScheme.afterEdit(TypedText("λογος", 4, 4), TypedText("λογοiς", 5, 5)).text)
        assertEquals(normalizeNfc("כָּתַב"), normalizeNfc(HebrewScheme.convert("k'Atab")))
    }

    @Test
    fun onlyASingleTypedCharacterIsConverted() {
        val scheme = RussianScheme
        assertEquals(TypedText("ч", 1, 1), scheme.afterEdit(TypedText("ц", 1, 1), TypedText("цh", 2, 2)))
        val pasted = TypedText("chislo", 6, 6)
        assertEquals(pasted, scheme.afterEdit(TypedText("", 0, 0), pasted))
        val deleted = TypedText("ц", 1, 1)
        assertEquals(deleted, scheme.afterEdit(TypedText("цh", 2, 2), deleted))
        assertEquals(TypedText("aх", 2, 2), scheme.afterEdit(TypedText("abc", 1, 3), TypedText("ah", 2, 2)))
        assertEquals(TypedText("шала", 1, 1), scheme.afterEdit(TypedText("сала", 1, 1), TypedText("сhала", 2, 2)))
        val selected = TypedText("chislo", 0, 6)
        assertEquals(selected, scheme.afterEdit(TypedText("chislo", 6, 6), selected))
    }

    @Test
    fun fieldSettingsLiveWithTheFieldAndExtendOrReplaceTheTables() {
        val definition = buildJsonObject {
            putJsonArray("flds") {
                addJsonObject { put("name", "Word"); put("font", "Arial") }
                addJsonObject { put("name", "Meaning") }
            }
        }
        val russian = definition.withFieldTyping(0, FieldTypingSetting("ru"))
        assertEquals(listOf(FieldTypingSetting("ru"), null), russian.fieldTypingSettings())
        assertEquals("Arial", ((russian["flds"] as JsonArray)[0] as JsonObject)["font"]?.toString()?.trim('"'))
        assertEquals(definition, russian.withFieldTyping(0, null))

        val extended = FieldTypingSetting("ru", mapOf("q" to "я")).typingScheme()
        assertEquals("яблоко", extended?.convert("qbloko"))
        val custom = FieldTypingSetting(TypingSchemes.CustomId, mapOf("ae" to "æ", "o/" to "ø"))
        assertEquals("bær ø", custom.typingScheme()?.convert("baer o/"))
        assertNull(FieldTypingSetting(TypingSchemes.CustomId).typingScheme())
        assertNull(FieldTypingSetting("tlh").typingScheme())
        val stored = definition.withFieldTyping(1, custom).fieldTypingSettings()[1]
        assertEquals(custom, stored)
    }

    /** Types [text] one key at a time into an editor, the cursor at the end, as a learner would. */
    private fun typeInEditor(scheme: TypingScheme, text: String): String {
        var value = TypedText("", 0, 0)
        text.forEach { char ->
            val raw = TypedText(value.text + char, value.text.length + 1, value.text.length + 1)
            value = scheme.afterEdit(value, raw)
        }
        return value.text
    }
}
