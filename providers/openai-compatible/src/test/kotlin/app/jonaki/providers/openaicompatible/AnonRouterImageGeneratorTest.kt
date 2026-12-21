package app.jonaki.providers.openaicompatible

import app.jonaki.core.toolapi.ImageOutcome
import app.jonaki.core.toolapi.ImageRequest
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnonRouterImageGeneratorTest {
    @Test
    fun anAspectRatioBecomesASizeWithinTheModelsLimit() {
        assertEquals("1280x720", AnonRouterImageGenerator.sizeFor("16:9"))
        assertEquals("720x1280", AnonRouterImageGenerator.sizeFor("9:16"))
        assertEquals("1280x1280", AnonRouterImageGenerator.sizeFor("1:1"))
        assertEquals("1280x848", AnonRouterImageGenerator.sizeFor("3:2"))
        assertEquals("1280x128", AnonRouterImageGenerator.sizeFor("20:1"))
    }

    @Test
    fun anUnreadableRatioLeavesTheSizeToTheService() {
        assertNull(AnonRouterImageGenerator.sizeFor(null))
        assertNull(AnonRouterImageGenerator.sizeFor("wide"))
        assertNull(AnonRouterImageGenerator.sizeFor("0:1"))
    }

    @Test
    fun sendsThePromptAndReadsThePicture() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"created":1,"model":"m","data":[{"b64_json":"AQID","mime_type":"image/png"}]}"""))
        server.start()
        val generator = AnonRouterImageGenerator({ "test-key" }, OkHttpClient(), server.url("/v1").toString())

        val outcome = runBlocking { generator.generate(ImageRequest("anonrouter", "a/b", "A fox", aspectRatio = "16:9")) }

        assertArrayEquals(byteArrayOf(1, 2, 3), (outcome as ImageOutcome.Success).bytes)
        val request = server.takeRequest()
        assertEquals("/v1/images/generations", request.path)
        assertEquals("Bearer test-key", request.getHeader("Authorization"))
        assertEquals(
            """{"model":"a/b","prompt":"A fox","size":"1280x720","response_format":"b64_json"}""",
            request.body.readUtf8(),
        )
        server.shutdown()
    }
}
