package tech.kelma.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import tech.kelma.db.KelmaDatabase

/**
 * The example plugin (examples/hello-plugin), compiled from its Java source against the app's
 * classes and installed as a JAR: its class exists only inside that JAR, so this is the real
 * isolated loading path, and the example stays buildable.
 */
class ExamplePluginJarTest {
    private val example = File("../examples/hello-plugin")

    @Test
    fun theJavaExamplePluginInstallsAndRunsFromItsOwnJar() = runTest {
        val jar = compileExample()
        assertFailsWith<ClassNotFoundException> { Class.forName("org.example.hello.HelloPlugin") }

        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        KelmaDatabase.Schema.create(driver)
        val store = PersistentCollectionStore(KelmaDatabase(driver))
        val commands = PluginCommandRegistry()
        val renderers = PluginRendererRegistry()
        val host = store.createPluginHost(commands, PluginEventRegistry(), renderers)
        try {
            val state = host.install(InterchangeDocument("kelma-hello.jar", jar))
            assertEquals(listOf("org.example.hello"), state.running.map(RunningPlugin::pluginId), state.installed.toString())
            assertEquals("Received app.started", host.logs("org.example.hello").first().message)
            assertEquals(
                PluginValue.ObjectValue(
                    mapOf("message" to PluginValue.StringValue("Hello, Ada!"), "screen" to PluginValue.StringValue("decks")),
                ),
                commands.invoke(
                    PluginCommandInvocation(
                        "org.example.hello.greet",
                        mapOf("name" to PluginValue.StringValue("Ada")),
                        PluginCommandContext("decks"),
                    ),
                ),
            )
            val rendered = host.render(PluginRenderRequest("org.example.hello.border", "<b>Q</b>", ".card{}"))
            assertEquals("<div class=\"hello-plugin\"><b>Q</b></div>", rendered.html)
            assertTrue(rendered.css.startsWith(".card{}.hello-plugin{"))
            host.publish(PluginEvent("review.completed", mapOf("rating" to PluginValue.StringValue("Good"))))
            assertTrue(host.logs("org.example.hello").any { it.message == "Review rating: Good" })
        } finally {
            host.close()
            driver.close()
        }
    }

    private fun compileExample(): ByteArray = compilePluginJar(
        sources = example.resolve("src").walkTopDown().filter { it.extension == "java" }.toList(),
        manifest = example.resolve(PluginManifestFile).readBytes(),
    )

}
