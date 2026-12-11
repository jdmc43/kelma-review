package tech.kelma.app

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import javax.tools.ToolProvider

/**
 * A plugin JAR made as a developer makes one: [sources] compiled against the app's classes (the public plugin API
 * comes from there), with [manifest] as kelma-plugin.json. The classes exist only inside the JAR, so loading it is
 * the real, isolated path.
 */
internal fun compilePluginJar(sources: List<File>, manifest: ByteArray): ByteArray {
    val compiler = requireNotNull(ToolProvider.getSystemJavaCompiler()) { "Tests need a JDK" }
    val out = Files.createTempDirectory("kelma-test-plugin").toFile()
    try {
        val status = compiler.run(
            null, null, null,
            "-classpath", System.getProperty("java.class.path"), "-d", out.path,
            *sources.map(File::getPath).toTypedArray(),
        )
        check(status == 0) { "The plugin doesn't compile" }
        val bytes = ByteArrayOutputStream()
        JarOutputStream(bytes).use { jar ->
            fun add(name: String, content: ByteArray) {
                jar.putNextEntry(JarEntry(name))
                jar.write(content)
                jar.closeEntry()
            }
            add(PluginManifestFile, manifest)
            out.walkTopDown().filter(File::isFile).forEach {
                add(it.relativeTo(out).invariantSeparatorsPath, it.readBytes())
            }
        }
        return bytes.toByteArray()
    } finally {
        out.deleteRecursively()
    }
}
