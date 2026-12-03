package tech.kelma.app

/** [text] in Unicode normalization form C (composed). */
internal expect fun normalizeNfc(text: String): String

/** [text] in Unicode normalization form D (decomposed). */
internal expect fun normalizeNfd(text: String): String
