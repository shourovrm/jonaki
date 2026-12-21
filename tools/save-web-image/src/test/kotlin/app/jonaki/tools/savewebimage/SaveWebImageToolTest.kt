package app.jonaki.tools.savewebimage

import app.jonaki.core.toolapi.ToolContext
import app.jonaki.core.toolapi.ToolOutput
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SaveWebImageToolTest {
    private val server = MockWebServer()
    private val threadFolder: File = Files.createTempDirectory("thread").toFile()
    private val context = ToolContext(threadFolder, OkHttpClient())
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    @Before
    fun startServer() = server.start()

    @After
    fun stopServer() = server.shutdown()

    private fun arguments(fileName: String) = buildJsonObject {
        put("url", server.url("/a.png").toString())
        put("file_name", fileName)
    }

    private fun answerWith(bytes: ByteArray) = server.enqueue(MockResponse().setBody(Buffer().write(bytes)))

    private fun save(fileName: String): ToolOutput = runBlocking { SaveWebImageTool().run(arguments(fileName), context) }

    @Test
    fun savesThePictureInArtifactsAndNamesItsPath() {
        answerWith(png)

        val output = save("DNS lookup")

        assertFalse(output.text, output.isError)
        assertTrue(output.text, output.text.startsWith("Saved artifacts/dns-lookup.png"))
        assertArrayEquals(png, File(threadFolder, "artifacts/dns-lookup.png").readBytes())
    }

    @Test
    fun aSecondPictureOfTheSameNameKeepsTheFirst() {
        answerWith(png)
        answerWith(png)

        save("flow")
        val second = save("flow")

        assertTrue(second.text, second.text.startsWith("Saved artifacts/flow-2.png"))
    }

    @Test
    fun aNameCannotLeaveTheArtifactsFolder() {
        answerWith(png)

        val output = save("../../inbox/photo")

        assertTrue(output.text, output.text.startsWith("Saved artifacts/inbox-photo.png"))
    }

    @Test
    fun aPageThatIsNoPictureIsRefused() {
        answerWith("<html>Not found</html>".toByteArray())

        assertTrue(save("page").isError)
        assertFalse(File(threadFolder, "artifacts").exists())
    }

    @Test
    fun aPictureOverTheSizeLimitIsRefused() {
        answerWith(png + ByteArray(5 * 1024 * 1024))

        assertTrue(save("huge").isError)
    }

    @Test
    fun theApprovalRulesSeeTheAddress() {
        assertEquals(server.url("/a.png").toString(), SaveWebImageTool().contactedAddressOf(arguments("a")))
    }
}
