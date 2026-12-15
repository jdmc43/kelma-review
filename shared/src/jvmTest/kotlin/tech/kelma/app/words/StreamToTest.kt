package tech.kelma.app.words

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import tech.kelma.app.KelmaSyncException
import tech.kelma.app.streamTo
import java.io.File
import java.nio.file.Files
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith

/** A net's database download: the body streamed into its file as it arrives (Words' streamTo). */
class StreamToTest {
    @Test
    fun aLargeBodyIsWrittenWholeToItsFile() = runTest {
        val body = Random(7).nextBytes(5_000_000)
        val http = HttpClient(MockEngine { respond(ByteReadChannel(body), HttpStatusCode.OK) })
        val file = Files.createTempDirectory("kelma-stream").resolve("ja.sqlite.download").toString()
        streamTo(http, "https://example.test/ja.sqlite.gz", file.toPath())
        assertContentEquals(body, File(file).readBytes())
    }

    @Test
    fun aRefusalIsAnError() = runTest {
        val http = HttpClient(MockEngine { respond("missing", HttpStatusCode.NotFound) })
        val file = Files.createTempDirectory("kelma-stream").resolve("x.download").toString()
        assertFailsWith<KelmaSyncException> { streamTo(http, "https://example.test/x.sqlite.gz", file.toPath()) }
    }
}
