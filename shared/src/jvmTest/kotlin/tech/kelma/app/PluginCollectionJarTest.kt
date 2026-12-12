package tech.kelma.app

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import tech.kelma.app.assistant.AssistantFixture
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A Java plugin, compiled and installed from its own JAR, uses the collection, its settings and Kelma's screens
 * through the public API exactly as a plugin author writes it (getCollection(), new KelmaNewNote(...), ...).
 */
class PluginCollectionJarTest {
    @Test
    fun aJavaPluginReadsAndChangesTheCollectionThroughThePublicApi() = runBlocking {
        val fixture = AssistantFixture()
        val commands = PluginCommandRegistry()
        val ui = PluginUi()
        val host = fixture.store.createPluginHost(
            commands, PluginEventRegistry(), PluginRendererRegistry(), collection = fixture.collection, ui = ui,
        )
        try {
            host.install(InterchangeDocument("probe.jar", probeJar("Commands", "NotesRead", "NotesWrite", "Screens")))
            val opened = async(start = CoroutineStart.UNDISPATCHED) { ui.places.first() }
            val result = commands.invoke(ProbeRun)
            assertEquals(
                PluginValue.ObjectValue(
                    mapOf(
                        "decks" to PluginValue.ListValue(listOf(PluginValue.StringValue("German"))),
                        "vocabFields" to PluginValue.ListValue(
                            listOf("Word", "Meaning", "Article").map(PluginValue::StringValue),
                        ),
                        "found" to PluginValue.BooleanValue(true),
                        "setting" to PluginValue.NumberValue(1.0),
                    ),
                ),
                result,
            )
            assertEquals(AppPlace.Browse("deck:Spanish"), opened.await())
            val notes = fixture.collection.snapshot().collection.notes.values
            assertEquals(listOf("gato"), notes.filter { "cat" in it.fields }.map { it.fields[0] }, "added for real")
        } finally {
            host.close()
        }
    }

    @Test
    fun aPluginWithoutTheCapabilityIsRefusedWithAReason() = runBlocking {
        val fixture = AssistantFixture()
        val commands = PluginCommandRegistry()
        val host = fixture.store.createPluginHost(
            commands, PluginEventRegistry(), PluginRendererRegistry(), collection = fixture.collection, ui = PluginUi(),
        )
        try {
            host.install(InterchangeDocument("probe.jar", probeJar("Commands")))
            val result = commands.invoke(ProbeRun)
            assertEquals(
                PluginValue.ObjectValue(
                    mapOf(
                        "refused" to PluginValue.StringValue("NotAllowed"),
                        "why" to PluginValue.StringValue(notDeclared(PluginCapability.NotesRead)),
                    ),
                ),
                result,
            )
        } finally {
            host.close()
        }
    }

    private fun probeJar(vararg capabilities: String): ByteArray {
        val dir = Files.createTempDirectory("kelma-probe-plugin").toFile()
        try {
            val source = dir.resolve("org/example/probe/ProbePlugin.java").apply { parentFile.mkdirs() }
            source.writeText(ProbeSource)
            val manifest = """
                {"id": "org.example.probe", "name": "Probe", "version": "1.0.0", "apiVersion": 1, "runtime": "jvm",
                 "entrypoint": "org.example.probe.ProbePlugin",
                 "capabilities": [${capabilities.joinToString { "\"$it\"" }}]}
            """.trimIndent()
            return compilePluginJar(listOf(source), manifest.encodeToByteArray())
        } finally {
            dir.deleteRecursively()
        }
    }

    private companion object {
        val ProbeRun = PluginCommandInvocation("org.example.probe.run", emptyMap(), PluginCommandContext("decks"))

        val ProbeSource = """
            package org.example.probe;

            import java.util.LinkedHashMap;
            import java.util.List;
            import java.util.Map;
            import tech.kelma.plugin.*;

            public final class ProbePlugin implements KelmaPlugin {
                @Override
                public void start(KelmaPluginContext context) {
                    context.registerCommand("org.example.probe.run", "Probe", arguments -> {
                        Map<String, Object> out = new LinkedHashMap<>();
                        try {
                            KelmaCollection collection = context.getCollection();
                            out.put("decks", collection.decks().stream().map(KelmaDeck::getName).toList());
                            KelmaNoteType vocab = collection.noteTypes().stream()
                                .filter(type -> type.getName().equals("Vocab")).findFirst().orElseThrow();
                            out.put("vocabFields", vocab.getFields());
                            KelmaAddedNote added = collection.addNotes(List.of(
                                new KelmaNewNote("Spanish", vocab.getId(), Map.of("Word", "gato", "Meaning", "cat"))))
                                .get(0);
                            out.put("found", collection.searchNotes("deck:Spanish").contains(added.getGuid()));
                            context.getSettings().put("seen", 1);
                            out.put("setting", context.getSettings().get("seen"));
                            context.getScreens().browse("deck:Spanish");
                        } catch (KelmaPluginException refused) {
                            out.put("refused", refused.getKind().name());
                            out.put("why", refused.getMessage());
                        }
                        return out;
                    });
                }
            }
        """.trimIndent()
    }
}
