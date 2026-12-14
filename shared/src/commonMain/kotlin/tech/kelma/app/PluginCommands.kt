package tech.kelma.app

internal const val KelmaCommandPrefix = "tech.kelma.app."
internal const val OpenDecksCommand = "${KelmaCommandPrefix}open-decks"
internal const val OpenAddCommand = "${KelmaCommandPrefix}open-add"
internal const val OpenBrowseCommand = "${KelmaCommandPrefix}open-browse"
internal const val OpenOptionsCommand = "${KelmaCommandPrefix}open-options"
internal const val OpenStatsCommand = "${KelmaCommandPrefix}open-stats"
internal const val OpenSyncLogCommand = "${KelmaCommandPrefix}open-sync"
internal const val OpenPluginsCommand = "${KelmaCommandPrefix}open-plugins"
internal const val OpenNoteTypesCommand = "${KelmaCommandPrefix}open-note-types"
internal const val SyncNowCommand = "${KelmaCommandPrefix}sync-now"
internal const val OpenHelpCommand = "${KelmaCommandPrefix}open-help"

internal fun PluginCommandRegistry.registerKelmaCommands(externalPluginsEnabled: Boolean = true) {
    buildList {
        add(OpenDecksCommand to "Open Decks")
        add(OpenAddCommand to "Add note")
        add(OpenBrowseCommand to "Browse cards")
        add(OpenOptionsCommand to "Open Options")
        add(OpenNoteTypesCommand to "Note types and card templates")
        add(OpenStatsCommand to "Open Stats")
        add(OpenSyncLogCommand to "Open Sync activity")
        if (externalPluginsEnabled) add(OpenPluginsCommand to "Manage plugins")
        add(SyncNowCommand to "Sync now")
        add(OpenHelpCommand to "Help: guided review, tips, how to start")
    }.forEach { (id, title) ->
        register(
            PluginCommand(
                pluginId = "tech.kelma.app",
                id = id,
                title = title,
                execute = { PluginValue.StringValue(title) },
            ),
        )
    }
}

private val KelmaCommandIds = setOf(
    OpenDecksCommand,
    OpenAddCommand,
    OpenBrowseCommand,
    OpenOptionsCommand,
    OpenNoteTypesCommand,
    OpenStatsCommand,
    OpenSyncLogCommand,
    OpenPluginsCommand,
    SyncNowCommand,
    OpenHelpCommand,
)

internal fun isKelmaCommand(commandId: String): Boolean = commandId in KelmaCommandIds

internal fun CollectionDestination.pluginScreenName(): String = when (this) {
    CollectionDestination.Decks -> "decks"
    CollectionDestination.Add -> "add"
    CollectionDestination.Browse -> "browse"
    CollectionDestination.Options -> "options"
    CollectionDestination.Plugins -> "plugins"
    CollectionDestination.Stats -> "stats"
    CollectionDestination.Words -> "words"
    CollectionDestination.Sync -> "sync"
    CollectionDestination.Assistant -> "assistant"
    CollectionDestination.NoteTypes -> "note-types"
}
