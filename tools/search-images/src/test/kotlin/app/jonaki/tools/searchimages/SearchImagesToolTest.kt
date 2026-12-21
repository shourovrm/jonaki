package app.jonaki.tools.searchimages

import app.jonaki.core.toolapi.ToolContext
import app.jonaki.core.toolapi.ToolOutput
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SearchImagesToolTest {
    private val server = MockWebServer()
    private val context = ToolContext(Files.createTempDirectory("thread").toFile(), OkHttpClient())

    // Shortened from a real answer of 2026-12-21; Commons sends the pages in no order.
    private val twoPictures = """
        {"query":{"pages":[
          {"title":"File:Second.jpg","index":2,"imageinfo":[{"thumburl":"https://img.example/second.jpg","descriptionurl":"https://commons.example/second"}]},
          {"title":"File:Photosynthesis en.svg","index":1,"imageinfo":[{
            "thumburl":"https://img.example/960px-Photosynthesis_en.svg.png?utm_source=commons.wikimedia.org",
            "descriptionurl":"https://commons.example/photosynthesis",
            "extmetadata":{
              "LicenseShortName":{"value":"CC BY-SA 4.0"},
              "Artist":{"value":"<a href=\"//commons.example/u\">Jane  Doe</a>"},
              "ImageDescription":{"value":"<p>How a leaf makes sugar</p>"}}}]}
        ]}}
    """.trimIndent()

    @Before
    fun startServer() = server.start()

    @After
    fun stopServer() = server.shutdown()

    private fun search(query: String): ToolOutput = runBlocking {
        SearchImagesTool(server.url("/w/api.php").toString()).run(buildJsonObject { put("query", query) }, context)
    }

    @Test
    fun listsPicturesByRankWithTheirCredit() {
        server.enqueue(MockResponse().setBody(twoPictures))

        val output = search("photosynthesis")

        assertEquals(
            """
            2 pictures from Wikimedia Commons for "photosynthesis":

            - Photosynthesis en
              Image: https://img.example/960px-Photosynthesis_en.svg.png
              Page: https://commons.example/photosynthesis
              Shows: How a leaf makes sugar
              Credit: Jane Doe, CC BY-SA 4.0

            - Second
              Image: https://img.example/second.jpg
              Page: https://commons.example/second
              Credit: not stated

            """.trimIndent(),
            output.text,
        )
    }

    @Test
    fun asksForPhotosAndDrawingsOnly() {
        server.enqueue(MockResponse().setBody("{}"))

        search("heart anatomy")

        assertEquals("filetype:bitmap|drawing heart anatomy", server.takeRequest().requestUrl!!.queryParameter("gsrsearch"))
    }

    @Test
    fun noMatchSaysWhatToTryNext() {
        server.enqueue(MockResponse().setBody("""{"batchcomplete":true}"""))

        val output = search("DNS lookup diagram")

        assertFalse(output.isError)
        assertTrue(output.text, output.text.contains("Try fewer or more general words, or web_search with include_images"))
    }

    @Test
    fun aFailedRequestIsAnError() {
        server.enqueue(MockResponse().setResponseCode(429))

        assertTrue(search("cat").isError)
    }
}
