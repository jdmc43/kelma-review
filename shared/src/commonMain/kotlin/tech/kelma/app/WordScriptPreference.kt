package tech.kelma.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import tech.kelma.app.words.WordScript

/**
 * How Words shows each language written in another script than Latin (Original, Hybrid, Romanized only), chosen in
 * Words and kept on this device, across accounts.
 */
object KelmaWordScriptsState {
    internal var scripts: Map<String, String> by mutableStateOf(emptyMap())

    // Where the choice is kept (this device's registry; set by the app).
    internal var save: ((String, String) -> Unit)? = null

    internal fun of(language: String): WordScript = WordScript.fromKey(scripts[language])

    internal fun choose(language: String, script: WordScript) {
        scripts = scripts + (language to script.key)
        save?.invoke(language, script.key)
    }
}
