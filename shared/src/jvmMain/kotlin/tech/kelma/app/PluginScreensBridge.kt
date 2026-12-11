package tech.kelma.app

import tech.kelma.plugin.KelmaNewNote
import tech.kelma.plugin.KelmaPluginException
import tech.kelma.plugin.KelmaPluginException.Kind
import tech.kelma.plugin.KelmaScreens
import tech.kelma.plugin.KelmaSettings

/** [KelmaScreens]: places the app opens as its own buttons do (capability `Screens`). */
internal class PluginScreensBridge(
    private val ui: PluginUi?,
    private val capabilities: Set<PluginCapability>,
) : KelmaScreens {
    override fun browse(query: String) = open(AppPlace.Browse(query))

    override fun add(note: KelmaNewNote) =
        open(AppPlace.Add(deck = note.deck, notetypeId = note.noteTypeId, fields = note.fields, tags = note.tags))

    private fun open(place: AppPlace) {
        if (PluginCapability.Screens !in capabilities) {
            throw KelmaPluginException(Kind.NotAllowed, notDeclared(PluginCapability.Screens))
        }
        (ui ?: throw KelmaPluginException(Kind.Unavailable, "Kelma's screens aren't available")).open(place)
    }
}

/** Asks the learner in Kelma's dialog and waits (capability `Screens`, the plugin's own thread). */
internal fun askLearner(
    services: PluginRuntimeServices,
    capabilities: Set<PluginCapability>,
    title: String,
    message: String,
    choices: List<String>,
): String? = pluginCall(capabilities, PluginCapability.Screens) {
    require(title.isNotBlank() && title.length <= 120) { "A question needs a title of up to 120 characters" }
    require(message.length <= 2_000) { "A question's message can be at most 2,000 characters" }
    require(choices.size in 1..4 && choices.all { it.isNotBlank() && it.length <= 40 }) {
        "A question needs one to four choices of up to 40 characters"
    }
    val ui = services.ui ?: throw KelmaPluginException(Kind.Unavailable, "Kelma can't ask questions here")
    ui.ask(PluginQuestion(services.pluginName, title, message, choices))
}

/** [KelmaSettings] over the plugin's own rows in plugin_settings, as JSON-compatible values. */
internal class PluginSettingsBridge(private val store: PluginSettingsStore) : KelmaSettings {
    override fun get(key: String): Any? = store.get(key)?.toJavaValue()

    override fun put(key: String, value: Any?) {
        require(key.isNotBlank() && key.length <= 200) { "A setting's key must be 1 to 200 characters" }
        store.put(key, value.toBoundaryElement())
    }

    override fun remove(key: String) = store.remove(key)

    override fun keys(): Set<String> = store.keys()
}
